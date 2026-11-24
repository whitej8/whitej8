package com.dosed.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.ui.Destinations
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class TodayViewModel(app: DosedApp) : ViewModel() {

    /** Every medicine is its own menu entry, so editing one is a single tap from anywhere. */
    val medicines: StateFlow<List<MedicationEntity>> = app.database.medicines().active()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/**
 * Today, and the menu that reaches everything else.
 *
 * It replaces the two rows of one-word buttons that had to be guessed at, and it is a menu of
 * destinations rather than a menu of choices (SPEC.md section 7).
 *
 * The dose timeline, the lapsed-course notice, the outbox warning and the permission banners all
 * belong on this screen and arrive with their own work. What is here now is the navigation, so
 * that the shell can be seen running on the phone.
 */
@Composable
fun TodayScreen(onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val medicines by model.medicines.collectAsState()

    DosedScreen(title = "Today") {
        Text(
            text = "Nothing is scheduled yet.",
            style = MaterialTheme.typography.bodyLarge,
        )
        MenuRow("Set up Dosed") { onOpen(Destinations.SETUP) }

        Spacer(Modifier.height(16.dp))
        Text("Medicines", style = MaterialTheme.typography.titleSmall)
        HorizontalDivider()
        if (medicines.isEmpty()) {
            Text(
                text = "None imported yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            medicines.forEach { medicine ->
                MenuRow("${medicine.name} ${medicine.strength}".trim()) {
                    onOpen(Destinations.medicine(medicine.id))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        MenuRow("Import a prescription") { onOpen(Destinations.IMPORT) }
        MenuRow("Dose times") { onOpen(Destinations.DOSE_TIMES) }
        MenuRow("Reference photos") { onOpen(Destinations.REFERENCE_PHOTOS) }
        MenuRow("Pill box") { onOpen(Destinations.ORGANIZER) }
        MenuRow("History") { onOpen(Destinations.HISTORY) }
        MenuRow("Export") { onOpen(Destinations.EXPORT) }
        MenuRow("Home") { onOpen(Destinations.HOME) }
        MenuRow("Settings") { onOpen(Destinations.SETTINGS) }
        // Call <caregiver> sits here permanently, labelled with the name saved in setup and never
        // with the word "caregiver". It arrives with the caregiver work (SPEC.md section 6).
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
