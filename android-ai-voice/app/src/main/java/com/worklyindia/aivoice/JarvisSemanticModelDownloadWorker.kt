package com.worklyindia.aivoice

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Explicitly enqueued, Wi-Fi-or-cellular connected model install with SHA-256 checks. */
class JarvisSemanticModelDownloadWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            setProgress(workDataOf("progress" to 0, "stage" to "Downloading multilingual semantic model"))
            JarvisSemanticModelManager.downloadAssets(applicationContext) { percent ->
                setProgressAsync(workDataOf("progress" to percent))
            }.get()
            Result.success(workDataOf("installed" to JarvisSemanticModelManager.isInstalled(applicationContext)))
        } catch (error: SecurityException) {
            Result.failure(workDataOf("error" to "Storage permission or app storage unavailable."))
        } catch (error: Exception) {
            if (runAttemptCount < 3) Result.retry()
            else Result.failure(workDataOf("error" to (error.message ?: "Semantic model download failed").take(300)))
        }
    }

    companion object {
        private const val UNIQUE_WORK = "jarvis_semantic_e5_model_download"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<JarvisSemanticModelDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf("model" to "intfloat/multilingual-e5-small"))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.KEEP, request)
        }
    }
}
