package com.pillcheck.ui.patient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.StatusLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("h:mm a")

data class TodayRow(
    val slot: DoseSlot,
    val scheduledAt: Instant,
    val event: DoseEvent?,
) {
    val status: DoseStatus get() = event?.status ?: DoseStatus.PENDING
    val cleared: Boolean get() = status.isCleared
}

/**
 * Her home screen. One job: make the next dose a single tap away. The design target is under 15
 * seconds per dose, and most of that budget belongs to the camera, not to navigation.
 */
@Composable
fun TodayScreen(
    onTakeDose: (eventId: String?) -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenMeds: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }

    val rows by produceState(initialValue = emptyList<TodayRow>(), key1 = today) {
        combine(
            graph.schedule.observeSlots(),
            graph.doseLog.observeDay(today, zone),
        ) { slots, events ->
            slots.mapNotNull { slot ->
                val at = DoseTimeline.occurrenceOn(slot, today, zone) ?: return@mapNotNull null
                TodayRow(
                    slot = slot,
                    scheduledAt = at,
                    event = events.firstOrNull { it.id == DoseEvent.idFor(slot.id, at) },
                )
            }.sortedBy { it.scheduledAt }
        }.collect { value = it }
    }

    // She may open the app a minute before the early window does. Tick so "Take dose" turns on
    // by itself instead of needing a reopen.
    val now by produceState(initialValue = Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(20_000)
        }
    }
    val next = rows.firstOrNull { !it.cleared && !it.scheduledAt.plus(Duration.ofHours(6)).isBefore(now) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Today", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        if (next != null) {
            SectionCard {
                Text(
                    "${TIME.format(next.scheduledAt.atZone(zone))} · ${next.slot.pillCount} pills",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (next.slot.label.isNotBlank()) Caption(next.slot.label)
                Spacer(Modifier.height(4.dp))
                val canClear = DoseTimeline.canClearEarly(next.slot, next.scheduledAt, now)
                Caption(
                    when {
                        next.status == DoseStatus.WAITING_FOR_HOME -> "Held until you get home"
                        canClear -> "Ready to take"
                        else -> "Opens ${next.slot.earlyWindowMinutes} minutes before"
                    },
                )
                Spacer(Modifier.height(16.dp))
                PrimaryAction(
                    text = "Take dose",
                    enabled = canClear,
                    onClick = { onTakeDose(DoseEvent.idFor(next.slot.id, next.scheduledAt)) },
                )
            }
        } else if (rows.isEmpty()) {
            SectionCard("No dose times yet") {
                Caption("Add the times she takes pills, and which pills go in each one.")
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Set up the schedule", onOpenSchedule)
            }
        } else {
            SectionCard("All done for today") {
                Caption("Every dose on today's schedule is logged.")
            }
        }

        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(rows, key = { it.slot.id + it.scheduledAt.toEpochMilli() }) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !row.cleared) {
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
                            detail = row.event?.loggedAt?.let {
                                "logged ${TIME.format(it.atZone(zone))}"
                            } ?: "${row.slot.pillCount} pills",
                        )
                    }
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { onTakeDose(null) }, modifier = Modifier.fillMaxWidth()) {
            Text("Log an as-needed med")
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TextButton(onClick = onOpenSchedule) { Text("Schedule") }
            TextButton(onClick = onOpenMeds) { Text("Meds") }
            TextButton(onClick = onOpenHistory) { Text("History") }
            TextButton(onClick = onOpenSettings) { Text("Settings") }
        }
    }
}
