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

    private val scaleWords = setOf("yüz", "bin", "milyon", "milyar", "trilyon")

    fun countMatches(phrase: String, recognized: String): Int {
        val match = format.matchEntire(normalize(phrase)) ?: return 0
        val word = match.groupValues[1]
        val number = match.groupValues[2].toInt()
        val words = Regex("""[\p{L}\p{N}]+""").findAll(normalize(recognized)).map { it.value }.toList()
        val spokenTens = tens[number / 10]
        val spokenUnit = units[number % 10]
        var count = 0
        var index = 0
        while (index < words.size) {
            if (words[index] != word) {
                index++
                continue
            }
            val next = words.getOrNull(index + 1)
            val end = when {
                next == number.toString() -> index + 2
                next == spokenTens && spokenUnit.isEmpty() && words.getOrNull(index + 2)?.let { it in units } != true -> index + 2
                next == spokenTens && spokenUnit.isNotEmpty() && words.getOrNull(index + 2) == spokenUnit -> index + 3
                else -> null
            }

            val following = end?.let { words.getOrNull(it) }
            if (end != null && following?.let { it in scaleWords } != true &&
                following?.firstOrNull()?.isDigit() != true
            ) {
                count++
                index = end
            } else {
                index++
            }
        }
        return count
    }
}
