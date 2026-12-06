package com.dosed.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.ScheduleView
import com.dosed.data.ScheduledSlot
import com.dosed.data.db.entities.CaregiverEntity
import com.dosed.data.db.entities.DoseEventEntity
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.data.settings.Settings
import com.dosed.domain.DoseSchedule
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.RefillNotice
import com.dosed.ui.Destinations
import com.dosed.ui.common.Banner
import com.dosed.ui.common.BannerKind
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.DosedTick
import com.dosed.ui.common.HairLine
import com.dosed.ui.common.HeroCard
import com.dosed.ui.common.PermissionBanners
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.common.dosed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class TodayViewModel(private val app: DosedApp) : ViewModel() {

    val medicines: StateFlow<List<MedicationEntity>> = app.database.medicines().active()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val schedule: StateFlow<ScheduleView> = app.schedule.schedule()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScheduleView(emptyList(), emptyList()),
        )

    val settings: StateFlow<Settings> = app.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    /** Every dose event of the last two days, which is what Today's rows read. */
    val events: StateFlow<List<DoseEventEntity>> = app.database.doseLog().recent(40)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** A text that could not be sent at all is said out loud: silence is the worst failure. */
    val unsentTexts: StateFlow<Int> = app.caregiver.failedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _lapsed = MutableStateFlow<List<MedicationEntity>>(emptyList())
    val lapsed: StateFlow<List<MedicationEntity>> = _lapsed.asStateFlow()

    /**
     * Refills that lapse soon, with how many days are left.
     *
     * Ahead of the date only. Once it has passed nothing is said about it at all: a date two
     * months gone is noise on a screen whose job is the next dose (user, 2026-12-02).
     */
    private val _refills = MutableStateFlow<List<RefillSoon>>(emptyList())
    val refills: StateFlow<List<RefillSoon>> = _refills.asStateFlow()

    /**
     * Medicines with no reference photograph yet.
     *
     * Their doses do not sound, so this is the only thing on screen that says why. A silent
     * alarm is the failure this app exists to prevent, and a silence nobody can see is worse
     * than a noisy one.
     */
    val unphotographed: StateFlow<List<MedicationEntity>> =
        app.database.medicines().needingReferences()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _away = MutableStateFlow(false)
    val away: StateFlow<Boolean> = _away.asStateFlow()

    private val _caregiver = MutableStateFlow<CaregiverEntity?>(null)

    /** The name, because a caregiver is called by name and never by the word caregiver. */
    val caregiverName: StateFlow<String?> = _caregiver
        .map { it?.name }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            app.coordinator.tick()

            val today = LocalDate.now()
            _lapsed.value = app.database.medicines().activeList().filter { medicine ->
                medicine.validUntilEpochDay
                    ?.let { LocalDate.ofEpochDay(it).isBefore(today) } ?: false
            }
            // A pharmacy errand, not a dose: said here as part of the ordinary day, and never
            // during an import, where it would interrupt a prescription being checked.
            _refills.value = app.database.medicines().activeList()
                .mapNotNull { medicine ->
                    // A finished course needs no refill: it said so at its last dose and that is
                    // the end of it.
                    val courseOver = medicine.courseDays != null &&
                        medicine.courseStartedEpochDay != null &&
                        LocalDate.ofEpochDay(
                            medicine.courseStartedEpochDay + medicine.courseDays - 1,
                        ).isBefore(today)
                    if (courseOver) return@mapNotNull null

                    val date = medicine.refillsByEpochDay?.let(LocalDate::ofEpochDay)
                    val left = RefillNotice.daysLeft(date, today) ?: return@mapNotNull null
                    RefillSoon(medicine.name, date!!, left)
                }
                .sortedBy { it.daysLeft }

            _away.value = app.home.isAwayFromHome()
            _caregiver.value = app.database.caregivers().list().firstOrNull()
        }
    }

    /** The call button, which is the one thing in the app that leaves it on purpose. */
    fun callCaregiver() {
        val number = _caregiver.value?.mobileNumber ?: return
        app.startActivity(
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** One tap, and its alarms are armed again immediately. */
    fun renewed(medicine: MedicationEntity) {
        viewModelScope.launch {
            app.database.medicines().update(medicine.copy(validUntilEpochDay = null))
            refresh()
        }
    }
}

/**
 * What the dose card is saying right now.
 *
 * There are only three answers, and they all occupy the same place on the screen at the same
 * size: a dose that can be taken, a dose that cannot be taken yet, and no dose times at all. The
 * previous build offered the button in all three cases, so a tap during the gap between doses did
 * nothing at all (SPEC.md section 2).
 */
private sealed interface Hero {
    data class Live(
        val eventId: Long,
        val heading: String,
        val pills: Int,
        val lines: List<String>,
        val alsoTake: String?,
        val takeBy: String,
        val remaining: String,
    ) : Hero

    data class Waiting(
        val heading: String,
        val inText: String,
        val summary: String,
        val opensAt: String,
        val lastDone: String?,
    ) : Hero

    data object NoSchedule : Hero
}

/**
 * Today: what is due, what needs attention, and one way in to everything else.
 *
 * The menu is one icon at the top right and a screen of its own. Everything else on here is
 * something that has to be acted on, which is why there is nothing on it that does not.
 */
@Composable
fun TodayScreen(onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val schedule by model.schedule.collectAsState()
    val settings by model.settings.collectAsState()
    val events by model.events.collectAsState()
    val lapsed by model.lapsed.collectAsState()
    val refills by model.refills.collectAsState()
    val unsent by model.unsentTexts.collectAsState()
    val away by model.away.collectAsState()
    val unphotographed by model.unphotographed.collectAsState()
    val caregiver by model.caregiverName.collectAsState()

    // The countdown has to move while the screen is open. Every ten seconds is enough for a
    // figure in whole minutes, and it is also the beat on which a dose becomes takeable.
    val now by produceState(initialValue = Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(10_000)
        }
    }

    // The card can only offer a dose that has a row open against it, and the coordinator is what
    // opens one. With the screen sitting open across a window boundary nothing would otherwise
    // change until the alarm fired, so the schedule is looked at again every couple of minutes.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            model.refresh()
        }
    }

    // A dose time added or moved changes what is live immediately, and waiting out the minute
    // above showed the card saying "Can be taken from 5:00 PM" at 5:34 PM.
    LaunchedEffect(schedule.slots.map { it.id to it.minuteOfDay }) {
        if (schedule.slots.isNotEmpty()) model.refresh()
    }

    val hero = rememberHero(schedule, events, settings, now)

    DosedScreen(title = "Today", menu = { onOpen(Destinations.MENU) }) {
        when (hero) {
            is Hero.Live -> LiveDoseCard(hero) { onOpen(Destinations.dose(hero.eventId)) }
            is Hero.Waiting -> WaitingDoseCard(hero)
            Hero.NoSchedule -> HeroCard {
                Text(
                    "No dose times yet.",
                    style = MaterialTheme.typography.headlineSmall,
                    color = dosed().onHero,
                )
                Text(
                    "Set the times you take your medicines, and I'll do the rest.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = dosed().onHeroMuted,
                )
                Button(
                    onClick = { onOpen(Destinations.DOSE_TIMES) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = dosed().hero,
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Set the dose times", style = MaterialTheme.typography.titleMedium) }
            }
        }

        // The rest of the day, smaller, because none of it needs doing yet.
        if (schedule.slots.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Column(Modifier.fillMaxWidth()) {
                schedule.slots.forEach { slot ->
                    val heroHeading = (hero as? Hero.Live)?.heading
                        ?: (hero as? Hero.Waiting)?.heading
                    if (DoseTimeFormat.heading(slot.minuteOfDay) == heroHeading) return@forEach
                    HairLine()
                    DayRow(slot, events, now)
                }
                HairLine()
            }
        }

        // A permission revoked long after setup is caught here, with the grant attached.
        PermissionBanners()

        if (unsent > 0) {
            Banner(
                kind = BannerKind.Danger,
                text = if (caregiver != null) {
                    "Texts to $caregiver are not sending."
                } else {
                    "Texts to your caregiver are not sending."
                },
                detail = if (unsent == 1) {
                    "The last one did not send."
                } else {
                    "$unsent of them did not send."
                },
                actionLabel = "Settings",
                onAction = { onOpen(Destinations.SETTINGS) },
            )
        }

        lapsed.forEach { medicine ->
            Banner(
                kind = BannerKind.Warn,
                text = "${medicine.name}'s prescription has lapsed, so it is no longer reminded about.",
                actionLabel = "Renewed",
                onAction = { model.renewed(medicine) },
            )
        }

        // Ahead of the date, as part of the ordinary day. Nothing is ever said after it passes.
        refills.forEach { soon ->
            Banner(
                kind = BannerKind.Info,
                text = RefillNotice.wording(soon.name, soon.refillsBy, soon.daysLeft),
                detail = RefillNotice.detail(),
            )
        }

        if (unphotographed.isNotEmpty()) {
            Banner(
                kind = BannerKind.Danger,
                text = if (unphotographed.size == 1) {
                    "${unphotographed.first().name} has no photograph yet."
                } else {
                    "${unphotographed.size} medicines have no photograph yet."
                },
                detail = "Doses containing them will not sound, because the check has nothing " +
                    "to compare against.",
                actionLabel = "Photograph them",
                onAction = { onOpen(Destinations.REFERENCE_PHOTOS) },
            )
        }

        if (away) {
            Banner(
                kind = BannerKind.Info,
                text = "Are you travelling? Set home.",
                actionLabel = "Set home",
                onAction = { onOpen(Destinations.HOME) },
            )
        }
    }
}

/** A refill that lapses soon: what it is, when, and how long is left. */
data class RefillSoon(val name: String, val refillsBy: LocalDate, val daysLeft: Int)

/** A dose that can be taken now: the time, what it is, and the one thing to do about it. */
@Composable
private fun LiveDoseCard(hero: Hero.Live, onTake: () -> Unit) {
    val colors = dosed()
    HeroCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A state, not a control: no fill, no border, nothing to press.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(color = colors.onHero, shape = CircleShape, modifier = Modifier.size(9.dp)) {}
                Text(
                    "DOSE NOW",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onHero,
                )
            }
        }
        // The deadline says what to do and by when. The countdown comes with it, because the
        // clock time on its own makes somebody do the arithmetic.
        Text(
            text = "Take by ${hero.takeBy} · ${hero.remaining} remaining",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onHeroDim,
        )
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = hero.heading,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.onHero,
            )
            if (hero.pills > 0) {
                Text(
                    text = if (hero.pills == 1) "1 pill" else "${hero.pills} pills",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onHeroMuted,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            hero.lines.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onHeroMuted)
            }
            hero.alsoTake?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onHeroDim)
            }
        }
        Button(
            onClick = onTake,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = colors.hero,
            ),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 0.dp),
        ) { Text("Take now", style = MaterialTheme.typography.titleMedium) }
    }
}

