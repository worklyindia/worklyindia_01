package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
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
        button(root, "Wi-Fi settings") { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        button(root, "Bluetooth settings") { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        button(root, "Display settings") { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
        button(root, "Notification settings") { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        button(root, "Launch an installed app") { showInstalledApps() }
        button(root, "Back to Assistant Tools") { finish() }
        setContentView(android.widget.ScrollView(this).apply {\n            isFillViewport = true\n            addView(root)\n        })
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
