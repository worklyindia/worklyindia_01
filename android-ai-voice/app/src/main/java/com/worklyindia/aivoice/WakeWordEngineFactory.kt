package com.worklyindia.aivoice

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Vosk-based on-device wake-word recognizer.
 *
 * Sherpa-ONNX is intentionally not used in this wake-word path. Sherpa remains
 * available to the app's separate offline TTS engines.
 */
object WakeWordEngineFactory {
    const val DEFAULT_MODEL_ID = "chatwork-wake-word-vosk-en"
    const val SAMPLE_RATE = 16_000
    const val WAKE_PHRASE = "Hey ChatWork"

    private const val ARCHIVE_NAME = "vosk-model-small-en-us-0.15.zip"
    private const val MODEL_FOLDER = "model"

    class Session internal constructor(
        private val model: Model,
        private val recognizer: Recognizer
    ) : AutoCloseable {
        /** Returns the recognized wake phrase when it is present in the current partial/final result. */
        fun accept(samples: ShortArray, count: Int): String? {
            require(count in 1..samples.size) { "Invalid microphone sample count: $count" }
            val completed = recognizer.acceptWaveForm(samples, count)
            val json = if (completed) recognizer.result else recognizer.partialResult
            val text = runCatching {
                val result = JSONObject(json)
                if (completed) result.optString("text") else result.optString("partial")
            }.getOrDefault("")
            return text.takeIf(::matchesWakePhrase)
        }

        fun reset() = recognizer.reset()

        override fun close() {
            runCatching { recognizer.close() }
            runCatching { model.close() }
        }
    }

    fun supportedModelIds(): List<String> = listOf(DEFAULT_MODEL_ID)

    fun isReady(context: Context, modelId: String = DEFAULT_MODEL_ID): Boolean {
        require(modelId in supportedModelIds()) { "Unsupported JARVIS wake-word model: $modelId" }
        val pack = SpeechModelCatalog.chatWorkWakeWord()
        val manager = SpeechPackDownloadManager(context)
        if (manager.snapshot(pack).state != SpeechPackDownloadManager.State.COMPLETE) return false
        val downloadDir = manager.modelDirectory(pack)
        val dir = File(downloadDir, MODEL_FOLDER)
        // The small en-us-0.15 model uses the split HCLr.fst + Gr.fst graph,
        // not HCLG.fst (that filename belongs to other Vosk model packages).
        return isCompatibleModelDirectory(dir) ||
            File(downloadDir, ARCHIVE_NAME).let { it.isFile && it.length() == 41_205_931L }
    }

    fun open(context: Context, modelId: String = DEFAULT_MODEL_ID): Session {
        require(modelId in supportedModelIds()) { "Unsupported JARVIS wake-word model: $modelId" }
        val app = context.applicationContext
        val pack = SpeechModelCatalog.chatWorkWakeWord()
        val manager = SpeechPackDownloadManager(app)
        check(manager.snapshot(pack).state == SpeechPackDownloadManager.State.COMPLETE) {
            "Download the Vosk English Wake Word model from Download Models first."
        }
        val modelDir = File(manager.modelDirectory(pack), MODEL_FOLDER)
        installArchive(manager.modelDirectory(pack), modelDir)
        check(isCompatibleModelDirectory(modelDir)) {
            "The Vosk English model is incomplete. Delete the model and download it again."
        }

        val model = Model(modelDir.absolutePath)
        return try {
            // Restrict decoding to the wake phrase to reduce false activations.
            // The small English model represents ChatWork as the two words "chat work".
            val recognizer = Recognizer(
                model,
                SAMPLE_RATE.toFloat(),
                """["hey chat work", "hey chatwork", "[unk]"]"""
            )
            Session(model, recognizer)
        } catch (error: Throwable) {
            model.close()
            throw error
        }
    }

    private fun matchesWakePhrase(text: String): Boolean {
        val normalized = text.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        val compact = normalized.replace(" ", "")
        return compact.contains("heychatwork") ||
            Regex("""\bhey\s+chat\s+work\b""").containsMatchIn(normalized) ||
            Regex("""\bhey\s+chatwork\b""").containsMatchIn(normalized)
    }

    private fun isCompatibleModelDirectory(dir: File): Boolean =
        File(dir, "am/final.mdl").isFile &&
            File(dir, "conf/mfcc.conf").isFile &&
            File(dir, "graph/HCLr.fst").isFile &&
            File(dir, "graph/Gr.fst").isFile &&
            File(dir, "graph/phones/word_boundary.int").isFile

    private fun installArchive(downloadDir: File, modelDir: File) {
        if (File(modelDir, "am/final.mdl").isFile &&
            File(modelDir, "conf/mfcc.conf").isFile &&
            File(modelDir, "graph/HCLG.fst").isFile) return

        val archive = File(downloadDir, ARCHIVE_NAME)
        check(archive.isFile && archive.length() == 41_205_931L) {
            "The Vosk English model archive is incomplete. Delete it and download again."
        }
        val staging = File(downloadDir, "vosk-unpack")
        staging.deleteRecursively()
        check(staging.mkdirs() || staging.isDirectory) { "Could not create the Vosk model folder." }

        try {
            ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val segments = entry.name.replace('\\', '/').split('/').filter { it.isNotBlank() }
                    if (segments.size <= 1) continue
                    // Strip the archive's single top-level folder.
                    val relative = segments.drop(1).joinToString("/")
                    val target = File(staging, relative)
                    check(target.canonicalPath.startsWith(staging.canonicalPath + File.separator) || target.canonicalPath == staging.canonicalPath) {
                        "Unsafe path in Vosk model archive."
                    }
                    if (entry.isDirectory) target.mkdirs() else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { output -> zip.copyTo(output) }
                    }
                    zip.closeEntry()
                }
            }
            check(isCompatibleModelDirectory(staging)) {
                "The downloaded archive is not a compatible Vosk English model. Expected am/final.mdl, conf/mfcc.conf, graph/HCLr.fst and graph/Gr.fst."
            }
            modelDir.deleteRecursively()
            check(staging.renameTo(modelDir)) { "Could not install the Vosk English model." }
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }
}
