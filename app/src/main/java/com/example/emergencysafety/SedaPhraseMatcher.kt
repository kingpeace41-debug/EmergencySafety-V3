package com.example.emergencysafety

import java.text.Normalizer
import java.util.Locale

internal object SedaPhraseMatcher {
    val turkish: Locale = Locale.forLanguageTag("tr-TR")

    private val wordPattern = Regex("""[\p{L}\p{N}]+""")
    private val tens = listOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")
    private val units = listOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
    private val scaleWords = setOf("yüz", "bin", "milyon", "milyar", "trilyon")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(turkish)

    fun words(text: String): List<String> =
        wordPattern.findAll(normalize(text)).map { it.value }.toList()

    class Phrase(text: String) {
        private val literals = words(text)
        private val number = literals.getOrNull(1)?.toIntOrNull()
            ?.takeIf { literals.size == 2 && it in 10..99 }
        private val spoken = number?.let {
            listOf(literals.first(), tens[it / 10], units[it % 10]).filter(String::isNotEmpty)
        }

        fun matchLength(transcript: List<String>, start: Int): Int {
            val form = when {
                matchesAt(literals, transcript, start) -> literals
                spoken != null && matchesAt(spoken, transcript, start) -> spoken
                else -> return 0
            }
            val next = transcript.getOrNull(start + form.size)
            if (number != null && next != null) {
                if (next in scaleWords || next.first().isDigit()) return 0
                if (form == spoken && number % 10 == 0 && next in units) return 0
            }
            return form.size
        }

        private fun matchesAt(form: List<String>, transcript: List<String>, start: Int): Boolean =
            form.isNotEmpty() && start + form.size <= transcript.size &&
                transcript.subList(start, start + form.size) == form
    }
}
