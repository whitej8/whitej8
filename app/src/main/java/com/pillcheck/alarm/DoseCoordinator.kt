package com.pillcheck.alarm

import android.content.Context
import android.util.Log
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.repo.AlarmStateRepository
import com.pillcheck.data.repo.DoseLogRepository
import com.pillcheck.data.repo.MedicationRepository
import com.pillcheck.data.repo.OrganizerRepository
import com.pillcheck.data.repo.PrescriptionRepository
import com.pillcheck.data.repo.SignatureRepository
import com.pillcheck.domain.AlarmState
import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseLine
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.ExpectedDose
import com.pillcheck.domain.MedicineType
import com.pillcheck.home.HomeMonitorService
import com.pillcheck.home.HomePresence
import com.pillcheck.notify.Notifications
import com.pillcheck.sms.AlertComposer
import com.pillcheck.sms.AlertDispatcher
import com.pillcheck.vision.CheckMessages
import com.pillcheck.vision.PillMatcher
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Everything that happens around a dose: the alarm firing, the three buttons, arriving home, a
 * photo clearing it, the missed cutoff, and every text that goes out.
 *
 * Two rules the whole thing rests on:
 *  - **a matching photo is the only way to clear a dose.** Delay and Take at home move when the
 *    alarm next sounds; neither closes it. The sole exception is a missing-only result they
 *    explicitly logs as a partial dose.
 *  - **the alarm always stops.** At the missed cutoff the dose closes as Missed, so a dose that
 *    can no longer be cleared cannot keep sounding through the night.
 */
