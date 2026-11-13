package com.pillcheck.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pillcheck.PillCheckApp
import com.pillcheck.update.UpdateChecker
import java.time.Duration
import java.time.Instant

/**
 * The safety net, not the mechanism. The alarms do the work; this re-arms anything a battery
 * manager dropped, flushes the SMS outbox, trims sent texts and runs the weekly update check.
 */
class MaintenanceWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = PillCheckApp.graph(applicationContext)
        return runCatching {
            graph.coordinator.rescheduleAll()
            graph.alerts.flush()
            graph.sms.purgeSent(Instant.now().minus(Duration.ofDays(30)))
            when (val outcome = graph.updates.check()) {
                is UpdateChecker.Outcome.Available ->
                    graph.notifications.showUpdateAvailable(outcome.release.versionName)
                else -> Unit
            }
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        private const val NAME = "pillcheck-maintenance"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(Duration.ofHours(6))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
