package com.pillcheck.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSchedule
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Medication
import com.pillcheck.domain.PrescriptionParser
import com.pillcheck.pdf.LabelText
import com.pillcheck.pdf.PdfText
import com.pillcheck.ui.common.AutoCamera
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.rememberAutoCameraState
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private sealed interface ImportState {
    data object Choosing : ImportState
    data object Reading : ImportState
    data class Failed(val message: String) : ImportState
    data class Found(
        val medicines: List<PrescriptionParser.ParsedMedicine>,
        val warnings: List<String>,
    ) : ImportState

    data class Scheduling(
        val medicines: List<PrescriptionParser.ParsedMedicine>,
    ) : ImportState
}

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/**
 * Import medicines from a prescription PDF, then propose the day they make.
 *
 * Everything found is imported: making each line be ticked before it counted put nine taps and
 * a judgement call in front of someone who had just said "import my prescription", and a name
 * and a strength out of context are not something anyone can usefully judge. Correcting a
 * wrong one happens on the list afterwards, against the bottle.
 *
 * What does get ticked is the schedule, because that is a decision rather than a reading.
 */
@Composable
fun ImportScreen(onDone: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ImportState>(ImportState.Choosing) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        // Backing out of the file dialog means backing out of importing. There is nothing
        // behind it worth showing.
        if (uri == null) {
            onBack()
            return@rememberLauncherForActivityResult
        }
        state = ImportState.Reading
        scope.launch {
            state = when (val outcome = PdfText.extract(context, uri)) {
                is PdfText.Outcome.Failed -> ImportState.Failed(outcome.message)
                is PdfText.Outcome.Text -> {
                    val result = PrescriptionParser.parse(outcome.value)
                    ImportState.Found(result.medicines, result.warnings)
                }
            }
        }
    }

    // Straight to the file dialog. A screen whose only job is to say "now pick a file" before
    // showing the thing that picks a file is a tap spent on nothing.
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            picker.launch(arrayOf("application/pdf"))
        }
    }

    ImportBody(
        state = state,
        onRetry = { state = ImportState.Choosing; launched = false },
        onPickAgain = { picker.launch(arrayOf("application/pdf")) },
        onSchedule = { state = ImportState.Scheduling(it) },
        onDone = onDone,
        onBack = onBack,
    )
}

/**
 * Add medicines by photographing the pharmacy label on the bottle.
 *
 * The label says what a prescription PDF says, so it goes through the same parser and the same
 * screens. Recognition is on-device: a label carries a name and a dose, and sending that away
 * to be read would be a worse trade than typing it.
 */
