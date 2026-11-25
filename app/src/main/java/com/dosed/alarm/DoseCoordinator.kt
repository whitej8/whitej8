package com.dosed.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.dosed.DosedApp
import com.dosed.data.db.entities.AlarmStateEntity
import com.dosed.data.db.entities.DoseEventEntity
import com.dosed.data.db.entities.DoseLineEntity
import com.dosed.domain.DoseSchedule
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.ExpectedDose
import java.time.Instant
import java.time.ZoneId

/**
 * What happens at every moment that matters: a dose opening, sounding again, or closing.
 *
 * **The alarm always stops.** At the missed cutoff a dose closes as Missed and the caregiver is
 * told, whatever else has failed. A dose that can no longer be cleared cannot sound all night,
 * and that holds no matter what else is broken (SPEC.md section 2).
 *
 * One alarm is scheduled at a time, for the next thing that has to happen, and everything is
 * recomputed when it fires. Nothing can drift out of step with a schedule that changed while the
 * phone was asleep.
 */
class DoseCoordinator(private val app: DosedApp) {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    suspend fun tick(now: Instant = Instant.now()) {
        val settings = app.settings.current()
        val slots = app.database.schedule().slotList().map {
            DoseSchedule.SlotSpec(it.id, it.minuteOfDay, it.daysOfWeek)
        }

        closePastDoses(now)

        if (slots.isEmpty()) {
            cancelWake()
            return
        }

        val occurrences = DoseSchedule.occurrences(slots, now, zone, settings.windows)
        val live = occurrences.filter { it.isLiveAt(now) }

        for (occurrence in live) {
            val event = openIfNeeded(occurrence)
            if (event.status != DoseStatus.OPEN) continue
            if (now >= occurrence.dueAt) soundFor(event, occurrence, settings.alarmSoundUri, settings.fullScreenAlarm)
        }

        scheduleNextWake(occurrences, live, now, settings.alertDelayMinutes)
    }

    /**
     * The cutoff closes a dose, and nothing else does. A capture already in flight is allowed to
     * finish, which is seconds; the dose screen merely being open is not a hold, because an
     * unbounded one would be this invariant with a hole in it (SPEC.md section 2).
     */
    private suspend fun closePastDoses(now: Instant) {
        val log = app.database.doseLog()
        for (event in log.openList()) {
            val state = log.alarmState(event.id) ?: continue
            if (now.toEpochMilli() < state.missedCutoffUtcMillis) continue

            log.close(
                id = event.id,
                status = DoseStatus.MISSED,
                closedUtcMillis = state.missedCutoffUtcMillis,
                clearedByHand = false,
                checkVerdict = null,
                photoPath = null,
            )
            log.deleteAlarmState(event.id)
            app.notifications.cancelDose(event.id)
            app.caregiver.doseMissed(event)
        }
    }

    /** A dose that is live has a row from the moment it opens, so it can be cleared early. */
    private suspend fun openIfNeeded(occurrence: DoseSchedule.Occurrence): DoseEventEntity {
        val log = app.database.doseLog()
        log.eventFor(occurrence.slotId, occurrence.dueAt.toEpochMilli())?.let { return it }

        val id = log.insertEvent(
            DoseEventEntity(
                slotId = occurrence.slotId,
                scheduledUtcMillis = occurrence.dueAt.toEpochMilli(),
            ),
        )
        log.putAlarmState(
            AlarmStateEntity(
                eventId = id,
                missedCutoffUtcMillis = occurrence.closesAt.toEpochMilli(),
                nextAlarmUtcMillis = occurrence.dueAt.toEpochMilli(),
            ),
        )
        writeExpectation(id, occurrence)
        return log.event(id)!!
    }

    /**
     * What the dose expects, written when it opens rather than read later: a prescription changed
     * tomorrow must not rewrite what yesterday's dose was supposed to be.
     */
    private suspend fun writeExpectation(eventId: Long, occurrence: DoseSchedule.Occurrence) {
        val expectation = app.doses.expectationFor(occurrence.slotId, occurrence.dueAt)
        app.database.doseLog().putLines(
            expectation.lines.map { line ->
                DoseLineEntity(
                    eventId = eventId,
                    medicationId = line.medicineId,
                    medicationName = line.name,
                    expectedCount = line.count,
                    requiresImage = line.requiresImage,
                )
            },
        )
    }

