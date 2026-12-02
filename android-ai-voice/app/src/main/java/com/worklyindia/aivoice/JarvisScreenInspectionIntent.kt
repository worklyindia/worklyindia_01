package com.worklyindia.aivoice

import java.util.Locale

/** Detect explicit requests to inspect the currently visible phone screen. */
internal object JarvisScreenInspectionIntent {
    private val phrases = listOf(
        "what is on my screen",
        "what is on the screen",
        "what is on this screen",
        "what do you see on my screen",
        "what do you see on the screen",
        "look at my screen",
        "look at the screen",
        "look at this screen",
        "read my screen",
        "read the screen",
        "inspect my screen",
        "inspect the screen",
        "describe my screen",
        "describe the screen",
        "see my screen",
        "screen par kya hai",
        "screen pe kya hai",
        "screen par kya dikh raha",
        "screen pe kya dikh raha",
        "screen me kya hai",
        "screen mein kya hai",
        "meri screen dekho",
        "meri screen padho",
        "mobile screen dekho",
        "mobile screen par kya hai",
        "app screen dekho",
        "screen dekh",
        "screen padh",
        "screen read",
        "is screen ko dekho",
        "iss screen ko dekho",
        "abhi screen par kya hai",
        "स्क्रीन पर क्या है",
        "स्क्रीन पर क्या दिख रहा",
        "स्क्रीन में क्या है",
        "मेरी स्क्रीन देखो",
        "मेरी स्क्रीन पढ़ो",
        "स्क्रीन देखो",
        "मोबाइल स्क्रीन देखो",
        "इस स्क्रीन को देखो",
        "સ્ક્રીન પર શું છે",
        "સ્ક્રીન પર શું દેખાય છે",
        "સ્ક્રીન માં શું છે",
        "મારી સ્ક્રીન જુઓ",
        "મારી સ્ક્રીન વાંચો",
        "સ્ક્રીન જુઓ",
        "મોબાઇલ સ્ક્રીન જુઓ",
        "આ સ્ક્રીન જુઓ"
    )

    fun isInspectionRequest(text: String): Boolean {
        val normalized = text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        if (normalized.isBlank()) return false
        return phrases.any { phrase ->
            val candidate = phrase.lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
            normalized == candidate || normalized.contains(" $candidate ") ||
                normalized.startsWith("$candidate ") || normalized.endsWith(" $candidate")
        }
    }
}
