package com.pillcheck.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the camera should see for a given dose: the prescription, plus anything carried over from
 * the dose just before it.
 *
 * Carry-over rules, straight from the spec:
 *  - only a **Missed** dose carries forward, and only medicines set to "Add to next dose"
 *  - medicines left out of a **partial** dose do not carry forward
 *  - the carried medicine is logged against the *missed* dose's row, with the later time taken
 */
object ExpectedDose {

    data class Line(
        val medId: String,
        val name: String,
        val count: Int,
        /** Non-null when this medicine is here because the previous dose was missed. */
        val carriedFrom: Instant? = null,
    )

    data class Expectation(
        val slot: DoseSlot,
        val scheduledAt: Instant,
        val lines: List<Line>,
        /** The missed dose whose medicines were folded in, if any. */
        val carriedFromEvent: DoseEvent? = null,
    ) {
        val totalCount: Int get() = lines.sumOf { it.count }

        /** "2 x Med A, 1 x Med B, 1 x Med C" -- shown on the camera screen. */
        val summary: String get() = lines.joinToString(", ") { "${it.count} × ${it.name}" }

        fun asDoseItems(): List<DoseItem> = lines.map { DoseItem(it.medId, it.count) }

        val carriedLines: List<Line> get() = lines.filter { it.carriedFrom != null }
    }

    /**
     * @param previousEvent the dose immediately before this one, if it has already closed.
     * @param zone used only to date [scheduledAt], so a course that has run out drops out of
     *   the dose it would have been part of rather than on whatever today happens to be.
     */
    fun compute(
        slot: DoseSlot,
        scheduledAt: Instant,
        medications: Map<String, Medication>,
        previousEvent: DoseEvent? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Expectation {
        val on = scheduledAt.atZone(zone).toLocalDate()
        val prescribed = slot.items.mapNotNull { item ->
            val med = medications[item.medId] ?: return@mapNotNull null
            // A finished course is not part of this dose. Leaving it in would make the camera
            // look for a pill that is no longer in the house, and no photograph of the right
            // pills could ever clear the dose.
            if (!med.activeOn(on)) return@mapNotNull null
            Line(medId = item.medId, name = med.display, count = item.count)
        }

        val carried = carryOver(previousEvent, medications, on)
        if (carried.isEmpty()) {
            return Expectation(slot, scheduledAt, prescribed, null)
        }

        // A carried medicine that is also in this dose adds to its count rather than appearing
        // twice, so the count check stays a single number per medicine.
        val merged = LinkedHashMap<String, Line>()
        prescribed.forEach { merged[it.medId] = it }
        carried.forEach { carry ->
            val existing = merged[carry.medId]
            merged[carry.medId] = if (existing == null) {
                carry
            } else {
                existing.copy(count = existing.count + carry.count, carriedFrom = carry.carriedFrom)
            }
        }
        return Expectation(slot, scheduledAt, merged.values.toList(), previousEvent)
    }

    /** Only a missed dose, and only medicines set to Add to next dose. */
    fun carryOver(
        previousEvent: DoseEvent?,
        medications: Map<String, Medication>,
        on: LocalDate = LocalDate.now(),
    ): List<Line> {
        if (previousEvent == null) return emptyList()
        if (previousEvent.status != DoseStatus.MISSED) return emptyList()
        return previousEvent.lines.mapNotNull { line ->
            val med = medications[line.medId] ?: return@mapNotNull null
            if (!med.activeOn(on)) return@mapNotNull null
            if (med.missedHandling != MissedHandling.ADD_TO_NEXT) return@mapNotNull null
            if (line.outstanding <= 0) return@mapNotNull null
            Line(
                medId = line.medId,
                name = med.display,
                count = line.outstanding,
                carriedFrom = previousEvent.scheduledAt,
            )
        }
    }

    /**
     * Split what was actually photographed into the lines of this dose and the lines of the
     * missed dose it carried from, so each is logged where the doctor expects to see it.
     *
     * @param taken medicine id -> units found in the photo
     */
    fun distribute(
        expectation: Expectation,
        taken: Map<String, Int>,
        takenAt: Instant,
    ): Distribution {
        val own = mutableListOf<DoseLine>()
        val carried = mutableListOf<DoseLine>()

        for (line in expectation.lines) {
            var remaining = taken[line.medId] ?: 0
            val carryCount = if (line.carriedFrom != null) {
                carriedCountFor(expectation, line.medId)
            } else {
                0
            }
            val ownPrescribed = line.count - carryCount

            // This dose is satisfied first: a half-complete photo should credit today's dose
            // before it credits yesterday's missed one.
            val ownTaken = minOf(remaining, ownPrescribed)
            remaining -= ownTaken
            if (ownPrescribed > 0) {
                own += DoseLine(
                    medId = line.medId,
                    prescribed = ownPrescribed,
                    taken = ownTaken,
                    takenAt = takenAt.takeIf { ownTaken > 0 },
                )
            }
            if (carryCount > 0) {
                val carriedTaken = minOf(remaining, carryCount)
                carried += DoseLine(
                    medId = line.medId,
                    prescribed = carryCount,
                    taken = carriedTaken,
                    takenAt = takenAt.takeIf { carriedTaken > 0 },
                )
            }
        }
        return Distribution(own, carried)
    }

    data class Distribution(
        /** Lines for this dose's own log row. */
        val own: List<DoseLine>,
        /** Lines that belong on the earlier missed dose's row. */
        val carried: List<DoseLine>,
    )

    private fun carriedCountFor(expectation: Expectation, medId: String): Int =
        expectation.carriedFromEvent
            ?.lines
            ?.firstOrNull { it.medId == medId }
            ?.outstanding
            ?: 0
}
