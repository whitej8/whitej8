package com.dosed.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dosed.R
import com.dosed.ui.common.DosedScreen

/**
 * The destinations that are not built yet.
 *
 * Each one says so in the first line, in plain words, and then what it will be. It does not quote
 * the specification at the person using the app: a screen that describes itself instead of doing
 * anything is the thing this build is most at risk of accumulating, and it should at least be
 * honest about which it is.
 */
@Composable
private fun Placeholder(title: String, coming: String, onBack: () -> Unit) {
    DosedScreen(title = title, onBack = onBack) {
        Text(
            text = "Not built yet.",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = coming,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SetupScreen(onBack: () -> Unit) = Placeholder(
    title = "Set up Dosed",
    coming = "It will walk through everything in one go: your medicines, the dose times, the " +
        "photographs, and who gets told.",
    onBack = onBack,
)

@Composable
fun MedicineScreen(medicationId: Long, onBack: () -> Unit) = Placeholder(
    title = "Medicine",
    coming = "One medicine: its strength, which doses it is in, its photographs, and the " +
        "prescription it came from.",
    onBack = onBack,
)

@Composable
fun DoseScreen(eventId: Long, onBack: () -> Unit) = Placeholder(
    title = "Dose",
    coming = "The camera, and the check over what it sees.",
    onBack = onBack,
)

@Composable
fun OrganizerScreen(onBack: () -> Unit) = Placeholder(
    title = "Pill box",
    coming = "Photograph the filled box, and have each compartment checked against its dose.",
    onBack = onBack,
)

@Composable
fun HistoryScreen(onBack: () -> Unit) = Placeholder(
    title = "History",
    coming = "What was taken, what was late and what was missed, by day.",
    onBack = onBack,
)

@Composable
fun ExportScreen(onBack: () -> Unit) = Placeholder(
    title = "Export",
    coming = "The log as a spreadsheet or a PDF, for a doctor to read.",
    onBack = onBack,
)

@Composable
fun HomePlaceScreen(onBack: () -> Unit) = Placeholder(
    title = "Home",
    coming = "Hold a dose until you are home, by the Wi-Fi network the phone is on.",
    onBack = onBack,
)

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    DosedScreen(title = "Settings", onBack = onBack) {
        Text(
            text = "Not built yet.",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "Every number in the app, with what it is set to now.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // A sideload has no store listing, so the tag on the icon, the label and this line are
        // the only places the build is visible on the phone (SPEC.md section 19).
        Text(
            text = "Build ${stringResource(R.string.build_tag)}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
