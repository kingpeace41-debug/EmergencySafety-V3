package com.example.emergencysafety

import java.text.Normalizer
import java.util.Locale

internal object SedaPhraseMatcher {
    private val turkish = Locale.forLanguageTag("tr-TR")
    private val format = Regex("""(\p{L}+) ([1-9][0-9])""")
    private val tens = listOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")
    private val units = listOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC).lowercase(turkish)
            .trim().replace(Regex("""\s+"""), " ")

    fun isValid(phrase: String): Boolean = format.matches(normalize(phrase))

    fun matches(phrase: String, recognized: String): Boolean {
        val match = format.matchEntire(normalize(phrase)) ?: return false
        val word = match.groupValues[1]
        val number = match.groupValues[2].toInt()
        val spokenNumber = listOf(tens[number / 10], units[number % 10])
            .filter { it.isNotEmpty() }.joinToString(" ")
        val result = normalize(recognized.trim().trimEnd('.', '!', '?'))
        return result == "$word $number" || result == "$word $spokenNumber"
    }
}
