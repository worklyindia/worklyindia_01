package com.worklyindia.aivoice

import android.content.Context
import edu.cmu.pocketsphinx.Decoder
import edu.cmu.pocketsphinx.Hypothesis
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
 * On-device wake-word engines. Exactly one selected engine is opened per session.
 * Vosk remains the default; PocketSphinx is the Hark-compatible second option.
 */
object WakeWordEngineFactory {
    const val DEFAULT_MODEL_ID = "chatwork-wake-word-vosk-en"
    const val POCKETSPHINX_MODEL_ID = "chatwork-wake-word-pocketsphinx-en"
    const val SAMPLE_RATE = 16_000
    const val WAKE_PHRASE = "JARVIS"

    private const val ARCHIVE_NAME = "vosk-model-small-en-us-0.15.zip"
    private const val MODEL_FOLDER = "model"

    internal interface WakeSession : AutoCloseable {
        fun accept(samples: ShortArray, count: Int): String?
        fun reset()
    }

    class Session internal constructor(private val delegate: WakeSession) : AutoCloseable {
        fun accept(samples: ShortArray, count: Int): String? = delegate.accept(samples, count)
        fun reset() = delegate.reset()
        override fun close() = delegate.close()
    }

    private class VoskSession(
        private val model: Model,
        private val recognizer: Recognizer,
        private val wakePhrase: String
    ) : WakeSession {
        override fun accept(samples: ShortArray, count: Int): String? {
            require(count in 1..samples.size) { "Invalid microphone sample count: $count" }
            val completed = recognizer.acceptWaveForm(samples, count)
            val json = if (completed) recognizer.result else recognizer.partialResult
            val text = runCatching {
                val result = JSONObject(json)
                if (completed) result.optString("text") else result.optString("partial")
            }.getOrDefault("")
            return text.takeIf { matchesWakePhrase(it, wakePhrase) }
        }

        override fun reset() = recognizer.reset()
        override fun close() {
            runCatching { recognizer.close() }
            runCatching { model.close() }
        }
    }

    private class PocketSphinxSession(
        private val decoder: Decoder,
        private val wakePhrase: String
    ) : WakeSession {
        override fun accept(samples: ShortArray, count: Int): String? {
            require(count in 1..samples.size) { "Invalid microphone sample count: $count" }
            check(decoder.processRaw(samples, count.toLong(), false, false) >= 0) {
                "PocketSphinx could not process microphone audio."
            }
            val text = runCatching { decoder.hyp()?.hypstr.orEmpty() }.getOrDefault("")
            return text.takeIf { matchesWakePhrase(it, wakePhrase) }
        }

        override fun reset() {
            runCatching { decoder.endUtt() }
            decoder.startUtt()
        }

        override fun close() {
            runCatching { decoder.endUtt() }
            runCatching { decoder.delete() }
        }
    }

    fun supportedModelIds(): List<String> = listOf(DEFAULT_MODEL_ID, POCKETSPHINX_MODEL_ID)

    fun modelDisplayName(modelId: String): String = when (modelId) {
        DEFAULT_MODEL_ID -> "Vosk English"
        POCKETSPHINX_MODEL_ID -> "PocketSphinx English · Hark"
        else -> "Unknown wake-word engine"
    }

    fun modelPack(modelId: String): SpeechModelCatalog.Pack = when (modelId) {
        DEFAULT_MODEL_ID -> SpeechModelCatalog.chatWorkWakeWord()
        POCKETSPHINX_MODEL_ID -> SpeechModelCatalog.pocketSphinxWakeWord()
        else -> throw IllegalArgumentException("Unsupported JARVIS wake-word model: $modelId")
    }

    fun isReady(context: Context, modelId: String = DEFAULT_MODEL_ID): Boolean {
        require(modelId in supportedModelIds()) { "Unsupported JARVIS wake-word model: $modelId" }
        val pack = modelPack(modelId)
        val manager = SpeechPackDownloadManager(context)
        if (manager.snapshot(pack).state != SpeechPackDownloadManager.State.COMPLETE) return false
        val downloadDir = manager.modelDirectory(pack)
        return when (modelId) {
            DEFAULT_MODEL_ID -> {
                val dir = File(downloadDir, MODEL_FOLDER)
                isCompatibleVoskDirectory(dir) ||
                    File(downloadDir, ARCHIVE_NAME).let { it.isFile && it.length() == 41_205_931L }
            }
            POCKETSPHINX_MODEL_ID -> isCompatiblePocketSphinxDirectory(downloadDir)
            else -> false
        }
    }

    fun open(context: Context, modelId: String = DEFAULT_MODEL_ID, wakePhrase: String = WAKE_PHRASE): Session {
        val normalizedPhrase = normalizePhrase(wakePhrase)
        require(normalizedPhrase.isNotBlank()) { "Enter an English JARVIS wake phrase." }
        require(modelId in supportedModelIds()) { "Unsupported JARVIS wake-word model: $modelId" }
        val app = context.applicationContext
        val pack = modelPack(modelId)
        val manager = SpeechPackDownloadManager(app)
        check(manager.snapshot(pack).state == SpeechPackDownloadManager.State.COMPLETE) {
            "Download the ${modelDisplayName(modelId)} wake-word model from Download Models first."
        }
        return when (modelId) {
            DEFAULT_MODEL_ID -> openVosk(manager, pack, normalizedPhrase)
            POCKETSPHINX_MODEL_ID -> openPocketSphinx(manager, pack, normalizedPhrase)
            else -> error("Unsupported JARVIS wake-word model.")
        }
    }