class DoseCoordinator(
    private val context: Context,
    private val prescription: PrescriptionRepository,
    private val log: DoseLogRepository,
    private val alarmStates: AlarmStateRepository,
    private val medications: MedicationRepository,
    private val signatures: SignatureRepository,
    private val organizer: OrganizerRepository,
    private val settings: SettingsStore,
    private val alarms: AlarmScheduler,
    private val notifications: Notifications,
    private val presence: HomePresence,
    private val alerts: AlertDispatcher,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {

    // ------------------------------------------------------------------ scheduling

    /**
     * Rebuild every alarm from the prescription. Called on boot, clock change, timezone change,
     * app update, after any prescription edit, and from the maintenance worker as a safety net.
     */
    suspend fun rescheduleAll(now: Instant = Instant.now()) {
        val slots = prescription.slots()
        val current = settings.current()
        val zoneId = zone()

        closeOutOverdue(now)

        for (slot in slots) {
            val next = DoseTimeline.nextOccurrence(slot, now, zoneId) ?: continue
            // A dose time whose every medicine is a finished course has nothing left to
            // alarm about. It is skipped rather than deleted, so renewing one of them brings
            // the dose back without the schedule having to be rebuilt by hand.
            if (!stillPrescribed(slot, next)) {
                alarms.cancelDose(DoseEvent.idFor(slot.id, next))
                continue
            }
            alarms.scheduleDoseDue(DoseEvent.idFor(slot.id, next), slot.id, next, next)
        }

        // Re-arm doses already in flight, so a reboot mid-dose does not lose the repeat.
        for (state in alarmStates.open()) {
            val slot = prescription.slot(state.slotId)
            if (slot == null) {
                alarmStates.clear(state.eventId)
                continue
            }
            alarms.scheduleMissedCutoff(
                state.eventId,
                slot.id,
                state.scheduledAt,
                state.missedCutoffAt,
            )
            if (state.waitingForHome) {
                notifications.showWaitingForHome(state.eventId, slot.name, state.missedCutoffAt, zoneId)
                HomeMonitorService.start(context)
                continue
            }
            val delay = current.alertDelay
            val at = state.nextAlarmAt?.takeIf { it.isAfter(now) }
                ?: DoseTimeline.nextRepeatAfter(state.scheduledAt, delay, now, state.missedCutoffAt)
            if (at == null) {
                closeAsMissed(slot, state, now)
            } else {
                alarmStates.put(state.copy(nextAlarmAt = at))
                alarms.scheduleDoseDue(state.eventId, slot.id, state.scheduledAt, at)
            }
        }

        scheduleDailyReminders(slots, current, now)
    }

    /** The refill pop-ups land a set time before the first dose of the day. */
    private suspend fun scheduleDailyReminders(
        slots: List<DoseSlot>,
        current: AppSettings,
        now: Instant,
    ) {
        val zoneId = zone()
        val today = LocalDate.now(zoneId)
        for (date in listOf(today, today.plusDays(1))) {
            val first = DoseTimeline.firstDoseOf(slots, date, zoneId) ?: continue
            val at = first.minus(Duration.ofMinutes(current.refillReminderLeadMinutes.toLong()))
            if (at.isAfter(now)) {
                alarms.scheduleDailyReminders(at)
                return
            }
        }
    }

    /** A dose whose cutoff has passed while the phone was off closes as Missed on wake-up. */
    private suspend fun closeOutOverdue(now: Instant) {
        for (state in alarmStates.open()) {
            if (now.isBefore(state.missedCutoffAt)) continue
            val slot = prescription.slot(state.slotId) ?: continue
            closeAsMissed(slot, state, now)
        }
    }

    // ------------------------------------------------------------------ the alarm

    /** T, and every alert delay after it until a matching photo or the missed cutoff. */
    suspend fun onDoseDue(
        eventId: String,
        slotId: String,
        scheduledAt: Instant,
        now: Instant = Instant.now(),
    ) {
        val slot = prescription.slot(slotId) ?: return
        val slots = prescription.slots()
        val current = settings.current()
        val zoneId = zone()

        // Keep the chain alive: schedule this dose time's next occurrence as soon as it fires.
        DoseTimeline.nextOccurrence(slot, now.plusSeconds(60), zoneId)?.let { next ->
            alarms.scheduleDoseDue(DoseEvent.idFor(slot.id, next), slot.id, next, next)
        }
        closeOutOverdue(now)

        if (log.event(eventId) != null) {
            alarms.cancelDose(eventId)
            notifications.cancelDoseAlarm(eventId)
            alarmStates.clear(eventId)
            return
        }

        // Nothing in this dose is still prescribed. Alarming would ask for a photograph of
        // pills that are no longer in the house, and no correct photograph could clear it.
        // The next occurrence was armed above, so a renewed prescription resumes by itself.
        if (!stillPrescribed(slot, scheduledAt)) {
            alarms.cancelDose(eventId)
            notifications.cancelDoseAlarm(eventId)
            alarmStates.clear(eventId)
            return
        }

        val cutoff = DoseTimeline.missedCutoffAt(slots, scheduledAt, zoneId, current)
        val state = alarmStates.ensure(
            eventId = eventId,
            slotId = slotId,
            scheduledAt = scheduledAt,
            missedCutoffAt = cutoff,
            nextAlarmAt = now,
        )
        alarms.scheduleMissedCutoff(eventId, slotId, scheduledAt, cutoff)

        if (!now.isBefore(cutoff)) {
            closeAsMissed(slot, state, now)
            return
        }

        if (state.waitingForHome) {
            notifications.showWaitingForHome(eventId, slot.name, cutoff, zoneId)
            return
        }

        val expectation = expectationFor(slot, scheduledAt)
        notifications.showDoseAlarm(
            eventId = eventId,
            doseName = slot.name,
            pillCount = expectation.totalCount,
            scheduledAt = scheduledAt,
            awayFromHome = presence.isAwayFromHome(),
            fullScreen = current.fullScreenAlarm,
        )

        // The late text goes out the first time the alarm repeats, which is T+delay -- or
        // arrival+delay for a dose that was held until they got home.
        val lateFrom = state.homeArrivalAt ?: scheduledAt
        val lateDueAt = lateFrom.plus(current.alertDelay)
        var updated = state
        if (!state.lateTextSent && !now.isBefore(lateDueAt)) {
            alerts.send(
                AlertComposer.doseLate(
                    scheduledAt = scheduledAt,
                    late = DoseTimeline.lateness(lateFrom, now),
                    zone = zoneId,
                ),
            )
            updated = updated.copy(lateTextSent = true)
        }

        val nextAlarm = DoseTimeline.nextRepeatAfter(scheduledAt, current.alertDelay, now, cutoff)
        alarmStates.put(updated.copy(nextAlarmAt = nextAlarm))
        if (nextAlarm != null) {
            alarms.scheduleDoseDue(eventId, slotId, scheduledAt, nextAlarm)
        }

        // "Shows again at each dose that day" for an unverified organizer fill.
        maybeShowFillReminder(LocalDate.now(zoneId))
    }

    /** Quiet for one alert delay, then it sounds again. Repeatable until the cutoff. */
    suspend fun onDelay(eventId: String, now: Instant = Instant.now()) {
        val state = alarmStates.get(eventId) ?: return
        val slot = prescription.slot(state.slotId) ?: return
        val current = settings.current()
        val at = now.plus(SNOOZE).takeIf { it.isBefore(state.missedCutoffAt) }
        if (at == null) {
            closeAsMissed(slot, state, now)
            return
        }
        alarmStates.put(state.copy(delays = state.delays + 1, nextAlarmAt = at))
        alarms.scheduleDoseDue(eventId, slot.id, state.scheduledAt, at)
        val expectation = expectationFor(slot, state.scheduledAt)
        notifications.showDoseAlarm(
            eventId = eventId,
            doseName = slot.name,
            pillCount = expectation.totalCount,
            scheduledAt = state.scheduledAt,
            awayFromHome = presence.isAwayFromHome(),
            fullScreen = false,
            silent = true,
        )
    }

    /**
     * Holds the alarm until they get home. The late text moves to arrival + delay; the missed
     * cutoff still applies, so this cannot hold a dose open forever.
     */
    suspend fun onTakeAtHome(eventId: String, now: Instant = Instant.now()) {
        val state = alarmStates.get(eventId) ?: return
        val slot = prescription.slot(state.slotId) ?: return
        alarmStates.put(state.copy(waitingForHome = true, nextAlarmAt = null))
        alarms.cancelRepeat(eventId)
        alarms.scheduleMissedCutoff(eventId, slot.id, state.scheduledAt, state.missedCutoffAt)
        notifications.showWaitingForHome(eventId, slot.name, state.missedCutoffAt, zone())
        HomeMonitorService.start(context)
    }

    /**
     * Wi-Fi or the geofence says the phone is home again.
     *
     * The dose is scheduled rather than shown, [ARRIVAL_GRACE] from now, so the ordinary
     * dose-due path posts it a few minutes after the door shuts instead of on the doorstep.
     */
    suspend fun onHomeArrival(now: Instant = Instant.now()) {
        val waiting = alarmStates.waitingForHome()
        if (waiting.isEmpty()) {
            HomeMonitorService.stop(context)
            return
        }
        for (state in waiting) {
            val slot = prescription.slot(state.slotId) ?: continue
            if (!now.isBefore(state.missedCutoffAt)) {
                closeAsMissed(slot, state, now)
                continue
            }
            // Past the cutoff the grace would swallow the reminder entirely, so it fires now.
            val at = now.plus(ARRIVAL_GRACE)
                .takeIf { it.isBefore(state.missedCutoffAt) }
                ?: now
            alarmStates.put(
                state.copy(
                    waitingForHome = false,
                    homeArrivalAt = now,
                    nextAlarmAt = at,
                ),
            )
            alarms.scheduleDoseDue(state.eventId, slot.id, state.scheduledAt, at)
        }
        HomeMonitorService.stop(context)
    }

    /** The alarm stops here. The dose closes as Missed and the SMS list is told. */
    suspend fun onMissedCutoff(eventId: String, now: Instant = Instant.now()) {
        val state = alarmStates.get(eventId) ?: return
        val slot = prescription.slot(state.slotId) ?: return
        closeAsMissed(slot, state, now)
    }

    private suspend fun closeAsMissed(slot: DoseSlot, state: AlarmState, now: Instant) {
        val expectation = expectationFor(slot, state.scheduledAt)
        // Only this dose's own medicines are logged here. Anything it inherited from an earlier
        // missed dose stays on that dose's row.
        val lines = expectation.lines
            .filter { it.carriedFrom == null }
            .map { DoseLine(medId = it.medId, prescribed = it.count, taken = 0) }
        log.closeMissed(slot, state.scheduledAt, lines, now)
        alarms.cancelDose(state.eventId)
        notifications.cancelDoseAlarm(state.eventId)
        alarmStates.clear(state.eventId)
        HomeMonitorService.stopIfIdle(context, alarmStates.waitingForHome())
        alerts.send(AlertComposer.doseMissed(state.scheduledAt, zone()))
    }

    // ------------------------------------------------------------------ clearing a dose

    /**
     * A matching photo. The only path that logs a dose as Taken.
     *
     * @param descriptor the whole-dose descriptor, folded into this dose time's signature
     */
    suspend fun onPhotoMatched(
        expectation: ExpectedDose.Expectation,
        descriptor: FloatArray?,
        now: Instant = Instant.now(),
    ): DoseEvent {
        val taken = expectation.lines.associate { it.medId to it.count }
        return closeWithPhoto(expectation, taken, descriptor, partial = false, now = now)
    }

    /**
     * "Log partial dose": everything found was correct, something was missing, and they chose to
     * log it. The one case where a dose closes without a complete match.
     */
    suspend fun onLogPartial(
        expectation: ExpectedDose.Expectation,
        comparison: PillMatcher.Comparison,
        now: Instant = Instant.now(),
    ): DoseEvent = closeWithPhoto(
        expectation = expectation,
        taken = comparison.takenCounts,
        descriptor = null,
        partial = true,
        now = now,
    )

    /**
     * Cleared by hand after a check that would not pass.
     *
     * A photo is still required to get here -- this is only offered once one has been taken and
     * refused -- but a dose that was actually swallowed must not become a missed dose because
     * the counter was the same colour as the tablets. Rejecting a correct dose is the expensive
     * mistake for a reminder, so there is a way out, and the log records that nothing matched.
     */
    suspend fun onSelfCleared(
        expectation: ExpectedDose.Expectation,
        now: Instant = Instant.now(),
    ): DoseEvent = closeWithPhoto(
        expectation = expectation,
        taken = expectation.asDoseItems().associate { it.medId to it.count },
        descriptor = null,
        partial = false,
        now = now,
    )

    private suspend fun closeWithPhoto(
        expectation: ExpectedDose.Expectation,
        taken: Map<String, Int>,
        descriptor: FloatArray?,
        partial: Boolean,
        now: Instant,
    ): DoseEvent {
        val slot = expectation.slot
        val eventId = DoseEvent.idFor(slot.id, expectation.scheduledAt)
        val state = alarmStates.get(eventId)
        val zoneId = zone()

        val distribution = ExpectedDose.distribute(expectation, taken, now)
        val event = log.close(slot, expectation.scheduledAt, distribution.own, now)

        // A carried-over medicine is credited to the dose it was missed on, with the time it was
        // actually taken -- that is where a doctor expects to find it.
        if (distribution.carried.isNotEmpty()) {
            expectation.carriedFromEvent?.let { missed ->
                log.creditCarriedOver(missed.id, distribution.carried)
            }
        }

        alarms.cancelDose(eventId)
        notifications.cancelDoseAlarm(eventId)
        alarmStates.clear(eventId)
        HomeMonitorService.stopIfIdle(context, alarmStates.waitingForHome())

        if (!partial && descriptor != null) {
            runCatching { signatures.fold(slot.id, descriptor) }
                .onFailure { Log.w(TAG, "signature update failed", it) }
        }

        decrementCounts(slot, taken)

        if (partial) {
            val expectedCounts = expectation.lines.associate { it.medId to it.count }
            alerts.send(
                AlertComposer.partialDose(
                    scheduledAt = expectation.scheduledAt,
                    notTaken = CheckMessages.notTakenList(
                        expectedCounts = expectedCounts,
                        takenCounts = taken,
                        namesById = expectation.lines.associate { it.medId to it.name },
                    ),
                    zone = zoneId,
                ),
            )
        }
        // The two alert types are independent and each can be switched off per recipient, so a
        // partial logged after the late text legitimately produces both.
        if (state?.lateTextSent == true) {
            alerts.send(AlertComposer.takenLate(expectation.scheduledAt, now, zoneId))
        }
        return event
    }

    /**
     * Pills leave the bottle at a verified organizer fill, so a dose whose compartment is in the
     * organizer must not also decrement -- that would count every pill twice.
     */
    private suspend fun decrementCounts(slot: DoseSlot, taken: Map<String, Int>) {
        val layout = organizer.current()
        val managedByOrganizer = layout?.enabled == true &&
            layout.compartments.any { it.slotId == slot.id }
        if (managedByOrganizer) return
        taken.forEach { (medId, count) ->
            if (count > 0) medications.decrementCount(medId, count)
        }
    }

    /**
     * Two wrong-medicine photos in a row on one dose. Image quality and missing medicines do not
     * count: this is for extra, wrong or unknown pills.
     */
    suspend fun onWrongMedicinePhoto(
        expectation: ExpectedDose.Expectation,
        comparison: PillMatcher.Comparison,
        now: Instant = Instant.now(),
    ) {
        val eventId = DoseEvent.idFor(expectation.slot.id, expectation.scheduledAt)
        val state = alarmStates.get(eventId) ?: return
        val count = state.wrongPhotoCount + 1
        alarmStates.put(state.copy(wrongPhotoCount = count))
        if (count != WRONG_PHOTO_TEXT_AT) return

        val saw = comparison.tallies
            .filter { it.verdict == PillMatcher.Verdict.WRONG }
            .mapNotNull { it.medId }
            .mapNotNull { medications.medication(it)?.display }
        val unknown = comparison.tallies.any { it.verdict == PillMatcher.Verdict.UNKNOWN }
        alerts.send(
            AlertComposer.wrongTwice(
                scheduledAt = expectation.scheduledAt,
                expected = expectation.lines.map { it.name },
                saw = if (saw.isEmpty() && unknown) listOf("an unknown pill") else saw,
                zone = zone(),
            ),
            now,
        )
    }

    /**
     * Android 14+ lets an ongoing notification be swiped away. Put it straight back: a matching
     * photo is the only thing that clears a dose.
     */
    suspend fun onRepostRequested(eventId: String, now: Instant = Instant.now()) {
        val state = alarmStates.get(eventId) ?: return
        val slot = prescription.slot(state.slotId) ?: return
        if (state.waitingForHome) {
            notifications.showWaitingForHome(eventId, slot.name, state.missedCutoffAt, zone())
            return
        }
        val expectation = expectationFor(slot, state.scheduledAt)
        notifications.showDoseAlarm(
            eventId = eventId,
            doseName = slot.name,
            pillCount = expectation.totalCount,
            scheduledAt = state.scheduledAt,
            awayFromHome = presence.isAwayFromHome(),
            fullScreen = false,
            silent = true,
        )
    }

    // ------------------------------------------------------------------ expectations

    /**
     * Whether any medicine in [slot] is still a live prescription on [at]'s date.
     *
     * A course that has run out stops being part of its dose (see [ExpectedDose.compute]), and
     * a dose with nothing left in it must stop alarming rather than becoming an alarm that
     * cannot be cleared.
     */
    private suspend fun stillPrescribed(slot: DoseSlot, at: Instant): Boolean {
        if (slot.items.isEmpty()) return false
        val on = at.atZone(zone()).toLocalDate()
        val meds = medications.byId()
        return slot.items.any { meds[it.medId]?.activeOn(on) == true }
    }

    /** What the camera should see for this dose, including anything carried over. */
    suspend fun expectationFor(slot: DoseSlot, scheduledAt: Instant): ExpectedDose.Expectation {
        val previous = log.mostRecentBefore(scheduledAt)
        return ExpectedDose.compute(
            slot = slot,
            scheduledAt = scheduledAt,
            medications = medications.byId(),
            previousEvent = previous,
            zone = zone(),
        )
    }

    /** The dose a photo taken now belongs to, or null if nothing is open. */
    suspend fun openDose(now: Instant = Instant.now()): Pair<DoseSlot, Instant>? =
        DoseTimeline.doseForPhoto(
            slots = prescription.slots(),
            now = now,
            zone = zone(),
            settings = settings.current(),
            closedIds = log.closedIds(),
        )

    // ------------------------------------------------------------------ daily reminders

    /**
     * Fires a set time before the first dose of the day: the pharmacy refill pop-up and text,
     * and the organizer fill reminder.
     */
    suspend fun onDailyReminders(now: Instant = Instant.now()) {
        val zoneId = zone()
        val today = LocalDate.now(zoneId)
        maybeShowFillReminder(today)
        checkPharmacyRefills(today)
        scheduleDailyReminders(prescription.slots(), settings.current(), now)
    }

    suspend fun checkPharmacyRefills(today: LocalDate) {
        val types = medications.byId().mapValues { it.value.type }
        val daily = prescription.dailyUnitsByMed { medId ->
            types[medId] ?: MedicineType.PILL
        }
        for (due in medications.refillsDue(daily, today)) {
            notifications.showPharmacyRefill(due.medication.display, due.daysLeft)
            alerts.send(AlertComposer.pharmacyRefill(due.medication.display, due.daysLeft))
            medications.markRefillPrompted(due.medication.id, today)
        }
    }

    /** No text for this one: the box is theirs to fill, and the SMS list cannot help. */
    suspend fun maybeShowFillReminder(today: LocalDate) {
        if (!organizer.fillDue(today) && !organizer.earlyNoticeDue(today)) return
        notifications.showFillReminder(organizer.earlyNoticeDue(today) && !organizer.fillDue(today))
        organizer.markReminded(today)
    }

    /** A fresh setup -- cleared data or a reinstall -- tells the SMS list once. */
    suspend fun announceResetIfFresh() {
        if (!settings.markResetTextSent()) return
        alerts.send(AlertComposer.appReset())
    }

    private companion object {
        const val TAG = "DoseCoordinator"
        const val WRONG_PHOTO_TEXT_AT = 2

        /**
         * The snooze the alarm offers, kept separate from the configured alert delay: pressing
         * it should put the alarm off, not move when the SMS list is told the dose is late.
         *
         * Ten minutes is also near the floor of what the phone will honour -- Android throttles
         * exact alarms in Doze to roughly one per app every nine minutes -- so a shorter snooze
         * would be a number the app could not keep.
         */
        val SNOOZE: Duration = Duration.ofMinutes(10)

        /**
         * How long after getting home the held dose waits before it asks.
         *
         * Arriving home is bags, coat and the door, and an alarm in that moment is one more
         * thing to put down and forget about -- which is the exact failure this feature exists
         * to prevent.
         */
        val ARRIVAL_GRACE: Duration = Duration.ofMinutes(5)
    }
}
