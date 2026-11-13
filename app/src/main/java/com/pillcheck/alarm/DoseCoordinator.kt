package com.pillcheck.alarm

import android.content.Context
import android.util.Log
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.remote.Relay
import com.pillcheck.data.repo.DoseLogRepository
import com.pillcheck.data.repo.ScheduleRepository
import com.pillcheck.data.repo.summarizeMismatch
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.OverrideReason
import com.pillcheck.domain.PillMatchDetail
import com.pillcheck.domain.Role
import com.pillcheck.home.HomeMonitorService
import com.pillcheck.home.HomePresence
import com.pillcheck.notify.Notifications
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Everything that happens around a dose, in one place: alarms firing, notification buttons,
 * arriving home, a photo clearing the dose, and the watcher phone deciding a dose is late.
 *
 * The invariant the whole design rests on: **only a pill photo clears a dose.** Delay and Take
 * at home move when the alarm next sounds; they never close it.
 */
class DoseCoordinator(
    private val context: Context,
    private val schedule: ScheduleRepository,
    private val log: DoseLogRepository,
    private val settings: SettingsStore,
    private val alarms: AlarmScheduler,
    private val notifications: Notifications,
    private val presence: HomePresence,
    private val relay: Relay,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {

    // ------------------------------------------------------------------ scheduling

    /**
     * Rebuild every alarm from the schedule. Called on boot, time change, timezone change, app
     * update, after any schedule edit, and from the periodic sync worker as a safety net.
     */
    suspend fun rescheduleAll(now: Instant = Instant.now()) {
        val role = settings.currentRole()
        val current = settings.currentSettings()
        val slots = schedule.slots()
        val zoneId = zone()

        when (role) {
            Role.PATIENT -> {
                closeOutStaleDoses(now)
                for (slot in slots) {
                    val next = DoseTimeline.nextOccurrence(slot, now, zoneId) ?: continue
                    val eventId = DoseEvent.idFor(slot.id, next)
                    alarms.scheduleDoseDue(eventId, slot.id, next, next)
                }
                // Re-arm doses that are already open, so a reboot mid-dose does not lose the
                // repeating reminder.
                for (event in log.openEvents()) {
                    val slot = event.slotId?.let { schedule.slot(it) } ?: continue
                    val scheduledAt = event.scheduledAt ?: continue
                    when (event.status) {
                        DoseStatus.WAITING_FOR_HOME -> {
                            val deadline = event.hardDeadlineAt
                                ?: DoseTimeline.hardDeadlineAt(slot, scheduledAt)
                            if (deadline.isAfter(now)) {
                                alarms.scheduleHardDeadline(event.id, slot.id, scheduledAt, deadline)
                                notifications.showWaitingForHome(event.id, slot.label, deadline, zoneId)
                                HomeMonitorService.start(context)
                            } else {
                                onHardDeadline(event.id, now)
                            }
                        }
                        else -> {
                            val delay = DoseTimeline.alertDelay(slot, current)
                            val at = event.nextAlarmAt?.takeIf { it.isAfter(now) }
                                ?: DoseTimeline.nextRepeatAfter(scheduledAt, delay, now)
                            log.markDelayed(event.id, at)
                            alarms.scheduleDoseDue(event.id, slot.id, scheduledAt, at)
                        }
                    }
                }
            }

            Role.WATCHER -> {
                for (slot in slots) {
                    val delay = DoseTimeline.alertDelay(slot, current)
                    // Both the dose that is currently open and the next one, so a reboot just
                    // before T+delay still alerts.
                    val candidates = listOfNotNull(
                        DoseTimeline.previousOccurrence(slot, now, zoneId),
                        DoseTimeline.nextOccurrence(slot, now, zoneId),
                    )
                    for (scheduledAt in candidates) {
                        val alertAt = DoseTimeline.watcherAlertAt(scheduledAt, delay)
                        if (alertAt.isBefore(now)) continue
                        alarms.scheduleWatcherCheck(
                            DoseEvent.idFor(slot.id, scheduledAt),
                            slot.id,
                            scheduledAt,
                            alertAt,
                        )
                    }
                }
            }

            Role.UNSET -> Unit
        }
    }

    /** A dose that ran past its hard deadline and was never cleared closes as Missed. */
    private suspend fun closeOutStaleDoses(now: Instant) {
        val current = settings.currentSettings()
        for (event in log.openEvents()) {
            val slot = event.slotId?.let { schedule.slot(it) } ?: continue
            val scheduledAt = event.scheduledAt ?: continue
            val delay = DoseTimeline.alertDelay(slot, current)
            val giveUpAt = DoseTimeline.hardDeadlineAt(slot, scheduledAt).plus(delay)
            if (now.isAfter(giveUpAt) && event.status == DoseStatus.PENDING) {
                log.markMissed(event.id, now)
                alarms.cancelDose(event.id)
                notifications.cancelDoseReminder(event.id)
            }
        }
    }

    // ------------------------------------------------------------------ patient alarms

    /** T, and every alert delay after it until a photo clears the dose. */
    suspend fun onDoseDue(eventId: String, slotId: String, scheduledAt: Instant, now: Instant = Instant.now()) {
        val slot = schedule.slot(slotId) ?: return
        val current = settings.currentSettings()
        val delay = DoseTimeline.alertDelay(slot, current)

        // Keep the chain alive: schedule this slot's next occurrence as soon as this one fires.
        DoseTimeline.nextOccurrence(slot, now.plusSeconds(60), zone())?.let { next ->
            alarms.scheduleDoseDue(DoseEvent.idFor(slot.id, next), slot.id, next, next)
        }
        closeOutStaleDoses(now)

        val event = log.ensurePending(slot, scheduledAt, delay, now)
        if (event.status.isCleared) {
            alarms.cancelDose(eventId)
            notifications.cancelDoseReminder(eventId)
            return
        }

        if (event.status == DoseStatus.WAITING_FOR_HOME) {
            val deadline = event.hardDeadlineAt ?: DoseTimeline.hardDeadlineAt(slot, scheduledAt)
            if (deadline.isAfter(now)) {
                alarms.scheduleHardDeadline(eventId, slotId, scheduledAt, deadline)
                notifications.showWaitingForHome(eventId, slot.label, deadline, zone())
                return
            }
        }

        notifications.showDoseReminder(
            eventId = eventId,
            slotLabel = slot.label,
            pillCount = slot.pillCount,
            scheduledAt = scheduledAt,
            awayFromHome = presence.isAwayFromHome(),
            fullScreen = current.fullScreenAlarm,
        )

        val nextAlarm = now.plus(delay)
        log.markDelayed(eventId, nextAlarm)
        alarms.scheduleDoseDue(eventId, slotId, scheduledAt, nextAlarm)
    }

    /** "Delay": quiet for one alert delay, then it sounds again. Repeatable. */
    suspend fun onDelay(eventId: String, now: Instant = Instant.now()) {
        val event = log.event(eventId) ?: return
        if (event.status.isCleared) return
        val slot = event.slotId?.let { schedule.slot(it) } ?: return
        val delay = DoseTimeline.alertDelay(slot, settings.currentSettings())
        val nextAlarm = now.plus(delay)
        log.markDelayed(eventId, nextAlarm)
        alarms.scheduleDoseDue(eventId, slot.id, event.scheduledAt ?: now, nextAlarm)
        notifications.showDoseReminder(
            eventId = eventId,
            slotLabel = slot.label,
            pillCount = slot.pillCount,
            scheduledAt = event.scheduledAt ?: now,
            awayFromHome = presence.isAwayFromHome(),
            fullScreen = false,
            silent = true,
        )
    }

    /**
     * "Take at home": holds the alarm until she gets home, with a hard deadline so it cannot
     * hold forever. The watcher's alert moves to arrival + delay, or the deadline.
     */
    suspend fun onTakeAtHome(eventId: String, now: Instant = Instant.now()) {
        val event = log.event(eventId) ?: return
        if (event.status.isCleared) return
        val slot = event.slotId?.let { schedule.slot(it) } ?: return
        val scheduledAt = event.scheduledAt ?: now
        val deadline = DoseTimeline.hardDeadlineAt(slot, scheduledAt)
        log.markWaitingForHome(eventId, deadline)
        alarms.scheduleHardDeadline(eventId, slot.id, scheduledAt, deadline)
        notifications.showWaitingForHome(eventId, slot.label, deadline, zone())
        HomeMonitorService.start(context)
    }

    /** Wi-Fi, geofence or the manual "I'm home" button. */
    suspend fun onHomeArrival(now: Instant = Instant.now()) {
        val waiting = log.openEvents().filter { it.status == DoseStatus.WAITING_FOR_HOME }
        if (waiting.isEmpty()) {
            HomeMonitorService.stop(context)
            return
        }
        val current = settings.currentSettings()
        for (event in waiting) {
            val slot = event.slotId?.let { schedule.slot(it) } ?: continue
            val scheduledAt = event.scheduledAt ?: now
            log.markHomeArrival(event.id, now, now)
            notifications.showDoseReminder(
                eventId = event.id,
                slotLabel = slot.label,
                pillCount = slot.pillCount,
                scheduledAt = scheduledAt,
                awayFromHome = false,
                fullScreen = current.fullScreenAlarm,
            )
            val delay = DoseTimeline.alertDelay(slot, current)
            alarms.scheduleDoseDue(event.id, slot.id, scheduledAt, now.plus(delay))
        }
        HomeMonitorService.stop(context)
    }

    /** She never got home. The reminder sounds anyway and the dose stays open. */
    suspend fun onHardDeadline(eventId: String, now: Instant = Instant.now()) {
        val event = log.event(eventId) ?: return
        if (event.status.isCleared) return
        val slot = event.slotId?.let { schedule.slot(it) } ?: return
        val current = settings.currentSettings()
        val scheduledAt = event.scheduledAt ?: now
        log.markHomeArrival(event.id, event.homeArrivalAt ?: now, now)
        notifications.showDoseReminder(
            eventId = eventId,
            slotLabel = slot.label,
            pillCount = slot.pillCount,
            scheduledAt = scheduledAt,
            awayFromHome = false,
            fullScreen = current.fullScreenAlarm,
        )
        val delay = DoseTimeline.alertDelay(slot, current)
        alarms.scheduleDoseDue(eventId, slot.id, scheduledAt, now.plus(delay))
        HomeMonitorService.stop(context)
    }

    // ------------------------------------------------------------------ clearing a dose

    /**
     * A photo cleared the dose. This is the only path that closes one.
     *
     * @return the logged event, so the Result screen can show what went into the log.
     */
    suspend fun clearWithPhoto(
        eventId: String,
        status: DoseStatus,
        photoUri: String?,
        matchDetail: List<PillMatchDetail>,
        reason: OverrideReason? = null,
        reasonNote: String? = null,
        now: Instant = Instant.now(),
    ): DoseEvent? {
        val cleared = log.logCleared(
            eventId = eventId,
            status = status,
            photoUri = photoUri,
            matchDetail = matchDetail,
            reason = reason,
            reasonNote = reasonNote,
            now = now,
        ) ?: return null
        alarms.cancelDose(eventId)
        notifications.cancelDoseReminder(eventId)
        HomeMonitorService.stopIfIdle(context, log.openEvents())

        // An Override or Unverified dose alerts her phone too, so she sees what the watcher
        // was told.
        if (status.alertsWatcher) {
            val slot = cleared.slotId?.let { schedule.slot(it) }
            val summary = summarizeMismatch(matchDetail) ?: "could not be verified"
            notifications.showFollowUp(
                eventId = eventId,
                title = "${slot?.label ?: "Dose"} logged as ${status.name.lowercase()}",
                text = buildString {
                    append(summary)
                    reason?.let { append(". Reason: ${it.label}") }
                },
            )
        }
        return cleared
    }

    // ------------------------------------------------------------------ watcher alarms

    /**
     * His phone's own T+delay timer. It checks the local cache, then Firestore once, and only
     * then alerts -- so a dead, off or offline patient phone still produces an alert.
     */
    suspend fun onWatcherCheck(
        eventId: String,
        slotId: String,
        scheduledAt: Instant,
        escalation: Boolean,
        now: Instant = Instant.now(),
    ) {
        val slot = schedule.slot(slotId) ?: return
        val current = settings.currentSettings()
        val delay = DoseTimeline.alertDelay(slot, current)

        // Keep his chain alive too.
        DoseTimeline.nextOccurrence(slot, now.plusSeconds(60), zone())?.let { next ->
            alarms.scheduleWatcherCheck(
                DoseEvent.idFor(slot.id, next),
                slot.id,
                next,
                DoseTimeline.watcherAlertAt(next, delay),
            )
        }

        var cached = log.event(eventId)
        var reachedRelay = false
        if (cached == null || !cached.status.isCleared) {
            reachedRelay = pullWatcherUpdates(scheduledAt.minus(Duration.ofHours(2)))
            cached = log.event(eventId)
        }

        if (cached?.status?.isCleared == true) {
            notifications.cancelLateAlert(eventId)
            return
        }

        if (cached?.status == DoseStatus.WAITING_FOR_HOME) {
            // Her location never leaves her phone; he gets status and a due time.
            val deadline = cached.hardDeadlineAt ?: DoseTimeline.hardDeadlineAt(slot, scheduledAt)
            val arrivalBased = cached.homeArrivalAt?.plus(delay)
            val nextCheck = listOfNotNull(arrivalBased, deadline).min()
            notifications.showStatus(
                key = eventId,
                title = "Waiting until home",
                text = "${slot.label} dose due by ${formatTime(nextCheck)}",
            )
            if (nextCheck.isAfter(now)) {
                alarms.scheduleWatcherCheck(eventId, slotId, scheduledAt, nextCheck)
                return
            }
        }

        notifications.showLateAlert(
            eventId = eventId,
            slotLabel = slot.label,
            scheduledAt = scheduledAt,
            late = DoseTimeline.lateness(scheduledAt, now),
            noConfirmationReceived = !reachedRelay && cached == null,
            zone = zone(),
        )

        if (!escalation && current.escalateSecondAlert) {
            alarms.scheduleWatcherCheck(
                eventId = eventId,
                slotId = slotId,
                scheduledAt = scheduledAt,
                at = DoseTimeline.watcherEscalationAt(scheduledAt, delay),
                escalation = true,
            )
        }
    }

    /**
     * Pull the relay into the local cache. Returns true if the relay answered at all, which is
     * what separates "late" from "no confirmation received".
     */
    suspend fun pullWatcherUpdates(since: Instant): Boolean {
        val householdId = settings.currentHouseholdId() ?: return false
        if (!relay.isConfigured) return false
        val documents = runCatching { relay.fetchEventsOnce(householdId, since.toEpochMilli()) }
            .onFailure { Log.w(TAG, "watcher pull failed", it) }
            .getOrNull() ?: return false
        documents.forEach { applyRelayEvent(it) }
        return true
    }

    /** Mirror one relayed event into the local log, and follow up if he was already alerted. */
    suspend fun applyRelayEvent(document: Map<String, Any?>) {
        val id = document["id"] as? String ?: return
        val statusName = document["status"] as? String ?: return
        val status = runCatching { DoseStatus.valueOf(statusName) }.getOrNull() ?: return
        val scheduledAt = (document["scheduledAt"] as? Number)?.toLong()
        val loggedAt = (document["loggedAt"] as? Number)?.toLong()
        val previous = log.event(id)

        log.applyMirroredEvent(
            DoseEvent(
                id = id,
                slotId = document["slotId"] as? String,
                scheduledAt = scheduledAt?.let(Instant::ofEpochMilli),
                status = status,
                loggedAt = loggedAt?.let(Instant::ofEpochMilli),
                serverTime = (document["serverTime"] as? Number)?.toLong()
                    ?.let(Instant::ofEpochMilli),
                deviceTime = (document["deviceTime"] as? Number)?.toLong()
                    ?.let(Instant::ofEpochMilli),
                hardDeadlineAt = (document["hardDeadlineAt"] as? Number)?.toLong()
                    ?.let(Instant::ofEpochMilli),
                homeArrivalAt = (document["homeArrivalAt"] as? Number)?.toLong()
                    ?.let(Instant::ofEpochMilli),
                reason = OverrideReason.fromName(document["reason"] as? String),
                reasonNote = document["reasonNote"] as? String,
            ),
        )

        if (settings.currentRole() != Role.WATCHER) return

        val lateMinutes = (document["lateMinutes"] as? Number)?.toLong() ?: 0L
        val summary = document["summary"] as? String

        if (status.isCleared && previous?.status?.isCleared != true) {
            notifications.cancelLateAlert(id)
            // Follow-up only when he was told about it: a late dose, an override, or an
            // unverified one.
            val delayMinutes = settings.currentSettings().alertDelayMinutes.toLong()
            when {
                status.alertsWatcher -> notifications.showFollowUp(
                    eventId = id,
                    title = "${formatTimeMillis(scheduledAt)} pills ${status.name.lowercase()}",
                    text = buildString {
                        summary?.let { append("$it. ") }
                        (document["reason"] as? String)?.let {
                            append("Reason: ${OverrideReason.fromName(it)?.label ?: it}")
                        }
                    }.trim().ifBlank { "Logged without a clean match." },
                )

                lateMinutes >= delayMinutes -> notifications.showFollowUp(
                    eventId = id,
                    title = "Taken late",
                    text = "${formatTimeMillis(scheduledAt)} dose logged at " +
                        formatTimeMillis(loggedAt),
                )
            }
        }
    }

    suspend fun applyRelaySlots(slots: List<DoseSlot>) {
        schedule.applyMirroredSlots(slots)
        rescheduleAll()
    }

    /** Repost the ongoing reminder: Android 14+ lets it be swiped away, we put it straight back. */
    suspend fun onRepostRequested(eventId: String, now: Instant = Instant.now()) {
        val event = log.event(eventId) ?: return
        if (event.status.isCleared) return
        val slot = event.slotId?.let { schedule.slot(it) } ?: return
        if (event.status == DoseStatus.WAITING_FOR_HOME) {
            notifications.showWaitingForHome(
                eventId,
                slot.label,
                event.hardDeadlineAt ?: DoseTimeline.hardDeadlineAt(slot, event.scheduledAt ?: now),
                zone(),
            )
            return
        }
        notifications.showDoseReminder(
            eventId = eventId,
            slotLabel = slot.label,
            pillCount = slot.pillCount,
            scheduledAt = event.scheduledAt ?: now,
            awayFromHome = presence.isAwayFromHome(),
            fullScreen = false,
            silent = true,
        )
    }

    private fun formatTime(instant: Instant): String =
        java.time.format.DateTimeFormatter.ofPattern("h:mm a").format(instant.atZone(zone()))

    private fun formatTimeMillis(millis: Long?): String =
        millis?.let { formatTime(Instant.ofEpochMilli(it)) } ?: "the"

    private companion object {
        const val TAG = "DoseCoordinator"
    }
}
