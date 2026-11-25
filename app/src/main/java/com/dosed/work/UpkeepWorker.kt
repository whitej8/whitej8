package com.dosed.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dosed.DosedApp
import java.util.concurrent.TimeUnit

/**
 * The quiet work: retrying texts that would not send, and deleting override photos once their
 * retention is up.
 *
 * It also ticks the coordinator, because a schedule can change while the phone is asleep and an
 * alarm that was never rearmed is a dose that never sounds.
 */
class UpkeepWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = DosedApp.from(applicationContext)
        runCatching { app.caregiver.send() }
        runCatching { app.exporter.deleteOldOverridePhotos() }
        runCatching { app.coordinator.tick() }
        return Result.success()
    }

    companion object {
        private const val NAME = "dosed-upkeep"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpkeepWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
