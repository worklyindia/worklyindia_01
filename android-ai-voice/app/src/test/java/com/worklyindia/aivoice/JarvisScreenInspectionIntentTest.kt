package com.worklyindia.aivoice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisScreenInspectionIntentTest {
    @Test
    fun detectsEnglishScreenInspectionRequests() {
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("What is on my screen?"))
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("Please look at this screen"))
    }

    @Test
    fun detectsHindiAndHinglishScreenInspectionRequests() {
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("Screen par kya hai"))
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("मेरी स्क्रीन देखो"))
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("स्क्रीन पर क्या दिख रहा है"))
    }

    @Test
    fun detectsGujaratiScreenInspectionRequests() {
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("મારી સ્ક્રીન જુઓ"))
        assertTrue(JarvisScreenInspectionIntent.isInspectionRequest("સ્ક્રીન પર શું છે"))
    }

    @Test
    fun doesNotCaptureScreenForOrdinaryChatOrScreenPowerCommands() {
        assertFalse(JarvisScreenInspectionIntent.isInspectionRequest("Tell me a joke"))
        assertFalse(JarvisScreenInspectionIntent.isInspectionRequest("Turn off the screen"))
        assertFalse(JarvisScreenInspectionIntent.isInspectionRequest("How do I change screen brightness?"))
    }
}
