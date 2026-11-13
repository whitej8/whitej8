package com.pillcheck.di

import android.content.Context
import com.pillcheck.alarm.AlarmScheduler
import com.pillcheck.alarm.DoseCoordinator
import com.pillcheck.data.PhotoStore
import com.pillcheck.data.local.PillCheckDatabase
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.repo.AlarmStateRepository
import com.pillcheck.data.repo.DoseLogRepository
import com.pillcheck.data.repo.MedicationRepository
import com.pillcheck.data.repo.OrganizerRepository
import com.pillcheck.data.repo.PlacesRepository
import com.pillcheck.data.repo.PrescriptionRepository
import com.pillcheck.data.repo.SignatureRepository
import com.pillcheck.export.LogExporter
import com.pillcheck.home.GeofenceManager
import com.pillcheck.home.HomePresence
import com.pillcheck.home.TravelMode
import com.pillcheck.notify.Notifications
import com.pillcheck.sms.AlertDispatcher
import com.pillcheck.sms.SmsRepository
import com.pillcheck.sms.SmsSender
import com.pillcheck.update.UpdateChecker
import com.pillcheck.update.UpdateInstaller
import com.pillcheck.vision.VerificationPipeline

/**
 * Hand-rolled dependency graph. Deliberate: alarm receivers, a foreground service and a worker
 * all need the same singletons from outside any activity, and lazy fields on the Application are
 * less machinery than a framework for an app this size.
 */
class AppGraph(private val context: Context) {

    val database: PillCheckDatabase by lazy { PillCheckDatabase.build(context) }

    val settings: SettingsStore by lazy { SettingsStore(context) }

    val photos: PhotoStore by lazy { PhotoStore(context) }

    val medications: MedicationRepository by lazy {
        MedicationRepository(database.medicationDao())
    }

    val prescription: PrescriptionRepository by lazy {
        PrescriptionRepository(database.scheduleDao(), database.organizerDao())
    }

    val doseLog: DoseLogRepository by lazy { DoseLogRepository(database.doseLogDao()) }

    val alarmStates: AlarmStateRepository by lazy {
        AlarmStateRepository(database.alarmStateDao())
    }

    val signatures: SignatureRepository by lazy {
        SignatureRepository(database.doseSignatureDao())
    }

    val places: PlacesRepository by lazy { PlacesRepository(database.placeDao()) }

    val organizer: OrganizerRepository by lazy { OrganizerRepository(database.organizerDao()) }

    val sms: SmsRepository by lazy { SmsRepository(database.smsDao()) }

    val smsSender: SmsSender by lazy { SmsSender(context) }

    val alerts: AlertDispatcher by lazy { AlertDispatcher(context, sms, smsSender) }

    val presence: HomePresence by lazy { HomePresence(context, places) }

    val geofences: GeofenceManager by lazy { GeofenceManager(context, places) }

    val travel: TravelMode by lazy { TravelMode(context, places, settings, geofences) }

    val alarms: AlarmScheduler by lazy { AlarmScheduler(context) }

    val notifications: Notifications by lazy { Notifications(context) }

    val vision: VerificationPipeline by lazy { VerificationPipeline(context, medications) }

    val exporter: LogExporter by lazy { LogExporter(context) }

    val updates: UpdateChecker by lazy { UpdateChecker(context, settings) }

    val installer: UpdateInstaller by lazy { UpdateInstaller(context) }

    val coordinator: DoseCoordinator by lazy {
        DoseCoordinator(
            context = context,
            prescription = prescription,
            log = doseLog,
            alarmStates = alarmStates,
            medications = medications,
            signatures = signatures,
            organizer = organizer,
            settings = settings,
            alarms = alarms,
            notifications = notifications,
            presence = presence,
            alerts = alerts,
        )
    }
}
