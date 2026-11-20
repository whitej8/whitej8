package com.pillcheck.domain

import java.time.LocalTime

/**
 * Turning what a prescription said into a proposed day.
 *
 * Pure arithmetic on purpose: this decides when medicine is taken and how much, so it is the
 * part that has to be right, and the only part that can be checked without a phone.
 */
object DoseSchedule {

    /** Where the day starts when nothing has been configured. */
    val DEFAULT_FIRST_DOSE: LocalTime = LocalTime.of(9, 0)

    /**
     * [count] times spread evenly across the 24 hours from [first]: once is 9 AM, twice is
     * 9 AM and 9 PM, three times is 9 AM, 5 PM and 1 AM.
     *
     * Evenly across the whole day rather than across waking hours, because an even interval is
     * what a prescription means by "three times a day" -- some medicines are dosed every eight
     * hours and the gap is the point. A time that does not suit gets moved on the dose times
     * screen, which is one tap and visible.
     */
    fun timesFor(count: Int, first: LocalTime = DEFAULT_FIRST_DOSE): List<LocalTime> {
        if (count <= 0) return emptyList()
        val minutesApart = MINUTES_IN_DAY / count
        return (0 until count).map { step ->
            first.plusMinutes((step.toLong() * minutesApart))
        }
    }

    /**
     * How many of this medicine at each of its dose times.
     *
     * A split direction carries its own amounts and they differ, which is the whole reason it
     * is kept separately; everything else repeats one amount.
     */
    fun countsFor(medicine: PrescriptionParser.ParsedMedicine): List<Int> {
        medicine.splitCounts?.let { return it }
        val doses = medicine.timesPerDay ?: 0
        if (doses <= 0) return emptyList()
        return List(doses) { medicine.countPerDose }
    }

    /**
     * Whether a medicine starts out included in the reminders.
     *
     * Anything without a daily frequency starts off: an as-needed medicine has no time to be
     * reminded at, and a line whose directions could not be read would otherwise invent a
     * schedule nobody chose.
     */
    fun includedByDefault(
        medicine: PrescriptionParser.ParsedMedicine,
        today: java.time.LocalDate = java.time.LocalDate.now(),
    ): Boolean = !medicine.looksFinished(today) &&
        !medicine.asNeeded &&
        (medicine.timesPerDay ?: 0) > 0

    /**
     * Most doses a day first, as-needed and unreadable last, alphabetical within a group.
     *
     * The medicines that drive the shape of the day belong at the top, because the times chosen
     * for them are the times everything else gets folded into.
     */
    fun order(
        medicines: List<PrescriptionParser.ParsedMedicine>,
    ): List<PrescriptionParser.ParsedMedicine> = medicines.sortedWith(
        compareByDescending<PrescriptionParser.ParsedMedicine> { includedByDefault(it) }
            .thenByDescending { it.timesPerDay ?: 0 }
            .thenBy { it.name.lowercase() },
    )

    private const val MINUTES_IN_DAY = 24 * 60
}
