package com.worklyindia.aivoice

import android.icu.text.Transliterator

/**
 * Converts recognized Indic-script message text to Roman letters when the user
 * selects English typing. Spoken/reply language is deliberately not changed.
 */
internal object JarvisTypingLanguage {
    fun prepareForTyping(text: String, primaryLanguage: String, typingLanguage: String): String {
        if (text.isBlank()) return text
        val hasGujarati = text.any { it.code in 0x0A80..0x0AFF }
        val hasDevanagari = text.any { it.code in 0x0900..0x097F }
        val id = when (typingLanguage) {
            "en" -> when {
                hasGujarati -> "Gujarati-Latin; Latin-ASCII"
                hasDevanagari -> "Devanagari-Latin; Latin-ASCII"
                else -> return text
            }
            "hi" -> if (hasGujarati && !hasDevanagari) "Gujarati-Devanagari" else return text
            "gu" -> if (hasDevanagari && !hasGujarati) "Devanagari-Gujarati" else return text
            else -> return text
        }
        return runCatching { Transliterator.getInstance(id).transliterate(text) }
            .getOrDefault(text)
            .replace(Regex("[ \\t]+"), " ")
            .trim()
    }
}
