package com.dosed

import android.app.Application
import android.content.Context
import com.dosed.data.MedicineRepository
import com.dosed.data.PhotoStore
import com.dosed.data.ScheduleRepository
import com.dosed.data.db.DosedDatabase
import com.dosed.data.settings.SettingsStore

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

    companion object {
        /** From a receiver, a service or a worker, where there is no activity to ask. */
        fun from(context: Context): DosedApp = context.applicationContext as DosedApp
    }
}
