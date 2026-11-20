package com.pillcheck

import android.app.Application
import android.content.Context
import com.pillcheck.di.AppGraph
import com.pillcheck.work.MaintenanceWorker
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
        MaintenanceWorker.enqueue(this)
        scope.launch {
            // The chosen alarm sound lives in DataStore, which cannot be read on the main
            // thread, so the channels are created twice: once above with the phone's own alarm
            // sound so nothing can ever post to a channel that does not exist, and again here
            // with the chosen one.
            runCatching {
                val current = graph.settings.current()
                graph.notifications.ensureChannels(
                    alarmSoundUri = current.alarmSoundUri,
                    serial = current.alarmChannelSerial,
                )
            }
            // A phone killed by its battery manager loses its alarms, so rebuilding them on
            // every cold start is cheap insurance on top of BOOT_COMPLETED.
            runCatching { graph.coordinator.rescheduleAll() }
            runCatching { graph.alerts.flush() }
        }
    }

    companion object {
        fun graph(context: Context): AppGraph = (context.applicationContext as PillCheckApp).graph
    }
}