/** Between doses: the same card in the same place, counting down instead of offering a button. */
@Composable
private fun WaitingDoseCard(hero: Hero.Waiting) {
    val colors = dosed()
    HeroCard {
        Text("NEXT DOSE", style = MaterialTheme.typography.labelSmall, color = colors.onHeroDim)
        hero.lastDone?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onHeroDim)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = hero.heading,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.onHero,
            )
            Text(
                text = "in ${hero.inText}",
                style = MaterialTheme.typography.titleLarge,
                color = colors.onHeroMuted,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        Text(hero.summary, style = MaterialTheme.typography.bodyMedium, color = colors.onHeroMuted)
        Text(
            "Can be taken from ${hero.opensAt}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onHeroDim,
        )
    }
}

/** One dose time in the rest of the day, with what became of it if anything has. */
@Composable
private fun DayRow(slot: ScheduledSlot, events: List<DoseEventEntity>, now: Instant) {
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val event = events.firstOrNull {
        it.slotId == slot.id &&
            Instant.ofEpochMilli(it.scheduledUtcMillis).atZone(zone).toLocalDate() == today
    }
    val closedAt = event?.closedUtcMillis
        ?.let { DoseTimeFormat.label(Instant.ofEpochMilli(it).atZone(zone).toLocalTime().let { t -> t.hour * 60 + t.minute }) }

    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = DoseTimeFormat.label(slot.minuteOfDay),
            style = MaterialTheme.typography.titleSmall,
            color = dosed().muted,
            modifier = Modifier.weight(1f),
        )
        when (event?.status) {
            DoseStatus.TAKEN -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                DosedTick()
                Text(
                    "DOSED${closedAt?.let { " $it" } ?: ""}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = dosed().muted,
                )
            }

            DoseStatus.RECORDED_LATE -> Text(
                "DOSED late",
                style = MaterialTheme.typography.bodyMedium,
                color = dosed().muted,
            )

            DoseStatus.CLEARED_BY_HAND -> Text(
                "Taken, manual review${closedAt?.let { " $it" } ?: ""}",
                style = MaterialTheme.typography.bodyMedium,
                color = dosed().muted,
            )

            DoseStatus.MISSED -> Text(
                "Missed",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )

            else -> Text(
                text = slot.items.sumOf { it.count }.let {
                    if (it == 1) "1 pill" else "$it pills"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = dosed().muted,
            )
        }
    }
}

