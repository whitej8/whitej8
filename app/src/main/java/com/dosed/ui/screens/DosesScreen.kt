package com.dosed.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.ScheduledItem
import com.dosed.data.ScheduledSlot
import com.dosed.data.UnscheduledMedicine
import com.dosed.ui.common.Banner
import com.dosed.ui.common.BannerKind
import com.dosed.domain.DoseTimeFormat
import android.net.Uri
import com.dosed.ui.common.CameraRefusedBanner
import com.dosed.ui.common.Stepper
import com.dosed.ui.common.rememberCameraCapture
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.HairLine
import com.dosed.ui.common.appViewModelFactory
import kotlin.math.roundToInt

/**
 * All the dose times on one screen, with what is in each.
 *
 * A medicine moves between dose times, and between the two contents groups, by the same gesture:
 * press and hold it, then drag. Dragging it out of every dose time leaves it unscheduled, which
 * is what as-needed looks like (SPEC.md section 8).
 */
@Composable
fun DosesScreen(onBack: () -> Unit, onContinue: (() -> Unit)? = null) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: DosesViewModel =
        viewModel(factory = appViewModelFactory(app) { DosesViewModel(it) })
    val schedule by model.schedule.collectAsState()
    val timeEdit by model.timeEdit.collectAsState()
    val adding by model.adding.collectAsState()
    val autoSplit by model.autoSplit.collectAsState()
    val evenOffer by model.evenOffer.collectAsState()

    // Where each group of each dose time is on the screen, so a drag knows what it was dropped
    // on. Recorded on every layout, so it stays right while the screen scrolls. Deliberately not
    // snapshot state: nothing reads it while composing, only the drop does.
    val targets = remember { linkedMapOf<DosesViewModel.Target, Rect>() }
    var drag by remember { mutableStateOf<Drag?>(null) }

    fun dropAt(position: Offset) {
        val onto = targets.entries.firstOrNull { it.value.contains(position) }?.key
        val payload = drag?.payload
        drag = null
        if (onto == null || payload == null) return
        when (payload) {
            is Payload.Scheduled -> model.drop(payload.item, onto)
            is Payload.Loose -> model.drop(payload.medicine, onto)
        }
    }

    Box(Modifier.fillMaxWidth()) {
        DosedScreen(title = "Dose Times", onBack = onBack) {
            // The one switch on this screen: the day split in two, or every time by hand.
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        "Split the day automatically",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = if (autoSplit) {
                            "Two doses, twelve hours apart"
                        } else {
                            "Off, so you set each time"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = autoSplit, onCheckedChange = model::setAutoSplit)
            }
            HairLine()

            // One prompt, after a time is moved: the even day, spelled out, one tap away. The
            // gap between doses is what keeps each dose window clear of its neighbours, so an
            // even day is the one that works, but it is offered rather than imposed.
            evenOffer?.let { offer ->
                Banner(
                    kind = BannerKind.Info,
                    text = "These dose times are not evenly spaced.",
                    detail = "Evenly across the day: " +
                        offer.proposed.joinToString(", ") { DoseTimeFormat.label(it) },
                    actionLabel = "Space them evenly",
                    onAction = model::spaceEvenly,
                )
            }

            Text(
                text = "Press and hold a medicine to move it to another dose time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            schedule.slots.forEach { slot ->
                SlotBlock(
                    slot = slot,
                    targets = targets,
                    draggingItemId = (drag?.payload as? Payload.Scheduled)?.item?.itemId,
                    automatic = autoSplit,
                    onEditTime = {
                        if (autoSplit) {
                            // The pair moves together, so only the first one is ever picked.
                            model.editTime(schedule.slots.first().id, schedule.slots.first().minuteOfDay)
                        } else {
                            model.editTime(slot.id, slot.minuteOfDay)
                        }
                    },
                    onRemove = { model.removeSlot(slot.id) },
                    onPickUp = { item, start -> drag = Drag(Payload.Scheduled(item), start) },
                    onDragTo = { position -> drag = drag?.copy(position = position) },
                    onDrop = ::dropAt,
                )
            }

            // Always offered, split day or not: a medicine can only be dragged somewhere that
            // exists, so there has to be a way to make the somewhere.
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { model.editTime(null, 13 * 60) }) {
                    Text("Add a dose time")
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { model.startAdding() }) {
                    Text("Add Medication or Supplement")
                }
            }

            UnscheduledBlock(
                medicines = schedule.unscheduled,
                targets = targets,
                onPickUp = { medicine, start -> drag = Drag(Payload.Loose(medicine), start) },
                onDragTo = { position -> drag = drag?.copy(position = position) },
                onDrop = ::dropAt,
            )
            onContinue?.let {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = it,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Continue") }
            }
            Spacer(Modifier.height(24.dp))
        }

        // The medicine under the finger, drawn above everything else.
        drag?.let { current ->
            val density = LocalDensity.current
            Surface(
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            current.position.x.roundToInt() - with(density) { 40.dp.roundToPx() },
                            current.position.y.roundToInt() - with(density) { 18.dp.roundToPx() },
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = current.payload.label,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }

    adding?.let { entry ->
        AddMedicineDialog(
            entry = entry,
            slots = schedule.slots,
            onEdit = model::editAdding,
            onPhotographBottle = { model.readBottle(it) },
            onConfirm = model::confirmAdding,
            onCancel = model::cancelAdding,
        )
    }

    timeEdit?.let { edit ->
        TimeDialog(
            edit = edit,
            automatic = autoSplit,
            onPick = model::proposeTime,
            onConfirm = {
                // Moving one of an automatic pair moves both; adding a third is a new time.
                if (autoSplit && edit.slotId != null) {
                    model.shiftSplit(edit.minuteOfDay)
                    model.cancelTime()
                } else {
                    model.confirmTime()
                }
            },
            onCancel = model::cancelTime,
        )
    }
}

