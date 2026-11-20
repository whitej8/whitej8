package com.pillcheck.data.repo

import com.pillcheck.data.local.FloatArrayCodec
import com.pillcheck.data.local.LookalikePairEntity
import com.pillcheck.data.local.MedReferenceEntity
import com.pillcheck.data.local.MedicationDao
import com.pillcheck.domain.Medication
import com.pillcheck.domain.MedicineType
import com.pillcheck.vision.PillFeatures
import com.pillcheck.vision.PillReference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.util.UUID
import kotlin.math.floor

class MedicationRepository(private val dao: MedicationDao) {

    fun observeMedications(): Flow<List<Medication>> =
        dao.observeActive().combine(dao.observeLookalikes()) { meds, pairs ->
            val counts = dao.referenceCounts().associate { it.medId to it.count }
            meds.map { med ->
                val lookalikes = pairs.mapNotNull { pair ->
                    when (med.id) {
                        pair.medIdA -> pair.medIdB
                        pair.medIdB -> pair.medIdA
                        else -> null
                    }
                }
                med.toDomain(
                    referenceCount = counts[med.id] ?: 0,
                    lookalikeWith = lookalikes,
                )
            }
        }

    suspend fun medications(): List<Medication> {
        val counts = dao.referenceCounts().associate { it.medId to it.count }
        return dao.active().map { it.toDomain(referenceCount = counts[it.id] ?: 0) }
    }

    suspend fun byId(): Map<String, Medication> = medications().associateBy { it.id }

    suspend fun namesById(): Map<String, String> = medications().associate { it.id to it.display }

    suspend fun medication(id: String): Medication? =
        dao.byId(id)?.toDomain(referenceCount = dao.referenceCount(id))

    suspend fun save(med: Medication) {
        val existing = dao.byId(med.id)
        dao.upsert(
            med.toEntity(
                refillPromptedOn = existing?.refillPromptedOn,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deactivate(id: String) = dao.deactivate(id)

    suspend fun referenceCount(medId: String): Int = dao.referenceCount(medId)

    /** One enrollment photo: 8 to 10 per medicine, both sides, mixed lighting, their surfaces. */
    suspend fun addReference(medId: String, photoUri: String, features: PillFeatures) {
        dao.upsertReference(
            MedReferenceEntity(
                id = UUID.randomUUID().toString(),
                medId = medId,
                photoUri = photoUri,
                embedding = FloatArrayCodec.encode(features.embedding),
                labHistogram = FloatArrayCodec.encode(features.labHistogram),
                aspectRatio = features.aspectRatio,
                circularity = features.circularity,
                relativeSize = features.relativeSize,
                capturedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Re-enrollment after a refill that looks different starts from a clean slate. */
    suspend fun clearReferences(medId: String) = dao.clearReferences(medId)

    suspend fun referenceUris(medId: String): List<String> =
        dao.referencesFor(medId).map { it.photoUri }

    /**
     * Half pills are their own reference set, so [PillReference.halfPillAllowed] stays false:
     * the shape terms are real evidence rather than something to discount.
     */
    suspend fun references(): List<PillReference> =
        dao.allReferences().map { reference ->
            PillReference(
                medId = reference.medId,
                features = PillFeatures(
                    embedding = FloatArrayCodec.decode(reference.embedding),
                    labHistogram = FloatArrayCodec.decode(reference.labHistogram),
                    aspectRatio = reference.aspectRatio,
                    circularity = reference.circularity,
                    relativeSize = reference.relativeSize,
                ),
                halfPillAllowed = false,
            )
        }

    suspend fun replaceLookalikes(pairs: List<Pair<Pair<String, String>, Float>>) {
        dao.clearLookalikes()
        pairs.forEach { (ids, distance) ->
            val (a, b) = ids
            dao.insertLookalike(
                LookalikePairEntity(
                    medIdA = minOf(a, b),
                    medIdB = maxOf(a, b),
                    distance = distance,
                    detectedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /** Medicine ids grouped into sets that only get a combined count check. */
    suspend fun lookalikeGroups(): List<Set<String>> {
        val pairs = dao.lookalikes().map { setOf(it.medIdA, it.medIdB) }
        val groups = mutableListOf<MutableSet<String>>()
        for (pair in pairs) {
            val hit = groups.firstOrNull { it.intersect(pair).isNotEmpty() }
            if (hit == null) groups += pair.toMutableSet() else hit += pair
        }
        return groups
    }

    // ------------------------------------------------------------------ pharmacy refills

    /**
     * Units leave the bottle at a verified organizer fill, or at each cleared dose for
     * medicines that are not in the organizer. A half pill takes 0.5.
     */
    suspend fun decrementCount(medId: String, doses: Int) {
        val med = dao.byId(medId) ?: return
        val type = runCatching { MedicineType.valueOf(med.type) }.getOrDefault(MedicineType.PILL)
        if (!type.countable) return
        val next = (med.countOnHand - doses * type.unitsPerDose).coerceAtLeast(0.0)
        dao.setCount(medId, next)
    }

    suspend fun logRefill(medId: String, unitsAdded: Double) {
        val med = dao.byId(medId) ?: return
        dao.setCount(medId, med.countOnHand + unitsAdded)
        dao.setRefillPromptedOn(medId, null)
    }

    suspend fun setCount(medId: String, units: Double) = dao.setCount(medId, units)

    /**
     * Medicines at or under their threshold, with days of supply left. Daily consumption comes
     * from the prescription, so a medicine taken twice a day hits its threshold twice as fast.
     */
    suspend fun refillsDue(
        dailyUnitsByMed: Map<String, Double>,
        today: LocalDate,
    ): List<RefillDue> {
        val due = mutableListOf<RefillDue>()
        for (med in dao.active()) {
            val type = runCatching { MedicineType.valueOf(med.type) }
                .getOrDefault(MedicineType.PILL)
            if (!type.countable) continue
            // A course that has run out does not need refilling; it needs renewing, which is
            // the lapsed notice's job rather than this one's.
            if (med.endsOn?.let { today.isAfter(LocalDate.ofEpochDay(it)) } == true) continue
            val perDay = dailyUnitsByMed[med.id] ?: continue
            if (perDay <= 0.0) continue
            // No count means no refill reminder. Entering one is optional, and zero is what an
            // unanswered "how many do you have?" leaves behind -- so without this, every
            // medicine whose count was skipped announces that it has run out on day one.
            // A genuine empty bottle is not lost: the warning for that fires while the count
            // is still positive, at the threshold below.
            if (med.countOnHand <= 0.0) continue
            val daysLeft = floor(med.countOnHand / perDay).toInt()
            if (daysLeft > med.refillThresholdDays) continue
            // Shown once a day until they log the refill, not once ever.
            if (med.refillPromptedOn == today.toEpochDay()) continue
            due += RefillDue(med.toDomain(), daysLeft)
        }
        return due
    }

    /**
     * Medicines whose prescription has run out as of [today].
     *
     * They stay in the list and stop being put into doses. Surfacing them is the other half of
     * that: a reminder that quietly stops is indistinguishable from a reminder that broke, so
     * the day a course ends has to be visible rather than merely obeyed.
     */
    suspend fun lapsed(today: LocalDate): List<Medication> =
        medications().filter { it.lapsedOn(today) }

    suspend fun markRefillPrompted(medId: String, today: LocalDate) =
        dao.setRefillPromptedOn(medId, today.toEpochDay())

    data class RefillDue(val medication: Medication, val daysLeft: Int)
}
