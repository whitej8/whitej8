package com.dosed.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.data.ScheduleView
import com.dosed.data.ScheduledItem
import com.dosed.data.UnscheduledMedicine
import com.dosed.domain.ScheduleWarning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The dose editor: which medicines are in which dose time, and when each dose time is.
 */
class DosesViewModel(app: DosedApp) : ViewModel() {

    private val repository = app.schedule

    val schedule: StateFlow<ScheduleView> = repository.schedule()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScheduleView(emptyList(), emptyList()),
        )

    /** Where a dragged medicine can be dropped. */
    sealed interface Target {
        /** A dose time, and which of its two groups. */
        data class Group(val slotId: Long, val requiresImage: Boolean) : Target

        /** Out of every dose time: not reminded about, still loggable. */
        data object Unscheduled : Target
    }

    /** A dose time being set, with what it would do to its neighbours. */
    data class TimeEdit(
        val slotId: Long?,
        val minuteOfDay: Int,
        val warning: String?,
    )

    private val _timeEdit = MutableStateFlow<TimeEdit?>(null)
    val timeEdit: StateFlow<TimeEdit?> = _timeEdit.asStateFlow()

    fun editTime(slotId: Long?, minuteOfDay: Int) {
        _timeEdit.value = TimeEdit(slotId, minuteOfDay, warning = null)
    }

    /** Picking a time does not apply it: the warning is worked out first, and then confirmed. */
    fun proposeTime(minuteOfDay: Int) {
        val current = _timeEdit.value ?: return
        val others = schedule.value.slots
            .filterNot { it.id == current.slotId }
            .map { it.minuteOfDay }
        _timeEdit.value = current.copy(
            minuteOfDay = minuteOfDay,
            warning = ScheduleWarning.crowding(minuteOfDay, others),
        )
    }

    fun confirmTime() {
        val edit = _timeEdit.value ?: return
        _timeEdit.value = null
        viewModelScope.launch {
            if (edit.slotId == null) {
                repository.addSlot(edit.minuteOfDay)
            } else {
                repository.setSlotTime(edit.slotId, edit.minuteOfDay)
            }
        }
    }

    fun cancelTime() {
        _timeEdit.value = null
    }

    fun drop(item: ScheduledItem, onto: Target) {
        viewModelScope.launch {
            when (onto) {
                is Target.Group -> {
                    val slot = schedule.value.slots.firstOrNull { slotHolds(it.id, item.itemId) }
                    if (slot?.id != onto.slotId) repository.moveToSlot(item.itemId, onto.slotId)
                    if (item.requiresImage != onto.requiresImage) {
                        repository.setRequiresImage(item.medicineId, onto.requiresImage)
                    }
                }

                Target.Unscheduled -> repository.unschedule(item.itemId)
            }
        }
    }

    fun drop(medicine: UnscheduledMedicine, onto: Target) {
        if (onto !is Target.Group) return
        viewModelScope.launch {
            repository.schedule(medicine.medicineId, onto.slotId)
            if (medicine.requiresImage != onto.requiresImage) {
                repository.setRequiresImage(medicine.medicineId, onto.requiresImage)
            }
        }
    }

    fun changeCount(item: ScheduledItem, by: Int) {
        viewModelScope.launch { repository.setCount(item.itemId, item.count + by) }
    }

    fun removeSlot(slotId: Long) {
        viewModelScope.launch { repository.removeSlot(slotId) }
    }

    private fun slotHolds(slotId: Long, itemId: Long): Boolean =
        schedule.value.slots.first { it.id == slotId }
            .let { slot -> (slot.needsImage + slot.noImage).any { it.itemId == itemId } }
}
