package com.pillcheck.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pillcheck.PillCheckApp
import java.time.Duration

/**
 * Retries the SMS outbox. The texts are the only way anyone else learns a dose was late, so a
 * send that failed because the radio was busy has to come back rather than disappear.
 */
class SmsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = PillCheckApp.graph(applicationContext)
        return runCatching {
            if (graph.alerts.flush()) Result.success() else Result.retry()
        }.getOrElse { Result.retry() }
    }

    companion object {
        private const val NAME = "pillcheck-sms"

        fun retrySoon(context: Context) {
            val request = OneTimeWorkRequestBuilder<SmsWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
