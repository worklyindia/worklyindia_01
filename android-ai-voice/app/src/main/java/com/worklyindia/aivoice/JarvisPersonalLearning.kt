package com.worklyindia.aivoice

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * Privacy-first, on-device personalization.
 * Stores only coarse JARVIS usage-time buckets and explicit response preferences.
 * Never stores raw transcripts, contacts, message contents, audio, location or passwords.
 */
object JarvisPersonalLearning {
    private const val PREFS = "jarvis_personal_learning_v1"
    private const val MAX_PREFS = 12

    private fun scoped(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit() // kept separate per signed-in owner below

    private fun ownerKey(context: Context): String {
        val token = SecureDeviceTokenStore.readAccessToken(context) ?: return "device_local"
        return runCatching {
            val payload = token.split(".").getOrNull(1) ?: return@runCatching "device_local"
            val decoded = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
            JSONObject(decoded).optString("sub").takeIf { it.isNotBlank() } ?: "device_local"
        }.getOrDefault("device_local").replace(Regex("[^A-Za-z0-9_-]"), "_")
    }

    private fun key(context: Context, name: String) = ownerKey(context) + "_" + name
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(key(context, "enabled"), true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(key(context, "enabled"), enabled).apply()
    }

    /** Record a coarse hour bucket only; never persist the recognized words. */
    fun recordTurn(context: Context, spoken: String) {
        if (!isEnabled(context)) return
        val p = prefs(context)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val counts = runCatching {
            val source = JSONObject(p.getString(key(context, "hours"), "{}") ?: "{}")
            source
        }.getOrDefault(JSONObject())
        val bucket = when (hour) {
            in 5..10 -> "morning"
            in 11..16 -> "afternoon"
            in 17..21 -> "evening"
            else -> "night"
        }
        counts.put(bucket, (counts.optInt(bucket, 0) + 1).coerceAtMost(10000))
        p.edit()
            .putString(key(context, "hours"), counts.toString())
            .putLong(key(context, "last_active"), System.currentTimeMillis())
            .apply()
        learnExplicitPreference(context, spoken)
    }

    /** Only learn explicit, low-risk interaction preferences from a small allow-list. */
    private fun learnExplicitPreference(context: Context, spoken: String) {
        val text = spoken.lowercase(Locale.ROOT).trim()
        val learned = when {
            listOf("short answer", "short reply", "keep it short", "chhota jawab", "short me jawab", "ટૂંકો જવાબ").any { text.contains(it) } ->
                "Prefers concise spoken replies."
            listOf("detail me batao", "explain in detail", "detailed answer", "vistaar se", "વિગતવાર સમજાવો").any { text.contains(it) } ->
                "Prefers detailed explanations when asking for them."
            listOf("hindi me bolo", "speak hindi", "हिंदी में बोलो").any { text.contains(it) } ->
                "Prefers Hindi voice replies when requested."
            listOf("gujarati me bolo", "speak gujarati", "ગુજરાતીમાં બોલો").any { text.contains(it) } ->
                "Prefers Gujarati voice replies when requested."
            listOf("english me bolo", "speak english", "speak in english").any { text.contains(it) } ->
                "Prefers English voice replies when requested."
            else -> null
        } ?: return
        val p = prefs(context)
        val existing = runCatching {
            val a = JSONArray(p.getString(key(context, "preferences"), "[]") ?: "[]")
            (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }.toMutableList()
        }.getOrDefault(mutableListOf())
        existing.removeAll { it == learned }
        existing.add(learned)
        while (existing.size > MAX_PREFS) existing.removeAt(0)
        p.edit().putString(key(context, "preferences"), JSONArray(existing).toString()).apply()
    }

    fun context(context: Context): String {
        if (!isEnabled(context)) return ""
        val p = prefs(context)
        val preferences = runCatching {
            val a = JSONArray(p.getString(key(context, "preferences"), "[]") ?: "[]")
            (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList())
        val counts = runCatching { JSONObject(p.getString(key(context, "hours"), "{}") ?: "{}") }.getOrDefault(JSONObject())
        val activePattern = listOf("morning", "afternoon", "evening", "night")
            .map { it to counts.optInt(it, 0) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first
        return buildList {
            addAll(preferences)
            if (activePattern != null) add("Most frequent JARVIS interaction period on this device: $activePattern (coarse local count; not a schedule).")
        }.joinToString("\n").take(1200)
    }

    fun clear(context: Context) {
        val p = prefs(context)
        p.edit()
            .remove(key(context, "hours"))
            .remove(key(context, "last_active"))
            .remove(key(context, "preferences"))
            .apply()
    }
}
