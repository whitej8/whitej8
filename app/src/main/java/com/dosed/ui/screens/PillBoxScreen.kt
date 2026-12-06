package com.dosed.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.ScheduleView
import com.dosed.data.StockLine
import com.dosed.data.db.entities.DoseEventEntity
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.ui.common.Banner
import com.dosed.ui.common.BannerKind
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.PrimaryButton
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.common.dosed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** What one square of the week can be. Never empty: an empty square says nothing at all. */
private enum class Square { DOSED, DOSED_LATE, NOW, WAITING_FOR_HOME, BY_HAND, MISSED, TO_COME }

class PillBoxViewModel(private val app: DosedApp) : ViewModel() {

    val schedule: StateFlow<ScheduleView> = app.schedule.schedule()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScheduleView(emptyList(), emptyList()),
        )

    /** A fortnight of events is more than the week needs and keeps the query simple. */
    val events: StateFlow<List<DoseEventEntity>> = app.database.doseLog().recent(120)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val stock: StateFlow<List<StockLine>> = app.stock.lines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Which open doses are being held for home, so the week can say so rather than guess. */
    private val _waitingForHome = MutableStateFlow<Set<Long>>(emptySet())
    val waitingForHome: StateFlow<Set<Long>> = _waitingForHome.asStateFlow()

    init {
        viewModelScope.launch {
            _waitingForHome.value = app.database.doseLog().allAlarmState()
                .filter { it.waitingForHome }
                .map { it.eventId }
                .toSet()
        }
    }

    /**
     * Filling the box moves pills from the bottle into the box and consumes nothing. That is what
     * makes a reorder visible while a full box still stands between somebody and running out
     * (SPEC.md section 11).
     */
    fun refill() {
        viewModelScope.launch { app.stock.refillWeek() }
    }
}

/**
 * The week as the box itself: a column per day, a row per dose time.
 *
 * Every square carries a mark, because a square left blank is a square that has to be guessed at:
 * a dose still to come is a grey tick, not nothing. The one being asked for right now is the
 * heaviest mark on the screen.
 */
