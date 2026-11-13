package com.pillcheck.data.repo

import com.pillcheck.data.local.FloatArrayCodec
import com.pillcheck.data.local.LookalikePairEntity
import com.pillcheck.data.local.MedReferenceEntity
import com.pillcheck.data.local.MedicationDao
import com.pillcheck.domain.Medication
import com.pillcheck.vision.PillFeatures
import com.pillcheck.vision.PillReference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

class MedicationRepository(private val dao: MedicationDao) {

    fun observeMedications(): Flow<List<Medication>> =
        dao.observeActive().combine(dao.observeLookalikes()) { meds, pairs ->
            meds.map { med ->
                val lookalikes = pairs.mapNotNull { pair ->
                    when (med.id) {
                        pair.medIdA -> pair.medIdB
                        pair.medIdB -> pair.medIdA
                        else -> null
                    }
                }
                med.toDomain(lookalikeWith = lookalikes)
            }
        }

    suspend fun medications(): List<Medication> = dao.all().map { it.toDomain() }

    suspend fun namesById(): Map<String, String> =
        dao.all().associate { it.id to it.toDomain().display }

    suspend fun medication(id: String): Medication? = dao.byId(id)?.let {
        it.toDomain(referenceCount = dao.referenceCount(id))
    }

    suspend fun save(med: Medication) {
        dao.upsert(med.toEntity())
    }

    suspend fun deactivate(id: String) = dao.deactivate(id)

    suspend fun referenceCount(medId: String): Int = dao.referenceCount(medId)

    /** One enrolled reference photo: 8 to 10 per med, both sides, mixed lighting. */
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

    suspend fun references(): List<PillReference> = dao.allReferences().map { it.toReference() }

    suspend fun referencesFor(medId: String): List<PillReference> =
        dao.referencesFor(medId).map { it.toReference() }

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

    /** Med ids grouped into sets that only get a combined count check. */
    suspend fun lookalikeGroups(): List<Set<String>> {
        val pairs = dao.lookalikes().map { setOf(it.medIdA, it.medIdB) }
        val groups = mutableListOf<MutableSet<String>>()
        for (pair in pairs) {
            val hit = groups.firstOrNull { it.intersect(pair).isNotEmpty() }
            if (hit == null) groups += pair.toMutableSet() else hit += pair
        }
        return groups
    }

    private fun MedReferenceEntity.toReference() = PillReference(
        medId = medId,
        features = PillFeatures(
            embedding = FloatArrayCodec.decode(embedding),
            labHistogram = FloatArrayCodec.decode(labHistogram),
            aspectRatio = aspectRatio,
            circularity = circularity,
            relativeSize = relativeSize,
        ),
    )
}
