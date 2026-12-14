package com.huskydg.MicOLAN

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Turns down quiet audio (room noise, faint sound coming back from the speaker).
 * strength 0 = off, 1 = strongest. Works on 16-bit little-endian mono, one chunk at a time.
 */
class NoiseGate {
    private var gain = 1f
    private var hold = 0

    fun process(buf: ByteArray, length: Int, strength: Float) {
        val samples = length / 2
        if (samples == 0) return
        var sum = 0.0
        for (i in 0 until samples) sum += sample(buf, i).let { it * it.toDouble() }
        val db = 20 * log10(sqrt(sum / samples) / 32768 + 1e-9)

        if (db >= -60 + 35 * strength) hold = 10 else if (hold > 0) hold-- // hold ~200 ms so word endings survive
        val target = if (strength <= 0f || hold > 0) 1f else 10f.pow(-40 * strength / 20)
        val next = if (target > gain) target else maxOf(target, gain * 0.7f) // open at once, close gradually

        val ramp = minOf(samples, 240) // 5 ms ramp avoids clicks
        for (i in 0 until samples) {
            val g = if (i < ramp) gain + (next - gain) * i / ramp else next
            val v = (sample(buf, i) * g).toInt()
            buf[2 * i] = v.toByte()
            buf[2 * i + 1] = (v shr 8).toByte()
        }
        gain = next
    }

    private fun sample(buf: ByteArray, i: Int): Int = (buf[2 * i + 1].toInt() shl 8) or (buf[2 * i].toInt() and 0xFF)
}