@Composable
fun PillBoxScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: PillBoxViewModel =
        viewModel(factory = appViewModelFactory(app) { PillBoxViewModel(it) })
    val schedule by model.schedule.collectAsState()
    val events by model.events.collectAsState()
    val stock by model.stock.collectAsState()
    val waiting by model.waitingForHome.collectAsState()

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val monday = today.with(DayOfWeek.MONDAY)
    val days = (0..6).map { monday.plusDays(it.toLong()) }
    val dayFormat = DateTimeFormatter.ofPattern("d MMMM", Locale.US)

    // A day before anything was ever logged was not missed: the app was not watching yet.
    val trackedFrom = events.minOfOrNull { it.scheduledUtcMillis }
        ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val squares = schedule.slots.associateWith { slot ->
        days.map { day -> squareFor(slot.id, day, events, zone, today, trackedFrom, waiting) }
    }
    val counts = squares.values.flatten().groupingBy { it }.eachCount()

    DosedScreen(title = "Pill box", onBack = onBack) {
        Text(
            text = buildString {
                append(monday.dayOfMonth)
                append(" to ")
                append(dayFormat.format(monday.plusDays(6)))
                val done = counts[Square.DOSED] ?: 0
                val late = counts[Square.DOSED_LATE] ?: 0
                val missed = counts[Square.MISSED] ?: 0
                val hand = counts[Square.BY_HAND] ?: 0
                append(" · ")
                append("${done + late} DOSED")
                if (missed > 0) append(", $missed missed")
                if (hand > 0) append(", $hand by hand")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = dosed().muted,
        )

        if (schedule.slots.isEmpty()) {
            Banner(
                kind = BannerKind.Info,
                text = "No dose times yet, so there is no week to fill.",
            )
            return@DosedScreen
        }

        // The day letters, above the grid, with the time column's width held open for them.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(78.dp))
            days.forEach { day ->
                Text(
                    text = day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (day == today) MaterialTheme.colorScheme.primary else dosed().muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        schedule.slots.forEach { slot ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = DoseTimeFormat.label(slot.minuteOfDay),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.width(78.dp),
                )
                squares[slot].orEmpty().forEachIndexed { index, square ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(3.dp)
                            .aspectRatio(1f),
                        contentAlignment = Alignment.Center,
                    ) { SquareMark(square, isToday = days[index] == today) }
                }
            }
        }

        SectionLabel("What the marks mean")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Square.entries.forEach { square ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        SquareMark(square, isToday = false)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(square.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        val low = stock.filter { it.needsReorder }
        low.forEach {
            Banner(
                kind = BannerKind.Warn,
                text = "${it.name}: ${it.inBottle} left. Time to reorder.",
            )
        }

        Spacer(Modifier.height(4.dp))
        PrimaryButton("Refill now") { model.refill() }
        Text(
            text = "Sets the box back to a full week. Nothing is counted as used until a dose " +
                "is taken.",
            style = MaterialTheme.typography.bodySmall,
            color = dosed().muted,
        )
    }
}

private val Square.label: String
    get() = when (this) {
        Square.DOSED -> "DOSED"
        Square.DOSED_LATE -> "DOSED late"
        Square.NOW -> "Dose Now"
        Square.WAITING_FOR_HOME -> "Waiting for home"
        Square.BY_HAND -> "Manual review"
        Square.MISSED -> "Missed"
        Square.TO_COME -> "To come"
    }

/** One compartment. The shape says which state it is in, not just the colour. */
@Composable
private fun SquareMark(square: Square, isToday: Boolean) {
    val colors = dosed()
    val shape = RoundedCornerShape(9.dp)
    val background = when (square) {
        Square.DOSED -> MaterialTheme.colorScheme.primaryContainer
        Square.DOSED_LATE -> MaterialTheme.colorScheme.primaryContainer
        Square.NOW -> colors.hero
        Square.WAITING_FOR_HOME -> colors.infoBackground
        Square.BY_HAND -> MaterialTheme.colorScheme.surfaceVariant
        Square.MISSED -> colors.dangerBackground
        Square.TO_COME -> colors.track
    }
    val mark = when (square) {
        Square.DOSED, Square.DOSED_LATE -> MaterialTheme.colorScheme.primary
        Square.NOW -> Color.White
        Square.WAITING_FOR_HOME -> colors.onInfo
        Square.BY_HAND -> colors.muted
        Square.MISSED -> colors.dangerEdge
        Square.TO_COME -> colors.muted
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(background, shape)
            .then(
                if (isToday && square != Square.NOW) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (square) {
            Square.DOSED, Square.NOW -> Icon(
                Icons.Filled.Check,
                contentDescription = square.label,
                tint = mark,
                modifier = Modifier.size(20.dp),
            )

            Square.DOSED_LATE -> Text(
                "L",
                style = MaterialTheme.typography.labelMedium,
                color = mark,
            )

            Square.WAITING_FOR_HOME -> Icon(
                Icons.Filled.Home,
                contentDescription = square.label,
                tint = mark,
                modifier = Modifier.size(18.dp),
            )

            Square.BY_HAND -> Text(
                "H",
                style = MaterialTheme.typography.labelMedium,
                color = mark,
            )

            Square.MISSED -> Icon(
                Icons.Filled.Close,
                contentDescription = square.label,
                tint = mark,
                modifier = Modifier.size(18.dp),
            )

            // Upcoming is the same tick as a dose that is done, in grey: a square with a mark
            // in it says which state it is in, and an empty square says nothing at all.
            Square.TO_COME -> Icon(
                Icons.Filled.Check,
                contentDescription = square.label,
                tint = mark,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun squareFor(
    slotId: Long,
    day: LocalDate,
    events: List<DoseEventEntity>,
    zone: ZoneId,
    today: LocalDate,
    trackedFrom: LocalDate?,
    waitingForHome: Set<Long>,
): Square {
    val event = events.firstOrNull {
        it.slotId == slotId &&
            Instant.ofEpochMilli(it.scheduledUtcMillis).atZone(zone).toLocalDate() == day
    }
    return when (event?.status) {
        DoseStatus.TAKEN -> Square.DOSED
        DoseStatus.RECORDED_LATE -> Square.DOSED_LATE
        DoseStatus.CLEARED_BY_HAND -> Square.BY_HAND
        DoseStatus.MISSED -> Square.MISSED
        DoseStatus.OPEN ->
            if (event.id in waitingForHome) Square.WAITING_FOR_HOME else Square.NOW

        null -> {
            val watched = trackedFrom != null && !day.isBefore(trackedFrom)
            if (day.isBefore(today) && watched) Square.MISSED else Square.TO_COME
        }
    }
}
