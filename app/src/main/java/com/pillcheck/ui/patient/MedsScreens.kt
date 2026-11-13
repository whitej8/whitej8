package com.pillcheck.ui.patient

import androidx.compose.foundation.clickable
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
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PalmCamera
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import com.pillcheck.vision.VerificationPipeline
import kotlinx.coroutines.launch
import java.util.UUID

/** Her med list. Everything here -- photos, embeddings, imprints -- stays on this phone. */
@Composable
fun MedsScreen(
    onEnroll: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }

    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }

    if (adding) {
        AddMedForm(
            onCancel = { adding = false },
            onSave = { med ->
                scope.launch {
                    graph.medications.save(med)
                    adding = false
                    onEnroll(med.id)
                }
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Meds", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Caption("Enroll each med once, and again when a refill looks different.")
        Spacer(Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(meds, key = { it.id }) { med ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEnroll(med.id) }
                        .padding(vertical = 14.dp),
                ) {
                    Text(med.display, style = MaterialTheme.typography.bodyLarge)
                    Caption(
                        buildString {
                            append("${med.referenceCount} reference photos")
                            if (med.halfPillAllowed) append(" · can be split")
                        },
                    )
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
        PrimaryAction("Add a med") { adding = true }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
private fun AddMedForm(onCancel: () -> Unit, onSave: (Medication) -> Unit) {
    var name by remember { mutableStateOf("") }
    var strength by remember { mutableStateOf("") }
    var colour by remember { mutableStateOf("") }
    var shape by remember { mutableStateOf("") }
    var imprint by remember { mutableStateOf("") }
    var halfPill by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Add a med", style = MaterialTheme.typography.headlineMedium)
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
        Caption("Optional, from the bottle label. Typed details only help rule pills out.")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = colour,
            onValueChange = { colour = it },
            label = { Text("Colour") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = shape,
            onValueChange = { shape = it },
            label = { Text("Shape") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = imprint,
            onValueChange = { imprint = it },
            label = { Text("Imprint") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        SettingToggle(
            title = "This one gets split",
            subtitle = "So half a tablet doesn't read as an unknown pill.",
            checked = halfPill,
            onCheckedChange = { halfPill = it },
        )

        Spacer(Modifier.height(24.dp))
        PrimaryAction(
            text = "Save and enroll",
            enabled = name.isNotBlank(),
            onClick = {
                onSave(
                    Medication(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        strength = strength.trim(),
                        color = colour.trim().ifBlank { null },
                        shape = shape.trim().ifBlank { null },
                        imprint = imprint.trim().ifBlank { null },
                        halfPillAllowed = halfPill,
                    ),
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

/**
 * Enrollment capture: 8 to 10 photos of one pill in her palm, both sides, mixed lighting. The
 * lookalike check runs when she finishes, so the warning arrives before a wrong mismatch does.
 */
@Composable
fun EnrollScreen(medId: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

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

    if (captured >= TARGET_REFERENCES && !addingMore) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Enrolled", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Caption("$captured reference photos for ${med?.display ?: "this med"}.")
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
        PalmCamera(
            guide = "One ${med?.name ?: "pill"} in your palm · " +
                "${captured + 1} of $TARGET_REFERENCES · turn it over, change the light",
            shutterLabel = "Capture",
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
                }
            },
            onError = { message = it },
            modifier = Modifier.weight(1f),
        )
        message?.let {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                SectionCard { Caption(it) }
            }
        }
    }
}

private const val TARGET_REFERENCES = 8
