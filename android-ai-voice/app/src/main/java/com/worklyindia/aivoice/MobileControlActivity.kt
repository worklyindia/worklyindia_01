package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** User-visible controls limited to Android global navigation and scroll actions. */
class MobileControlActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(TextView(this).apply {
            text = "JARVIS Mobile Control"
            textSize = 24f
        })
        root.addView(TextView(this).apply {
            text = "Enable this service to let JARVIS open apps, find and tap visible controls, enter text in a focused field, and scroll. Screen content is inspected locally only when you give a command. You can turn this permission off anytime."
            setPadding(0, 16, 0, 16)
        })
        status = TextView(this).apply { setPadding(0, 8, 0, 16) }
        root.addView(status)
        button(root, "Enable / Review Accessibility permission") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button(root, "Back") { performGlobal(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }
        button(root, "Home") { performGlobal(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }
        button(root, "Recent apps") { performGlobal(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) }
        button(root, "Scroll screen down") { scroll(true) }
        button(root, "Scroll screen up") { scroll(false) }
        button(root, "Scroll screen left") { horizontalScroll(false) }
        button(root, "Scroll screen right") { horizontalScroll(true) }
        button(root, "Read visible screen labels") { showVisibleScreen() }
        button(root, "Tap a visible button or link") { tapVisibleControl() }
        button(root, "Enter text in focused field") { enterTextInFocusedField() }
        button(root, "Wi-Fi settings") { openSetting(Settings.ACTION_WIFI_SETTINGS) }
        button(root, "Bluetooth settings") { openSetting(Settings.ACTION_BLUETOOTH_SETTINGS) }
        button(root, "Display settings") { openSetting(Settings.ACTION_DISPLAY_SETTINGS) }
        button(root, "Sound settings") { openSetting(Settings.ACTION_SOUND_SETTINGS) }
        button(root, "Location settings") { openSetting(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
        button(root, "Notification settings") { openSetting(Settings.ACTION_APP_NOTIFICATION_SETTINGS, Settings.EXTRA_APP_PACKAGE, packageName) }
        button(root, "Accessibility settings") { openSetting(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        button(root, "ChatWork app settings") {
            openSetting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, data = android.net.Uri.parse("package:$packageName"))
        }
        button(root, "Launch an installed app") { showInstalledApps() }
        button(root, "Back to Assistant Tools") { finish() }
        setContentView(android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
    }

    private fun button(root: LinearLayout, label: String, action: () -> Unit) {
        root.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        })
        val help = mobileControlHelp(label)
        if (help.isNotBlank()) root.addView(TextView(this).apply {
            text = help
            textSize = 12f
            setTextColor(0xFF666666.toInt())
            setPadding(12, 0, 12, 12)
        })
    }

    /** Explain each manual control in plain language, directly below its button. */
    private fun mobileControlHelp(label: String): String = when (label) {
        "Enable / Review Accessibility permission" -> "Zaroori first step: Android Accessibility settings kholein, Installed apps/Downloaded apps mein ChatWork ya JARVIS Mobile Control chunein, service ON karein aur system warning ko review karke allow karein. Wapas aakar status connected check karein."
        "Back" -> "Current app/page se ek screen pichhe jaata hai. Voice: “Back jao”."
        "Home" -> "Phone ki Home screen kholta hai. Voice: “Home kholo”."
        "Recent apps" -> "Recent apps overview kholta hai, jahan app switch kar sakte hain."
        "Scroll screen down" -> "Current page ko neeche ki taraf scroll karta hai. Voice: “Neeche scroll karo”."
        "Scroll screen up" -> "Current page ko upar ki taraf scroll karta hai. Voice: “Upar scroll karo”."
        "Scroll screen left" -> "Horizontal list/page ko left taraf swipe karta hai."
        "Scroll screen right" -> "Horizontal list/page ko right taraf swipe karta hai."
        "Read visible screen labels" -> "Foreground app ke Accessibility labels padhta hai. Ye video ke pixels ya unlabeled images ko nahi dekh sakta."
        "Tap a visible button or link" -> "Screen par dikh rahe button/link ka exact label type karein; JARVIS us visible control ko tap karne ki koshish karega."
        "Enter text in focused field" -> "Pehle target app mein text box par tap karke focus karein. Yahan text likhein; JARVIS us focused field mein enter karega."
        "Wi-Fi settings" -> "Android Wi-Fi settings kholta hai; network select/connect aap control karte hain."
        "Bluetooth settings" -> "Bluetooth settings kholta hai; device pairing aap confirm karte hain."
        "Display settings" -> "Brightness, display size aur screen-related Android settings kholta hai."
        "Sound settings" -> "Ringtone, media aur notification volume ki Android settings kholta hai."
        "Location settings" -> "Android Location settings kholta hai; location toggle aur app permissions yahan manage karein."
        "Notification settings" -> "ChatWork ki Android notification settings kholta hai; notification categories aur permission yahan manage karein."
        "Accessibility settings" -> "Android Accessibility settings par wapas jaakar JARVIS service ON/OFF ya review karein."
        "ChatWork app settings" -> "ChatWork ki Android App Info screen kholta hai; permissions, battery aur app details yahan milti hain."
        "Launch an installed app" -> "Installed apps ki list kholein; kisi app ko select karne par woh launch hoga."
        "Back to Assistant Tools" -> "Assistant Tools page par wapas jaata hai."
        else -> ""
    }

    private fun showInstalledApps() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).sortedBy { it.loadLabel(pm).toString().lowercase() }
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = apps.map { it.loadLabel(pm).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Choose an app to open")
            .setItems(labels) { _, index ->
                val packageName = apps[index].activityInfo.packageName
                val launch = pm.getLaunchIntentForPackage(packageName)
                if (launch != null) {
                    try { startActivity(launch) }
                    catch (_: Exception) { Toast.makeText(this, "Unable to open this app.", Toast.LENGTH_SHORT).show() }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun openSetting(action: String, extraKey: String? = null, extraValue: String? = null, data: android.net.Uri? = null) {
        runCatching {
            val intent = Intent(action)
            if (extraKey != null && extraValue != null) intent.putExtra(extraKey, extraValue)
            if (data != null) intent.data = data
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "Android could not open that Settings page.", Toast.LENGTH_LONG).show()
        }
    }

    private fun horizontalScroll(toRight: Boolean) {
        val service = MobileControlServiceRegistry.service
        if (service == null) {
            Toast.makeText(this, "Enable JARVIS Mobile Control in Accessibility settings first.", Toast.LENGTH_LONG).show()
            return
        }
        val sent = if (toRight) service.swipeScreen(0.15f, 0.5f, 0.85f, 0.5f, 420L)
            else service.swipeScreen(0.85f, 0.5f, 0.15f, 0.5f, 420L)
        Toast.makeText(this, if (sent) "Horizontal scroll gesture sent." else "Gesture was blocked or unavailable on this screen.", Toast.LENGTH_SHORT).show()
    }

    private fun showVisibleScreen() {
        val service = MobileControlServiceRegistry.service
        if (service == null) {
            Toast.makeText(this, "Enable JARVIS Mobile Control in Accessibility settings first.", Toast.LENGTH_LONG).show()
            return
        }
        val snapshot = runCatching { service.describeActiveScreen(120) }.getOrElse {
            "Could not inspect the active screen: ${it.message ?: "accessibility read failed"}"
        }
        val body = TextView(this).apply { text = snapshot; setPadding(20, 16, 20, 16) }
        AlertDialog.Builder(this).setTitle("Visible screen labels")
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Close", null).show()
    }

    private fun tapVisibleControl() {
        val input = EditText(this).apply { hint = "Exact visible button or link label" }
        AlertDialog.Builder(this).setTitle("Tap visible control").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Tap") { _, _ ->
                val target = input.text.toString().trim()
                val sent = target.isNotBlank() &&
                    runCatching { MobileControlServiceRegistry.service?.clickVisibleText(target) == true }.getOrDefault(false)
                Toast.makeText(this, if (sent) "Tap action sent." else "Control not found, blocked, or Mobile Control is disabled.", Toast.LENGTH_LONG).show()
            }.show()
    }

    private fun enterTextInFocusedField() {
        val input = EditText(this).apply {
            hint = "Text to enter in the currently focused field"
            minLines = 2
            maxLines = 5
        }
        AlertDialog.Builder(this).setTitle("Enter text").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Enter") { _, _ ->
                val value = input.text.toString()
                val sent = value.isNotBlank() &&
                    runCatching { MobileControlServiceRegistry.service?.setTextInFocusedField(value) == true }.getOrDefault(false)
                Toast.makeText(this, if (sent) "Text entry action sent." else "No safe focused text field was found.", Toast.LENGTH_LONG).show()
            }.show()
    }

    private fun refreshStatus() {
        status.text = if (ChatWorkMobileControlService.enabled(this) &&
            MobileControlServiceRegistry.service != null
        ) {
            "Accessibility control: enabled and connected"
        } else if (ChatWorkMobileControlService.enabled(this)) {
            "Accessibility permission is enabled. Waiting for Android to connect the service."
        } else {
            "Accessibility control: disabled"
        }
    }

    private fun performGlobal(action: Int) {
        val service = MobileControlServiceRegistry.service
        if (service == null || !service.performGlobalAction(action)) {
            Toast.makeText(this, "Enable JARVIS Mobile Control in Accessibility settings first.", Toast.LENGTH_LONG).show()
        }
        refreshStatus()
    }

    private fun scroll(forward: Boolean) {
        val service = MobileControlServiceRegistry.service
        if (service == null) {
            Toast.makeText(this, "Enable ChatWork Mobile Control in Accessibility settings first.", Toast.LENGTH_LONG).show()
        } else {
            val sent = runCatching { service.scrollCurrentScreen(forward) }.getOrDefault(false)
            Toast.makeText(this, if (sent) "Scroll action sent." else "No scrollable area found.", Toast.LENGTH_SHORT).show()
        }
        refreshStatus()
    }
}
