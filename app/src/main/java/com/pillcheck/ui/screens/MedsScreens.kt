package com.pillcheck.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Medication
import com.pillcheck.domain.MedicineType
import com.pillcheck.domain.MissedHandling
import com.pillcheck.ui.common.AutoCamera
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.rememberAutoCameraState
import com.pillcheck.vision.VerificationPipeline
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val ENDS: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

/** The medicine list. Enrollment photos and everything derived from them stay on this phone. */
@Composable
fun MedsScreen(
    onEnroll: (String) -> Unit,
    onImport: () -> Unit,
    onScanBottle: () -> Unit,
    onBack: () -> Unit,
    /** Set when the menu linked straight to one medicine, so it opens on that one. */
    initialMedId: String? = null,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Medication?>(null) }
    var viewingId by remember { mutableStateOf(initialMedId?.takeIf { it.isNotBlank() }) }
    var adding by remember { mutableStateOf(false) }

    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }
    val slots by produceState(initialValue = emptyList<DoseSlot>()) {
        graph.prescription.observeSlots().collect { value = it }
    }
    val today = remember { LocalDate.now() }

    // Tapping a medicine shows it. Editing is a button inside that, because the common reason
    // to open a medicine is to look at it, and a form is a bad way to read anything.
    viewingId?.let { id ->
        val med = meds.firstOrNull { it.id == id }
        if (med == null) {
            viewingId = null
        } else if (editing == null) {
            MedicineDetail(
                med = med,
                slots = slots,
                onEdit = { editing = med },
                onRetakePhotos = {
                    // A refill that looks different is the reason to retake, so the old
                    // photographs are the wrong answer rather than extra evidence.
                    scope.launch {
                        graph.medications.clearReferences(med.id)
                        graph.photos.deleteReferencePhotos(med.id)
                        viewingId = null
                        onEnroll(med.id)
                    }
                },
                onBack = { viewingId = null },
            )
            return
        }
    }

    editing?.let { med ->
        MedicineForm(
            initial = med,
            isNew = meds.none { it.id == med.id },
            // Removing a medicine that a dose still asks for would quietly shrink that dose --
            // ExpectedDose drops items whose medicine is gone -- so name them before they do it.
            usedInDoses = slots.filter { slot -> slot.items.any { it.medId == med.id } }
                .map { it.name },
            onCancel = { editing = null },
            onSave = { updated ->
                scope.launch {
                    graph.medications.save(updated)
                    // Clearing an end date puts a medicine back into its doses, and those
                    // doses stopped being armed while it was the only thing in them. Without
                    // this, a renewed prescription stays silent until the next cold start.
                    graph.coordinator.rescheduleAll()
                    val needsEnrollment = graph.medications.referenceCount(updated.id) == 0
                    editing = null
                    if (needsEnrollment) onEnroll(updated.id)
                }
            },
            onRefill = { units ->
                scope.launch { graph.medications.logRefill(med.id, units) }
            },
            onRemove = {
                scope.launch {
                    graph.medications.deactivate(med.id)
                    editing = null
                }
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Meds", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Caption("Photograph each medicine once, and again when a refill looks different.")
        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(meds, key = { it.id }) { med ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewingId = med.id }
                        .padding(vertical = 14.dp),
                ) {
                    Text(med.name, style = MaterialTheme.typography.bodyLarge)
                    if (med.strength.isNotBlank()) {
                        // The strength is the thing being checked against the bottle, so it
                        // gets its own line in the app colour rather than trailing the name.
                        Text(
                            med.strength,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Caption(
                        buildString {
                            append(med.type.label)
                            if (med.type.countable) {
                                append(" · ${med.countOnHand.toInt()} on hand")
                            }
                            if (med.missedHandling == MissedHandling.ADD_TO_NEXT) {
                                append(" · missed doses carry over")
                            }
                        },
                    )
                    if (med.lapsedOn(today)) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Prescription ran out ${med.endsOn?.let(ENDS::format)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (!med.enrolled) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Dose incomplete",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        // The row itself opens the edit form, so enrolment needs its own
                        // control: the copy used to say "tap to enroll" and tapping did not.
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onEnroll(med.id) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Set up dose") }
                    }
                    if (med.lookalikeWith.isNotEmpty()) {
                        val names = med.lookalikeWith.mapNotNull { id ->
                            meds.firstOrNull { it.id == id }?.name
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Looks like ${names.joinToString(", ")} — only the total count " +
                                "will be checked for them.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
                HorizontalDivider()
            }
        }

        // One button, three ways behind it. Importing is something you do once; leaving all
        // three on screen forever makes the list about adding medicines rather than about the
        // medicines.
        Spacer(Modifier.height(8.dp))
        PrimaryAction("Add a medicine") { adding = true }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }

    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add a medicine") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            adding = false
                            onScanBottle()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Photograph a pill bottle") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            adding = false
                            onImport()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Import a prescription PDF") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            adding = false
                            editing = Medication(
                                id = UUID.randomUUID().toString(),
                                name = "",
                                strength = "",
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Type it in") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { adding = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MedicineForm(
    initial: Medication,
    isNew: Boolean,
    usedInDoses: List<String>,
    onCancel: () -> Unit,
    onSave: (Medication) -> Unit,
    onRefill: (Double) -> Unit,
    onRemove: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var strength by remember { mutableStateOf(initial.strength) }
    var type by remember { mutableStateOf(initial.type) }
    var count by remember { mutableStateOf(initial.countOnHand.toInt().toString()) }
    var threshold by remember { mutableStateOf(initial.refillThresholdDays.toString()) }
    var missed by remember { mutableStateOf(initial.missedHandling) }
    var refillUnits by remember { mutableStateOf("") }
    var confirmingRemove by remember { mutableStateOf(false) }
    var endsOn by remember { mutableStateOf(initial.endsOn) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text(
            if (isNew) "Add a medicine" else initial.display,
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = strength,
            onValueChange = { strength = it },
            label = { Text("Strength") },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(16.dp))
        Text("Type", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MedicineType.entries.take(3).forEach { option ->
                FilterChip(
                    selected = type == option,
                    onClick = { type = option },
                    label = { Text(option.label) },
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MedicineType.entries.drop(3).forEach { option ->
                FilterChip(
                    selected = type == option,
                    onClick = { type = option },
                    label = { Text(option.label) },
                )
            }
        }
        if (type == MedicineType.HALF_PILL) {
            Spacer(Modifier.height(8.dp))
            Caption(
                "A half pill gets its own set of photos, so half of one tablet is not " +
                    "confused with a whole tablet of a lower strength.",
            )
        }

        if (type.countable) {
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = count,
                onValueChange = { count = it.filter(Char::isDigit).take(5) },
                label = { Text("Pills on hand") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = threshold,
                onValueChange = { threshold = it.filter(Char::isDigit).take(3) },
                label = { Text("Pharmacy refill when this many days are left") },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(16.dp))
        Text("If a dose is missed", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MissedHandling.entries.forEach { option ->
                FilterChip(
                    selected = missed == option,
                    onClick = { missed = option },
                    label = { Text(option.label) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Caption("Follow this medicine's label or your pharmacist for missed doses.")

        if (!isNew && type.countable) {
            Spacer(Modifier.height(20.dp))
            SectionCard("Log a pharmacy refill") {
                Caption("Adds to the count on hand and stops the reminder.")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = refillUnits,
                    onValueChange = { refillUnits = it.filter(Char::isDigit).take(5) },
                    label = { Text("Pills added") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        refillUnits.toDoubleOrNull()?.let(onRefill)
                        refillUnits = ""
                    },
                    enabled = refillUnits.toIntOrNull()?.let { it > 0 } == true,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Log refill") }
            }
        }

        if (initial.endsOn != null) {
            Spacer(Modifier.height(20.dp))
            SectionCard("Prescription end date") {
                // The one way back from a stopped reminder. A course that is renewed looks
                // identical to one that lapsed unless someone says so, and the app is never
                // told by the pharmacy -- so clearing this has to be a button, not a reinstall.
                if (endsOn == null) {
                    Caption("Cleared. Saving puts it back into its doses and its reminders.")
                } else {
                    Caption(
                        "Valid until ${ENDS.format(endsOn)}. After that it leaves every dose " +
                            "and stops being reminded about.",
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { endsOn = null },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("It has been renewed") }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        PrimaryAction(
            text = if (isNew) "Save and set up dose" else "Save",
            enabled = name.isNotBlank(),
            onClick = {
                onSave(
                    initial.copy(
                        name = name.trim(),
                        strength = strength.trim(),
                        type = type,
                        countOnHand = count.toDoubleOrNull() ?: 0.0,
                        refillThresholdDays = threshold.toIntOrNull()
                            ?: Medication.DEFAULT_REFILL_THRESHOLD_DAYS,
                        missedHandling = missed,
                        endsOn = endsOn,
                    ),
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }

        if (!isNew) {
            Spacer(Modifier.height(32.dp))
            if (!confirmingRemove) {
                OutlinedButton(
                    onClick = { confirmingRemove = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Remove this medicine") }
            } else {
                SectionCard("Remove ${initial.display}?") {
                    Caption(
                        if (usedInDoses.isEmpty()) {
                            "It will stop appearing in the app. Its reference photos go with it, " +
                                "so adding it back means taking them again."
                        } else {
                            "It is part of ${usedInDoses.joinToString(", ")}. Removing it takes " +
                                "it out of " +
                                (if (usedInDoses.size == 1) "that dose" else "those doses") +
                                ", which will then expect fewer pills. Its reference photos go " +
                                "with it, so adding it back means taking them again."
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onRemove,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("Yes, remove it") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { confirmingRemove = false },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Keep it") }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Photographing medicines, walked through one at a time.
 *
 * This used to be eight to ten photos of a single medicine, reached from a list and returned
 * to it afterwards -- ninety photographs and ninety trips for a list of nine. It is now one
 * photo each, and finishing one moves straight to the next that still needs one, so the whole
 * list is a single run rather than a chore you have to keep restarting.
 *
 * [medId] is only where the run starts. The lookalike check runs once at the end, when every
 * medicine it compares against actually exists.
 */
@Composable
fun EnrollScreen(medId: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val cameraState = rememberAutoCameraState()

    var currentId by remember { mutableStateOf(medId) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var finishing by remember { mutableStateOf(false) }

    // Set once a photo lands, so the count question comes after the picture rather than
    // competing with it for the camera screen.
    var succeeded by remember { mutableStateOf(false) }
    var captured by remember { mutableIntStateOf(0) }
    var askingCount by remember { mutableStateOf(false) }
    var countText by remember { mutableStateOf("") }

    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }
    val med = meds.firstOrNull { it.id == currentId }

    /** On to the next medicine without a photo, or finish if that was the last. */
    fun advance() {
        scope.launch {
            val next = graph.medications.medications()
                .firstOrNull { !it.enrolled && it.id != currentId }
            if (next == null) {
                finishing = true
                graph.vision.refreshLookalikes()
                onDone()
            } else {
                currentId = next.id
                countText = ""
                askingCount = false
                captured = 0
                succeeded = false
            }
        }
    }

    if (finishing) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Checking for lookalikes…", style = MaterialTheme.typography.titleLarge)
        }
        return
    }

    if (succeeded) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text(
                "${med?.display ?: "Medicine"} done",
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(24.dp))
            PrimaryAction("Next") {
                succeeded = false
                countText = med?.countOnHand?.toInt()?.takeIf { it > 0 }?.toString().orEmpty()
                askingCount = true
            }
        }
        return
    }

    if (askingCount) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text(
                "How many ${med?.name ?: "of these"} do you have?",
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = countText,
                onValueChange = { countText = it.filter(Char::isDigit).take(5) },
                label = { Text("Pills on hand") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Caption("Leave it blank if you do not know. Refill reminders need a count.")
            Spacer(Modifier.height(24.dp))
            PrimaryAction("Next") {
                val entered = countText.toDoubleOrNull()
                scope.launch {
                    if (entered != null) graph.medications.setCount(currentId, entered)
                    advance()
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { advance() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Skip for now") }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AutoCamera(
            state = cameraState,
            // No "3 of 9": a count beside a camera reads as how many photographs are wanted.
            guide = med?.display ?: "This medicine",
            expected = null,
            busy = busy,
            onCaptured = { bitmap ->
                busy = true
                scope.launch {
                    when (val outcome = graph.vision.captureEnrollment(bitmap)) {
                        is VerificationPipeline.EnrollmentCapture.Success -> {
                            val uri = graph.photos.saveReferencePhoto(bitmap, currentId)
                            graph.medications.addReference(currentId, uri, outcome.features)
                            message = null
                            val taken = graph.medications.referenceCount(currentId)
                            val wanted = med?.type?.imagesWanted ?: 1
                            if (taken < wanted) {
                                // More views of the same medicine: stay put, change the
                                // instruction, and let the next shot land.
                                captured = taken
                            } else {
                                captured = taken
                                succeeded = true
                            }
                        }

                        is VerificationPipeline.EnrollmentCapture.Rejected -> {
                            message = outcome.message
                        }
                    }
                    busy = false
                    cameraState.armOnChange()
                }
            },
            onError = { message = it; cameraState.arm() },
            modifier = Modifier.weight(1f),
        )
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            SectionCard {
                Caption(
                    message ?: med?.type?.captureHint(captured) ?: "Place it on a dark surface.",
                )
            }
        }
    }
}
