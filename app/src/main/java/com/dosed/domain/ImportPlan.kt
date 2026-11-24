package com.dosed.domain

/**
 * Turns what the parser read into dose times and counts, before anything touches the database.
 *
 * This is pure Kotlin on purpose. "1 then 2" lives here, and getting it wrong is a dosing error
 * rather than a rounding one (SPEC.md section 8), so it is tested rather than trusted.
 */
object ImportPlan {

    /** One dose of one medicine: how many, at what time of day. */
    data class PlannedDose(val minuteOfDay: Int, val count: Int)

    data class PlannedMedicine(
        val parsed: PrescriptionParser.ParsedMedicine,
        /** Empty for an as-needed medicine, which is never scheduled. */
        val doses: List<PlannedDose>,
    )

    fun from(medicines: List<PrescriptionParser.ParsedMedicine>): List<PlannedMedicine> =
        medicines.map { medicine -> PlannedMedicine(medicine, dosesFor(medicine)) }

    /** Every distinct dose time the import proposes, in the order the day runs. */
    fun doseTimes(planned: List<PlannedMedicine>): List<Int> =
        planned.flatMap { it.doses }.map { it.minuteOfDay }.distinct().sorted()

    private fun dosesFor(medicine: PrescriptionParser.ParsedMedicine): List<PlannedDose> {
        // As needed is never scheduled, which is the whole meaning of as needed.
        if (medicine.asNeeded) return emptyList()

        val times = medicine.suggestedTimes.map { it.hour * 60 + it.minute }
        if (times.isEmpty()) return emptyList()

        val split = medicine.splitCounts
            ?: return times.map { PlannedDose(it, medicine.countPerDose) }

        if (split.size == times.size) {
            return times.zip(split) { minuteOfDay, count -> PlannedDose(minuteOfDay, count) }
        }

        // More amounts than times: "1 tablet in the morning and 2 tablets at bedtime" reads as
        // one daily dose with two amounts, because the second time is implied rather than
        // stated. Two amounts mean two doses, so propose two, spaced across the day from the
        // time that was stated. Dropping the second amount instead would drop a dose, and a
        // missing dose is worse than a proposed time that is one tap from being corrected: the
        // parser already marks this low confidence and the review screen shows it against the
        // line it came from.
        if (split.size > times.size) {
            // The times go in the day's order and the amounts stay in the order the directions
            // read them, which pairs them correctly for "1 in the morning and 2 at bedtime" and
            // for every other direction that reads chronologically. One written the other way
            // round would pair them backwards, which is why the parser marks a split dose low
            // confidence and why the review screen shows it against the line it came from: this
            // is the pairing the screen exists to have checked.
            return spread(split.size, times.first()).sorted().zip(split) { minuteOfDay, count ->
                PlannedDose(minuteOfDay, count)
            }
        }

        // Fewer amounts than times, which no real direction produces. Take the first amount for
        // every dose rather than averaging: halving an evening dose is a dosing error.
        return times.map { PlannedDose(it, split.first()) }
    }

    /**
     * [count] times across the day, starting at [firstMinuteOfDay] and evenly spaced. Two doses
     * are twelve hours apart, three are eight, four are six.
     *
     * Every dose time is equal, so this is only a proposal: it anchors on the one time that was
     * actually stated rather than on an hour the app invented, and every one of them is editable
     * (SPEC.md sections 3 and 8).
     */
    fun spread(count: Int, firstMinuteOfDay: Int): List<Int> {
        if (count <= 1) return listOf(firstMinuteOfDay)
        val gap = MINUTES_IN_DAY / count
        return (0 until count).map { (firstMinuteOfDay + it * gap) % MINUTES_IN_DAY }
    }

    private const val MINUTES_IN_DAY = 24 * 60
}
