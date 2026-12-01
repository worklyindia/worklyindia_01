package com.worklyindia.aivoice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/**
 * Captures a short user utterance while JARVIS is busy. Samples stay in memory
 * and are passed directly to the configured on-device speech recognizer.
 */
internal class JarvisBargeInMonitor(
    private val onCommandCaptured: (FloatArray) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val speechDetected = AtomicBoolean(false)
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
        // If the user already started speaking, let the monitor finish that utterance
        // even when the AI response itself finishes first.
        if (!speechDetected.get()) {
            running.set(false)
            runCatching { recorderRef.get()?.stop() }
        }
        val activeWorker = worker
        if (activeWorker != null && activeWorker !== Thread.currentThread()) {
            runCatching { activeWorker.join(if (speechDetected.get()) 15_500L else 900L) }
            if (activeWorker.isAlive) {
                running.set(false)
                runCatching { recorderRef.get()?.stop() }
                runCatching { activeWorker.join(900L) }
            }
        }
    }

    private fun monitorLoop() {
        var commandSamples: FloatArray? = null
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
            if (!running.get()) return
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }
            recorder.startRecording()
            val buffer = ShortArray(320)
            val startedAt = SystemClock.elapsedRealtime()
            var loudFrames = 0
            var voiceStarted = false
            var lastVoiceAt = 0L
            val samples = ArrayList<Float>(rate * 6)
            while (running.get() && SystemClock.elapsedRealtime() - startedAt < 15_000L) {
                val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (count <= 0) break
                val now = SystemClock.elapsedRealtime()
                // Ignore the initial speaker/route transient and require sustained speech.
                if (now - startedAt < 450L) continue
                var energy = 0.0
                for (i in 0 until count) {
                    val sample = buffer[i].toDouble()
                    energy += sample * sample
                }
                val rms = sqrt(energy / count)
                if (rms >= 700.0) {
                    loudFrames++
                    lastVoiceAt = now
                    if (loudFrames >= 3) {
                        voiceStarted = true
                        speechDetected.set(true)
                    }
                } else if (!voiceStarted) {
                    loudFrames = 0
                }
                if (voiceStarted) {
                    for (i in 0 until count) samples.add(buffer[i] / 32768.0f)
                    if (samples.size >= rate * 12) break
                    if (now - lastVoiceAt >= 1_200L) break
                }
            }
            if (voiceStarted && samples.size >= rate / 5) commandSamples = samples.toFloatArray()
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
        commandSamples?.let { samples ->
            // No raw audio is persisted or uploaded by this monitor.
            runCatching { onCommandCaptured(samples) }
        }
    }
}
