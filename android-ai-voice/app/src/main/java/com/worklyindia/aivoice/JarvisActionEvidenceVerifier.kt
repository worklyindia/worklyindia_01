package com.worklyindia.aivoice

import java.util.Locale

/**
 * Deterministic evidence checks for high-value phone actions.
 * A null result means the current screen cannot prove success or failure.
 */
internal object JarvisActionEvidenceVerifier {
    private val whatsappPackages = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val youtubePackages = setOf("com.google.android.youtube")
    private val dialerPackages = setOf(
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.dialer"
    )

    fun verifyWhatsAppMessage(recipient: String, exactMessage: String, screen: String): Boolean? {
        val foreground = JarvisAppStateVerifier.foregroundPackage(screen) ?: return null
        if (foreground !in whatsappPackages) return false
        if (recipient.isBlank() || exactMessage.isBlank()) return null
        val visible = normalize(screen)
        val recipientVisible = normalize(recipient).let { it.length >= 3 && visible.contains(it) }
        val messageVisible = normalize(exactMessage).let { it.length >= 2 && visible.contains(it) }
        if (recipientVisible && messageVisible) return true
        if (visible.contains("sending") || visible.contains("pending") ||
            visible.contains("tap to retry") || visible.contains("not sent")) return false
        return null
    }

    fun verifyYouTubeSearch(query: String, screen: String): Boolean? {
        val foreground = JarvisAppStateVerifier.foregroundPackage(screen) ?: return null
        if (foreground !in youtubePackages) return false
        if (query.isBlank()) return null
        val visible = normalize(screen)
        val expected = normalize(query)
        if (expected.length < 2) return null
        val queryVisible = visible.contains(expected)
        val resultsVisible = listOf("search results", "results", "videos", "filters", "sort by")
            .any { visible.contains(it) }
        return if (queryVisible && resultsVisible) true else null
    }

    fun verifyDialerNumber(number: String, screen: String): Boolean? {
        val foreground = JarvisAppStateVerifier.foregroundPackage(screen) ?: return null
        if (foreground !in dialerPackages) return false
        val expected = number.filter(Char::isDigit)
        if (expected.length < 7) return null
        val visibleDigits = screen.filter(Char::isDigit)
        return if (visibleDigits.contains(expected.takeLast(10)) ||
            visibleDigits.contains(expected.takeLast(7))) true else null
    }

    fun verifyCallInProgress(screen: String): Boolean? {
        val foreground = JarvisAppStateVerifier.foregroundPackage(screen) ?: return null
        if (foreground !in dialerPackages) return false
        val visible = normalize(screen)
        val active = listOf("end call", "hang up", "mute", "speaker", "ongoing call", "call duration")
            .any { visible.contains(it) }
        val notStarted = listOf("dial", "call", "contacts").any { visible == it }
        return when {
            active -> true
            notStarted -> false
            else -> null
        }
    }

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
}
