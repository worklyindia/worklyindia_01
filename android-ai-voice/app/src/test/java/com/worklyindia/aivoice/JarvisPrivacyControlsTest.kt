package com.worklyindia.aivoice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisPrivacyControlsTest {
    @Test
    fun diagnosticSharingRequiresExplicitOptIn() {
        assertFalse(JarvisPrivacyControls.mayUploadDiagnostics(false))
        assertTrue(JarvisPrivacyControls.mayUploadDiagnostics(true))
        assertFalse(JarvisPrivacyControls.maySyncApiVault(false))
        assertTrue(JarvisPrivacyControls.maySyncApiVault(true))
        assertFalse(JarvisPrivacyControls.maySendScreenEvidenceToCloud(true, false))
        assertTrue(JarvisPrivacyControls.maySendScreenEvidenceToCloud(true, true))
        assertFalse(JarvisPrivacyControls.maySendScreenEvidenceToCloud(false, true))
        assertTrue(JarvisPrivacyControls.mustKeepScreenEvidenceOnDevice(true, false))
        assertFalse(JarvisPrivacyControls.mustKeepScreenEvidenceOnDevice(true, true))
        assertFalse(JarvisPrivacyControls.mustKeepScreenEvidenceOnDevice(false, false))
    }
}
