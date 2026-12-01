package com.worklyindia.aivoice

import android.app.ActivityManager
import android.content.Context
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.LongBuffer
import java.security.MessageDigest
import kotlin.math.sqrt

/**
 * Offline multilingual E5-small embedder.
 *
 * Model/tokenizer files are installed explicitly by the user. No user text is sent
 * over the network. Query/passage prefixes and masked mean pooling follow E5 usage.
 */
class JarvisE5OnnxEmbedder(
    context: Context,
    private val minimumAvailableRamBytes: Long = 1_200_000_000L
) : JarvisLocalEmbedder, AutoCloseable {
    private val appContext = context.applicationContext
    private val modelFile = JarvisSemanticModelManager.modelFile(appContext)
    private val tokenizerFile = JarvisSemanticModelManager.tokenizerFile(appContext)
    private val environment: OrtEnvironment
    private val session: OrtSession
    private val tokenizer: HuggingFaceTokenizer

    init {
        require(modelFile.isFile && tokenizerFile.isFile) { "Download the on-device semantic model first." }
        val memory = ActivityManager.MemoryInfo()
        (appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        require(memory.availMem >= minimumAvailableRamBytes) {
            "Semantic model paused to protect RAM. Need at least ${minimumAvailableRamBytes / 1_000_000_000.0} GB free."
        }
        environment = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
        }
        val createdSession = try {
            environment.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }
        session = createdSession
        tokenizer = try {
            HuggingFaceTokenizer.newInstance(tokenizerFile.toPath())
        } catch (error: Exception) {
            createdSession.close()
            throw error
        }
    }

    override fun embed(text: String): FloatArray = embedPrefixed("passage: ", text)

    override fun embedQuery(text: String): FloatArray = embedPrefixed("query: ", text)

    private fun embedPrefixed(prefix: String, text: String): FloatArray {
        require(text.isNotBlank()) { "Embedding text cannot be blank." }
        val encoded = tokenizer.encode(prefix + text.take(6_000))
        val ids = encoded.ids.take(512).toLongArray()
        val mask = encoded.attentionMask.take(512).toLongArray()
        require(ids.isNotEmpty() && ids.size == mask.size) { "Tokenizer returned invalid input." }
        val shape = longArrayOf(1L, ids.size.toLong())
        val tensors = linkedMapOf<String, OnnxTensor>()
        try {
            for (name in session.inputNames) {
                val values = when (name) {
                    "input_ids" -> ids
                    "attention_mask" -> mask
                    "token_type_ids" -> LongArray(ids.size)
                    else -> error("Unsupported E5 ONNX input: $name")
                }
                tensors[name] = OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)
            }
            session.run(tensors).use { result ->
                val outputName = session.outputNames.first()
                val raw = result.get(outputName).orElseThrow().value
                val batch = raw as? Array<*> ?: error("E5 output is not a batch tensor.")
                val sequence = batch.firstOrNull() as? Array<*> ?: error("E5 output sequence is missing.")
                val pooled = FloatArray(384)
                var count = 0
                for (index in sequence.indices) {
                    if (index >= mask.size || mask[index] == 0L) continue
                    val token = sequence[index] as? FloatArray ?: error("E5 output token is not a float vector.")
                    require(token.size == pooled.size) { "Unexpected E5 embedding dimension: ${token.size}" }
                    for (dimension in pooled.indices) pooled[dimension] += token[dimension]
                    count++
                }
                require(count > 0) { "E5 produced no unmasked tokens." }
                for (dimension in pooled.indices) pooled[dimension] /= count.toFloat()
                val norm = sqrt(pooled.sumOf { it.toDouble() * it.toDouble() }).toFloat()
                require(norm > 1e-8f && norm.isFinite()) { "E5 produced an invalid embedding." }
                return FloatArray(pooled.size) { pooled[it] / norm }
            }
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    override fun close() {
        runCatching { tokenizer.close() }
        runCatching { session.close() }
        // OrtEnvironment is process-shared; do not close the singleton.
    }
}

object JarvisSemanticModelManager {
    private const val DIRECTORY = "jarvis-semantic-e5"
    private const val MODEL_NAME = "model.onnx"
    private const val TOKENIZER_NAME = "tokenizer.json"
    private const val MODEL_SHA256 = "ca456c06b3a9505ddfd9131408916dd79290368331e7d76bb621f1cba6bc8665"
    private const val TOKENIZER_SHA256 = "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"
    private const val MODEL_URL = "https://huggingface.co/intfloat/multilingual-e5-small/resolve/fd1525a9fd15316a2d503bf26ab031a61d056e98/onnx/model.onnx"
    private const val TOKENIZER_URL = "https://huggingface.co/intfloat/multilingual-e5-small/resolve/fd1525a9fd15316a2d503bf26ab031a61d056e98/onnx/tokenizer.json"

    fun modelFile(context: Context) = File(File(context.filesDir, DIRECTORY), MODEL_NAME)
    fun tokenizerFile(context: Context) = File(File(context.filesDir, DIRECTORY), TOKENIZER_NAME)
    private fun verifiedMarker(context: Context) = File(File(context.filesDir, DIRECTORY), ".verified")

    fun isInstalled(context: Context): Boolean {
        val marker = verifiedMarker(context)
        return modelFile(context).length() in 450_000_000L..500_000_000L &&
            tokenizerFile(context).length() in 15_000_000L..20_000_000L &&
            runCatching { marker.readText() == MODEL_SHA256 + "\\n" + TOKENIZER_SHA256 }.getOrDefault(false)
    }

    fun enqueueDownload(context: Context) = JarvisSemanticModelDownloadWorker.enqueue(context)

    internal fun downloadAssets(context: Context, progress: (Int) -> Unit = {}) {
        val directory = File(context.filesDir, DIRECTORY).apply { mkdirs() }
        downloadVerified(File(directory, MODEL_NAME), MODEL_URL, MODEL_SHA256, 450_000_000L, 500_000_000L) { fraction -> progress((fraction * 80f).toInt()) }
        progress(80)
        downloadVerified(File(directory, TOKENIZER_NAME), TOKENIZER_URL, TOKENIZER_SHA256, 15_000_000L, 20_000_000L) { fraction -> progress(80 + (fraction * 20f).toInt()) }
        verifiedMarker(context).writeText(MODEL_SHA256 + "\\n" + TOKENIZER_SHA256)
        progress(100)
    }

    private fun downloadVerified(
        target: File,
        url: String,
        expectedSha: String,
        minBytes: Long,
        maxBytes: Long,
        onProgress: (Float) -> Unit
    ) {
        if (isValid(target, expectedSha)) { onProgress(1f); return }
        val partial = File(target.parentFile, target.name + ".part")
        partial.delete()
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        try {
            connection.setRequestProperty("User-Agent", "ChatWork-JARVIS/1.0")
            connection.connect()
            check(connection.responseCode in 200..299) { "Semantic model download HTTP ${connection.responseCode}" }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var lastReported = -1
            val expectedLength = connection.contentLengthLong.takeIf { it > 0L } ?: maxBytes
            connection.inputStream.use { input ->
                partial.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= maxBytes) { "Semantic model asset exceeded its size limit." }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val percent = ((total.toDouble() / expectedLength).coerceIn(0.0, 1.0) * 100).toInt()
                        if (percent != lastReported) { lastReported = percent; onProgress(percent / 100f) }
                    }
                }
            }
            check(total in minBytes..maxBytes) { "Semantic model asset size is invalid: $total" }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual.equals(expectedSha, true)) { "Semantic model asset SHA-256 verification failed." }
            check(partial.renameTo(target)) { "Could not finalize semantic model asset." }
        } finally {
            connection.disconnect()
            if (partial.exists()) partial.delete()
        }
    }

    private fun isValid(file: File, sha: String): Boolean {
        if (!file.isFile) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }.equals(sha, true)
        }.getOrDefault(false)
    }
}
