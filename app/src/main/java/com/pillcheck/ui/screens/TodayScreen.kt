package com.pillcheck.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.AlarmState
import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.Medication
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PermissionBanners
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.StatusLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("h:mm a")

private data class TodayRow(
    val slot: DoseSlot,
    val scheduledAt: Instant,
    val event: DoseEvent?,
    val state: AlarmState?,
) {
    val closed: Boolean get() = event != null
    val status: DoseStatus? get() = event?.status
}

/**
 * Their home screen. One job: put the next dose one tap away.
 */
@Composable
fun TodayScreen(
    onTakeDose: (eventId: String?) -> Unit,
    onFill: () -> Unit,
    onOpenPrescription: () -> Unit,
    onOpenMeds: (medId: String?) -> Unit,
    onOpenOrganizer: () -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }

    // They may open the app a minute before a dose's early window does, so tick rather than
    // making their reopen it.
    val now by produceState(initialValue = Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(20_000)
        }
    }

    val settings by produceState(initialValue = AppSettings()) {
        graph.settings.settings.collect { value = it }
    }

    val rows by produceState(initialValue = emptyList<TodayRow>(), key1 = today) {
        combine(
            graph.prescription.observeSlots(),
            graph.doseLog.observeDay(today, zone),
            graph.alarmStates.observeOpen(),
        ) { slots, events, states ->
            slots.mapNotNull { slot ->
                val at = DoseTimeline.occurrenceOn(slot, today, zone) ?: return@mapNotNull null
                val id = DoseEvent.idFor(slot.id, at)
                TodayRow(
                    slot = slot,
                    scheduledAt = at,
                    event = events.firstOrNull { it.id == id },
                    state = states.firstOrNull { it.eventId == id },
                )
            }.sortedBy { it.scheduledAt }
        }.collect { value = it }
    }

    val allSlots = rows.map { it.slot }
    val next = rows.firstOrNull { row ->
        !row.closed &&
            now.isBefore(DoseTimeline.missedCutoffAt(allSlots, row.scheduledAt, zone, settings))
    }

    val fillDue by produceState(initialValue = false, key1 = today) {
        value = graph.organizer.fillDue(today)
    }
    val refills by produceState(
        initialValue = emptyList<com.pillcheck.data.repo.MedicationRepository.RefillDue>(),
        key1 = today,
    ) {
        val types = graph.medications.byId().mapValues { it.value.type }
        val daily = graph.prescription.dailyUnitsByMed { medId ->
            types[medId] ?: com.pillcheck.domain.MedicineType.PILL
        }
        value = graph.medications.refillsDue(daily, today)
    }

    val recipientCount by produceState(initialValue = 0) {
        graph.sms.observeRecipients().collect { value = it.size }
    }
    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }
    val lapsed = meds.filter { it.lapsedOn(today) }
    var menuOpen by remember { mutableStateOf(false) }
    val exactAlarms = remember(now) { graph.alarms.canScheduleExact }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Today",
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.Menu, contentDescription = "Menu")
                }
                // Everything the app can do, by name, from the screen they land on. The row
                // of short words along the bottom was shorter to read and needed guessing at:
                // "Box" and "Places" are only obvious once you already know what they open.
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Medicines") },
                        onClick = { menuOpen = false; onOpenMeds(null) },
                    )
                    // Each medicine is its own link: editing one is a tap from here rather
                    // than a list to find it in.
                    meds.forEach { med ->
                        DropdownMenuItem(
                            text = { Text("   ${med.display}") },
                            onClick = { menuOpen = false; onOpenMeds(med.id) },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Dose times") },
                        onClick = { menuOpen = false; onOpenPrescription() },
                    )
                    DropdownMenuItem(
                        text = { Text("Pill organizer") },
                        onClick = { menuOpen = false; onOpenOrganizer() },
                    )
                    DropdownMenuItem(
                        text = { Text("Home and travel") },
                        onClick = { menuOpen = false; onOpenPlaces() },
                    )
                    DropdownMenuItem(
                        text = { Text("Dose history") },
                        onClick = { menuOpen = false; onOpenHistory() },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        onClick = { menuOpen = false; onOpenSettings() },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // Anything revoked since setup that would stop a dose being noticed.
        PermissionBanners(
            hasRecipients = recipientCount > 0,
            exactAlarms = exactAlarms,
            fullScreenAlarmWanted = settings.fullScreenAlarm,
        )

        if (fillDue) {
            SectionCard("Time to refill your pill organizer") {
                Caption("Every fill is checked before it counts.")
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Fill now", onClick = onFill)
            }
            Spacer(Modifier.height(12.dp))
        }

        // A reminder that stops on its own is indistinguishable from a reminder that broke, so
        // the day a course ends is said out loud rather than merely obeyed.
        lapsed.forEach { med ->
            SectionCard("${med.display} has run out") {
                Caption(
                    "Its prescription ended, so it has left every dose and stopped being " +
                        "reminded about. Open it to say it has been renewed.",
                )
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Open ${med.name}", onClick = { onOpenMeds(med.id) })
            }
            Spacer(Modifier.height(12.dp))
        }

        refills.forEach { due ->
            SectionCard("Time for a pharmacy refill") {
                Caption("${due.medication.display} — ${due.daysLeft} days left")
            }
            Spacer(Modifier.height(12.dp))
        }

        if (next != null) {
            val canClear = DoseTimeline.canClearEarly(
                slots = allSlots,
                scheduledAt = next.scheduledAt,
                zone = zone,
                settings = settings,
                now = now,
            )
            SectionCard {
                Text(
                    "${TIME.format(next.scheduledAt.atZone(zone))} · " +
                        "${next.slot.pillCount} pills",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(4.dp))
                Caption(
                    when {
                        next.state?.waitingForHome == true -> "Held until you get home"
                        canClear -> "Ready — photograph this dose to clear it"
                        else -> {
                            val opensAt = DoseTimeline.earlyWindowOpensAt(
                                allSlots, next.scheduledAt, zone, settings,
                            )
                            "Opens at ${TIME.format(opensAt.atZone(zone))}"
                        }
                    },
                )
                Spacer(Modifier.height(16.dp))
                PrimaryAction(
                    text = "Take now",
                    enabled = canClear,
                    onClick = { onTakeDose(DoseEvent.idFor(next.slot.id, next.scheduledAt)) },
                )
            }
        } else if (rows.isEmpty()) {
            SectionCard("No dose times yet") {
                Caption("Add the times medicines are taken, and what goes in each one.")
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Set up the prescription", onClick = onOpenPrescription)
            }
        } else {
            SectionCard("Nothing open") {
                Caption("Every dose on today's prescription has been logged or closed.")
            }
        }

        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(rows, key = { it.slot.id + it.scheduledAt.toEpochMilli() }) { row ->
                val takenAt = row.event?.firstTakenAt
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !row.closed) {
                            onTakeDose(DoseEvent.idFor(row.slot.id, row.scheduledAt))
                        }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            TIME.format(row.scheduledAt.atZone(zone)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        StatusLine(
                            status = row.status,
                            detail = when {
                                takenAt != null -> "logged ${TIME.format(takenAt.atZone(zone))}"
                                row.state?.waitingForHome == true -> "waiting until home"
                                else -> "${row.slot.pillCount} pills"
                            },
                        )
                    }
                }
                HorizontalDivider()
            }
        }

    }
}
