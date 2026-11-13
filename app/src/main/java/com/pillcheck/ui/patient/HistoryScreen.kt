package com.pillcheck.ui.patient

import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.data.repo.summarizeMismatch
import com.pillcheck.domain.DoseEvent
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.StatusLine
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM")
private val CLOCK = DateTimeFormatter.ofPattern("h:mm a")

/** Dose log by day. On the watcher phone this is the same list, read-only. */
@Composable
fun HistoryScreen(readOnly: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val zone = remember { ZoneId.systemDefault() }

    val events by produceState(initialValue = emptyList<DoseEvent>()) {
        graph.doseLog.observeHistory(days = 60, zone = zone).collect { value = it }
    }
    val changes by produceState(initialValue = emptyList<com.pillcheck.data.local.ScheduleChangeEntity>()) {
        graph.schedule.observeChanges().collect { value = it }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("History", style = MaterialTheme.typography.headlineLarge)
        if (readOnly) Caption("Read-only.")
        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            val grouped = events.groupBy { event ->
                (event.scheduledAt ?: event.loggedAt)?.atZone(zone)?.toLocalDate()
            }
            grouped.forEach { (date, dayEvents) ->
                item(key = "header-$date") {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        date?.let(DAY::format) ?: "Undated",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                items(dayEvents, key = { it.id }) { event ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Text(
                            buildString {
                                append(
                                    event.scheduledAt?.atZone(zone)?.let(CLOCK::format)
                                        ?: "as needed",
                                )
                                event.loggedAt?.let {
                                    append("  →  ${CLOCK.format(it.atZone(zone))}")
                                }
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        StatusLine(
                            status = event.status,
                            detail = summarizeMismatch(event.matchDetail),
                        )
                        event.reason?.let { Caption("Reason: ${it.label}") }
                        event.reasonNote?.takeIf { it.isNotBlank() }?.let { Caption(it) }
                        if (!readOnly && event.photoUri != null) {
                            Caption("Photo kept on this phone")
                        }
                    }
                    HorizontalDivider()
                }
            }

            if (changes.isNotEmpty()) {
                item(key = "changes-header") {
                    Spacer(Modifier.height(24.dp))
                    Text("Schedule changes", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                }
                items(changes, key = { it.id }) { change ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(change.description, style = MaterialTheme.typography.bodyMedium)
                        Caption(
                            DAY.format(
                                java.time.Instant.ofEpochMilli(change.changedAt).atZone(zone),
                            ),
                        )
                    }
                    HorizontalDivider()
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}
