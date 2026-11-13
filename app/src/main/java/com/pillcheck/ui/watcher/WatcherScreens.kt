package com.pillcheck.ui.watcher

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.Household
import com.pillcheck.domain.HouseholdSettings
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import com.pillcheck.ui.common.StatusLine
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("h:mm a")

private data class WatcherRow(
    val slot: DoseSlot,
    val scheduledAt: Instant,
    val event: DoseEvent?,
) {
    val status: DoseStatus get() = event?.status ?: DoseStatus.PENDING
}

/**
 * His phone. Mirrored schedule, live status, nothing editable.
 *
 * The schedule shown here is the one his own alarms run off: it does not wait for her phone to
 * report anything, which is the whole point.
 */
@Composable
fun WatcherTodayScreen(onOpenHistory: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val scope = rememberCoroutineScope()

    val rows by produceState(initialValue = emptyList<WatcherRow>(), key1 = today) {
        combine(
            graph.schedule.observeSlots(),
            graph.doseLog.observeDay(today, zone),
        ) { slots, events ->
            slots.mapNotNull { slot ->
                val at = DoseTimeline.occurrenceOn(slot, today, zone) ?: return@mapNotNull null
                WatcherRow(slot, at, events.firstOrNull { it.id == DoseEvent.idFor(slot.id, at) })
            }.sortedBy { it.scheduledAt }
        }.collect { value = it }
    }
    val household by produceState<Household?>(initialValue = null) {
        graph.household.observe().collect { value = it }
    }
    val settings by produceState(initialValue = HouseholdSettings()) {
        graph.settings.settings.collect { value = it }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Today", style = MaterialTheme.typography.headlineLarge)
        Caption("Alert delay ${settings.alertDelayMinutes} min · set on her phone")
        Spacer(Modifier.height(12.dp))

        if (household?.isPaired != true) {
            SectionCard("Not paired") {
                Caption(
                    "This phone is not receiving her dose alerts. Silence here does not mean " +
                        "doses were taken.",
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        if (rows.isEmpty()) {
            SectionCard("No schedule yet") {
                Caption("Waiting for her phone to send the dose times.")
            }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(rows, key = { it.slot.id + it.scheduledAt.toEpochMilli() }) { row ->
                val loggedAt = row.event?.loggedAt
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                    Text(
                        buildString {
                            append(TIME.format(row.scheduledAt.atZone(zone)))
                            if (row.slot.label.isNotBlank()) append(" · ${row.slot.label}")
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    StatusLine(
                        status = row.status,
                        detail = when {
                            loggedAt != null -> "logged ${TIME.format(loggedAt.atZone(zone))}"

                            row.status == DoseStatus.WAITING_FOR_HOME ->
                                row.event?.hardDeadlineAt?.let {
                                    "due by ${TIME.format(it.atZone(zone))}"
                                }

                            else -> "${row.slot.pillCount} pills"
                        },
                    )
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                scope.launch {
                    graph.coordinator.pullWatcherUpdates(
                        Instant.now().minus(java.time.Duration.ofDays(2)),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Refresh") }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = onOpenHistory) { Text("History") }
            TextButton(onClick = onOpenSettings) { Text("Settings") }
        }
    }
}

/** His settings are about this phone only: sound, DND bypass, pairing. */
@Composable
fun WatcherSettingsScreen(onBack: () -> Unit, onRepair: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

    val soundEnabled by produceState(initialValue = true) {
        graph.settings.alertSoundEnabled.collect { value = it }
    }
    val household by produceState<Household?>(initialValue = null) {
        graph.household.observe().collect { value = it }
    }
    val settings by produceState(initialValue = HouseholdSettings()) {
        graph.settings.settings.collect { value = it }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        SectionCard("Alerts on this phone") {
            SettingToggle(
                title = "Sound",
                subtitle = "Late alerts make a sound as well as appearing.",
                checked = soundEnabled,
                onCheckedChange = { scope.launch { graph.settings.setAlertSound(it) } },
            )
            Spacer(Modifier.height(8.dp))
            Caption(
                "Do Not Disturb bypass is this phone's own setting: open Android's notification " +
                    "settings for Pill Check and allow the Late alerts channel through.",
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Timing") {
            Caption(
                "Alert delay is ${settings.alertDelayMinutes} minutes, set on her phone. This " +
                    "phone runs its own timer off that number, so it alerts even if her phone " +
                    "is dead, off or offline.",
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Pairing") {
            Caption(
                if (household?.isPaired == true) "Paired." else "Not paired — no alerts.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRepair, modifier = Modifier.fillMaxWidth()) {
                Text("Scan a new code")
            }
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}
