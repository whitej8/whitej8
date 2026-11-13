package com.pillcheck.di

import android.content.Context
import com.google.firebase.FirebaseApp
import com.pillcheck.BuildConfig
import com.pillcheck.alarm.AlarmScheduler
import com.pillcheck.alarm.DoseCoordinator
import com.pillcheck.data.PhotoStore
import com.pillcheck.data.local.PillCheckDatabase
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.remote.FirebaseRelay
import com.pillcheck.data.remote.NoOpRelay
import com.pillcheck.data.remote.Relay
import com.pillcheck.data.remote.RelaySync
import com.pillcheck.data.repo.DoseLogRepository
import com.pillcheck.data.repo.HomeRepository
import com.pillcheck.data.repo.HouseholdRepository
import com.pillcheck.data.repo.MedicationRepository
import com.pillcheck.data.repo.ScheduleRepository
import com.pillcheck.home.HomePresence
import com.pillcheck.home.TripHomeManager
import com.pillcheck.notify.Notifications
import com.pillcheck.vision.VerificationPipeline

/**
 * Hand-rolled dependency graph. Deliberate: alarm receivers, a foreground service and FCM all
 * need the same singletons from outside any activity, and lazy fields on the Application are
 * less machinery than a framework for an app this size.
 */
class AppGraph(private val context: Context) {

    val database: PillCheckDatabase by lazy { PillCheckDatabase.build(context) }

    val settings: SettingsStore by lazy { SettingsStore(context) }

    val photos: PhotoStore by lazy { PhotoStore(context) }

    /**
     * No google-services.json bundled -> [NoOpRelay], and everything local still works: her
     * reminders, her camera check, her log. Only the watcher phone's alerts need the relay.
     */
    val relay: Relay by lazy {
        if (BuildConfig.RELAY_CONFIGURED) {
            FirebaseRelay { FirebaseApp.initializeApp(context) ?: FirebaseApp.getInstance() }
        } else {
            NoOpRelay()
        }
    }

    val medications: MedicationRepository by lazy {
        MedicationRepository(database.medicationDao())
    }

    val schedule: ScheduleRepository by lazy {
        ScheduleRepository(database.scheduleDao(), medications, relay, settings)
    }

    val doseLog: DoseLogRepository by lazy {
        DoseLogRepository(database.doseEventDao(), relay, settings, medications)
    }

    val household: HouseholdRepository by lazy {
        HouseholdRepository(database.householdDao(), relay, settings)
    }

    val homes: HomeRepository by lazy { HomeRepository(database.homeDao(), settings) }

    val presence: HomePresence by lazy { HomePresence(context, homes) }

    val tripHomes: TripHomeManager by lazy { TripHomeManager(context, homes, settings) }

    val alarms: AlarmScheduler by lazy { AlarmScheduler(context) }

    val notifications: Notifications by lazy { Notifications(context) }

    val vision: VerificationPipeline by lazy { VerificationPipeline(context, medications) }

    val relaySync: RelaySync by lazy {
        RelaySync(relay, settings, schedule, household, coordinator, notifications)
    }

    val coordinator: DoseCoordinator by lazy {
        DoseCoordinator(
            context = context,
            schedule = schedule,
            log = doseLog,
            settings = settings,
            alarms = alarms,
            notifications = notifications,
            presence = presence,
            relay = relay,
        )
    }
}
