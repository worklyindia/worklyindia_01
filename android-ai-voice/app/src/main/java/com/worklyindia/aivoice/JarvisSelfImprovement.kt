package com.worklyindia.aivoice

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.util.Locale

/**
 * Local, bounded feedback loop for JARVIS action quality.
 * Stores only action-category counters; never stores prompts, transcripts, screen text or results.
 */
object JarvisSelfImprovement {
    private const val PREFS = "jarvis_self_improvement_v1"
    private const val MAX_COUNT = 10000

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Match Personal Learning's local owner namespace; no token is sent or stored here.
    private fun ownerKey(context: Context): String {
        val token = SecureDeviceTokenStore.readAccessToken(context) ?: return "device_local"
        return runCatching {
            val payload = token.split(".").getOrNull(1) ?: return@runCatching "device_local"
            val decoded = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
            JSONObject(decoded).optString("sub").takeIf { it.isNotBlank() } ?: "device_local"
        }.getOrDefault("device_local").replace(Regex("[^A-Za-z0-9_-]"), "_")
    }

    private fun key(context: Context, name: String) = ownerKey(context) + "_" + name

    private fun category(request: String): String {
        val s = request.lowercase(Locale.ROOT)
        return when {
            listOf("open", "launch", "app", "kholo", "khol", "ऐप", "खोल", "શરૂ", "ખોલ").any { s.contains(it) } -> "app_navigation"
            listOf("wifi", "wi-fi", "bluetooth", "settings", "setting", "सेटिंग", "વાઇફાઇ").any { s.contains(it) } -> "settings"
            listOf("search", "find", "google", "khojo", "dhundo", "खोज", "ढूंढ", "શોધ").any { s.contains(it) } -> "search"
            else -> "general_action"
        }
    }

    /** Record only a coarse result class. Raw request/result text is deliberately discarded. */
    @Synchronized
    fun recordOutcome(context: Context, request: String, result: String?) {
        if (request.isBlank() || result.isNullOrBlank()) return
        val p = prefs(context)
        val categoryKey = category(request)
        val s = result.lowercase(Locale.ROOT)
        val failed = listOf("failed", "could not", "couldn't", "cannot", "not connected", "not available", "error:", "unable to", "permission is missing").any { s.contains(it) }
        val succeeded = listOf("verified", "done:", "successfully opened", "opened ", "started ", "task completed", "is now on", "is now off").any { s.contains(it) }
        val field = when {
            failed -> "failures"
            succeeded -> "successes"
            else -> "uncertain"
        }
        val counts = runCatching { JSONObject(p.getString(key(context, "counts"), "{}") ?: "{}") }.getOrDefault(JSONObject())
        val item = counts.optJSONObject(categoryKey) ?: JSONObject()
        item.put(field, (item.optInt(field, 0) + 1).coerceAtMost(MAX_COUNT))
        counts.put(categoryKey, item)
        p.edit().putString(key(context, "counts"), counts.toString())
            .putString(key(context, "last_category"), categoryKey).apply()
    }

    /** Explicit negative feedback applies only to the most recent action category. */
    @Synchronized
    fun recordCorrection(context: Context, feedback: String) {
        val s = feedback.lowercase(Locale.ROOT)
        val explicit = listOf("that was wrong", "wrong answer", "you made a mistake", "not correct", "galat hai", "galat jawab", "ye galat", "sahi nahi", "गलत है", "गलत जवाब", "यह गलत", "सही नहीं", "ખોટું છે", "સાચો નથી").any { s.contains(it) }
        if (!explicit) return
        val p = prefs(context)
        val categoryKey = p.getString(key(context, "last_category"), null) ?: return
        val counts = runCatching { JSONObject(p.getString(key(context, "counts"), "{}") ?: "{}") }.getOrDefault(JSONObject())
        val item = counts.optJSONObject(categoryKey) ?: JSONObject()
        item.put("corrections", (item.optInt("corrections", 0) + 1).coerceAtMost(MAX_COUNT))
        counts.put(categoryKey, item)
        p.edit().putString(key(context, "counts"), counts.toString()).apply()
    }

    fun context(context: Context): String {
        val counts = runCatching { JSONObject(prefs(context).getString(key(context, "counts"), "{}") ?: "{}") }.getOrDefault(JSONObject())
        val notes = mutableListOf<String>()
        for (categoryKey in listOf("app_navigation", "settings", "search", "general_action")) {
            val item = counts.optJSONObject(categoryKey) ?: continue
            val failures = item.optInt("failures")
            val corrections = item.optInt("corrections")
            val successes = item.optInt("successes")
            if (failures + corrections + successes == 0) continue
            notes += "$categoryKey: $successes successful outcomes, $failures failed outcomes, $corrections user corrections."
        }
        if (notes.isEmpty()) return ""
        return "Local action-quality feedback (aggregate counters only; not verified facts):\n" +
            notes.joinToString("\n") +
            "\nFor categories with failures or corrections, slow down, inspect the current state, choose a safer alternative, and verify the outcome before claiming success. These counters guide caution; they do not prove why an action failed."
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(key(context, "counts")).remove(key(context, "last_category")).apply()
    }
}
