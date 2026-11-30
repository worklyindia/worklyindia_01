package com.worklyindia.aivoice

import android.app.Activity
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** User-guided permission setup. Android/system/OEM restrictions are shown honestly; no access is granted silently. */
class JarvisPermissionSetupActivity : Activity() {
    private val dark get() = (resources.configuration.uiMode and 0x30) == 0x20
    private val ink get() = if (dark) 0xFFF2F5FA.toInt() else 0xFF142033.toInt()
    private val muted get() = if (dark) 0xFFB6C2D2.toInt() else 0xFF65748B.toInt()
    private val appUri get() = Uri.parse("package:$packageName")

    private val rows = listOf(
        Row(1, "Modify system settings", "OPTIONAL", "Only needed for supported controls such as changing screen brightness."),
        Row(2, "Device & app notifications", "OPTIONAL", "Lets JARVIS read notifications after you explicitly enable its notification access. Notifications may contain private information."),
        Row(3, "Usage access", "OPTIONAL", "Lets JARVIS identify which app is currently in use."),
        Row(4, "All files access", "RESTRICTED", "Broad storage access. Use only if file-management is a core feature; Google Play restricts eligibility."),
        Row(5, "Premium SMS access", "NOT AVAILABLE", "Android/carrier-controlled restricted access. A normal third-party app cannot request or force-enable it."),
        Row(6, "Wi-Fi control", "NOT A PERMISSION", "Android does not offer a general user-grantable Wi-Fi toggle permission to ordinary apps. Use the system Internet panel instead."),
        Row(7, "Media management apps", "RESTRICTED", "Broad media modification access. Prefer Android Photo Picker unless this special access is essential."),
        Row(8, "Display over other apps", "OPTIONAL", "Needed only for a floating JARVIS overlay."),
        Row(9, "PIP", "OPTIONAL", "Picture-in-picture also requires app/activity support. If available, enable it from ChatWork App info."),
        Row(10, "Display pop-ups while in background", "DEVICE-DEPENDENT", "Realme/OEM-specific background pop-up setting; Android has no universal permission intent."),
        Row(11, "Send full-screen notifications", "LIMITED", "Android 14+ lets users allow full-screen intents for eligible alarm/call use cases."),
        Row(12, "Alarms & reminders", "OPTIONAL", "Needed only for precise scheduled reminders on Android 12+."),
        Row(13, "Turn screen on", "NOT A PERMISSION", "No universal grant switch. Screen wake behavior is controlled by supported notification, lock-screen and device policies."),
        Row(14, "JARVIS Screen Reading & Control (Accessibility)", "REQUIRED FOR SCREEN CONTROL", "Required for JARVIS to read visible screen labels and support taps, typing and scrolling. Enable ChatWork Mobile Control in Android Accessibility settings. Screen content is read locally when a command needs it.")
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
            setBackgroundColor(if (dark) 0xFF0B1220.toInt() else 0xFFF4F7FB.toInt())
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
            text = "Tap a row to open the closest Android setting. Some items are not grantable permissions; Android or Realme controls them. After returning, the status is checked again."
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
                setBackgroundColor(if (dark) 0xFF172337.toInt() else 0xFFFFFFFF.toInt())
            }
            card.addView(TextView(this).apply {
                text = "${row.number}. ${row.name}  ·  ${row.classification}"
                textSize = 15f
                setTextColor(ink)
            })
            card.addView(TextView(this).apply {
                text = row.description
                textSize = 12f
                setTextColor(muted)
                setPadding(0, dp(4), 0, dp(6))
            })
            card.addView(TextView(this).apply {
                text = statusText(row.number)
                textSize = 12f
                setTextColor(muted)
            })
            card.addView(Button(this).apply {
                text = buttonLabel(row.number)
                isAllCaps = false
                setOnClickListener { openSettings(row.number) }
            })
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

    private fun buttonLabel(id: Int): String = when (id) {
        5, 6, 13 -> "View Android limitation / settings"
        10 -> "Open ChatWork App Info"
        14 -> "Enable Accessibility Service"
        else -> "Open Android settings"
    }

