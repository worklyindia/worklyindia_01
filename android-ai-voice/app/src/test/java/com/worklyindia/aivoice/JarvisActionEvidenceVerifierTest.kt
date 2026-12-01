package com.worklyindia.aivoice

import org.junit.Assert.assertEquals
import org.junit.Test

class JarvisActionEvidenceVerifierTest {
    @Test
    fun verifiesExactWhatsAppMessageOnlyOnWhatsAppScreen() {
        val screen = "Foreground app: com.whatsapp. Last accessibility event package: com.whatsapp. Recipient Ashvin Bhai. Hello from JARVIS."
        assertEquals(true, JarvisActionEvidenceVerifier.verifyWhatsAppMessage("Ashvin Bhai", "Hello from JARVIS", screen))
        assertEquals(false, JarvisActionEvidenceVerifier.verifyWhatsAppMessage(
            "Ashvin Bhai", "Hello from JARVIS",
            screen.replace("com.whatsapp", "com.google.android.youtube")
        ))
    }

    @Test
    fun youtubeSearchRequiresQueryAndResultsEvidence() {
        val screen = "Foreground app: com.google.android.youtube. Last accessibility event package: com.google.android.youtube. Search results for lo-fi beats. Videos."
        assertEquals(true, JarvisActionEvidenceVerifier.verifyYouTubeSearch("lo-fi beats", screen))
        assertEquals(null, JarvisActionEvidenceVerifier.verifyYouTubeSearch(
            "lo-fi beats",
            screen.replace("Search results for lo-fi beats. Videos.", "Home.")
        ))
    }

    @Test
    fun dialerRequiresVisibleNumberAndCorrectApp() {
        val screen = "Foreground app: com.google.android.dialer. Last accessibility event package: com.google.android.dialer. Number 9876543210."
        assertEquals(true, JarvisActionEvidenceVerifier.verifyDialerNumber("9876543210", screen))
        assertEquals(false, JarvisActionEvidenceVerifier.verifyDialerNumber(
            "9876543210", screen.replace("com.google.android.dialer", "com.whatsapp")
        ))
    }

    @Test
    fun callStateIsTriStateAndRequiresActiveCallControls() {
        val active = "Foreground app: com.google.android.dialer. Last accessibility event package: com.google.android.dialer. End call. Mute. Speaker."
        assertEquals(true, JarvisActionEvidenceVerifier.verifyCallInProgress(active))
        assertEquals(null, JarvisActionEvidenceVerifier.verifyCallInProgress(
            active.replace("End call. Mute. Speaker.", "Recent calls.")
        ))
    }

    @Test
    fun verifiesWhatsAppCallOnlyWhenInCallControlsAreVisible() {
        val active = "Foreground app: com.whatsapp. Last accessibility event package: com.whatsapp. End call. Mute. Speaker."
        assertEquals(true, JarvisActionEvidenceVerifier.verifyCallInProgress(active))
        assertEquals(null, JarvisActionEvidenceVerifier.verifyCallInProgress(
            active.replace("End call. Mute. Speaker.", "Chat. Voice call. Video call.")
        ))
    }

    @Test
    fun textEntryRequiresExactVisibleValue() {
        val screen = "Foreground app: com.google.android.youtube. Last accessibility event package: com.google.android.youtube. Search lo-fi beats."
        assertEquals(true, JarvisActionEvidenceVerifier.verifyTypedText("lo-fi beats", screen))
        assertEquals(null, JarvisActionEvidenceVerifier.verifyTypedText("jazz", screen))
    }
}
