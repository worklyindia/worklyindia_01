package com.worklyindia.aivoice

import android.content.Context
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

    @Synchronized
    fun rank(
        context: Context,
        query: String,
        chunks: List<JarvisKnowledgeChunk>,
        limit: Int,
        namespace: String = "documents"
    ): List<JarvisRankedChunk>? {
        if (!JarvisSemanticModelManager.isInstalled(context) || query.isBlank() || chunks.isEmpty()) return null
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

    fun rankTexts(context: Context, query: String, items: List<String>, limit: Int = 8): List<String>? {
        if (items.isEmpty()) {
            JarvisSemanticMemory(context, JarvisLocalEmbedder { floatArrayOf(1f) }, "saved_memories")
                .retainIds(emptySet())
            return emptyList()
        }
        val chunks = items.mapIndexed { index, value -> JarvisKnowledgeChunk("Saved JARVIS memory", index + 1, value) }
        return rank(context, query, chunks, limit, namespace = "saved_memories")?.map { it.chunk.text }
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
