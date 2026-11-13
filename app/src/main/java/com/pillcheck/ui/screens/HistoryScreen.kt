package com.pillcheck.ui.screens

import android.content.Intent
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseEvent
import com.pillcheck.export.LogCsv
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.StatusLine
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM")
private val TIME = DateTimeFormatter.ofPattern("h:mm a")

/**
 * The doctor log, by day, with export. One row per medicine per dose; no images, delays or
 * locations, because none of those are in the log.
 */
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    var rangeDays by remember { mutableIntStateOf(30) }
    var message by remember { mutableStateOf<String?>(null) }

    val events by produceState(initialValue = emptyList<DoseEvent>()) {
        graph.doseLog.observeRecent().collect { value = it }
    }
    val names by produceState(initialValue = emptyMap<String, String>()) {
        value = graph.medications.namesById()
    }

    fun share(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share the log"))
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("History", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(12.dp))

        SectionCard("Export") {
            Caption("Last $rangeDays days. CSV for spreadsheets, PDF for a doctor visit.")
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf(7, 30, 90, 365).forEach { days ->
                    OutlinedButton(
                        onClick = { rangeDays = days },
                        modifier = Modifier.padding(end = 6.dp),
                    ) { Text(if (rangeDays == days) "✓ ${days}d" else "${days}d") }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val to = LocalDate.now(zone)
                            val from = to.minusDays(rangeDays.toLong())
                            val range = graph.doseLog.between(
                                from.atStartOfDay(zone).toInstant(),
                                to.plusDays(1).atStartOfDay(zone).toInstant(),
                            )
                            val file = graph.exporter.exportCsv(range, names, from, to, zone)
                            share(file, "text/csv")
                            message = "Exported ${LogCsv.rows(range, names, zone).size} rows."
                        }
                    },
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                ) { Text("CSV") }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val to = LocalDate.now(zone)
                            val from = to.minusDays(rangeDays.toLong())
                            val range = graph.doseLog.between(
                                from.atStartOfDay(zone).toInstant(),
                                to.plusDays(1).atStartOfDay(zone).toInstant(),
                            )
                            val file = graph.exporter.exportPdf(
                                events = range,
                                namesById = names,
                                summaries = graph.doseLog.summarize(range),
                                from = from,
                                to = to,
                                zone = zone,
                            )
                            share(file, "application/pdf")
                            message = "PDF ready to share or save."
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("PDF") }
            }
            message?.let {
                Spacer(Modifier.height(8.dp))
                Caption(it)
            }
        }

        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            val grouped = events.groupBy { it.scheduledAt.atZone(zone).toLocalDate() }
            grouped.forEach { (date, dayEvents) ->
                item(key = "header-$date") {
                    Spacer(Modifier.height(12.dp))
                    Text(DAY.format(date), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                }
                items(dayEvents, key = { it.id }) { event ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Text(
                            TIME.format(event.scheduledAt.atZone(zone)),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        StatusLine(
                            status = event.status,
                            detail = event.firstTakenAt
                                ?.let { "taken ${TIME.format(it.atZone(zone))}" },
                        )
                        event.lines.forEach { line ->
                            Caption(
                                "${names[line.medId] ?: line.medId}: " +
                                    "${line.taken} of ${line.prescribed}" +
                                    (
                                        line.takenAt
                                            ?.takeIf { it != event.firstTakenAt }
                                            ?.let { " at ${TIME.format(it.atZone(zone))}" }
                                            .orEmpty()
                                        ),
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}