    private fun openVosk(
        manager: SpeechPackDownloadManager,
        pack: SpeechModelCatalog.Pack,
        phrase: String
    ): Session {
        val downloadDir = manager.modelDirectory(pack)
        val modelDir = File(downloadDir, MODEL_FOLDER)
        installArchive(downloadDir, modelDir)
        check(isCompatibleVoskDirectory(modelDir)) {
            "The Vosk English model is incomplete. Delete the model and download it again."
        }
        val model = Model(modelDir.absolutePath)
        return try {
            val grammar = org.json.JSONArray().put(phrase).put("[unk]").toString()
            Session(VoskSession(model, Recognizer(model, SAMPLE_RATE.toFloat(), grammar), phrase))
        } catch (error: Throwable) {
            model.close()
            throw error
        }
    }

    private fun openPocketSphinx(
        manager: SpeechPackDownloadManager,
        pack: SpeechModelCatalog.Pack,
        phrase: String
    ): Session {
        val root = manager.modelDirectory(pack)
        check(isCompatiblePocketSphinxDirectory(root)) {
            "The PocketSphinx English model is incomplete. Delete it and download it again."
        }
        val acoustic = File(root, "models/en-us-ptm")
        val sourceDictionary = File(root, "models/lm/words.dic")
        val runtimeDirectory = File(root, "runtime").apply { mkdirs() }
        val dictionary = File(runtimeDirectory, "words.dic")
        sourceDictionary.copyTo(dictionary, overwrite = true)
        // JARVIS is a product wake phrase and may not be present in every upstream CMU dictionary revision.
        val dictionaryText = dictionary.readText(Charsets.UTF_8)
        if (!Regex("(?im)^JARVIS\\s").containsMatchIn(dictionaryText)) {
            dictionary.appendText("JARVIS JH AA R V IH S\\n", Charsets.UTF_8)
        }
        // PocketSphinx's SWIG-generated Decoder JNI methods are not self-loading.
        // Load the AAR's native bridge explicitly before the first native call.
        try {
            System.loadLibrary("pocketsphinx_jni")
        } catch (error: UnsatisfiedLinkError) {
            throw IllegalStateException(
                "PocketSphinx native runtime is missing for ${android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "this device"}. " +
                    "Reinstall the latest ChatWork build with the PocketSphinx ARM64 runtime.",
                error
            )
        }
        val config = Decoder.defaultConfig()
        config.setString("-hmm", acoustic.absolutePath)
        config.setString("-dict", dictionary.absolutePath)
        config.setFloat("-samprate", SAMPLE_RATE.toDouble())

        // Match Hark's PocketSphinx keyword-spotting setup instead of relying on
        // PocketSphinx defaults. The old integration only set kws_threshold and
        // silently inherited kws_plp/kws_delay, which made its behaviour differ
        // from the upstream Hark listener.
        val tuning = HarkKeywordTuning.DEFAULT
        config.setFloat("-kws_threshold", tuning.threshold.toDouble())
        config.setFloat("-kws_plp", tuning.phoneLoopProbability.toDouble())
        config.setInt("-kws_delay", tuning.delayFrames)
        val decoder = Decoder(config)
        return try {
            decoder.setKeyphrase("chatwork_wake_word", phrase)
            decoder.setSearch("chatwork_wake_word")
            decoder.startUtt()
            Session(PocketSphinxSession(decoder, phrase))
        } catch (error: Throwable) {
            runCatching { decoder.delete() }
            throw error
        }
    }

    fun normalizePhrase(value: String): String =
        value.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim().replace(Regex("\\s+"), " ")

    private fun matchesWakePhrase(text: String, wakePhrase: String): Boolean {
        val normalized = normalizePhrase(text)
        return normalized == wakePhrase || normalized.contains(" $wakePhrase ") ||
            normalized.startsWith("$wakePhrase ") || normalized.endsWith(" $wakePhrase")
    }

    /**
     * Hark's KeywordTuning default (sensitivity 4) for a single-word wake phrase.
     * Threshold, phone-loop probability and delay must be tuned together; setting
     * only -kws_threshold does not reproduce Hark's recognizer configuration.
     */
    private data class HarkKeywordTuning(
        val threshold: Float,
        val phoneLoopProbability: Float,
        val delayFrames: Int
    ) {
        companion object {
            val DEFAULT = HarkKeywordTuning(
                threshold = 1e-3f,
                phoneLoopProbability = 0.9f,
                delayFrames = 40
            )
        }
    }

    private fun isCompatibleVoskDirectory(dir: File): Boolean =
        File(dir, "am/final.mdl").isFile &&
            File(dir, "conf/mfcc.conf").isFile &&
            File(dir, "graph/HCLr.fst").isFile &&
            File(dir, "graph/Gr.fst").isFile &&
            File(dir, "graph/phones/word_boundary.int").isFile

    private fun isCompatiblePocketSphinxDirectory(root: File): Boolean =
        File(root, "models/en-us-ptm/mdef").isFile &&
            File(root, "models/en-us-ptm/means").isFile &&
            File(root, "models/en-us-ptm/variances").isFile &&
            File(root, "models/en-us-ptm/sendump").isFile &&
            File(root, "models/en-us-ptm/feat.params").isFile &&
            File(root, "models/lm/words.dic").isFile

    private fun installArchive(downloadDir: File, modelDir: File) {
        if (isCompatibleVoskDirectory(modelDir)) return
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
            check(isCompatibleVoskDirectory(staging)) {
                "The downloaded archive is not a compatible Vosk English model."
            }
            modelDir.deleteRecursively()
            check(staging.renameTo(modelDir)) { "Could not install the Vosk English model." }
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }
}
