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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.pillcheck.PillCheckApp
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
import java.util.UUID

/** Her medicine list. Enrollment photos and everything derived from them stay on this phone. */
@Composable
fun MedsScreen(onEnroll: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Medication?>(null) }

    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }

    editing?.let { med ->
        MedicineForm(
            initial = med,
            isNew = meds.none { it.id == med.id },
            onCancel = { editing = null },
            onSave = { updated ->
                scope.launch {
                    graph.medications.save(updated)
                    val needsEnrollment = graph.medications.referenceCount(updated.id) == 0
                    editing = null
                    if (needsEnrollment) onEnroll(updated.id)
                }
            },
            onRefill = { units ->
                scope.launch { graph.medications.logRefill(med.id, units) }
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Meds", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Caption("Enroll each medicine once, and again when a refill looks different.")
        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(meds, key = { it.id }) { med ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editing = med }
                        .padding(vertical = 14.dp),
                ) {
                    Text(med.display, style = MaterialTheme.typography.bodyLarge)
                    Caption(
                        buildString {
                            append(med.type.label)
                            append(" · ${med.referenceCount} photos")
                            if (med.type.countable) {
                                append(" · ${med.countOnHand.toInt()} on hand")
                            }
                            if (med.missedHandling == MissedHandling.ADD_TO_NEXT) {
                                append(" · missed doses carry over")
                            }
                        },
                    )
                    if (!med.enrolled) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Needs ${Medication.MIN_REFERENCE_PHOTOS} photos before it can be " +
                                "checked — tap to enroll.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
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

        Spacer(Modifier.height(8.dp))
        PrimaryAction("Add a medicine") {
            editing = Medication(id = UUID.randomUUID().toString(), name = "", strength = "")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
private fun MedicineForm(
    initial: Medication,
    isNew: Boolean,
    onCancel: () -> Unit,
    onSave: (Medication) -> Unit,
    onRefill: (Double) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var strength by remember { mutableStateOf(initial.strength) }
    var type by remember { mutableStateOf(initial.type) }
    var count by remember { mutableStateOf(initial.countOnHand.toInt().toString()) }
    var threshold by remember { mutableStateOf(initial.refillThresholdDays.toString()) }
    var missed by remember { mutableStateOf(initial.missedHandling) }
    var refillUnits by remember { mutableStateOf("") }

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
                "A half pill is enrolled as its own set of photos, so half of one tablet is not " +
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

        Spacer(Modifier.height(24.dp))
        PrimaryAction(
            text = if (isNew) "Save and enroll" else "Save",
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
                    ),
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Enrollment capture: 8 to 10 photos of one medicine, both sides, mixed lighting, on the
 * surfaces she will actually use. The lookalike check runs when she finishes, so the warning
 * arrives before a wrong mismatch does.
 */
@Composable
fun EnrollScreen(medId: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val cameraState = rememberAutoCameraState()

    var captured by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var finishing by remember { mutableStateOf(false) }
    var addingMore by remember { mutableStateOf(false) }

    val med by produceState<Medication?>(initialValue = null, key1 = medId) {
        value = graph.medications.medication(medId)
        captured = value?.referenceCount ?: 0
    }

    if (finishing) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Checking for lookalikes…", style = MaterialTheme.typography.titleLarge)
        }
        return
    }

    if (captured >= Medication.TARGET_REFERENCE_PHOTOS && !addingMore) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Enrolled", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Caption("$captured photos of ${med?.display ?: "this medicine"}.")
            Spacer(Modifier.height(24.dp))
            PrimaryAction("Done") {
                finishing = true
                scope.launch {
                    graph.vision.refreshLookalikes()
                    onDone()
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { addingMore = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Add more photos") }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AutoCamera(
            state = cameraState,
            guide = "One ${med?.name ?: "medicine"}, ${captured + 1} of " +
                "${Medication.TARGET_REFERENCE_PHOTOS}",
            expected = "Turn it over, change the light, change the surface",
            busy = busy,
            onCaptured = { bitmap ->
                busy = true
                scope.launch {
                    when (val outcome = graph.vision.captureEnrollment(bitmap)) {
                        is VerificationPipeline.EnrollmentCapture.Success -> {
                            val uri = graph.photos.saveReferencePhoto(bitmap, medId)
                            graph.medications.addReference(medId, uri, outcome.features)
                            captured = graph.medications.referenceCount(medId)
                            message = null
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
        message?.let {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                SectionCard { Caption(it) }
            }
        }
        if (captured >= Medication.MIN_REFERENCE_PHOTOS) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                OutlinedButton(
                    onClick = {
                        finishing = true
                        scope.launch {
                            graph.vision.refreshLookalikes()
                            onDone()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("That's enough ($captured photos)") }
            }
        }
    }
}