    private fun statusText(id: Int): String = when (id) {
        1 -> if (Build.VERSION.SDK_INT >= 23 && Settings.System.canWrite(this)) "Status: Allowed" else "Status: Not allowed"
        2 -> {
            val component = ComponentName(this, JarvisNotificationListenerService::class.java)
            val granted = if (Build.VERSION.SDK_INT >= 27) {
                getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component)
            } else {
                Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty().contains(component.flattenToString())
            }
            if (granted) "Status: Allowed" else "Status: Not allowed"
        }
        3 -> {
            val mode = getSystemService(AppOpsManager::class.java).checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
            )
            if (mode == AppOpsManager.MODE_ALLOWED) "Status: Allowed" else "Status: Not allowed"
        }
        4 -> if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) "Status: Allowed" else "Status: Not allowed / unavailable on this Android version"
        5 -> "Status: Not grantable by a regular third-party app"
        6 -> "Status: No general Wi-Fi control permission exists"
        7 -> if (Build.VERSION.SDK_INT >= 31 && android.provider.MediaStore.canManageMedia(this)) "Status: Allowed" else "Status: Not allowed / unavailable on this Android version"
        8 -> if (Build.VERSION.SDK_INT >= 23 && Settings.canDrawOverlays(this)) "Status: Allowed" else "Status: Not allowed"
        9, 10, 13 -> "Status: Device/OEM-controlled; verify in the opened settings"
        14 -> when {
            !ChatWorkMobileControlService.enabled(this) -> "Status: Not enabled — screen reading/control unavailable"
            MobileControlServiceRegistry.service == null -> "Status: Enabled; waiting for Accessibility service connection"
            else -> "Status: Enabled and connected — JARVIS can read supported screen labels"
        }
        11 -> if (Build.VERSION.SDK_INT >= 34) {
            if (getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) "Status: Allowed" else "Status: Not allowed"
        } else "Status: Android version does not expose this special-access switch"
        12 -> if (Build.VERSION.SDK_INT >= 31 && getSystemService(ALARM_SERVICE).let { (it as AlarmManager).canScheduleExactAlarms() }) "Status: Allowed" else "Status: Not allowed / not required on older Android"
        else -> "Status: Check Android settings"
    }

    private fun openSettings(id: Int) {
        val appInfo = { Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri) }
        val intent: Intent = when (id) {
            1 -> if (Build.VERSION.SDK_INT >= 23) Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, appUri) else appInfo()
            2 -> {
                if (Build.VERSION.SDK_INT >= 30) {
                    Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS").putExtra(
                        "android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME",
                        ComponentName(this, JarvisNotificationListenerService::class.java).flattenToString()
                    )
                } else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
            3 -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            4 -> if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, appUri) else appInfo()
            5 -> appInfo()
            6 -> if (Build.VERSION.SDK_INT >= 29) Intent("android.settings.panel.action.INTERNET_CONNECTIVITY") else Intent(Settings.ACTION_WIFI_SETTINGS)
            7 -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, appUri) else appInfo()
            8 -> if (Build.VERSION.SDK_INT >= 23) Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, appUri) else appInfo()
            9, 10, 13 -> appInfo()
            14 -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            11 -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, appUri) else appInfo()
            12 -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, appUri) else appInfo()
            else -> appInfo()
        }

        val opened = tryOpen(intent)
        if (!opened && tryOpen(appInfo())) {
            Toast.makeText(this, "Opened ChatWork App Info. Find the matching permission under app settings if your phone provides it.", Toast.LENGTH_LONG).show()
        } else if (!opened) {
            Toast.makeText(this, "Android could not open this settings page on this device.", Toast.LENGTH_LONG).show()
        } else if (id == 5 || id == 6 || id == 13) {
            Toast.makeText(this, rows.first { it.number == id }.description, Toast.LENGTH_LONG).show()
        }
    }

    private fun tryOpen(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }

    private data class Row(val number: Int, val name: String, val classification: String, val description: String)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
