package com.huskydg.MicOLAN

import android.content.Context

data class Config(
    val port: Int = 8080,
    val pin: String = "", // empty = a random PIN at every start
    val denoise: Boolean = true,
    val gate: Float = 0f,
) {
    val valid get() = port in 1024..65535 && (pin.isEmpty() || pin.length in 4..8)

    fun save(context: Context) {
        context.getSharedPreferences("config", Context.MODE_PRIVATE).edit()
            .putInt("port", port).putString("pin", pin)
            .putBoolean("denoise", denoise).putFloat("gate", gate).apply()
    }

    companion object {
        fun load(context: Context): Config {
            val p = context.getSharedPreferences("config", Context.MODE_PRIVATE)
            return Config(
                p.getInt("port", 8080), p.getString("pin", "") ?: "",
                p.getBoolean("denoise", true), p.getFloat("gate", 0f),
            )
        }
    }
}
