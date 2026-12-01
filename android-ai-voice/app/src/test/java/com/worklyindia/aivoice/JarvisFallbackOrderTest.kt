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
    fun noSelectedLocalModelDoesNotInsertFallback() {
        assertNull(resolveLocalFallbackPosition(3, false, 0))
    }
}
