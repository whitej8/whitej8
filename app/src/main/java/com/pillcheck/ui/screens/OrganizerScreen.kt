package com.pillcheck.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Organizer
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("EEE d MMM")

/**
 * The pill organizer: how many days, which dose each compartment holds, when to remind them, and
 * how far through the box has been verified.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrganizerScreen(onFillNow: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }

    val organizer by produceState<Organizer?>(initialValue = null) {
        graph.organizer.observe().collect { value = it }
    }
    val slots by produceState(initialValue = emptyList<DoseSlot>()) {
        graph.prescription.observeSlots().collect { value = it }
    }
    var message by remember { mutableStateOf<String?>(null) }

    val current = organizer ?: Organizer(enabled = false)
    val recheck by produceState(initialValue = emptyList<Organizer.Compartment>(), key1 = organizer) {
        value = graph.organizer.compartmentsNeedingRecheck()
    }

    fun update(block: (Organizer) -> Organizer) {
        scope.launch { graph.organizer.save(block(current)) }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Pill organizer", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        SectionCard("Use an organizer") {
            SettingToggle(
                title = "I fill a pill organizer",
                subtitle = "Adds a fill reminder and checks every fill before it counts.",
                checked = current.enabled,
                onCheckedChange = { enabled ->
                    scope.launch {
                        val layout = if (enabled && current.compartments.isEmpty()) {
                            graph.organizer.defaultLayout(current.days, slots)
                        } else {
                            current.copy(enabled = enabled)
                        }
                        graph.organizer.save(layout)
                    }
                },
            )
        }

        if (!current.enabled) {
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
            return@Column
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Layout") {
            Text("${current.days} days", style = MaterialTheme.typography.titleLarge)
            Slider(
                value = current.days.toFloat(),
                onValueChange = { raw ->
                    update { it.copy(days = raw.toInt().coerceIn(1, 31)) }
                },
                valueRange = 1f..31f,
            )
            Caption(
                "${current.slotsPerDay} compartments per day, mapped to " +
                    slots.sortedBy { it.timeOfDay }
                        .joinToString(", ") { DoseSlot.TIME_FORMAT.format(it.timeOfDay) }
                        .ifBlank { "no dose times yet" },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    scope.launch {
                        graph.organizer.save(
                            graph.organizer.defaultLayout(current.days, slots)
                                .copy(
                                    reminderLeadMinutes = current.reminderLeadMinutes,
                                    earlyNoticeDays = current.earlyNoticeDays,
                                    refillDate = current.refillDate,
                                    verifiedThrough = current.verifiedThrough,
                                ),
                        )
                        message = "Compartments remapped to the current dose times."
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Remap compartments to dose times") }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Refill day") {
            Caption(
                current.refillDate?.let { "Next refill ${DATE.format(it)}" }
                    ?: "Set after the first verified fill.",
            )
            Caption(
                current.verifiedThrough?.let { "Verified through ${DATE.format(it)}" }
                    ?: "No verified fill yet.",
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Remind ${current.reminderLeadMinutes} min before the first dose",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = current.reminderLeadMinutes.toFloat(),
                onValueChange = { raw ->
                    update { it.copy(reminderLeadMinutes = (raw.toInt() / 15) * 15) }
                },
                valueRange = 0f..240f,
            )
            Spacer(Modifier.height(8.dp))
            Text("Early notice", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0..Organizer.MAX_EARLY_NOTICE_DAYS).forEach { daysAhead ->
                    FilterChip(
                        selected = current.earlyNoticeDays == daysAhead,
                        onClick = { update { it.copy(earlyNoticeDays = daysAhead) } },
                        label = { Text(if (daysAhead == 0) "None" else "${daysAhead}d") },
                    )
                }
            }
        }

        if (recheck.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            SectionCard("Re-check needed") {
                Caption(
                    "The prescription changed after this box was filled, so " +
                        "${recheck.size} compartment(s) no longer match. Re-check those days.",
                )
            }
        }

        message?.let {
            Spacer(Modifier.height(12.dp))
            SectionCard { Caption(it) }
        }

        Spacer(Modifier.height(16.dp))
        PrimaryAction("Fill now", onClick = onFillNow)
        Spacer(Modifier.height(8.dp))
        Caption("Fills are checked but never appear in the doctor log.")
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        Spacer(Modifier.height(24.dp))
    }
}
