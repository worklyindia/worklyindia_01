package com.worklyindia.aivoice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/** Shared cooperative cancellation signal for a spoken interruption. */
internal object JarvisInterruptionSignal {
    private val requested = AtomicBoolean(false)
    fun request() { requested.set(true) }
    fun consume(): Boolean = requested.getAndSet(false)
    fun isRequested(): Boolean = requested.get()
    fun clear() { requested.set(false) }
}

/**
 * Lightweight foreground-only voice activity detector used while JARVIS is
 * thinking/speaking. It does not retain or upload microphone samples. Android
 * may deny concurrent capture on some devices; in that case it quietly stops.
 */
internal class JarvisBargeInMonitor(
    private val onVoiceDetected: () -> Unit
) {
    private val running = AtomicBoolean(false)
    private val recorderRef = AtomicReference<AudioRecord?>(null)
    private var worker: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        worker = Thread({ monitorLoop() }, "ChatWork-BargeIn").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        runCatching { recorderRef.get()?.stop() }
    }

    private fun monitorLoop() {
        var voiceDetected = false
        var echoCanceler: AcousticEchoCanceler? = null
        var recorder: AudioRecord? = null
        try {
            val rate = 16_000
            val minBuffer = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) return
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, 4096)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) return
            recorderRef.set(recorder)
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }
            recorder.startRecording()
            val buffer = ShortArray(320)
            val startedAt = android.os.SystemClock.elapsedRealtime()
            var loudFrames = 0
            var fired = false
            while (running.get()) {
                val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (count <= 0) break
                // Ignore the initial speaker/route transient and require sustained speech energy.
                if (android.os.SystemClock.elapsedRealtime() - startedAt < 500L) continue
                var energy = 0.0
                for (i in 0 until count) {
                    val sample = buffer[i].toDouble()
                    energy += sample * sample
                }
                val rms = sqrt(energy / count)
                loudFrames = if (rms >= 1250.0) loudFrames + 1 else 0
                if (loudFrames >= 5 && !fired) {
                    fired = true
                    voiceDetected = true
                    running.set(false)
                    break
                }
            }
        } catch (_: SecurityException) {
            // Microphone permission may have been revoked while the session is open.
        } catch (_: IllegalStateException) {
            // Some Android audio HALs do not permit concurrent capture during playback.
        } finally {
            running.set(false)
            runCatching { echoCanceler?.enabled = false; echoCanceler?.release() }
            recorderRef.compareAndSet(recorder, null)
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
        }
        // Release the capture device before the activity starts speech recognition again.
        if (voiceDetected) runCatching { onVoiceDetected() }
    }
}
