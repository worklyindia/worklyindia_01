package com.worklyindia.aivoice

import android.content.Context
import java.util.Locale

/**
 * Explicit voice-operated long-term memory.
 * Data remains in the app's private SharedPreferences on this device.
 */
object JarvisVoiceMemory {
    private const val PREFS = "chatwork_user_memory"
    private const val ITEMS = "items"
    private const val PENDING_CLEAR = "voice_pending_clear"
    private const val LAST_SAVED = "voice_last_saved"
    private const val MAX_ITEMS = 100
    private const val MAX_ITEM_CHARS = 500
    private const val MAX_CONTEXT_CHARS = 3500

    fun handle(context: Context, spoken: String): String? {
        val text = spoken.trim()
        if (text.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val normalized = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

        if (prefs.getBoolean(PENDING_CLEAR, false)) {
            if (normalized in listOf("confirm", "yes confirm", "confirm clear", "yes clear memories")) {
                prefs.edit().remove(ITEMS).remove(LAST_SAVED).putBoolean(PENDING_CLEAR, false).apply()
                if (JarvisSemanticModelManager.isInstalled(context)) JarvisSemanticIndexWorker.enqueue(context)
                return "All saved JARVIS memories have been cleared from this phone."
            }
            if (normalized in listOf("cancel", "no", "don't clear", "do not clear")) {
                prefs.edit().putBoolean(PENDING_CLEAR, false).apply()
                return "Okay, I kept your saved memories."
            }
            prefs.edit().putBoolean(PENDING_CLEAR, false).apply()
        }

        if (normalized in listOf("what do you remember", "what do you remember about me", "read my memories", "show my memories")) {
            val items = readItems(prefs)
            return if (items.isEmpty()) "I don't have any saved memories yet. Say, remember that, followed by what you want me to remember."
                else "Here is what I remember: " + items.takeLast(12).joinToString(". ")
        }

        if (normalized in listOf("forget everything", "forget all memories", "clear all memories", "delete all memories", "forget all")) {
            prefs.edit().putBoolean(PENDING_CLEAR, true).apply()
            return "This will delete all saved JARVIS memories from this phone. Say confirm to delete them, or cancel to keep them."
        }

        val savePrefixes = listOf("remember that ", "remember ", "save this ", "don't forget that ", "dont forget that ", "don't forget ", "dont forget ")
        val savePrefix = savePrefixes.firstOrNull { normalized.startsWith(it) }
        if (savePrefix != null) {
            val value = text.drop(savePrefix.length).trim().trimEnd('.', '!', '?')
            if (value.isBlank()) return "Tell me the detail after saying remember that."
            if (value.length > MAX_ITEM_CHARS) return "That memory is too long. Please keep it under 500 characters."
            val items = readItems(prefs).toMutableList()
            val existing = items.indexOfFirst { it.equals(value, ignoreCase = true) }
            if (existing >= 0) items[existing] = value else items.add(value)
            while (items.size > MAX_ITEMS) items.removeAt(0)
            prefs.edit().putString(ITEMS, items.joinToString("\n")).putString(LAST_SAVED, value).apply()
            if (JarvisSemanticModelManager.isInstalled(context)) JarvisSemanticIndexWorker.enqueue(context)
            return "Saved to my memory: $value"
        }

        val forgetPrefixes = listOf("forget that ", "forget ", "remove from memory ", "delete memory ")
        val forgetPrefix = forgetPrefixes.firstOrNull { normalized.startsWith(it) }
        if (forgetPrefix != null) {
            val target = text.drop(forgetPrefix.length).trim().trimEnd('.', '!', '?')
            val items = readItems(prefs).toMutableList()
            val oldCount = items.size
            if (target.equals("last thing", true) || target.equals("last memory", true) || target.equals("that", true)) {
                val last = prefs.getString(LAST_SAVED, null)
                val index = if (last == null) -1 else items.indexOfFirst { it.equals(last, true) }
                if (index >= 0) items.removeAt(index)
            } else {
                val index = items.indexOfFirst { it.equals(target, true) || it.contains(target, true) }
                if (index >= 0) items.removeAt(index)
            }
            prefs.edit().putString(ITEMS, items.joinToString("\n")).remove(LAST_SAVED).apply()
            if (JarvisSemanticModelManager.isInstalled(context)) JarvisSemanticIndexWorker.enqueue(context)
            return if (items.size == oldCount) "I couldn't find that exact memory. You can say, show my memories."
                else "I removed that memory from this phone."
        }
        return null
    }

    fun context(context: Context, query: String? = null): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = readItems(prefs)
        if (items.isEmpty()) return ""
        val selected = if (query.isNullOrBlank()) items.asReversed().take(12)
            else JarvisSemanticRuntime.rankTexts(context, query, items, 8)
                ?.takeIf { it.isNotEmpty() }
                ?: JarvisKnowledgeRetrieval.rankTexts(query, items, 8)
        if (selected.isEmpty()) return ""
        val result = StringBuilder()
        for (item in selected) {
            if (result.length + item.length + 2 > MAX_CONTEXT_CHARS) break
            if (result.isNotEmpty()) result.insert(0, "\n")
            result.insert(0, "- $item")
        }
        return result.toString()
    }

    fun allItems(context: Context): List<String> = readItems(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private fun readItems(prefs: android.content.SharedPreferences): List<String> =
        prefs.getString(ITEMS, "").orEmpty().split('\n').map { it.trim() }.filter { it.isNotBlank() }
}
