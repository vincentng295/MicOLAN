package com.huskydg.MicOLAN

import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Minimal HTTP + WebSocket server: serves the player page and streams PCM16 to listeners. */
class MicServer(
    private val port: Int,
    private val pin: String,
    private val sampleRate: Int,
    private val page: ByteArray,
    private val onListeners: (Int) -> Unit = {},
) {
    private class Listener(val socket: Socket) {
        val queue = ArrayBlockingQueue<ByteArray>(10) // ~200 ms; a slow client loses old audio
    }

    private class Failures(var count: Int = 0, var blockedUntil: Long = 0)

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val sockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    private val failures = ConcurrentHashMap<String, Failures>()
    private val slots = Semaphore(24)
    private var server: ServerSocket? = null

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        server = s
        thread(name = "mic-accept") {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: continue
                if (!slots.tryAcquire()) { client.close(); continue }
                sockets += client
                thread(name = "mic-client") {
                    try { handle(client) } catch (_: Exception) { 
                    } finally {
                        sockets -= client
                        runCatching { client.close() }
                        slots.release()
                    }
                }
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        sockets.forEach { runCatching { it.close() } }
    }

    fun broadcast(chunk: ByteArray) {
        for (l in listeners) while (!l.queue.offer(chunk)) l.queue.poll()
    }

    private fun readLine(input: InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0 || b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            require(sb.length <= 4096)
        }
        return sb.toString()
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 5000
        socket.tcpNoDelay = true
        val input = socket.getInputStream().buffered()
        val request = readLine(input).split(" ")
        if (request.size < 2 || request[0] != "GET") return
        val headers = HashMap<String, String>()
        for (i in 0 until 64) {
            val line = readLine(input)
            if (line.isEmpty()) break
            headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
        }
        val path = request[1].substringBefore('?')
        val key = headers["sec-websocket-key"]
        when {
            path == "/" -> respond(socket, "200 OK", page)
            path == "/ws" && key != null -> stream(socket, input, key, request[1].substringAfter("pin=", ""))
            else -> respond(socket, "404 Not Found", ByteArray(0))
        }
    }

    private fun respond(socket: Socket, status: String, body: ByteArray) {
        val head = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
    }

    /** Returns a WebSocket close code, or 0 when the PIN is accepted. Five misses block an IP for 60 s. */
    private fun checkPin(ip: String, given: String): Int {
        val f = failures.getOrPut(ip) { Failures() }
        synchronized(f) {
            val now = System.currentTimeMillis()
            if (now < f.blockedUntil) return 4029
            if (MessageDigest.isEqual(given.toByteArray(), pin.toByteArray())) { f.count = 0; return 0 }
            if (++f.count >= 5) { f.count = 0; f.blockedUntil = now + 60_000 }
            return 4001
        }
    }

    private fun stream(socket: Socket, input: InputStream, key: String, given: String) {
        val accept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray())
        )
        val out = socket.getOutputStream()
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray())

        // A close code (instead of an HTTP error) lets the page tell the user why it was refused.
        val code = checkPin(socket.inetAddress.hostAddress ?: "", given)
        if (code != 0) {
            out.write(frame(8, byteArrayOf((code shr 8).toByte(), code.toByte())))
            out.flush()
            return
        }

        socket.soTimeout = 0
        val listener = Listener(socket)
        out.write(frame(1, sampleRate.toString().toByteArray()))
        out.flush()
        listeners += listener
        onListeners(listeners.size)
        // Watch for the browser going away (close frame or EOF).
        thread(name = "mic-reader") {
            runCatching {
                while (true) {
                    val b = input.read()
                    if (b < 0 || b and 0x0F == 8) break
                    val len = input.read() and 0x7F
                    if (len > 125) break
                    repeat(len + 4) { input.read() }
                }
            }
            runCatching { socket.close() }
        }
        try {
            while (!socket.isClosed) {
                val chunk = listener.queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                out.write(frame(2, chunk))
                out.flush()
            }
        } finally {
            listeners -= listener
            onListeners(listeners.size)
        }
    }

    private fun frame(opcode: Int, data: ByteArray): ByteArray {
        require(data.size < 65536)
        val head = if (data.size < 126) byteArrayOf((0x80 or opcode).toByte(), data.size.toByte())
        else byteArrayOf((0x80 or opcode).toByte(), 126, (data.size shr 8).toByte(), data.size.toByte())
        return head + data
    }
}
