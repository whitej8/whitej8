package com.pillcheck

import android.app.Application
import android.content.Context
import com.pillcheck.di.AppGraph
import com.pillcheck.work.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PillCheckApp : Application() {

    lateinit var graph: AppGraph
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.notifications.ensureChannels()
        SyncWorker.enqueuePeriodic(this)
        scope.launch {
            // A phone killed by its battery manager loses its alarms; rebuilding them on every
            // cold start is cheap insurance on top of BOOT_COMPLETED.
            runCatching { graph.coordinator.rescheduleAll() }
            runCatching { graph.doseLog.purgeOldPhotos() }
            runCatching { graph.homes.purgeExpired() }
        }
    }

    companion object {
        fun graph(context: Context): AppGraph =
            (context.applicationContext as PillCheckApp).graph
    }
}
