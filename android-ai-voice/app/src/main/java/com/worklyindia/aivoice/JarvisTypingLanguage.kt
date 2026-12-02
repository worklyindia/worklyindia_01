package com.worklyindia.aivoice

import android.icu.text.Transliterator

/**
 * Applies the user's typing-script preference without changing the language
 * used for conversation. Primary language disambiguates mixed Indic scripts.
 *
 * For English letters, AI-generated Roman Hindi/Gujarati is kept as-is;
 * Indic-script text is transliterated to Latin. For native Hindi/Gujarati
 * letters, text in the other Indic script is converted to the selected script.
 */
internal object JarvisTypingLanguage {
    fun prepareForTyping(text: String, primaryLanguage: String, typingLanguage: String): String {
        if (text.isBlank()) return text

        val hasGujarati = text.any { it.code in GUJARATI_RANGE }
        val hasDevanagari = text.any { it.code in DEVANAGARI_RANGE }
        if (!hasGujarati && !hasDevanagari) return text

        val primary = primaryLanguage.lowercase().substringBefore('-')
        val preferredScript = when (primary) {
            "gu", "gujarati" -> "gu"
            "hi", "hindi" -> "hi"
            else -> if (hasGujarati && !hasDevanagari) "gu" else "hi"
        }

        val normalizedIndic = when {
            hasGujarati && hasDevanagari -> {
                // Mixed-script input: preserve the user's selected primary script.
                if (preferredScript == "hi") transliterate(text, "Gujarati-Devanagari")
                else transliterate(text, "Devanagari-Gujarati")
            }
            hasGujarati && preferredScript == "hi" -> transliterate(text, "Gujarati-Devanagari")
            hasDevanagari && preferredScript == "gu" -> transliterate(text, "Devanagari-Gujarati")
            else -> text
        }

        return when (typingLanguage) {
            "en" -> when (preferredScript) {
                "gu" -> transliterate(normalizedIndic, "Gujarati-Latin; Latin-ASCII")
                else -> transliterate(normalizedIndic, "Devanagari-Latin; Latin-ASCII")
            }.trim()
            "hi" -> if (preferredScript == "hi") normalizedIndic else transliterate(normalizedIndic, "Gujarati-Devanagari")
            "gu" -> if (preferredScript == "gu") normalizedIndic else transliterate(normalizedIndic, "Devanagari-Gujarati")
            else -> text
        }
    }

    private fun transliterate(value: String, rule: String): String =
        runCatching { Transliterator.getInstance(rule).transliterate(value) }.getOrDefault(value)

    private const val GUJARATI_RANGE = 0x0A80..0x0AFF
    private const val DEVANAGARI_RANGE = 0x0900..0x097F
}
