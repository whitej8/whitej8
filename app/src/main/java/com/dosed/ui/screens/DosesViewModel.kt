package com.dosed.ui.screens

import android.net.Uri
import com.dosed.data.importing.LabelOcr
import com.dosed.domain.PrescriptionParser
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.data.ScheduleView
import com.dosed.data.ScheduledItem
import com.dosed.data.UnscheduledMedicine
import com.dosed.data.settings.SettingsStore
import com.dosed.domain.DoseWindows
import com.dosed.domain.EvenSplit
import com.dosed.domain.ScheduleWarning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The dose editor: which medicines are in which dose time, and when each dose time is.
 */
class DosesViewModel(private val app: DosedApp) : ViewModel() {

    private val repository = app.schedule
    private val medicines = app.medicines

    val schedule: StateFlow<ScheduleView> = repository.schedule()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScheduleView(emptyList(), emptyList()),
        )

    /**
     * Two doses, twelve hours apart, with the times not set by hand.
     *
     * While it is on, the second dose time follows the first: moving the morning moves the
     * evening with it. Turning it on reshapes the day, and no medicine is lost by that: anything
     * in a dose time that goes moves to the nearer of the two that stay.
     *
     * If the schedule says otherwise, the schedule wins and this turns itself off, because an
     * import that found three dose times has found three dose times.
     */
    val autoSplit: StateFlow<Boolean> = app.settings.settings
        .map { it.autoSplitDay }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    init {
        viewModelScope.launch {
            if (!app.settings.current().autoSplitDay) return@launch
            val slots = app.database.schedule().slotList().map { it.minuteOfDay }.sorted()
            val splits = slots.size == 2 && DoseWindows.gapBetween(slots[0], slots[1]) == 12 * 60
            if (splits) return@launch

            if (slots.size < 2) {
                // The switch is on and the day is not split yet, so split it: 9 AM and 9 PM on a
                // phone with nothing set. Without this the screen says two doses, twelve hours
                // apart, shows none, and hides the way to add one, which is a dead end.
                reshapeToTwelveHours()
            } else {
                // Two or more times that disagree with the switch: the schedule wins and the
                // switch turns itself off, because an import that found three dose times has
                // found three dose times. Nothing is moved behind the person doing this.
                app.settings.setBoolean(SettingsStore.BooleanSetting.AUTO_SPLIT, false)
            }
        }
    }

    fun setAutoSplit(on: Boolean) {
        viewModelScope.launch {
            app.settings.setBoolean(SettingsStore.BooleanSetting.AUTO_SPLIT, on)
            if (on) reshapeToTwelveHours()
        }
    }

    /** The day as two doses twelve hours apart, anchored on the earliest time already set. */
    private suspend fun reshapeToTwelveHours() {
        val existing = app.database.schedule().slotList().sortedBy { it.minuteOfDay }
        val anchor = existing.firstOrNull()?.minuteOfDay ?: (9 * 60)
        val second = (anchor + 12 * 60) % (24 * 60)

        val first = existing.firstOrNull()?.also { repository.setSlotTime(it.id, anchor) }
        val keepId = first?.id ?: repository.addSlot(anchor)
        val secondId = existing.drop(1).firstOrNull()?.also { repository.setSlotTime(it.id, second) }?.id
            ?: repository.addSlot(second)

        // Everything in a dose time that is going moves to the nearer of the two that stay.
        for (slot in existing.drop(2)) {
            val toFirst = DoseWindows.gapBetween(slot.minuteOfDay, anchor) <=
                DoseWindows.gapBetween(slot.minuteOfDay, second)
            app.database.schedule().itemList(slot.id).forEach { item ->
                repository.moveToSlot(item.id, if (toFirst) keepId else secondId)
            }
            repository.removeSlot(slot.id)
        }
    }

    /** With the day split, moving one dose time moves the other with it. */
    fun shiftSplit(minuteOfDay: Int) {
        viewModelScope.launch {
            val slots = app.database.schedule().slotList().sortedBy { it.minuteOfDay }
            val anchor = ((minuteOfDay % (24 * 60)) + 24 * 60) % (24 * 60)
            slots.firstOrNull()?.let { repository.setSlotTime(it.id, anchor) }
            slots.drop(1).firstOrNull()?.let {
                repository.setSlotTime(it.id, (anchor + 12 * 60) % (24 * 60))
            }
        }
    }

    /** Where a dragged medicine can be dropped. */
    sealed interface Target {
        /** A dose time. */
        data class Slot(val slotId: Long) : Target

        /** Out of every dose time: not reminded about, still loggable. */
        data object Unscheduled : Target
    }

    /** A dose time being set, with what it would do to its neighbours. */
    data class TimeEdit(
        val slotId: Long?,
        val minuteOfDay: Int,
        val warning: String?,
        /** The same thing at a glance: how far apart the two times would be. */
        val headline: String? = null,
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
            headline = ScheduleWarning.headline(minuteOfDay, others),
        )
    }

    fun confirmTime() {
        val edit = _timeEdit.value ?: return
        _timeEdit.value = null
        viewModelScope.launch {
            if (edit.slotId == null) {
                repository.addSlot(edit.minuteOfDay)
                // A third dose time is not a day split in two any more, so the switch follows the
                // schedule rather than the schedule being held to the switch.
                if (app.database.schedule().slotList().size > 2) {
                    app.settings.setBoolean(SettingsStore.BooleanSetting.AUTO_SPLIT, false)
                }
            } else {
                repository.setSlotTime(edit.slotId, edit.minuteOfDay)
            }
            // Asked after the move, not before: the day it is asked about is the day as it now
            // stands. An even day offers nothing, so nothing appears.
            offerEvenDay()
        }
    }

    fun cancelTime() {
        _timeEdit.value = null
    }

    /**
     * An even day to offer, after a time was moved by hand and left the day lopsided.
     *
     * A prompt rather than a rearrangement: moving one time is deliberate, and the other times
     * are the person's too (user, 2026-12-02). Null means there is nothing to offer, which is
     * the case whenever the times are already even.
     */
    data class EvenOffer(val proposed: List<Int>)

    private val _evenOffer = MutableStateFlow<EvenOffer?>(null)
    val evenOffer: StateFlow<EvenOffer?> = _evenOffer.asStateFlow()

    private suspend fun offerEvenDay() {
        val minutes = app.database.schedule().slotList().map { it.minuteOfDay }
        _evenOffer.value = EvenSplit.offerFor(minutes)?.let(::EvenOffer)
    }

    /** Take the offer: the earliest time stays and the rest of the day moves to meet it. */
    fun spaceEvenly() {
        val offer = _evenOffer.value ?: return
        _evenOffer.value = null
        viewModelScope.launch {
            val slots = app.database.schedule().slotList().sortedBy { it.minuteOfDay }
            slots.zip(offer.proposed).forEach { (slot, minuteOfDay) ->
                repository.setSlotTime(slot.id, minuteOfDay)
            }
        }
    }


    fun drop(item: ScheduledItem, onto: Target) {
        viewModelScope.launch {
            when (onto) {
                is Target.Slot -> repository.moveToSlot(item.itemId, onto.slotId)
                Target.Unscheduled -> repository.unschedule(item.itemId)
            }
        }
    }

    fun drop(medicine: UnscheduledMedicine, onto: Target) {
        if (onto !is Target.Slot) return
        viewModelScope.launch { repository.schedule(medicine.medicineId, onto.slotId) }
    }

    /*
     * There is deliberately no way to change a count here.
     *
     * How many of something to take is the prescription talking, not a preference, and a stepper
     * beside it invites a number nobody prescribed. The amount is shown and nothing else: the way
     * to change it is to correct the medicine against the line it was read from (user, 2026-11-29).
     */

    /** A medicine or supplement typed in here, and put straight into a dose time. */
    data class AddMedicine(
        val name: String = "",
        val strength: String = "",
        /**
         * Every dose time it is taken at.
         *
         * A set, not one answer: one medicine at every dose time of the day is ordinary, and a
         * dialog that only takes one would have to be reopened for each (user, 2026-12-04).
         */
        val slotIds: Set<Long> = emptySet(),

        /**
         * How many are taken at that time. Asked for rather than assumed: a dose of two is as
         * ordinary as a dose of one, and a count the app invented is a count nobody checked
         * (user, 2026-12-03).
         */
        val count: Int = 1,
        /** True while the bottle label is being read, so the dialog can say so. */
        val reading: Boolean = false,
        val couldNotRead: String? = null,
    ) {
        /**
         * A name, and at least one dose time.
         *
         * There is no as-needed answer here: a medicine with no dose time is not reminded
         * about, not checked and not counted, so the app does not track one (user, 2026-12-04).
         */
        val canSave: Boolean get() = name.isNotBlank() && slotIds.isNotEmpty()
    }

    private val _adding = MutableStateFlow<AddMedicine?>(null)
    val adding: StateFlow<AddMedicine?> = _adding.asStateFlow()

    /**
     * One button for the whole screen, and nothing answered in advance.
     *
     * It used to open on the FIRST dose time, so a supplement meant for the evening was filed in
     * the morning and the evening row looked as though nothing had happened. Nothing was dropped
     * and no screen was stale: the preselected answer was simply wrong, and saving it took one
     * tap. A button inside each dose time fixed that by carrying the answer, and then there were
     * five buttons doing one job, so there is one again and the dialog asks (user, 2026-12-04).
     */
    fun startAdding() {
        _adding.value = AddMedicine()
    }

    fun editAdding(change: (AddMedicine) -> AddMedicine) {
        _adding.value = _adding.value?.let(change)
    }

    fun cancelAdding() {
        _adding.value = null
    }

    fun confirmAdding() {
        val entry = _adding.value ?: return
        if (!entry.canSave) return
        _adding.value = null
        viewModelScope.launch {
            val id = medicines.add(entry.name, entry.strength)
            // The same count at each dose time it was ticked for. Different amounts at different
            // times do happen, and that is edited per dose time afterwards (section 8).
            entry.slotIds.forEach { repository.schedule(id, it, entry.count.coerceAtLeast(1)) }
        }
    }

    /**
     * The bottle label, read the way an import reads one.
     *
     * Typing a drug name from a label is where the spelling goes wrong, and the name is what the
     * dose screen and every message say. The same OCR and the same parser the import uses are
     * already here, so the label fills the fields in and they stay editable.
     */
    fun readBottle(image: Uri) {
        _adding.value = _adding.value?.copy(reading = true, couldNotRead = null) ?: return
        viewModelScope.launch {
            val outcome = LabelOcr(app).read(image) as? LabelOcr.Outcome.Text
            val read = outcome?.value?.let {
                PrescriptionParser.parse(it).medicines.firstOrNull()
            }
            _adding.value = _adding.value?.let { entry ->
                when {
                    read != null -> entry.copy(
                        reading = false,
                        couldNotRead = null,
                        name = read.name,
                        strength = read.strength,
                        count = read.countPerDose.coerceAtLeast(1),
                    )

                    // A supplement tub carries a name and nothing else: no strength, no
                    // directions, so there is nothing for the parser to recognise. The largest
                    // type on the label is the product name often enough to be worth offering,
                    // and it goes in as a filled-in field to correct. Nothing is said about the
                    // rest: the empty fields are in front of them, and a warning about a field
                    // they can already see is text to work out for nothing (user, 2026-12-04).
                    outcome?.biggest != null -> entry.copy(
                        reading = false,
                        name = outcome.biggest,
                    )

                    else -> entry.copy(
                        reading = false,
                        couldNotRead = "Nothing could be read on that label. Fill the frame " +
                            "with it, or enter it by hand.",
                    )
                }
            }
        }
    }

    fun removeSlot(slotId: Long) {
        viewModelScope.launch { repository.removeSlot(slotId) }
    }

}
