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
        assertFalse(JarvisPrivacyControls.maySyncApiVault(true))
    }

    @Test
    fun apiVaultSyncIsDisabledForDeviceLocalStorage() {
        assertFalse(JarvisPrivacyControls.maySyncApiVault(true))
    }
    }
}