    private suspend fun soundFor(
        event: DoseEventEntity,
        occurrence: DoseSchedule.Occurrence,
        soundUri: String?,
        fullScreen: Boolean,
    ) {
        val state = app.database.doseLog().alarmState(event.id) ?: return
        val now = Instant.now()

        // Quiet until the delay is up, or until the phone gets home.
        state.nextAlarmUtcMillis?.let { if (now.toEpochMilli() < it) return }
        if (state.waitingForHome) return

        val expectation = app.doses.expectationFor(occurrence.slotId, occurrence.dueAt)
        if (expectation.isEmpty) return

        val slot = app.database.schedule().slot(occurrence.slotId) ?: return
        val pills = expectation.checkedCount
        val title = buildString {
            append(DoseTimeFormat.label(slot.minuteOfDay))
            append(", take ")
            append(if (pills == 1) "1 pill" else "$pills pills")
        }
        val contents = buildString {
            append(expectation.checked.joinToString(", ") { it.name })
            if (expectation.listed.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append("Also take: ")
                append(expectation.listed.joinToString(", ") { "${it.name} ${it.strength}".trim() })
            }
        }

        app.notifications.postDose(
            eventId = event.id,
            title = if (expectation.nothingToPhotograph) {
                "${DoseTimeFormat.label(slot.minuteOfDay)}, time for your dose"
            } else {
                title
            },
            contents = contents,
            soundUri = soundUri,
            awayFromHome = app.home.isAwayFromHome(),
            fullScreen = fullScreen,
        )
    }

    private suspend fun scheduleNextWake(
        occurrences: List<DoseSchedule.Occurrence>,
        live: List<DoseSchedule.Occurrence>,
        now: Instant,
        repeatMinutes: Int,
    ) {
        val log = app.database.doseLog()
        val candidates = mutableListOf<Instant>()

        occurrences.flatMap { listOf(it.opensAt, it.dueAt, it.closesAt) }
            .filter { it > now }
            .let(candidates::addAll)

        // A dose that is sounding wants its next repeat, anchored to the dose time.
        for (occurrence in live) {
            val event = log.eventFor(occurrence.slotId, occurrence.dueAt.toEpochMilli()) ?: continue
            if (event.status != DoseStatus.OPEN) continue
            val state = log.alarmState(event.id)
            val delayed = state?.nextAlarmUtcMillis?.let(Instant::ofEpochMilli)
            if (delayed != null && delayed > now) candidates += delayed
            DoseSchedule.nextRepeat(occurrence, now, repeatMinutes)?.let(candidates::add)
        }

        val next = candidates.filter { it > now }.minOrNull()
        if (next == null) cancelWake() else setWake(next)
    }

    private fun setWake(at: Instant) {
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        val intent = wakeIntent()
        // Exact, and allowed while idle: a dose time is the one thing that may not slip.
        if (manager.canScheduleExactAlarmsCompat()) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        } else {
            // Without the permission it is still better to fire late than never, and the
            // permission audit is what gets it granted.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        }
    }

    private fun cancelWake() {
        app.getSystemService(AlarmManager::class.java)?.cancel(wakeIntent())
    }

    private fun wakeIntent(): PendingIntent = PendingIntent.getBroadcast(
        app,
        WAKE_REQUEST,
        Intent(app, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun AlarmManager.canScheduleExactAlarmsCompat(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            canScheduleExactAlarms()
        } else {
            true
        }

    companion object {
        private const val WAKE_REQUEST = 1
    }
}

/** What a dose expects, from the database. */
class DoseExpectations(private val app: DosedApp) {

    suspend fun expectationFor(slotId: Long, dueAt: Instant): ExpectedDose {
        val items = app.database.schedule().itemList(slotId)
        val medicines = app.database.medicines().activeList().associateBy { it.id }
        val slot = app.database.schedule().slot(slotId)
        return ExpectedDose.compute(
            doseTime = com.dosed.domain.DoseTime(
                id = slotId,
                minuteOfDay = slot?.minuteOfDay ?: 0,
                contents = items.map { com.dosed.domain.DoseContent(it.medicationId, it.count) },
            ),
            dueAt = dueAt,
            zone = ZoneId.systemDefault(),
            medicines = medicines.mapValues { (_, entity) -> entity.toDomain() },
        )
    }
}

private fun com.dosed.data.db.entities.MedicationEntity.toDomain() = com.dosed.domain.Medicine(
    id = id,
    name = name,
    strength = strength,
    form = form,
    requiresImage = requiresImage,
    endsOn = validUntilEpochDay?.let(java.time.LocalDate::ofEpochDay),
    active = active,
)
