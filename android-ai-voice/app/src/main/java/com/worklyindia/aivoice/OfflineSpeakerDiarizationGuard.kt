package com.worklyindia.aivoice

import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization

/**
 * Serializes access to Sherpa's native OfflineSpeakerDiarization handle and
 * makes release idempotent. The closed flag is owned by this wrapper because
 * Sherpa's Java API does not expose an isReleased() method.
 *
 * Callers must retain this wrapper (not the raw diarizer) and use
 * sampleRateOrNull()/close() for all access and teardown.
 */
class OfflineSpeakerDiarizationGuard(
    private val diarizer: OfflineSpeakerDiarization
) : AutoCloseable {

    private val nativeLock = Any()
    @Volatile
    private var released = false

    /**
     * Returns null once closed; never calls into JNI after release.
     */
    fun sampleRateOrNull(): Int? = synchronized(nativeLock) {
        if (released) return@synchronized null
        diarizer.getSampleRate()
    }

    /**
     * Releases the native handle exactly once and serializes against reads.
     */
    override fun close() = synchronized(nativeLock) {
        if (released) return@synchronized
        released = true
        diarizer.release()
    }

    fun isClosed(): Boolean = released
}
