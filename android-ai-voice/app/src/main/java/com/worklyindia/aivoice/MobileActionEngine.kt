package com.worklyindia.aivoice

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.accessibilityservice.AccessibilityService
import org.json.JSONObject
import java.util.Locale

/** AI-planned, allow-listed on-device phone actions. */
object MobileActionEngine {
    private data class Action(val type: String, val target: String = "", val value: String = "")

    fun execute(context: Context, spokenRequest: String, config: JarvisSettingsStore.Config): String? {
        if (spokenRequest.isBlank()) return null
        val prompt = """
You are JARVIS's Android phone-action planner. Understand natural Hindi, Hinglish, Gujarati and English, including casual spoken phrasing. Decide whether the user is asking you to do something on the phone. JARVIS is designed for phone help: if the request maps to one or more supported actions below, create the action plan instead of refusing or giving generic advice.
Return ONLY valid JSON, no markdown, in this exact shape:
{"actions":[{"type":"open_app","target":"YouTube"},{"type":"scroll","target":"down"}]}
Supported action types:
- open_app: target is the installed app's visible name
- global: target is exactly back, home, or recents
- scroll: target is exactly up or down
- tap_text: target is the exact visible button/link text to tap
- type_text: value is the exact text to enter into the currently focused text field
- open_settings: target is exactly wifi, bluetooth, display, sound, notifications, or location
Use 1 to 5 ordered actions in the order required. Examples: "open YouTube" means open_app; "go back" means global/back; "scroll down" means scroll/down; "open Wi-Fi settings" means open_settings/wifi. Return {"actions":[]} only for ordinary conversation or when none of the supported actions can help. If only part of a request is supported, plan the supported part.
Never plan payment, purchases, money transfers, password entry, security changes, sending messages/emails/posts, deleting data/files/accounts, publishing, installing apps, or accepting permissions. Do not tap any control that could do those things. Do not invent app names, visible screen content, or success. For tap_text, use only a short exact control label the user named or that is explicitly present in the request; never guess a hidden button. For type_text, preserve the user's exact requested text.
User request: ${spokenRequest.take(700)}
""".trimIndent()
        val raw = runCatching { JarvisSettingsStore.generateReply(context, prompt, config) }
            .getOrElse { return "I couldn't connect to the selected AI provider: ${it.message ?: "request failed"}" }
        val jsonText = raw.substringAfter('{', "").let { "{" + it.substringBeforeLast('}', "") + "}" }
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val array = root.optJSONArray("actions") ?: return null
        if (array.length() == 0) return null
        if (array.length() > 5) return "I stopped: the AI proposed too many phone actions. Please give a shorter command."

        val results = mutableListOf<String>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: return "I stopped because the action plan was invalid."
            val action = Action(item.optString("type").lowercase(Locale.ROOT), item.optString("target").trim(), item.optString("value"))
            val result = perform(context, action)
            results.add(result)
            if (!result.startsWith("Done:")) break
            if (index < array.length() - 1) {
                try { Thread.sleep(350L) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return results.joinToString(" ")
                }
            }
        }
        return results.joinToString(" ")
    }

    private fun perform(context: Context, action: Action): String {
        val control = MobileControlServiceRegistry.service
        return when (action.type) {
            "open_app" -> openApp(context, action.target)
            "global" -> {
                val globalAction = when (action.target.lowercase(Locale.ROOT)) {
                    "back" -> AccessibilityService.GLOBAL_ACTION_BACK
                    "home" -> AccessibilityService.GLOBAL_ACTION_HOME
                    "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                    else -> return "I couldn't perform that navigation action."
                }
                if (control?.performGlobalAction(globalAction) == true) "Done: ${action.target}."
                else "Mobile Control is not enabled. Open JARVIS Assistant Tools → JARVIS Mobile Control and enable its Accessibility permission."
            }
            "scroll" -> {
                val forward = when (action.target.lowercase(Locale.ROOT)) {
                    "down" -> true
                    "up" -> false
                    else -> return "I couldn't understand the scroll direction."
                }
                if (control?.scrollCurrentScreen(forward) == true) "Done: scrolled ${action.target}."
                else "I couldn't scroll this screen. Check that JARVIS Mobile Control is enabled and the page can scroll."
            }
            "tap_text" -> {
                val target = action.target.trim()
                if (target.isBlank()) return "I need the visible button or link name to tap."
                if (isSensitive(target)) return "I won't tap '$target' automatically because it may send, delete, pay, publish, or change account/security data. Please do that step yourself."
                if (control?.clickVisibleText(target) == true) "Done: tapped $target."
                else "I couldn't find a visible control named '$target'."
            }
            "type_text" -> {
                if (action.value.isBlank()) return "I need the text you want entered."
                if (action.value.length > 1500) return "I stopped: text entry is limited to 1,500 characters per command."
                if (control?.setTextInFocusedField(action.value) == true) "Done: entered the text."
                else "I couldn't find a focused text field. Tap the field first and try again."
            }
            "open_settings" -> openSettings(context, action.target)
            else -> "I can't perform that type of phone action."
        }
    }

    private fun openApp(context: Context, name: String): String {
        if (name.isBlank()) return "I need the app name to open."
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val matches = apps.filter { it.loadLabel(pm).toString().equals(name, ignoreCase = true) }
        val chosen = when {
            matches.size == 1 -> matches.first()
            matches.isEmpty() -> apps.firstOrNull { it.loadLabel(pm).toString().contains(name, ignoreCase = true) }
            else -> null
        } ?: return if (matches.size > 1) "I found multiple apps named '$name'. Please specify the exact app name."
            else "I couldn't find an installed app named '$name'."
        val launch = pm.getLaunchIntentForPackage(chosen.activityInfo.packageName)
            ?: return "The app '$name' doesn't provide a launch screen."
        return runCatching {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            "Done: opening ${chosen.loadLabel(pm)}."
        }.getOrElse { "I couldn't open '$name': ${it.message ?: "Android blocked the launch"}." }
    }

    private fun openSettings(context: Context, target: String): String {
        val action = when (target.lowercase(Locale.ROOT)) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "notifications" -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            else -> return "That Settings page is not on the supported list."
        }
        return runCatching {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            context.startActivity(intent)
            "Done: opening $target settings."
        }.getOrElse { "Android couldn't open $target settings." }
    }

    private fun isSensitive(label: String): Boolean {
        val words = label.lowercase(Locale.ROOT)
        val blocked = listOf("send", "submit", "pay", "purchase", "buy", "transfer", "delete", "remove",
            "confirm", "publish", "post", "share", "install", "uninstall", "allow", "grant", "password",
            "security", "permission", "place order", "checkout", "withdraw")
        return blocked.any { words.contains(it) }
    }
}