/**
 * Which of the three the card is, worked out from the schedule and the log rather than stored.
 *
 * The window is the one in settings, four hours either side by default, and it is the only thing
 * that decides whether the dose can be taken. Nothing else in the app may contradict it.
 */
@Composable
private fun rememberHero(
    schedule: ScheduleView,
    events: List<DoseEventEntity>,
    settings: Settings,
    now: Instant,
): Hero {
    if (schedule.slots.isEmpty()) return Hero.NoSchedule
    val zone = ZoneId.systemDefault()
    val specs = schedule.slots.map { DoseSchedule.SlotSpec(it.id, it.minuteOfDay) }
    val occurrences = DoseSchedule.occurrences(specs, now, zone, settings.windows)
    val slotsById = schedule.slots.associateBy { it.id }

    // A dose that is live and still open: the one case with something to do.
    val live = occurrences
        .filter { it.isLiveAt(now) }
        .mapNotNull { occurrence ->
            val event = events.firstOrNull {
                it.slotId == occurrence.slotId &&
                    it.scheduledUtcMillis == occurrence.dueAt.toEpochMilli()
            }
            if (event == null || event.status != DoseStatus.OPEN) null else occurrence to event
        }
        .minByOrNull { it.first.dueAt }

    if (live != null) {
        val (occurrence, event) = live
        val slot = slotsById[occurrence.slotId]
        val checked = slot?.needsImage.orEmpty()
        val listed = slot?.noImage.orEmpty()
        val closesLocal = occurrence.closesAt.atZone(zone).toLocalTime()
        return Hero.Live(
            eventId = event.id,
            heading = DoseTimeFormat.heading(occurrence.minuteOfDayIn(zone)),
            pills = checked.sumOf { it.count },
            lines = checked.map { "${it.name} ${it.strength} · ${it.count}".trim() },
            alsoTake = listed.takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { it.name }
                ?.let { "Also take: $it" },
            takeBy = DoseTimeFormat.label(closesLocal.hour * 60 + closesLocal.minute),
            remaining = DoseTimeFormat.countdown(
                occurrence.closesAt.toEpochMilli() - now.toEpochMilli(),
            ),
        )
    }

    // Nothing to take: count down to the next one, and say when it can be taken from.
    val next = occurrences.firstOrNull { it.dueAt > now } ?: return Hero.NoSchedule
    val slot = slotsById[next.slotId]
    val items = slot?.items.orEmpty()
    val pills = items.sumOf { it.count }
    val opensLocal = next.opensAt.atZone(zone).toLocalTime()
    val lastClosed = events
        .filter { it.status == DoseStatus.TAKEN || it.status == DoseStatus.CLEARED_BY_HAND }
        .maxByOrNull { it.closedUtcMillis ?: 0L }
    val lastSlot = lastClosed?.let { slotsById[it.slotId] }

    return Hero.Waiting(
        heading = DoseTimeFormat.heading(next.minuteOfDayIn(zone)),
        inText = DoseTimeFormat.countdown(next.dueAt.toEpochMilli() - now.toEpochMilli()),
        summary = when {
            // Zero pills is not a dose, it is an empty dose time, and saying "0 pills" reads as
            // though something were missing from the count.
            items.isEmpty() -> "Nothing in this dose yet"
            else -> buildString {
                append(if (pills == 1) "1 pill" else "$pills pills")
                append(": ")
                append(items.joinToString(", ") { it.name })
            }
        },
        opensAt = DoseTimeFormat.label(opensLocal.hour * 60 + opensLocal.minute),
        lastDone = lastSlot?.let {
            val verb = if (lastClosed.status == DoseStatus.TAKEN) "DOSED" else "manual review"
            "${DoseTimeFormat.heading(it.minuteOfDay)}, $verb"
        },
    )
}

private fun DoseSchedule.Occurrence.minuteOfDayIn(zone: ZoneId): Int =
    dueAt.atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