@Composable
private fun SlotBlock(
    slot: ScheduledSlot,
    targets: MutableMap<DosesViewModel.Target, Rect>,
    draggingItemId: Long?,
    automatic: Boolean,
    onEditTime: () -> Unit,
    onRemove: () -> Unit,
    onPickUp: (ScheduledItem, Offset) -> Unit,
    onDragTo: (Offset) -> Unit,
    onDrop: (Offset) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(text = slot.label, style = MaterialTheme.typography.titleLarge)
                    if (automatic) {
                        Text(
                            text = "Automatic",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onEditTime) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Change ${slot.label}")
                }
                if (slot.isEmpty && !automatic) {
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }

            SlotContents(
                target = DosesViewModel.Target.Slot(slot.id),
                items = slot.items,
                targets = targets,
                draggingItemId = draggingItemId,
                onPickUp = onPickUp,
                onDragTo = onDragTo,
                onDrop = onDrop,
            )
        }
    }
}

@Composable
private fun SlotContents(
    target: DosesViewModel.Target.Slot,
    items: List<ScheduledItem>,
    targets: MutableMap<DosesViewModel.Target, Rect>,
    draggingItemId: Long?,
    onPickUp: (ScheduledItem, Offset) -> Unit,
    onDragTo: (Offset) -> Unit,
    onDrop: (Offset) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { targets[target] = it.boundsInRoot() }
            .padding(top = 8.dp),
    ) {
        if (items.isEmpty()) {
            Text(
                text = "Nothing in this dose yet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = 36.dp).padding(top = 8.dp),
            )
        }
        items.forEach { item ->
            HorizontalDivider()
            DraggableRow(
                key = item,
                label = "${item.name} ${item.strength}".trim(),
                dimmed = item.itemId == draggingItemId,
                onPickUp = { start -> onPickUp(item, start) },
                onDragTo = onDragTo,
                onDrop = onDrop,
                trailing = {
                    Text(
                        text = "${item.count}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun UnscheduledBlock(
    medicines: List<UnscheduledMedicine>,
    targets: MutableMap<DosesViewModel.Target, Rect>,
    onPickUp: (UnscheduledMedicine, Offset) -> Unit,
    onDragTo: (Offset) -> Unit,
    onDrop: (Offset) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned {
                targets[DosesViewModel.Target.Unscheduled] = it.boundsInRoot()
            }
            .padding(top = 16.dp),
    ) {
        Text(
            text = "UNSCHEDULED",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Taken when needed: not in any dose and not reminded about. Press and " +
                "hold one to move it into a dose time.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        medicines.forEach { medicine ->
            HorizontalDivider()
            DraggableRow(
                key = medicine,
                label = "${medicine.name} ${medicine.strength}".trim(),
                dimmed = false,
                onPickUp = { start -> onPickUp(medicine, start) },
                onDragTo = onDragTo,
                onDrop = onDrop,
                trailing = {},
            )
        }
        if (medicines.isEmpty()) {
            Text(
                text = "Drop one here to stop reminding about it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = 36.dp).padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun DraggableRow(
    key: Any,
    label: String,
    dimmed: Boolean,
    onPickUp: (Offset) -> Unit,
    onDragTo: (Offset) -> Unit,
    onDrop: (Offset) -> Unit,
    trailing: @Composable () -> Unit,
) {
    var rowPosition by remember { mutableStateOf(Offset.Zero) }
    var pointer by remember { mutableStateOf(Offset.Zero) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .onGloballyPositioned { rowPosition = it.positionInRoot() }
            .dragAfterLongPress(
                key = key,
                onStart = { offset ->
                    pointer = rowPosition + offset
                    onPickUp(pointer)
                },
                onMove = { delta ->
                    pointer += delta
                    onDragTo(pointer)
                },
                onEnd = { onDrop(pointer) },
            )
            .background(
                if (dimmed) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                else Color.Transparent,
            ),
    ) {
        Icon(
            Icons.Outlined.DragIndicator,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/**
 * Setting a dose time, with what it would do to its neighbours worked out as the time is picked
 * rather than after it is applied. The warning never blocks: it says the consequence and the
 * button then reads "Use 9:40 AM" (SPEC.md section 8).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    automatic: Boolean = false,
    edit: DosesViewModel.TimeEdit,
    onPick: (Int) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = edit.minuteOfDay / 60,
        initialMinute = edit.minuteOfDay % 60,
        is24Hour = false,
    )
    val picked = state.hour * 60 + state.minute
    LaunchedEffect(picked) { onPick(picked) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (edit.slotId == null) "New dose time" else "Change the dose time") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimePicker(state = state)
                if (automatic && edit.slotId != null) {
                    Text(
                        text = "The other dose time moves with it, twelve hours later.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (edit.warning != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            edit.headline?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                            Text(
                                text = edit.warning,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(
                    if (edit.warning != null) {
                        "Use ${DoseTimeFormat.label(picked)}"
                    } else {
                        "Set ${DoseTimeFormat.label(picked)}"
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/**
 * A medicine or supplement typed in here, and put straight into a dose time.
 *
 * Supplements and over the counter items are in the same handful as the prescriptions, so leaving
 * them out would make the pill count wrong at every dose. That is why this says "medicine or
 * supplement": neither "medicine" nor "medication" covers a vitamin (SPEC.md section 7).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddMedicineDialog(
    entry: DosesViewModel.AddMedicine,
    slots: List<ScheduledSlot>,
    onEdit: ((DosesViewModel.AddMedicine) -> DosesViewModel.AddMedicine) -> Unit,
    onPhotographBottle: (Uri) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberCameraCapture { taken ->
        if (taken) pending?.let(onPhotographBottle)
    }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Add Medication or Supplement") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The label first, because typing a drug name off a bottle is where the
                // spelling goes wrong, and the name is what every message says.
                OutlinedButton(
                    onClick = {
                        val uri = newBottlePhotoUri(context)
                        pending = uri
                        camera.launch(uri)
                    },
                    enabled = !entry.reading,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(if (entry.reading) "Reading the label" else "Photograph the bottle") }
                if (camera.refused) CameraRefusedBanner()
                entry.couldNotRead?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedTextField(
                    value = entry.name,
                    onValueChange = { name -> onEdit { it.copy(name = name) } },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = entry.strength,
                    onValueChange = { strength -> onEdit { it.copy(strength = strength) } },
                    label = { Text("Strength, if it has one") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "How many you take",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Stepper(
                        value = entry.count.toString(),
                        onDecrease = {
                            onEdit { it.copy(count = (it.count - 1).coerceAtLeast(1)) }
                        },
                        onIncrease = {
                            onEdit { it.copy(count = (it.count + 1).coerceAtMost(20)) }
                        },
                        decreaseLabel = "One fewer",
                        increaseLabel = "One more",
                    )
                }
                Text(
                    text = "WHEN IT IS TAKEN",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // They wrap onto another line rather than being squeezed: a third dose time
                // used to crush the last chip into one letter per line.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    slots.forEach { slot ->
                        FilterChip(
                            selected = slot.id in entry.slotIds,
                            onClick = {
                                onEdit {
                                    it.copy(
                                        slotIds = if (slot.id in it.slotIds) {
                                            it.slotIds - slot.id
                                        } else {
                                            it.slotIds + slot.id
                                        },
                                    )
                                }
                            },
                            label = { Text(slot.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = entry.canSave) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/**
 * Press and hold, then drag. The same gesture moves a medicine between dose times and between
 * the two groups, which is why there is one of these rather than a menu of destinations.
 */
private fun Modifier.dragAfterLongPress(
    key: Any,
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
): Modifier = this.pointerInput(key) {
    detectDragGesturesAfterLongPress(
        onDragStart = onStart,
        onDrag = { change, delta ->
            change.consume()
            onMove(delta)
        },
        onDragEnd = onEnd,
        onDragCancel = onEnd,
    )
}

/**
 * Somewhere for the system camera to write a bottle label. It is read once and deleted: the only
 * photographs this app keeps are the reference pills and an override's dose photo.
 */
private fun newBottlePhotoUri(context: android.content.Context): Uri {
    val folder = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
    val file = java.io.File(folder, "label-${System.currentTimeMillis()}.jpg")
    return androidx.core.content.FileProvider.getUriForFile(
        context,
        "${context.packageName}.files",
        file,
    )
}

private sealed interface Payload {
    val label: String

    data class Scheduled(val item: ScheduledItem) : Payload {
        override val label: String get() = "${item.name} ${item.strength}".trim()
    }

    data class Loose(val medicine: UnscheduledMedicine) : Payload {
        override val label: String get() = "${medicine.name} ${medicine.strength}".trim()
    }
}

private data class Drag(val payload: Payload, val position: Offset)
