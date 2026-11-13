package com.pillcheck.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.Role
import java.time.Duration
import java.time.Instant

/**
 * The safety net, not the mechanism. Late alerts come from exact alarms; this just flushes
 * queued dose events, refreshes the watcher's cache, re-arms alarms a battery manager may have
 * dropped, and expires old photos and trip homes.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = PillCheckApp.graph(applicationContext)
        return runCatching {
            when (graph.settings.currentRole()) {
                Role.PATIENT -> {
                    graph.doseLog.syncPending()
                    graph.schedule.publishSchedule()
                }
                Role.WATCHER -> {
                    graph.coordinator.pullWatcherUpdates(Instant.now().minus(Duration.ofDays(2)))
                }
                Role.UNSET -> Unit
            }
            graph.coordinator.rescheduleAll()
            graph.doseLog.purgeOldPhotos()
            graph.homes.purgeExpired()
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        private const val PERIODIC_NAME = "pillcheck-sync"
        private const val ONE_SHOT_NAME = "pillcheck-sync-now"

        fun enqueuePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofMinutes(30))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** After a dose is logged with no signal, so it goes out the moment there is some. */
        fun syncNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_SHOT_NAME,
                androidx.work.ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
