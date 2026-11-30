package com.example.emergencysafety

import android.content.SharedPreferences

internal enum class VoiceCommand(
    val key: String,
    val label: String,
    val defaultPhrase: String
) {
    RED_START("red_start", "Acil durumu başlat", "kırmızı 41"),
    RED_STOP("red_stop", "Acil durumu iptal et", "kırmızı 42"),
    SIREN_START("siren_start", "Siren ve flaşı başlat", "sarı 43"),
    SIREN_STOP("siren_stop", "Siren ve flaşı durdur", "sarı 44");

    fun read(prefs: SharedPreferences): String = prefs.getString(key, null).orEmpty()
        .ifBlank { defaultPhrase }

    companion object {
        const val PREFS = "VoiceCommandSettings"
        val colors = listOf("mavi", "kırmızı", "sarı", "yeşil", "siyah", "beyaz")
        val numbers = 11..99
    }
}
