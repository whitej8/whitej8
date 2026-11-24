package com.dosed.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dosed.R
import com.dosed.ui.common.DosedScreen

/**
 * The destinations the menu reaches, standing empty until their own work lands.
 *
 * Each one says which item of the work order fills it, so a screen that is still a placeholder
 * cannot be mistaken on the phone for a screen that is finished. The previous build's lesson was
 * the reverse of this: everything past the import step had never been looked at on a screen.
 */
@Composable
private fun Placeholder(title: String, awaiting: String, onBack: () -> Unit) {
    DosedScreen(title = title, onBack = onBack) {
        Text(
            text = awaiting,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SetupScreen(onBack: () -> Unit) = Placeholder(
    title = "Set up Dosed",
    awaiting = "One continuous wizard, ten steps, portrait and rotation safe. SPEC.md section 14.",
    onBack = onBack,
)

@Composable
fun DoseTimesScreen(onBack: () -> Unit) = Placeholder(
    title = "Dose times",
    awaiting = "All dose times on one screen, with drag between times and between the two " +
        "contents groups. SPEC.md section 8.",
    onBack = onBack,
)

@Composable
fun ReferencePhotosScreen(onBack: () -> Unit) = Placeholder(
    title = "Reference photos",
    awaiting = "Both faces of every medicine in a dose, walked through one at a time. SPEC.md " +
        "section 9.",
    onBack = onBack,
)

@Composable
fun MedicineScreen(medicationId: Long, onBack: () -> Unit) = Placeholder(
    title = "Medicine",
    awaiting = "Medicine $medicationId: name, strength, which doses it is in, its reference " +
        "photos, and the prescription folded away. SPEC.md section 7.",
    onBack = onBack,
)

@Composable
fun DoseScreen(eventId: Long, onBack: () -> Unit) = Placeholder(
    title = "Dose",
    awaiting = "Dose $eventId: the camera, the check over the live preview, and Taken anyway " +
        "from the first failure. SPEC.md sections 4 and 5.",
    onBack = onBack,
)

@Composable
fun OrganizerScreen(onBack: () -> Unit) = Placeholder(
    title = "Pill box",
    awaiting = "The filled box photographed, flattened and read compartment by compartment. " +
        "SPEC.md section 11.",
    onBack = onBack,
)

@Composable
fun HistoryScreen(onBack: () -> Unit) = Placeholder(
    title = "History",
    awaiting = "A read-only log by day, with what the check said on an override. SPEC.md " +
        "section 12.",
    onBack = onBack,
)

@Composable
fun ExportScreen(onBack: () -> Unit) = Placeholder(
    title = "Export",
    awaiting = "CSV and a black and white PDF, carrying no images, no retake counts and no " +
        "location. SPEC.md section 12.",
    onBack = onBack,
)

@Composable
fun HomePlaceScreen(onBack: () -> Unit) = Placeholder(
    title = "Home",
    awaiting = "Home matched by router ID, read at the alarm and while a dose is held. SPEC.md " +
        "section 10.",
    onBack = onBack,
)

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    DosedScreen(title = "Settings", onBack = onBack) {
        Text(
            text = "Every number in the app, with its default and its range. SPEC.md section 13.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Not configurable, but this is where it is read off the phone: a sideload has no store
        // listing, so the tag on the icon, the label and this line are the only places the build
        // is visible (SPEC.md sections 13 and 19).
        Text(
            text = "Build ${stringResource(R.string.build_tag)}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
