package com.dosed.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.LogCsv
import com.dosed.ui.common.dosed
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.HairLine
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.appViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class HistoryViewModel(private val app: DosedApp) : ViewModel() {

    data class Entry(
        val eventId: Long,
        val day: LocalDate,
        val doseTime: String,
        val status: DoseStatus,
        val closedAt: Instant?,
        val verdict: String?,
        val late: Boolean,
    )

    private val _days = MutableStateFlow<Map<LocalDate, List<Entry>>>(emptyMap())
    val days: StateFlow<Map<LocalDate, List<Entry>>> = _days.asStateFlow()

    private val _shared = MutableStateFlow<Intent?>(null)
    val shared: StateFlow<Intent?> = _shared.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val slots = app.database.schedule().slotList().associateBy { it.id }
            _days.value = app.database.doseLog().allClosed().map { event ->
                val scheduled = Instant.ofEpochMilli(event.scheduledUtcMillis)
                Entry(
                    eventId = event.id,
                    day = scheduled.atZone(zone).toLocalDate(),
                    doseTime = slots[event.slotId]
                        ?.let { DoseTimeFormat.label(it.minuteOfDay) } ?: "",
                    status = event.status,
                    closedAt = event.closedUtcMillis?.let(Instant::ofEpochMilli),
                    verdict = event.checkVerdict,
                    late = event.closedUtcMillis?.let { it > event.scheduledUtcMillis + 3_600_000 }
                        ?: false,
                )
            }.groupBy { it.day }
        }
    }

    /**
     * One tap to record a missed dose as taken late. A log correction, not a reopening: nothing
     * is sent, because the missed message already went (SPEC.md section 3).
     */
    fun takenLate(eventId: Long) {
        viewModelScope.launch {
            app.database.doseLog().recordLate(eventId, System.currentTimeMillis())
            load()
        }
    }

    fun exportCsv() = export { app.exporter.writeCsv() }

    fun exportPdf() = export { app.exporter.writePdf() }

    private fun export(write: suspend () -> java.io.File) {
        viewModelScope.launch {
            val file = runCatching { write() }.getOrNull() ?: return@launch
            _shared.value = app.exporter.shareIntent(file)
        }
    }

    fun shareHandled() {
        _shared.value = null
    }
}

/**
 * A read only log by day. Overrides show what the check said at the time, and a missed dose that
 * was actually taken can be corrected with one tap (SPEC.md section 12).
 */
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: HistoryViewModel =
        viewModel(factory = appViewModelFactory(app) { HistoryViewModel(it) })
    val days by model.days.collectAsState()
    val shared by model.shared.collectAsState()

    shared?.let { intent ->
        runCatching { context.startActivity(Intent.createChooser(intent, "Export")) }
        model.shareHandled()
    }

    DosedScreen(title = "History", onBack = onBack) {
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = model::exportCsv, modifier = Modifier.weight(1f)) {
                Text("Export a spreadsheet")
            }
            OutlinedButton(onClick = model::exportPdf, modifier = Modifier.weight(1f)) {
                Text("Export a PDF")
            }
        }

        if (days.isEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Nothing has been taken or missed yet.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        days.keys.sortedDescending().forEach { day ->
            SectionLabel(dayLabel(day))
            days.getValue(day).sortedBy { it.doseTime }.forEach { entry ->
                HairLine()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.doseTime,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.width(84.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = LogCsv.label(entry.status) +
                                (entry.closedAt?.let { ", " + TIME.format(it.atZone(ZoneId.systemDefault())) } ?: ""),
                            style = MaterialTheme.typography.bodyLarge,
                            // A missed dose is the failure. A manual review is a dose taken,
                            // worth picking out for whoever reads the history but not in the
                            // colour of something that went wrong (user, 2026-12-02).
                            color = when (entry.status) {
                                DoseStatus.MISSED -> MaterialTheme.colorScheme.error
                                DoseStatus.CLEARED_BY_HAND -> dosed().warnEdge
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                        entry.verdict?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (entry.status == DoseStatus.MISSED) {
                        // A log correction, not a reopening: nothing is sent, because the missed
                        // message already went (SPEC.md section 3).
                        OutlinedButton(onClick = { model.takenLate(entry.eventId) }) {
                            Text("DOSED late")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Today and yesterday are named, because that is how somebody reading this thinks of them. */
private fun dayLabel(day: java.time.LocalDate): String {
    val today = java.time.LocalDate.now()
    return when (day) {
        today -> "Today, " + DATE.format(day)
        today.minusDays(1) -> "Yesterday, " + DATE.format(day)
        else -> DAY.format(day)
    }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM")
private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM")
private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
