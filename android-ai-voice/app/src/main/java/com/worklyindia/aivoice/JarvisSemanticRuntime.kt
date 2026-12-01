package com.worklyindia.aivoice

import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.security.MessageDigest

/**
 * Fuses real on-device E5 vectors with the existing lexical ranker.
 * Indexing is incremental (at most 24 new chunks per query) to protect mobile RAM
 * and latency. If the model is absent or memory is low, callers keep lexical RAG.
 */
object JarvisSemanticRuntime {
    private const val MAX_INDEXED_CHUNKS = 500
    private const val INDEX_BATCH = 24
    @Volatile private var embedder: JarvisE5OnnxEmbedder? = null

    /**
     * Avoid loading/running the extra E5 model while Android reports severe
     * thermal pressure. Callers retain the lexical-memory fallback.
     */
    private fun isThermalPressureHigh(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching {
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        }.getOrDefault(false)
    }

    @Synchronized
    fun rank(
        context: Context,
        query: String,
        chunks: List<JarvisKnowledgeChunk>,
        limit: Int,
        namespace: String = "documents"
    ): List<JarvisRankedChunk>? {
        if (isThermalPressureHigh(context) || !JarvisSemanticModelManager.isInstalled(context) || query.isBlank() || chunks.isEmpty()) return null
        val model = try {
            embedder ?: JarvisE5OnnxEmbedder(context).also { embedder = it }
        } catch (_: Exception) {
            return null
        } catch (_: OutOfMemoryError) {
            close()
            return null
        }
        return try {
            val store = JarvisSemanticMemory(context, model, namespace)
            val eligible = chunks.take(MAX_INDEXED_CHUNKS)
            val validIds = eligible.map(::chunkId).toSet()
            store.retainIds(validIds)
            var indexed = 0
            for (chunk in eligible) {
                val id = chunkId(chunk)
                if (!store.contains(id)) {
                    store.upsert(id, chunk.source, chunk.text)
                    indexed++
                    if (indexed >= INDEX_BATCH) break
                }
            }
            val lookup = eligible.associateBy(::chunkId)
            store.search(query, (limit * 3).coerceAtLeast(limit))
                .mapNotNull { hit -> lookup[hit.id]?.let { JarvisRankedChunk(it, hit.score.toDouble()) } }
                .take(limit)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            close()
            null
        }
    }


    @Synchronized
    fun indexAll(context: Context, chunks: List<JarvisKnowledgeChunk>, namespace: String): Int? {
        if (chunks.isEmpty()) {
            JarvisSemanticMemory(context, namespace = namespace).retainIds(emptySet())
            return 0
        }
        if (isThermalPressureHigh(context)) return null
        if (!JarvisSemanticModelManager.isInstalled(context) || OfflineAiEngine().isLoaded) return null
        val model = try {
            embedder ?: JarvisE5OnnxEmbedder(context).also { embedder = it }
        } catch (_: Exception) {
            return null
        } catch (_: OutOfMemoryError) {
            close()
            return null
        }
        return try {
            val eligible = chunks.take(MAX_INDEXED_CHUNKS)
            val store = JarvisSemanticMemory(context, model, namespace)
            store.retainIds(eligible.map(::chunkId).toSet())
            var indexed = 0
            for (chunk in eligible) {
                val id = chunkId(chunk)
                if (!store.contains(id)) {
                    store.upsert(id, chunk.source, chunk.text)
                    indexed++
                }
            }
            indexed
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            close()
            null
        }
    }

    fun rankTexts(context: Context, query: String, items: List<String>, limit: Int = 8): List<String>? {
        if (items.isEmpty()) {
            JarvisSemanticMemory(context, namespace = "saved_memories").retainIds(emptySet())
            return emptyList()
        }
        val chunks = items.mapIndexed { index, value -> JarvisKnowledgeChunk("Saved JARVIS memory", index + 1, value) }
        val semantic = rank(context, query, chunks, limit * 2, namespace = "saved_memories") ?: return null
        val lexical = JarvisKnowledgeRetrieval.rank(query, chunks, limit * 2)
        val lexicalScores = lexical.associate { chunkId(it.chunk) to it.score }
        val maxLexical = lexical.maxOfOrNull { it.score }?.takeIf { it > 0.0 } ?: 1.0
        val semanticScores = semantic.associate { chunkId(it.chunk) to it.score }
        val byId = (lexical + semantic).associateBy { chunkId(it.chunk) }
        return byId.values.map { item ->
            val id = chunkId(item.chunk)
            val lexicalScore = (lexicalScores[id] ?: 0.0) / maxLexical
            val semanticScore = (semanticScores[id] ?: 0.0).coerceIn(0.0, 1.0)
            item.chunk to (lexicalScore * 0.35 + semanticScore * 0.65)
        }.sortedByDescending { it.second }.take(limit).map { it.first.text }
    }

    @Synchronized
    fun close() {
        runCatching { embedder?.close() }
        embedder = null
    }

    private fun chunkId(chunk: JarvisKnowledgeChunk): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${chunk.source}\u0000${chunk.index}\u0000${chunk.text}".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
