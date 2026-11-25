package com.dosed.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.dose.toPixels
import com.dosed.vision.OrganizerCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class OrganizerViewModel(private val app: DosedApp) : ViewModel() {

    data class Line(val day: String, val expected: Int, val found: Int, val right: Boolean)

    data class State(
        val rows: Int = 7,
        val columns: Int = 1,
        val checking: Boolean = false,
        val lines: List<Line> = emptyList(),
        val problem: String? = null,
        val fix: String? = null,
        val filled: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = app.settings.current()
            _state.value = _state.value.copy(
                rows = settings.organizerRows,
                columns = settings.organizerColumns,
            )
        }
    }

    fun photoFile(): File = File(app.cacheDir, "shared").apply { mkdirs() }
        .let { File(it, "box-${System.currentTimeMillis()}.jpg") }

    fun photoUri(file: File): Uri = androidx.core.content.FileProvider.getUriForFile(
        app,
        "${app.packageName}.files",
        file,
    )

    fun read(file: File) {
        _state.value = _state.value.copy(checking = true, problem = null, lines = emptyList())
        viewModelScope.launch {
            val expectedPerDay = expectedPerDay()
            val result = withContext(Dispatchers.Default) {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    ?: return@withContext null
                OrganizerCheck.read(
                    bitmap.toPixels(),
                    _state.value.rows,
                    _state.value.columns,
                )
            }
            file.delete()

            when (result) {
                null -> _state.value = _state.value.copy(
                    checking = false,
                    problem = "That photograph could not be read.",
                    fix = "Take it again with the box filling the frame.",
                )

                is OrganizerCheck.Result.TooHard -> _state.value = _state.value.copy(
                    checking = false,
                    problem = result.reason,
                    fix = result.fix,
                )

                is OrganizerCheck.Result.Read -> _state.value = _state.value.copy(
                    checking = false,
                    lines = result.compartments.mapIndexed { index, compartment ->
                        Line(
                            day = DAYS.getOrElse(index) { "Compartment ${index + 1}" },
                            expected = expectedPerDay,
                            found = compartment.pillCount,
                            right = OrganizerCheck.matches(compartment, expectedPerDay),
                        )
                    },
                )
            }
        }
    }

    /** What one day in the box should hold: every pill from every dose time of a day. */
    private suspend fun expectedPerDay(): Int {
        val items = app.database.schedule().allItemsNow()
        val medicines = app.database.medicines().activeList().associateBy { it.id }
        return items.sumOf { item ->
            if (medicines[item.medicationId]?.requiresImage == true) item.count else 0
        }
    }

    /**
     * Filling the box moves pills from the bottle; it consumes nothing. That is what makes a
     * reorder visible at the moment the bottle is low with a full box still ahead of you.
     */
    fun recordFill() {
        viewModelScope.launch {
            val items = app.database.schedule().allItemsNow()
            val days = _state.value.rows * _state.value.columns
            for (item in items) {
                app.stock.fillBox(item.medicationId, item.count * days)
            }
            _state.value = _state.value.copy(filled = true)
        }
    }

    private companion object {
        val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    }
}

/**
 * The pill box check: photograph the filled box and have each compartment checked against its
 * dose. A failed compartment reports which day and what is wrong, and like a dose it can be
 * overridden (SPEC.md section 11).
 */
@Composable
fun OrganizerScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: OrganizerViewModel =
        viewModel(factory = appViewModelFactory(app) { OrganizerViewModel(it) })
    val state by model.state.collectAsState()
    var pending by remember { mutableStateOf<File?>(null) }

    val takePhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { taken -> if (taken) pending?.let(model::read) }

    DosedScreen(title = "Pill box", onBack = onBack) {
        Text(
            text = "${state.rows} by ${state.columns}. Photograph it filled, and each " +
                "compartment is checked against a day's doses.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                val file = model.photoFile()
                pending = file
                takePhoto.launch(model.photoUri(file))
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Photograph the box") }

        state.problem?.let { problem ->
            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(problem, style = MaterialTheme.typography.titleMedium)
                    state.fix?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        if (state.lines.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            state.lines.forEach { line ->
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(line.day, Modifier.weight(1f))
                    Text(
                        text = if (line.right) {
                            "Looks right"
                        } else {
                            "${line.found} where ${line.expected} should be"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (line.right) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = model::recordFill,
                enabled = !state.filled,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (state.filled) "Filled" else "I filled it from the bottles") }
            Text(
                text = "Filling moves pills from the bottle to the box. Nothing is used up until " +
                    "a dose is taken.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
