package com.dosed.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.R
import com.dosed.data.db.entities.CaregiverEntity
import com.dosed.data.settings.Settings
import com.dosed.data.settings.SettingsStore
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.HairLine
import com.dosed.ui.common.PrimaryButton
import com.dosed.ui.common.QuietCard
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.Stepper
import com.dosed.ui.common.appViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val app: DosedApp) : ViewModel() {

    val settings: StateFlow<Settings> = app.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    private val _caregiver = MutableStateFlow<CaregiverEntity?>(null)
    val caregiver: StateFlow<CaregiverEntity?> = _caregiver.asStateFlow()

    val store: SettingsStore get() = app.settings
    val exportFolder: String get() = app.exporter.folderLabel

    init {
        viewModelScope.launch {
            _caregiver.value = app.database.caregivers().list().firstOrNull()
        }
    }

    fun nudge(setting: SettingsStore.IntSetting, by: Int) {
        val current = app.settings.valueOf(settings.value, setting)
        viewModelScope.launch { app.settings.setInt(setting, current + by * setting.step) }
    }

    fun toggle(setting: SettingsStore.BooleanSetting, value: Boolean) {
        viewModelScope.launch { app.settings.setBoolean(setting, value) }
    }

    fun setText(setting: SettingsStore.TextSetting, value: String) {
        viewModelScope.launch { app.settings.setText(setting, value) }
    }

    /** One caregiver is asked for, and the model holds a list, so a second is not a migration. */
    fun saveCaregiver(name: String, number: String) {
        viewModelScope.launch {
            val existing = _caregiver.value
            val updated = existing?.copy(
                name = name.trim(),
                mobileNumber = number.trim(),
            ) ?: CaregiverEntity(
                name = name.trim(),
                mobileNumber = number.trim(),
            )
            if (existing == null) {
                val id = app.database.caregivers().insert(updated)
                _caregiver.value = updated.copy(id = id)
            } else {
                app.database.caregivers().update(updated)
                _caregiver.value = updated
            }
        }
    }
}

/**
 * Every number in the app, with its default and its range, in one place and out of the daily
 * path. The defaults are chosen so that it is correct without anyone opening this screen
 * (SPEC.md section 13).
 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: SettingsViewModel =
        viewModel(factory = appViewModelFactory(app) { SettingsViewModel(it) })
    val settings by model.settings.collectAsState()
    val caregiver by model.caregiver.collectAsState()

    DosedScreen(title = "Settings", onBack = onBack) {
        Section("Who gets told")
        CaregiverFields(
            caregiver = caregiver,
            nameOnMessages = settings.nameOnMessages,
            onNameOnMessages = { model.setText(SettingsStore.TextSetting.NAME_ON_MESSAGES, it) },
            onSave = model::saveCaregiver,
        )

        Section("Reading the screen")
        Number(model, settings, SettingsStore.IntSetting.TEXT_SIZE)

        Section("The alarm")
        listOf(
            SettingsStore.IntSetting.ALERT_DELAY,
            SettingsStore.IntSetting.DOSE_WINDOW,
        ).forEach { Number(model, settings, it) }
        Toggle(model, settings, SettingsStore.BooleanSetting.FULL_SCREEN_ALARM)

        Section("The check")
        Toggle(model, settings, SettingsStore.BooleanSetting.SECOND_OPINION)
        listOf(
            SettingsStore.IntSetting.SECOND_OPINION_TIMEOUT,
            SettingsStore.IntSetting.REPEATED_FAILURE,
        ).forEach { Number(model, settings, it) }
        Text(
            text = "How close a pill has to look to count as matched is not a setting. A slider " +
                "that quietly loosens the check is a way to break it with no symptom.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Section("Home")
        listOf(
            SettingsStore.IntSetting.HOME_OFFSET,
            SettingsStore.IntSetting.HELD_REALARM,
            SettingsStore.IntSetting.AWAY_ALERT,
            SettingsStore.IntSetting.HOME_CHECK,
        ).forEach { Number(model, settings, it) }

        Section("Medicines and the box")
        listOf(
            SettingsStore.IntSetting.REORDER_AT,
            SettingsStore.IntSetting.PHOTO_RETENTION,
            SettingsStore.IntSetting.ORGANIZER_ROWS,
            SettingsStore.IntSetting.ORGANIZER_COLUMNS,
        ).forEach { Number(model, settings, it) }

        Section("This build")
        Text(
            text = "Exports are saved to ${model.exportFolder}.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Build ${stringResource(R.string.build_tag)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String) {
    SectionLabel(title)
    HairLine()
}

/**
 * The value with its unit on it, because a bare number is a number without a meaning. The dose
 * window is written with a plus-minus sign, since it is the same length both ways.
 */
private fun display(setting: SettingsStore.IntSetting, value: Int): String = when (setting) {
    SettingsStore.IntSetting.DOSE_WINDOW -> "±" + value + " h"
    else -> if (setting.unit.isBlank()) value.toString() else value.toString() + " " + setting.unit
}

@Composable
private fun Number(
    model: SettingsViewModel,
    settings: Settings,
    setting: SettingsStore.IntSetting,
) {
    val value = model.store.valueOf(settings, setting)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(setting.label, style = MaterialTheme.typography.bodyLarge)
            if (setting.note.isNotBlank()) {
                Text(
                    text = setting.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Stepper(
            value = display(setting, value),
            onDecrease = { model.nudge(setting, -1) },
            onIncrease = { model.nudge(setting, 1) },
            decreaseLabel = "Less",
            increaseLabel = "More",
        )
    }
}

/*
 * There is no size-reference row here any more. What a pill is measured against is not a setting
 * (user, 2026-12-04): it is asked on the screen that sends somebody to the camera, where the card
 * or the coin is in their hand, rather than chosen once in here and stale by the next photograph.
 * See SizeReferencePicker.
 */

@Composable
private fun Toggle(
    model: SettingsViewModel,
    settings: Settings,
    setting: SettingsStore.BooleanSetting,
) {
    val value = model.store.valueOf(settings, setting)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(setting.label, style = MaterialTheme.typography.bodyLarge)
            if (setting.note.isNotBlank()) {
                Text(
                    text = setting.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = value, onCheckedChange = { model.toggle(setting, it) })
    }
}

@Composable
private fun CaregiverFields(
    caregiver: CaregiverEntity?,
    nameOnMessages: String,
    onNameOnMessages: (String) -> Unit,
    onSave: (String, String) -> Unit,
) {
    var name by rememberSaveable(caregiver?.id) { mutableStateOf(caregiver?.name.orEmpty()) }
    var number by rememberSaveable(caregiver?.id) {
        mutableStateOf(caregiver?.mobileNumber.orEmpty())
    }
    // A card each, because these are two different people and a flat column of fields read as
    // though it were asking twice about the same one (user, 2026-12-05).
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QuietCard {
            SectionLabel("You")
            OutlinedTextField(
                value = nameOnMessages,
                onValueChange = onNameOnMessages,
                label = { Text("Your name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "A caregiver may be looking after more than one person, so every message " +
                    "starts with this.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        QuietCard {
            SectionLabel("Your caregiver")
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Caregiver's name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = number,
                onValueChange = { number = it },
                label = { Text("Mobile number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            PrimaryButton(
                label = "Save",
                enabled = name.isNotBlank() && number.isNotBlank(),
            ) { onSave(name, number) }
        }
    }
}
