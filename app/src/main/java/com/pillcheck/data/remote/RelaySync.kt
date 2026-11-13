package com.pillcheck.data.remote

import android.util.Log
import com.pillcheck.alarm.DoseCoordinator
import com.pillcheck.data.local.DayMask
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.repo.HouseholdRepository
import com.pillcheck.data.repo.ScheduleRepository
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Role
import com.pillcheck.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/**
 * Live mirror, attached while the app is in the foreground. Everything it does is also done by
 * the sync worker and by the watcher's own alarm, so losing it only costs immediacy.
 */
class RelaySync(
    private val relay: Relay,
    private val settings: SettingsStore,
    private val schedule: ScheduleRepository,
    private val household: HouseholdRepository,
    private val coordinator: DoseCoordinator,
    private val notifications: Notifications,
) {

    private var jobs = mutableListOf<Job>()

    fun start(scope: CoroutineScope) {
        stop()
        if (!relay.isConfigured) return
        jobs += scope.launch {
            val householdId = settings.currentHouseholdId() ?: return@launch
            val role = settings.currentRole()
            val since = Instant.now().minus(Duration.ofDays(7)).toEpochMilli()

            if (role == Role.WATCHER) {
                launch {
                    relay.observeSlots(householdId).collectLatest { documents ->
                        runCatching { coordinator.applyRelaySlots(documents.mapNotNull(::toSlot)) }
                            .onFailure { Log.w(TAG, "slot mirror failed", it) }
                    }
                }
                launch {
                    relay.observeEvents(householdId, since).collectLatest { documents ->
                        documents.forEach { document ->
                            runCatching { coordinator.applyRelayEvent(document) }
                                .onFailure { Log.w(TAG, "event mirror failed", it) }
                        }
                    }
                }
                launch {
                    relay.observeScheduleChanges(householdId, since).collectLatest { documents ->
                        documents.forEach { document ->
                            val description = document["description"] as? String ?: return@forEach
                            val changedAt = (document["changedAt"] as? Number)?.toLong()
                                ?: return@forEach
                            schedule.applyMirroredChange(
                                id = "$changedAt-${description.hashCode()}",
                                description = description,
                                changedAt = changedAt,
                            )
                        }
                    }
                }
            }

            launch {
                relay.observeHousehold(householdId).collectLatest { document ->
                    if (document == null) return@collectLatest
                    val watcherUid = document["watcherUid"] as? String
                    val unpairedAt = (document["unpairedAt"] as? Number)?.toLong()
                    household.applyMirroredHousehold(
                        patientUid = document["patientUid"] as? String,
                        watcherUid = watcherUid,
                        pairedAt = (document["pairedAt"] as? Number)?.toLong(),
                        unpairedAt = unpairedAt,
                    )
                    @Suppress("UNCHECKED_CAST")
                    val mirrored = document["settings"] as? Map<String, Any?>
                    if (mirrored != null && role == Role.WATCHER) {
                        settings.applyMirroredSettings(
                            alertDelayMinutes = (mirrored["alertDelayMinutes"] as? Number)?.toInt(),
                            shareMedNames = mirrored["shareMedNames"] as? Boolean,
                            escalate = mirrored["escalateSecondAlert"] as? Boolean,
                        )
                        coordinator.rescheduleAll()
                    }
                    // She unpaired: say so, so silence is never read as missed doses.
                    if (role == Role.WATCHER && (unpairedAt != null || watcherUid == null)) {
                        notifications.showStatus(
                            key = "unpaired",
                            title = "No longer paired",
                            text = "This phone has stopped receiving her dose alerts.",
                        )
                    }
                }
            }
        }
    }

    fun stop() {
        jobs.forEach(Job::cancel)
        jobs.clear()
    }

    private fun toSlot(document: Map<String, Any?>): DoseSlot? {
        val id = document["id"] as? String ?: return null
        val minuteOfDay = (document["minuteOfDay"] as? Number)?.toInt() ?: return null
        val pillCount = (document["pillCount"] as? Number)?.toInt() ?: 0
        @Suppress("UNCHECKED_CAST")
        val meds = document["meds"] as? List<Map<String, Any?>>
        // Without shared med names the watcher still needs the pill count, so it is carried as a
        // single anonymous item.
        val items = meds?.mapIndexed { index, med ->
            DoseItem(
                medId = "mirror-$id-$index",
                qty = (med["qty"] as? Number)?.toInt() ?: 1,
            )
        } ?: listOf(DoseItem(medId = "mirror-$id", qty = pillCount))
        return DoseSlot(
            id = id,
            label = document["label"] as? String ?: "",
            timeOfDay = LocalTime.ofSecondOfDay(minuteOfDay * 60L),
            daysOfWeek = DayMask.decode(
                (document["daysOfWeekMask"] as? Number)?.toInt() ?: DayMask.ALL,
            ),
            items = items,
            earlyWindowMinutes = (document["earlyWindowMinutes"] as? Number)?.toInt() ?: 60,
            alertDelayOverrideMinutes =
            (document["alertDelayOverrideMinutes"] as? Number)?.toInt(),
            hardDeadlineMinutes = (document["hardDeadlineMinutes"] as? Number)?.toInt() ?: 240,
            active = document["active"] as? Boolean ?: true,
        )
    }

    private companion object {
        const val TAG = "RelaySync"
    }
}
