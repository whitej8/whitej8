package com.dosed.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.domain.DoseTimeFormat
import com.dosed.ui.Destinations
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.HairLine
import com.dosed.ui.common.NavRow
import com.dosed.ui.common.PrimaryButton
import com.dosed.ui.common.QuietCard
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.common.dosed

/**
 * The menu: destinations, not choices.
 *
 * One group per thing a person actually thinks in, and each group's own screen sits behind the
 * first row of it: what they take, when they take it, and the week they are in. Everything the
 * app can do that is not one of those three is in a fourth group at the bottom, where it does not
 * compete with them.
 *
 * It is a screen rather than a drawer because a drawer over Today puts the dose behind a scrim,
 * and the dose is the thing the app is for (SPEC.md section 7).
 */
@Composable
fun MenuScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val medicines by model.medicines.collectAsState()
    val schedule by model.schedule.collectAsState()
    val caregiver by model.caregiverName.collectAsState()

    DosedScreen(title = "Menu", onBack = onBack) {
        SectionLabel("Medicines & supplements")
        NavRow(
            title = "Prescriptions",
            detail = "Import one, or correct what was read",
            onClick = { onOpen(Destinations.PRESCRIPTIONS) },
        )
        HairLine()
        NavRow(
            title = medicines.firstOrNull()
                ?.let { "${it.name} ${it.strength}".trim() }
                ?: "Add Medication or Supplement",
            detail = when (medicines.size) {
                0 -> "Nothing yet"
                1 -> "This one, and add another"
                else -> "All ${medicines.size}, and add one"
            },
            onClick = { onOpen(Destinations.MEDICATIONS) },
        )

        SectionLabel("Dose Times")
        NavRow(
            title = schedule.slots
                .takeIf { it.isNotEmpty() }
                ?.joinToString(" and ") { DoseTimeFormat.label(it.minuteOfDay) }
                ?: "No dose times yet",
            detail = "Set the times, and what is in each",
            onClick = { onOpen(Destinations.DOSE_TIMES) },
        )

        SectionLabel("Pill box")
        NavRow(
            title = "This Week",
            detail = "Which doses are done, and which are still to come",
            onClick = { onOpen(Destinations.PILL_BOX) },
        )

        SectionLabel("Everything else")
        NavRow("Reference photos", { onOpen(Destinations.REFERENCE_PHOTOS) })
        HairLine()
        NavRow("History and export", { onOpen(Destinations.HISTORY) })
        HairLine()
        NavRow("Home", { onOpen(Destinations.HOME) })
        HairLine()
        NavRow("Settings", { onOpen(Destinations.SETTINGS) })
        HairLine()
        NavRow("Set up DOSED", { onOpen(Destinations.SETUP) })

        Spacer(Modifier.height(6.dp))
        // Permanently here, labelled with a person's name and never with the word caregiver.
        caregiver?.let { name ->
            PrimaryButton("Call $name") { model.callCaregiver() }
        }
    }
}

/** Every medicine, each row opening it to be read and edited. */
@Composable
fun MedicationsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val medicines by model.medicines.collectAsState()
    val schedule by model.schedule.collectAsState()

    DosedScreen(title = "Medicines", onBack = onBack) {
        if (medicines.isEmpty()) {
            Text(
                "Nothing here yet. Import a prescription, or type one in.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Column(Modifier.fillMaxWidth()) {
            medicines.forEach { medicine ->
                HairLine()
                val times = schedule.slots
                    .filter { slot -> slot.items.any { it.medicineId == medicine.id } }
                    .joinToString(", ") { DoseTimeFormat.label(it.minuteOfDay) }
                NavRow(
                    title = "${medicine.name} ${medicine.strength}".trim(),
                    detail = when {
                        times.isEmpty() -> "When needed, not scheduled"
                        !medicine.requiresImage -> "$times, not photographed"
                        else -> times
                    },
                    onClick = { onOpen(Destinations.medicine(medicine.id)) },
                )
            }
            HairLine()
        }
        Spacer(Modifier.height(4.dp))
        PrimaryButton("Add Medication or Supplement") { onOpen(Destinations.MEDICINE_NEW) }
    }
}

/**
 * Prescriptions: bring one in, then correct what was read.
 *
 * Those are the two things in the order they happen, and they are the whole screen. Only the
 * medication list of a file is read: a health summary has drug names in its allergies and its lab
 * results too, and reading those would invent medicines nobody was prescribed (SPEC.md section 7).
 */
@Composable
fun PrescriptionsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val medicines by model.medicines.collectAsState()

    DosedScreen(title = "Prescriptions", onBack = onBack) {
        NavRow(
            title = "Import",
            detail = "A file from your health provider, or a photograph of a bottle label",
            onClick = { onOpen(Destinations.IMPORT) },
        )
        HairLine()
        NavRow(
            title = "Edit what was read",
            detail = "Every line against the line it came from",
            onClick = { onOpen(Destinations.MEDICATIONS) },
        )

        if (medicines.isNotEmpty()) {
            SectionLabel("In DOSED now")
            QuietCard {
                Text(
                    text = if (medicines.size == 1) {
                        "1 medicine"
                    } else {
                        "${medicines.size} medicines"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    medicines.take(6).forEach {
                        Text(
                            "${it.name} ${it.strength}".trim(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = dosed().muted,
                        )
                    }
                    if (medicines.size > 6) {
                        Text(
                            "and ${medicines.size - 6} more",
                            style = MaterialTheme.typography.bodyMedium,
                            color = dosed().muted,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        PrimaryButton("Enter Manually") { onOpen(Destinations.MEDICINE_NEW) }
    }
}

/** Export, which is also reachable from History where the log itself is. */
@Composable
fun ExportScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    DosedScreen(title = "Export", onBack = onBack) {
        Text(
            text = "The log goes out as a spreadsheet or a black and white PDF, with no images, " +
                "no location and no retake counts in it.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(10.dp))
        PrimaryButton("Open History to export") { onOpen(Destinations.HISTORY) }
    }
}
