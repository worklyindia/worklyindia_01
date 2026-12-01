package com.worklyindia.aivoice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JarvisFallbackOrderTest {
    @Test
    fun localModelCanBeFirst() {
        assertEquals(0, resolveLocalFallbackPosition(3, true, 0))
    }

    @Test
    fun localModelCanBeBetweenCloudProviders() {
        assertEquals(2, resolveLocalFallbackPosition(4, true, 2))
    }

    @Test
    fun localModelCanRemainLast() {
        assertEquals(3, resolveLocalFallbackPosition(3, true, 99))
    }

    @Test
    fun localPositionIsClampedAfterProviderRemoval() {
        assertEquals(0, resolveLocalFallbackPosition(0, true, 5))
        assertEquals(0, resolveLocalFallbackPosition(3, true, -5))
    }

    @Test
    fun noSelectedLocalModelDoesNotInsertFallback() {
        assertNull(resolveLocalFallbackPosition(3, false, 0))
    }

    @Test
    fun transientNetworkFailureCanBeRetried() {
        assertEquals(true, isRetryableJarvisProviderFailure("SocketTimeoutException: timed out"))
        assertEquals(true, isRetryableJarvisProviderFailure("HTTP 503: temporarily unavailable"))
    }

    @Test
    fun permanentCredentialAndQuotaFailuresAreNotTransient() {
        assertEquals(false, isRetryableJarvisProviderFailure("HTTP 401: invalid API key"))
        assertEquals(false, isRetryableJarvisProviderFailure("HTTP 429: quota exceeded"))
    }
}
