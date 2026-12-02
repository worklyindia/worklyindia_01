package com.worklyindia.aivoice

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Read-only capability snapshot for planning. It never requests permissions,
 * opens apps, reads screen content, or uploads device state.
 */
object JarvisMobileCapabilitySnapshot {
    fun read(context: Context): String {
        fun granted(permission: String): Boolean =
            runCatching { context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED }
                .getOrDefault(false)

        val accessibilityEnabled = runCatching { ChatWorkMobileControlService.enabled(context) }
            .getOrDefault(false)
        val accessibilityConnected = MobileControlServiceRegistry.service != null
        val notifications = runCatching {
            context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        }.getOrDefault(false)
        val batteryOptimized = runCatching {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            !power.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(true)
        val exactAlarms = if (Build.VERSION.SDK_INT >= 31) runCatching {
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        }.getOrDefault(false) else true
        val overlay = if (Build.VERSION.SDK_INT >= 23) runCatching {
            Settings.canDrawOverlays(context)
        }.getOrDefault(false) else false
        val network = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.activeNetwork?.let(cm::getNetworkCapabilities)
            when {
                caps == null -> "offline / unknown"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "connected"
            }
        }.getOrDefault("unknown")

        val launchableApps = runCatching {
            context.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).count { it.activityInfo?.packageName != context.packageName }
        }.getOrDefault(0)

        return buildString {
            appendLine("MOBILE CAPABILITY SNAPSHOT (read-only; sampled now):")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
            appendLine("Microphone permission: ${if (granted(android.Manifest.permission.RECORD_AUDIO)) "granted" else "not granted"}")
            appendLine("Camera permission: ${if (granted(android.Manifest.permission.CAMERA)) "granted" else "not granted"}")
            appendLine("Calendar read permission: ${if (granted(android.Manifest.permission.READ_CALENDAR)) "granted" else "not granted"}")
            appendLine("Notification permission: ${if (Build.VERSION.SDK_INT < 33 || granted(android.Manifest.permission.POST_NOTIFICATIONS)) "granted / not runtime-gated" else "not granted"}; notifications enabled: $notifications")
            appendLine("Accessibility service: ${if (accessibilityEnabled) "enabled" else "disabled"}; live connection: ${if (accessibilityConnected) "connected" else "not connected"}")
            appendLine("Overlay permission: $overlay; exact alarms: $exactAlarms")
            appendLine("Battery optimization active: $batteryOptimized; network: $network")
            appendLine("Visible launchable apps: $launchableApps (Android package-visibility limits may hide some apps)")
            appendLine("Execution rules: request permissions only when needed; accessibility actions require enabled+connected service; verify every action; ask before sensitive or irreversible changes.")
        }
    }
}
