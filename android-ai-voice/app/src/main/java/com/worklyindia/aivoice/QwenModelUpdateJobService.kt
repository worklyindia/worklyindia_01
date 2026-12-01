package com.worklyindia.aivoice

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/** Daily background check/download on unmetered Wi-Fi. Never replaces an installed model. */
class QwenModelUpdateJobService : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = Thread({
            try {
                val queued = QwenModelManager(this).checkAndQueueUpdates()
                Log.i("JARVISModelUpdate", "Scheduled update check completed: " + queued.joinToString())
            } catch (error: Exception) {
                Log.w("JARVISModelUpdate", "Scheduled model update check failed safely.", error)
            } finally {
                jobFinished(params, false)
            }
        }, "jarvis-model-update").also { it.start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        worker = null
        return true
    }

    companion object {
        private const val JOB_ID = 73041

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, QwenModelUpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .setPeriodic(TimeUnit.HOURS.toMillis(24))
                .build()
            val result = scheduler.schedule(info)
            if (result != JobScheduler.RESULT_SUCCESS) {
                Log.w("JARVISModelUpdate", "Could not schedule the daily model update check.")
            }
        }
    }
}
