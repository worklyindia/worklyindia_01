package com.worklyindia.aivoice

import org.junit.Assert.assertEquals
import org.junit.Test

class JarvisGujaratiOcrHashTest {
    @Test
    fun computesGitBlobSha1WithNulHeaderSeparator() {
        assertEquals(
            "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391",
            JarvisGujaratiOcr.gitBlobSha1(ByteArray(0))
        )
    }

    @Test
    fun computesGitBlobSha1ForUtf8Payload() {
        assertEquals(
            "8b1a9953c4611296a827abf8c47804d7",
            JarvisGujaratiOcr.gitBlobSha1("hello".toByteArray(Charsets.UTF_8))
        )
    }
}
