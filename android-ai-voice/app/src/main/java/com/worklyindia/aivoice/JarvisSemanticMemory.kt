package com.worklyindia.aivoice

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * On-device semantic vector store. The embedder must be a real local multilingual
 * embedding model (not lexical hashes). No network API is called by this class.
 *
 * Model adapters can be backed by ONNX Runtime; only normalized vectors and
 * source text are persisted in app-private storage.
 */
fun interface JarvisLocalEmbedder {
    fun embed(text: String): FloatArray
    fun embedQuery(text: String): FloatArray = embed(text)
}

data class JarvisSemanticHit(val id: String, val source: String, val text: String, val score: Float)

class JarvisSemanticMemory(
    private val context: Context,
    private val embedder: JarvisLocalEmbedder,
    private val namespace: String = "documents"
) {
    companion object {
        private const val PREFS = "jarvis_semantic_memory"
        private const val KEY = "vectors_v1"
        private const val MAX_ITEMS = 500
        private const val MAX_TEXT = 4_000
        private const val MAX_DIMENSIONS = 2_048
    }

    fun upsert(id: String, source: String, text: String) {
        require(id.isNotBlank() && id.length <= 160)
        require(source.isNotBlank() && source.length <= 180)
        require(text.isNotBlank() && text.length <= MAX_TEXT)
        val vector = normalize(embedder.embed(text))
        val prefs = context.getSharedPreferences("$PREFS:$namespace", Context.MODE_PRIVATE)
        val old = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrElse { JSONArray() }
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") != id) next.put(item)
        }
        next.put(JSONObject()
            .put("id", id).put("source", source).put("text", text)
            .put("vector", JSONArray().apply { vector.forEach { put(it.toDouble()) } }))
        val bounded = JSONArray()
        val start = (next.length() - MAX_ITEMS).coerceAtLeast(0)
        for (i in start until next.length()) bounded.put(next.getJSONObject(i))
        check(prefs.edit().putString(KEY, bounded.toString()).commit()) { "Could not persist semantic memory." }
    }

    fun search(query: String, limit: Int = 5): List<JarvisSemanticHit> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val queryVector = normalize(embedder.embedQuery(query))
        val items = runCatching {
            JSONArray(context.getSharedPreferences("$PREFS:$namespace", Context.MODE_PRIVATE).getString(KEY, "[]"))
        }.getOrElse { JSONArray() }
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val values = item.optJSONArray("vector") ?: return@mapNotNull null
            if (values.length() != queryVector.size || values.length() > MAX_DIMENSIONS) return@mapNotNull null
            val vector = FloatArray(values.length()) { values.optDouble(it).toFloat() }
            val score = cosine(queryVector, vector)
            JarvisSemanticHit(item.optString("id"), item.optString("source"), item.optString("text"), score)
        }.filter { it.score > 0f }
            .sortedByDescending { it.score }
            .take(limit)
    }


    fun contains(id: String): Boolean {
        val raw = context.getSharedPreferences("$PREFS:$namespace", Context.MODE_PRIVATE).getString(KEY, "[]")
        val items = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        return (0 until items.length()).any { items.optJSONObject(it)?.optString("id") == id }
    }

    fun retainIds(validIds: Set<String>): Int {
        val prefs = context.getSharedPreferences("$PREFS:$namespace", Context.MODE_PRIVATE)
        val old = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrElse { JSONArray() }
        val next = JSONArray()
        var removed = 0
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") in validIds) next.put(item) else removed++
        }
        if (removed > 0) check(prefs.edit().putString(KEY, next.toString()).commit())
        return removed
    }

    fun delete(id: String): Boolean {
        val prefs = context.getSharedPreferences("$PREFS:$namespace", Context.MODE_PRIVATE)
        val old = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrElse { JSONArray() }
        val next = JSONArray()
        var removed = false
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") == id) removed = true else next.put(item)
        }
        if (removed) check(prefs.edit().putString(KEY, next.toString()).commit())
        return removed
    }

    private fun normalize(input: FloatArray): FloatArray {
        require(input.isNotEmpty() && input.size <= MAX_DIMENSIONS) { "Embedding dimensions are invalid." }
        require(input.all { it.isFinite() }) { "Embedding contains non-finite values." }
        val norm = sqrt(input.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(norm > 1e-8f) { "Embedding vector cannot be zero." }
        return FloatArray(input.size) { input[it] / norm }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return -1f
        return a.indices.sumOf { a[it].toDouble() * b[it].toDouble() }.toFloat()
    }
}
