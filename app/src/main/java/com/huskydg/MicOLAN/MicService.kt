package com.huskydg.MicOLAN

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import kotlin.concurrent.thread
import kotlin.math.abs

data class MicState(
    val running: Boolean = false,
    val urls: List<String> = emptyList(),
    val pin: String = "",
    val listeners: Int = 0,
    val level: Float = 0f,
    val muted: Boolean = false,
    val error: Boolean = false,
)

class MicService : Service() {
    companion object {
        const val RATE = 48_000
        const val ACTION_STOP = "com.huskydg.MicOLAN.STOP"
        val state = MutableStateFlow(MicState())
        val config = MutableStateFlow(Config()) // denoise and gate are read live
    }

    private var server: MicServer? = null
    private var recorder: AudioRecord? = null
    private var worker: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var active = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (active) return START_NOT_STICKY
        try {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            startStreaming()
        } catch (e: Exception) {
            state.value = MicState(error = true)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission", "WakelockTimeout") // permission is checked by MainActivity
    private fun startStreaming() {
        val cfg = config.value
        check(cfg.valid)
        val pin = cfg.pin.ifEmpty { "%06d".format(SecureRandom().nextInt(1_000_000)) }
        val page = assets.open("index.html").use { it.readBytes() }
        server = MicServer(cfg.port, pin, RATE, page) { n -> state.update { it.copy(listeners = n) } }
            .also { it.start() }

        var denoise = cfg.denoise
        recorder = openRecorder(denoise)

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "micolan:mic").apply { acquire() }
        wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "micolan:wifi").apply { acquire() }

        state.value = MicState(running = true, urls = lanUrls(cfg.port), pin = pin)
        active = true
        worker = thread(name = "mic-capture") {
            val buf = ByteArray(1920) // 20 ms of 16-bit mono
            val gate = NoiseGate()
            while (active) {
                val live = config.value
                if (live.denoise != denoise) { // switch the source without dropping listeners
                    denoise = live.denoise
                    try {
                        recorder?.run { stop(); release() }
                        recorder = null
                        recorder = openRecorder(denoise)
                    } catch (e: Exception) {
                        state.update { it.copy(error = true) }
                        stopSelf()
                        break
                    }
                }
                val rec = recorder ?: break
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) break
                if (n == 0) continue
                val muted = state.value.muted
                gate.process(buf, n, live.gate)
                val chunk = if (muted) ByteArray(n) else buf.copyOf(n)
                server?.broadcast(chunk)
                var peak = 0
                for (i in 0 until chunk.size - 1 step 2) {
                    val s = (chunk[i + 1].toInt() shl 8) or (chunk[i].toInt() and 0xFF)
                    peak = maxOf(peak, abs(s))
                }
                state.update { it.copy(level = peak / 32768f) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(denoise: Boolean): AudioRecord {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val source = if (denoise) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC
        val rec = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 7680))
        try {
            check(rec.state == AudioRecord.STATE_INITIALIZED)
            rec.startRecording()
        } catch (e: Exception) {
            rec.release()
            throw e
        }
        return rec
    }

    private fun lanUrls(port: Int): List<String> = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && listOf("tun", "rmnet", "ccmni").none { p -> it.name.startsWith(p) } }
        .flatMap { it.inetAddresses.toList() }
        .filter { it is Inet4Address && it.isSiteLocalAddress }
        .map { "http://${it.hostAddress}:$port" }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("mic", getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MicService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "mic")
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.notif_title))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    override fun onDestroy() {
        active = false
        worker?.join(500)
        runCatching { recorder?.stop() }
        recorder?.release()
        recorder = null
        server?.stop()
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        state.update { MicState(error = it.error) }
    }
}
