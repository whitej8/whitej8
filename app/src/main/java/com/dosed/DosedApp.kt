package com.dosed

import android.app.Application
import android.content.Context
import com.dosed.alarm.DoseCoordinator
import com.dosed.alarm.DoseExpectations
import com.dosed.alarm.DoseNotifications
import com.dosed.data.CaregiverOutbox
import com.dosed.data.LogExporter
import com.dosed.data.MedicineRepository
import com.dosed.data.PhotoStore
import com.dosed.data.StockKeeper
import com.dosed.data.ScheduleRepository
import com.dosed.data.db.DosedDatabase
import com.dosed.data.settings.SettingsStore
import com.dosed.home.HomeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The dependency graph, hand rolled.
 *
 * Alarm receivers, a foreground service and a worker all need the same singletons from outside
 * any activity, and a few lazy fields on the Application do that with less machinery than a
 * framework (SPEC.md section 18). Each one is built on first use, so nothing is opened on a cold
 * start that a boot-time receiver does not actually need.
 *
 * Everything that is not Android reaches the rest of the app as plain Kotlin, because that is the
 * only layer verifiable without a phone.
 */
class DosedApp : Application() {

    val database: DosedDatabase by lazy { DosedDatabase.open(this) }

    val settings: SettingsStore by lazy { SettingsStore(this) }

    val medicines: MedicineRepository by lazy { MedicineRepository(database) }

    val schedule: ScheduleRepository by lazy { ScheduleRepository(database) }

    val photos: PhotoStore by lazy { PhotoStore(this) }

    val notifications: DoseNotifications by lazy { DoseNotifications(this) }

    val doses: DoseExpectations by lazy { DoseExpectations(this) }

    val coordinator: DoseCoordinator by lazy { DoseCoordinator(this) }

    val home: HomeState by lazy { HomeState(this) }

    val caregiver: CaregiverOutbox by lazy { CaregiverOutbox(this) }

    val stock: StockKeeper by lazy { StockKeeper(this) }

    val exporter: LogExporter by lazy { LogExporter(this) }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Alarms do not survive a reboot or an update, and a schedule changed while the phone was
        // asleep has to be picked up: opening the app is one of the moments that is certain.
        background.launch {
            runCatching { coordinator.tick() }
            runCatching { caregiver.send() }
            runCatching { com.dosed.work.UpkeepWorker.schedule(this@DosedApp) }
        }
    }

    companion object {
        /** From a receiver, a service or a worker, where there is no activity to ask. */
        fun from(context: Context): DosedApp = context.applicationContext as DosedApp
    }
}
