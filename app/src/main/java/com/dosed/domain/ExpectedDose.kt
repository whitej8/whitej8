package com.dosed.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One medicine in a dose time, and how many of it. "1 then 2" is two of these, not an average. */
data class DoseContent(val medicineId: Long, val count: Int)

/** A dose time and what is in it. The pure shape of a `dose_slots` row and its items. */
data class DoseTime(
    val id: Long,
    val minuteOfDay: Int,
    val contents: List<DoseContent>,
)

/** One medicine the dose expects, named, because naming is what the user needs. */
data class ExpectedLine(
    val medicineId: Long,
    val name: String,
    val strength: String,
    val count: Int,
    val requiresImage: Boolean,
)

/**
 * What one occurrence of a dose time expects.
 *
 * Two things are settled here, both of them rules rather than conveniences.
 *
 * **A lapsed course leaves the dose.** It is dropped from the expectation entirely rather than
 * counted and marked, because an expectation that contains a medicine nobody has any more is a
 * check that can never pass.
 *
 * **The dose is dated by when it is due, not by when the question is asked.** A dose due at 9 AM
 * on the last valid day is still expected, even if the alarm's work runs after midnight, and one
 * due the next morning is not. That is why this takes the day the dose falls on and has no notion
 * of "today" to get wrong.
 */
data class ExpectedDose(
    val doseTimeId: Long,
    val minuteOfDay: Int,
    val lines: List<ExpectedLine>,
) {

    /**
     * The group the check runs against. Only this group forms the expectation: a medicine in the
     * other one can never make a check fail, and its absence from the photo is not an unfilled
     * expectation (SPEC.md section 5).
     */
    val checked: List<ExpectedLine> get() = lines.filter { it.requiresImage }

    /** Listed on the dose screen as a line to read: "also take: Ventolin, 2 puffs". */
    val listed: List<ExpectedLine> get() = lines.filterNot { it.requiresImage }

    /** Everything in the dose, counting each medicine's own amount. */
    val totalCount: Int get() = lines.sumOf { it.count }

    /** How many matches the check is looking for. */
    val checkedCount: Int get() = checked.sumOf { it.count }

    /**
     * Nothing to capture, so the dose clears with a plain Taken and sends nothing. That is a
     * configuration the user chose per medicine, not a judgement the app made (SPEC.md section 4).
     */
    val nothingToPhotograph: Boolean get() = checked.isEmpty()

    /** No live medicine at all: the dose time is empty and there is nothing to remind about. */
    val isEmpty: Boolean get() = lines.isEmpty()

    companion object {

        fun compute(
            doseTime: DoseTime,
            dueOn: LocalDate,
            medicines: Map<Long, Medicine>,
        ): ExpectedDose = ExpectedDose(
            doseTimeId = doseTime.id,
            minuteOfDay = doseTime.minuteOfDay,
            lines = doseTime.contents.mapNotNull { content ->
                val medicine = medicines[content.medicineId] ?: return@mapNotNull null
                if (!medicine.activeOn(dueOn)) return@mapNotNull null
                ExpectedLine(
                    medicineId = medicine.id,
                    name = medicine.name,
                    strength = medicine.strength,
                    count = content.count,
                    requiresImage = medicine.requiresImage,
                )
            },
        )

        /** The same, for the alarm path, which carries the instant the dose is due at. */
        fun compute(
            doseTime: DoseTime,
            dueAt: Instant,
            zone: ZoneId,
            medicines: Map<Long, Medicine>,
        ): ExpectedDose = compute(doseTime, dueAt.atZone(zone).toLocalDate(), medicines)
    }
}
