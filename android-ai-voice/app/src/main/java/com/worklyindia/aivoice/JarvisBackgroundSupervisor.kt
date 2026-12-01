package com.worklyindia.aivoice

import android.content.Context
import androidx.work.CoroutineWorker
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
            val task = JarvisAgentTaskManager.current(applicationContext)
                ?: return Result.success()
            val staleAfterMs = TimeUnit.MINUTES.toMillis(20)
            val stale = System.currentTimeMillis() - task.updatedAt >= staleAfterMs
            if (task.state == JarvisAgentTaskManager.State.RUNNING && stale) {
                JarvisAgentTaskManager.recoverInterrupted(applicationContext)
                applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putLong("last_recovered_at", System.currentTimeMillis())
                    .putString("last_recovered_task", task.id)
                    .apply()
            }
            Result.success()
        } catch (_: IllegalStateException) {
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val PREFS = "jarvis_background_supervisor"
        private const val UNIQUE_WORK = "jarvis_task_journal_supervisor"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<JarvisBackgroundSupervisor>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK)
        }
    }
}
