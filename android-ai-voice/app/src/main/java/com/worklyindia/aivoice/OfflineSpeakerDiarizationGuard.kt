package com.worklyindia.aivoice

import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization

/**
 * Owns the lifecycle of Sherpa's native OfflineSpeakerDiarization handle.
 *
 * The Sherpa Java binding does not expose a public sample-rate getter or an
 * isReleased() method. Lifecycle state is therefore tracked by this wrapper.
 * Keep the raw diarizer private and route teardown through close().
 */
class OfflineSpeakerDiarizationGuard(
    private val diarizer: OfflineSpeakerDiarization
) : AutoCloseable {

    private val nativeLock = Any()
    @Volatile
    private var released = false

    /**
     * Runs a lifecycle check while holding the same lock used by close().
     * This is intentionally a state-only check: it does not call JNI.
     */
    fun isOpen(): Boolean = synchronized(nativeLock) {
        !released
    }

    /**
     * Releases the native handle exactly once and serializes teardown.
     */
    override fun close() {
        synchronized(nativeLock) {
            if (released) return
            released = true
            diarizer.release()
        }
    }

    fun isClosed(): Boolean = released
}