@Composable
fun BottleScanScreen(onDone: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val cameraState = rememberAutoCameraState()
    var state by remember { mutableStateOf<ImportState>(ImportState.Choosing) }
    var scanning by remember { mutableStateOf(true) }

    if (scanning) {
        Column(modifier = Modifier.fillMaxSize()) {
            AutoCamera(
                state = cameraState,
                guide = "Photograph the label",
                expected = null,
                busy = false,
                onCaptured = { bitmap ->
                    scanning = false
                    state = ImportState.Reading
                    scope.launch {
                        state = when (val text = LabelText.read(bitmap)) {
                            null -> ImportState.Failed(
                                "No words could be read off that photo. More light, or hold " +
                                    "the bottle closer.",
                            )

                            else -> {
                                val result = PrescriptionParser.parse(text)
                                ImportState.Found(result.medicines, result.warnings)
                            }
                        }
                    }
                },
                onError = { cameraState.arm() },
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    ImportBody(
        state = state,
        onRetry = { scanning = true },
        onPickAgain = { scanning = true },
        onSchedule = { state = ImportState.Scheduling(it) },
        onDone = onDone,
        onBack = onBack,
    )
}

@Composable
private fun ImportBody(
    state: ImportState,
    onRetry: () -> Unit,
    onPickAgain: () -> Unit,
    onSchedule: (List<PrescriptionParser.ParsedMedicine>) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        when (state) {
            // Nothing to draw: the file dialog or the camera is already over the top.
            is ImportState.Choosing -> Unit

            is ImportState.Reading -> {
                Spacer(Modifier.height(32.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text("  Reading…", style = MaterialTheme.typography.bodyLarge)
                }
            }

            is ImportState.Failed -> {
                Text("Could not read it", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(10.dp))
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(20.dp))
                PrimaryAction("Try again", onClick = onRetry)
            }

            is ImportState.Found -> FoundBody(
                medicines = state.medicines,
                warnings = state.warnings,
                onPickAnother = onPickAgain,
                onNext = onSchedule,
            )

            is ImportState.Scheduling -> ScheduleStep(
                medicines = state.medicines,
                onDone = onDone,
            )
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun FoundBody(
    medicines: List<PrescriptionParser.ParsedMedicine>,
    warnings: List<String>,
    onPickAnother: () -> Unit,
    onNext: (List<PrescriptionParser.ParsedMedicine>) -> Unit,
) {
    // Everything arrives ticked, so importing a prescription costs no taps. The boxes are for
    // getting rid of a line quickly -- something already in the list, or something that is not
    // a medicine at all -- rather than for approving each one.
    val keep = remember(medicines) {
        mutableStateMapOf<String, Boolean>().apply {
            medicines.forEach { put(it.sourceLine, true) }
        }
    }
    if (medicines.isEmpty()) {
        Text("Nothing found", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Caption(
            "If that is a scan or a photograph there is no text in it to read. Add them by " +
                "hand, or photograph a pill bottle instead.",
        )
        warnings.forEach {
            Spacer(Modifier.height(10.dp))
            Caption(it)
        }
        Spacer(Modifier.height(20.dp))
        PrimaryAction("Pick another file", onClick = onPickAnother)
        return
    }

    Text(
        "${medicines.size} medications found",
        style = MaterialTheme.typography.headlineLarge,
    )
    Spacer(Modifier.height(16.dp))

    medicines.forEach { parsed ->
        val on = keep[parsed.sourceLine] ?: true
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = on,
                    onCheckedChange = { keep[parsed.sourceLine] = it },
                )
                Spacer(Modifier.height(8.dp))
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(parsed.display, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Caption(parsed.directionsSummary())
                    parsed.notes.forEach { note ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    val kept = medicines.filter { keep[it.sourceLine] != false }
    Spacer(Modifier.height(10.dp))
    PrimaryAction(
        text = "Next",
        enabled = kept.isNotEmpty(),
    ) { onNext(kept) }
}

private val PrescriptionParser.ParsedMedicine.display: String
    get() = if (strength.isBlank()) name else "$name $strength"

/** "2 at a time, twice a day", in the words the list will show. */
private fun PrescriptionParser.ParsedMedicine.directionsSummary(): String = buildString {
    val amounts = splitCounts
    append(
        when {
            amounts != null -> amounts.joinToString(" then ") + " at a time"
            countPerDose == 1 -> "1 at a time"
            else -> "$countPerDose at a time"
        },
    )
    when {
        asNeeded -> append(", as needed")
        timesPerDay == 1 -> append(", once a day")
        timesPerDay != null -> append(", $timesPerDay times a day")
        else -> append(", how often not stated")
    }
}

/** "8:00 AM and 8:00 PM, 1 then 2" -- the times and amounts this medicine would get. */
private fun PrescriptionParser.ParsedMedicine.scheduleSummary(first: LocalTime): String {
    // Why it is switched off comes first: an expiry date is the answer to "why is this one
    // not ticked", and nothing about the medicine itself conveys it.
    finishedReason(java.time.LocalDate.now())?.let { return it }
    if (asNeeded) return "As needed, so no set time"
    val counts = DoseSchedule.countsFor(this)
    if (counts.isEmpty()) return "No frequency on the label"
    val times = DoseSchedule.timesFor(counts.size, first)
    val clock = times.joinToString(", ") { CLOCK.format(it) }
    val amounts = if (counts.distinct().size == 1) {
        if (counts.first() == 1) "1 each time" else "${counts.first()} each time"
    } else {
        counts.joinToString(" then ")
    }
    return "$clock · $amounts"
}
