package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Guides the user through JARVIS special app access. Android requires user approval in Settings. */
class JarvisPermissionSetupActivity : Activity() {
    private val ink = 0xFF142033.toInt()
    private val muted = 0xFF65748B.toInt()
    private val rows = listOf(
        PermissionRow("Device & app notifications", "ENABLE", "Lets JARVIS read notifications only if you explicitly grant notification access. Notifications can contain private information.", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        PermissionRow("Usage access", "ENABLE", "Lets JARVIS identify which app is currently in use for contextual assistance.", Settings.ACTION_USAGE_ACCESS_SETTINGS),
        PermissionRow("All files access", "AVOID", "Not requested. Use Android's file picker for files the user selects."),
        PermissionRow("Premium SMS access", "DISABLE", "Keep disabled. JARVIS does not need permission to send premium SMS."),
        PermissionRow("Wi-Fi control", "OPTIONAL", "Android does not provide a general Wi-Fi-control special-access switch to third-party apps. Open App info to review available app permissions; direct Wi-Fi changes remain platform-restricted.", Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
        PermissionRow("Media management apps", "AVOID", "Not requested. Use the system photo picker or document picker for selected media."),
        PermissionRow("Display over other apps", "ENABLE", "Required only for the optional floating JARVIS overlay.", Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
        PermissionRow("PIP", "OPTIONAL", "Picture-in-picture is controlled from ChatWork App info → Picture-in-picture, if your Android/OEM exposes that setting.", Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
        PermissionRow("Display pop-ups while in background", "ENABLE", "Check ChatWork's app-specific background pop-up permission in App info. Availability depends on the phone manufacturer.", null),
        PermissionRow("Send full-screen notifications", "ENABLE", "Allows eligible urgent full-screen alerts. Use only for user-requested incoming-call or alarm-style experiences.", if (Build.VERSION.SDK_INT >= 34) Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT else null),
        PermissionRow("Alarms & reminders", "ENABLE", "Allows exact alarms for scheduled reminders where Android requires special access.", if (Build.VERSION.SDK_INT >= 31) Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM else null),
        PermissionRow("Modify system settings", "OPTIONAL", "Only needed if you later enable voice control for supported system settings such as brightness.", Settings.ACTION_MANAGE_WRITE_SETTINGS),
        PermissionRow("Turn screen on", "OPTIONAL", "There is no separate universal Turn screen on permission page. Open App info to review notification, lock-screen and battery/background options supported by your phone.", Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (root != null) render()
    }

    private var root: LinearLayout? = null

    private fun render() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
            setBackgroundColor(if ((resources.configuration.uiMode and 0x30) == 0x20) 0xFF0B1220.toInt() else 0xFFF4F7FB.toInt())
        }
        root = page
        page.addView(TextView(this).apply {
            text = "‹   JARVIS System Permissions"
            textSize = 20f
            setTextColor(ink)
            setPadding(0, 0, 0, dp(12))
            setOnClickListener { finish() }
        })
        page.addView(TextView(this).apply {
            text = "Choose each permission yourself in Android Settings. ChatWork cannot silently grant special access. Avoid and Disable items are intentionally not requested."
            textSize = 13f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(12))
        })
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rows.forEach { row ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(if ((resources.configuration.uiMode and 0x30) == 0x20) 0xFF172337.toInt() else 0xFFFFFFFF.toInt())
            }
            card.addView(TextView(this).apply {
                text = row.name + "   ·   " + row.classification
                textSize = 15f
                setTextColor(ink)
            })
            card.addView(TextView(this).apply {
                text = row.description
                textSize = 12f
                setTextColor(muted)
                setPadding(0, dp(4), 0, dp(6))
            })
            val status = TextView(this).apply {
                text = statusText(row)
                textSize = 12f
                setTextColor(muted)
            }
            card.addView(status)
            if (row.classification == "ENABLE" || row.classification == "OPTIONAL") {
                card.addView(Button(this).apply {
                    text = if (row.classification == "ENABLE") "Open permission settings" else "Optional · Open settings"
                    isAllCaps = false
                    isEnabled = row.settingsAction != null || row.name == "Display pop-ups while in background"
                    setOnClickListener { openSettings(row) }
                })
            } else {
                card.addView(TextView(this).apply {
                    text = if (row.classification == "AVOID") "Not requested by ChatWork" else "Keep OFF"
                    textSize = 12f
                    setTextColor(muted)
                })
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        scroll.addView(list)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(Button(this).apply {
            text = "Done"
            isAllCaps = false
            setOnClickListener { finish() }
        })
        setContentView(page)
    }

    private fun statusText(row: PermissionRow): String {
        return when (row.name) {
            "Display over other apps" -> if (Settings.canDrawOverlays(this)) "Status: Allowed" else "Status: Not allowed"
            "Modify system settings" -> if (Settings.System.canWrite(this)) "Status: Allowed" else "Status: Not allowed"
            "Alarms & reminders" -> if (Build.VERSION.SDK_INT >= 31 && (getSystemService(ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()) "Status: Allowed" else "Status: Not allowed / not required on this Android version"
            "Send full-screen notifications" -> if (Build.VERSION.SDK_INT >= 34) {
                if (getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()) "Status: Allowed" else "Status: Not allowed"
            } else "Status: Controlled by Android notification settings"
            "Device & app notifications" -> {
                val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
                if (enabled.contains(packageName)) "Status: Allowed" else "Status: Not allowed"
            }
            "Usage access" -> {
                val mode = getSystemService(android.app.AppOpsManager::class.java).checkOpNoThrow(
                    android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
                )
                if (mode == android.app.AppOpsManager.MODE_ALLOWED) "Status: Allowed" else "Status: Not allowed"
            }
            else -> "Status: User-controlled / device-dependent"
        }
    }

    private fun openSettings(row: PermissionRow) {
        val intent = when (row.name) {
            "Display over other apps", "Modify system settings", "PIP", "Wi-Fi control", "Turn screen on" -> Intent(row.settingsAction, Uri.parse("package:$packageName"))
            "Send full-screen notifications", "Alarms & reminders" -> Intent(row.settingsAction, Uri.parse("package:$packageName"))
            "Display pop-ups while in background" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            else -> row.settingsAction?.let { Intent(it) }
        }
        if (intent == null) {
            Toast.makeText(this, "This permission is not separately available on this Android version.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
                .onFailure { Toast.makeText(this, "Could not open Settings on this device.", Toast.LENGTH_LONG).show() }
        }
    }

    private data class PermissionRow(val name: String, val classification: String, val description: String, val settingsAction: String? = null)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
