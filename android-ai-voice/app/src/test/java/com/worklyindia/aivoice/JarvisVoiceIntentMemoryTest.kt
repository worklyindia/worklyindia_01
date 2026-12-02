package com.worklyindia.aivoice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisVoiceIntentMemoryTest {
    @Test
    fun capturesExplicitNameInEnglishHindiHinglishAndGujarati() {
        assertEquals("Vishal", JarvisVoiceMemory.parseJarvisSpokenName("My name is Vishal"))
        assertEquals("Vishal", JarvisVoiceMemory.parseJarvisSpokenName("Mera naam Vishal hai"))
        assertEquals("Vishalbhai", JarvisVoiceMemory.parseJarvisSpokenName("मेरा नाम Vishalbhai है"))
        assertEquals("Vishalbhai", JarvisVoiceMemory.parseJarvisSpokenName("મારું નામ Vishalbhai છે"))
    }

    @Test
    fun nameQuestionNeverGetsMistakenForANameStatement() {
        assertTrue(JarvisVoiceMemory.isJarvisNameQuestion("मेरा नाम क्या है"))
        assertTrue(JarvisVoiceMemory.isJarvisNameQuestion("મારું નામ શું છે"))
        assertNull(JarvisVoiceMemory.parseJarvisSpokenName("Mera naam kya hai"))
    }

    @Test
    fun rejectsAmbiguousAndEmptyNameStatements() {
        assertNull(JarvisVoiceMemory.parseJarvisSpokenName(""))
        assertNull(JarvisVoiceMemory.parseJarvisSpokenName("Mera naam kya hai"))
        assertFalse(JarvisVoiceMemory.isJarvisNameQuestion("Mera naam Vishal hai"))
    }

    @Test
    fun actionDiagnosticsDistinguishVerifiedFromMerelyReturnedResults() {
        assertEquals(
            "verified_success",
            JarvisConversationDiagnostics.classifyActionResult(
                "Done: YouTube search independently verified on the active screen."
            )
        )
        assertEquals(
            "unverified",
            JarvisConversationDiagnostics.classifyActionResult(
                "YouTube search was opened, but the results screen could not be independently verified."
            )
        )
        assertEquals(
            "paused",
            JarvisConversationDiagnostics.classifyActionResult("JARVIS task paused for your new instruction.")
        )
        assertEquals(
            "failed",
            JarvisConversationDiagnostics.classifyActionResult("I couldn't open YouTube: Android blocked the action.")
        )
    }

    @Test
    fun gujaratiYoutubeSearchAndPlayIsRoutedAsPhoneAction() {
        assertTrue(
            MobileActionEngine.isPhoneActionRequest(
                "યુટ્યુબ ઓપન કરો હિન્દી સોન્ંગ સર્ચ કરો ઔર ક્લે કરો"
            )
        )
    }
}
