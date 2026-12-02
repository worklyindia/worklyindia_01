package com.worklyindia.aivoice

import android.content.Context
import org.json.JSONArray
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
    private const val PROFILE_NAME = "profile_name"
    private const val MAX_ITEMS = 10_000
    private const val MAX_ITEM_CHARS = 500
    private const val MAX_CONTEXT_CHARS = 3500

    fun handle(context: Context, spoken: String): String? {
        val text = spoken.trim()
        if (text.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val normalized = text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

        if (isJarvisNameQuestion(text)) {
            val savedName = prefs.getString(PROFILE_NAME, null)
            return if (savedName.isNullOrBlank()) {
                "I don't have your name saved yet. Tell me, 'Mera naam ... hai' once and I'll remember it."
            } else "Your name is $savedName. I have it saved in JARVIS memory."
        }

        parseJarvisSpokenName(text)?.let { name ->
            val previous = prefs.getString(PROFILE_NAME, null)
            if (!name.equals(previous, ignoreCase = true)) {
                check(prefs.edit().putString(PROFILE_NAME, name).commit()) {
                    "Could not save your name to JARVIS long-term memory."
                }
            }
            return "Okay, I'll remember your name as $name."
        }

        if (prefs.getBoolean(PENDING_CLEAR, false)) {
            if (normalized in listOf("confirm", "yes confirm", "confirm clear", "yes clear memories")) {
                val clear = prefs.edit().remove(ITEMS).remove(LAST_SAVED).remove(PROFILE_NAME)
                    .putBoolean(PENDING_CLEAR, false)
                check(clear.commit()) { "Could not clear JARVIS memories." }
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
            val name = prefs.getString(PROFILE_NAME, null)?.takeIf { it.isNotBlank() }
            val saved = listOfNotNull(name?.let { "Your name is $it" }, *items.takeLast(12).toTypedArray())
            return if (saved.isEmpty()) "I don't have any saved memories yet. Tell me a personal detail or say, remember that, followed by what you want me to remember."
                else "Here is what I remember: " + saved.joinToString(". ")
        }

        if (normalized in listOf("forget everything", "forget all memories", "clear all memories", "delete all memories", "forget all")) {
            prefs.edit().putBoolean(PENDING_CLEAR, true).apply()
            return "This will delete all saved JARVIS memories from this phone. Say confirm to delete them, or cancel to keep them."
        }

        val localizedSavePrefixes = listOf(
            "याद रखना कि ", "याद रखना ", "मत भूलना कि ", "मत भूलना ",
            "યાદ રાખજો કે ", "યાદ રાખજો ", "યાદ રાખવું કે ", "યાદ રાખવું "
        )
        val localizedPrefix = localizedSavePrefixes.firstOrNull { text.startsWith(it) }
        if (localizedPrefix != null) {
            val value = text.removePrefix(localizedPrefix).trim().trimEnd('.', '!', '?', '।')
            if (value.isBlank()) return "Tell me the detail you want me to remember."
            if (value.length > MAX_ITEM_CHARS) return "That memory is too long. Please keep it under 500 characters."
            val items = readItems(prefs).toMutableList()
            val existing = items.indexOfFirst { it.equals(value, ignoreCase = true) }
            if (existing >= 0) items[existing] = value else items.add(value)
            while (items.size > MAX_ITEMS) items.removeAt(0)
            check(prefs.edit().putString(ITEMS, items.joinToString("\n")).putString(LAST_SAVED, value).commit()) {
                "Could not save JARVIS memory."
            }
            if (JarvisSemanticModelManager.isInstalled(context)) JarvisSemanticIndexWorker.enqueue(context)
            return "Saved to my memory: $value"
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
            if (target.equals("my name", true) || target.equals("name", true)) {
                val hadName = prefs.contains(PROFILE_NAME)
                val forgetName = prefs.edit().remove(PROFILE_NAME)
                check(forgetName.commit()) { "Could not forget the saved name." }
                return if (hadName) "I removed your saved name from JARVIS memory." else "I don't have a saved name to remove."
            }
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
        val savedName = prefs.getString(PROFILE_NAME, null)?.takeIf { it.isNotBlank() }
        val selected = if (items.isEmpty()) emptyList()
            else if (query.isNullOrBlank()) items.asReversed().take(12)
            else JarvisSemanticRuntime.rankTexts(context, query, items, 8)
                ?.takeIf { it.isNotEmpty() }
                ?: JarvisKnowledgeRetrieval.rankTexts(query, items, 8)
        val result = StringBuilder()
        if (savedName != null) result.append("- User's name: ").append(savedName)
        for (item in selected) {
            if (result.length + item.length + 2 > MAX_CONTEXT_CHARS) break
            if (result.isNotEmpty()) result.append("\n")
            result.append("- ").append(item)
        }
        return result.toString()
    }

    /**
     * AI maintenance API: it may add or correct a memory, but cannot silently erase
     * user-authored facts. Replacements are exact and committed to local app storage.
     */
    fun aiUpsertMemory(context: Context, oldValue: String?, newValue: String): Boolean {
        val replacement = newValue.trim().takeIf { it.isNotBlank() && it.length <= MAX_ITEM_CHARS } ?: return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = readItems(prefs).toMutableList()
        if (oldValue != null) {
            val index = items.indexOfFirst { it.equals(oldValue.trim(), ignoreCase = true) }
            if (index >= 0) items[index] = replacement else items.add(replacement)
        } else if (items.none { it.equals(replacement, ignoreCase = true) }) {
            items.add(replacement)
        } else {
            return true
        }
        // Deduplicate without changing the relative order of retained memories.
        val unique = items.distinctBy { it.lowercase(Locale.ROOT) }.takeLast(MAX_ITEMS)
        val saved = prefs.edit().putString(ITEMS, unique.joinToString("\\n")).commit()
        if (saved && JarvisSemanticModelManager.isInstalled(context)) JarvisSemanticIndexWorker.enqueue(context)
        return saved
    }

    /**
     * Destructive AI maintenance is approval-gated. The caller must obtain explicit
     * user confirmation for this exact memory before setting userApproved=true.
     */
    fun aiDeleteMemory(context: Context, target: String, userApproved: Boolean = false): Boolean {
        if (!userApproved || target.isBlank()) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = readItems(prefs).toMutableList()
        val index = items.indexOfFirst { it.equals(target.trim(), ignoreCase = true) }
        if (index < 0) return false
        items.removeAt(index)
        val saved = prefs.edit().putString(ITEMS, items.joinToString("\\n")).commit()
        if (saved && JarvisSemanticModelManager.isInstalled(context)) JarvisSemanticIndexWorker.enqueue(context)
        return saved
    }

    fun allItems(context: Context): List<String> = readItems(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private fun readItems(prefs: android.content.SharedPreferences): List<String> =
        prefs.getString(ITEMS, "").orEmpty().split('\n').map { it.trim() }.filter { it.isNotBlank() }
/** Extract only explicit, high-confidence name statements; never infer a name from a question. */
internal fun parseJarvisSpokenName(spoken: String): String? {
    val value = spoken.trim()
    if (value.isBlank() || isJarvisNameQuestion(value)) return null
    val patterns = listOf(
        Regex("""(?iu)^\s*(?:my\s+name\s+is|mera\s+naam|maru\s+naam|maaru\s+naam)\s+([\p{L}][\p{L}'’-]*(?:\s+[\p{L}][\p{L}'’-]*){0,2})\s*(?:hai|he|che)?[.!?।]*\s*$"""),
        Regex("""^\s*मेरा\s+नाम\s+([\p{L}][\p{L}'’-]*(?:\s+[\p{L}][\p{L}'’-]*){0,2})\s*(?:है|हैं)?[.!?।]*\s*$"""),
        Regex("""^\s*(?:મારું|મારુ)\s+નામ\s+([\p{L}][\p{L}'’-]*(?:\s+[\p{L}][\p{L}'’-]*){0,2})\s*(?:છે)?[.!?।]*\s*$""")
    )
    val candidate = patterns.firstNotNullOfOrNull { it.matchEntire(value)?.groupValues?.getOrNull(1) }
        ?.trim()?.replace(Regex("""\s+"""), " ")
        ?: return null
    if (candidate.length !in 2..60) return null
    val blocked = setOf("kya", "kaun", "what", "who", "क्या", "कौन", "શું", "શુ", "કોણ")
    if (candidate.lowercase(Locale.ROOT) in blocked) return null
    return candidate
}

internal fun isJarvisNameQuestion(spoken: String): Boolean {
    val value = spoken.trim().lowercase(Locale.ROOT)
    return value.contains("what is my name") || value.contains("what's my name") ||
        value.contains("do you remember my name") || value.contains("tell me my name") ||
        value.contains("mera naam kya") || value.contains("mera naam bata") ||
        value.contains("maru naam shu") || value.contains("maru naam su") ||
        value.contains("મારું નામ શું") || value.contains("મારુ નામ શુ") ||
        value.contains("મારું નામ કહો") || value.contains("मेरा नाम क्या") ||
        value.contains("मेरा नाम बताओ") || value.contains("मुझे मेरा नाम बताओ")
}

}
