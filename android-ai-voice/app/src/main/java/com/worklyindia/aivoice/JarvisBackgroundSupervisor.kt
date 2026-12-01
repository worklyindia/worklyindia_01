package com.worklyindia.aivoice

import android.content.Context
import android.content.Intent
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Low-frequency task journal supervisor.
 *
 * It never replays phone actions, starts a microphone, or bypasses permissions.
 * A stale RUNNING journal is converted to PAUSED so the foreground agent can
 * re-read the screen and ask the user to resume safely.
 */
class JarvisBackgroundSupervisor(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            if (!isEnabled(applicationContext)) return Result.success()
            val task = JarvisAgentTaskManager.current(applicationContext)
                ?: return Result.success()
            val staleAfterMs = TimeUnit.MINUTES.toMillis(10)
            val stale = System.currentTimeMillis() - task.updatedAt >= staleAfterMs
            if (task.state == JarvisAgentTaskManager.State.RUNNING && stale) {
                val recovered = JarvisAgentTaskManager.recoverInterruptedIfStale(
                    applicationContext, task.id, task.updatedAt, staleAfterMs
                )
                if (recovered != null) {
                    applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putLong("last_recovered_at", System.currentTimeMillis())
                        .putString("last_recovered_task", recovered.id)
                        .apply()
                    notifyPausedTask(recovered.id)
                }
            }
            Result.success()
        } catch (_: IllegalStateException) {
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }


    private fun notifyPausedTask(taskId: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "jarvis_background_tasks"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                channelId, "JARVIS background tasks", NotificationManager.IMPORTANCE_DEFAULT
            ))
        }
        val intent = Intent(applicationContext, AssistantToolsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            applicationContext, 9032, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("JARVIS task paused safely")
                .setContentText("Open Background Tasks to review and resume after checking the phone screen.")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("JARVIS task paused safely")
                .setContentText("Open Background Tasks to review and resume after checking the phone screen.")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        }
        manager.notify(9032, notification)
    }

    companion object {
        private const val PREFS = "jarvis_background_supervisor"
        private const val UNIQUE_WORK = "jarvis_task_journal_supervisor"

        private fun preferences(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun isEnabled(context: Context): Boolean = preferences(context).getBoolean("enabled", true)

        fun ensureScheduled(context: Context) {
            if (isEnabled(context)) enqueuePeriodic(context)
        }

        fun schedule(context: Context) {
            preferences(context).edit().putBoolean("enabled", true).apply()
            enqueuePeriodic(context)
        }

        private fun enqueuePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<JarvisBackgroundSupervisor>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun stop(context: Context) {
            preferences(context).edit().putBoolean("enabled", false).apply()
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK)
        }
    }
}
