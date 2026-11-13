package com.pillcheck.data.remote

import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

/**
 * Firestore + FCM relay. Carries dose events and the schedule only; see [RelayPayloads].
 *
 * Offline persistence is on, so a dose logged with no signal queues locally and syncs later.
 * The watcher phone never depends on this being reachable to raise a late alert -- it holds the
 * schedule and runs its own timer.
 */
class FirebaseRelay(appProvider: () -> FirebaseApp?) : Relay {

    private val app: FirebaseApp? by lazy { runCatching(appProvider).getOrNull() }

    override val isConfigured: Boolean get() = app != null

    private val auth: FirebaseAuth? get() = app?.let { FirebaseAuth.getInstance(it) }

    private val db: FirebaseFirestore? by lazy {
        app?.let { configured ->
            FirebaseFirestore.getInstance(configured).apply {
                firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(
                        PersistentCacheSettings.newBuilder()
                            .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                            .build(),
                    )
                    .build()
            }
        }
    }

    private fun household(id: String) = db?.collection(HOUSEHOLDS)?.document(id)

    override suspend fun signIn(): String? {
        val auth = auth ?: return null
        auth.currentUser?.let { return it.uid }
        return runCatching { auth.signInAnonymously().await().user?.uid }
            .onFailure { Log.w(TAG, "anonymous sign-in failed", it) }
            .getOrNull()
    }

    override suspend fun createHousehold(patientUid: String, pairingCode: String): String {
        val db = db ?: error("relay not configured")
        val doc = db.collection(HOUSEHOLDS).document()
        doc.set(
            mapOf(
                "patientUid" to patientUid,
                "watcherUid" to null,
                "pairedAt" to null,
                "unpairedAt" to null,
                "pairingCode" to pairingCode,
                "pairingExpiresAt" to System.currentTimeMillis() + PAIRING_WINDOW_MS,
                "createdAt" to System.currentTimeMillis(),
            ),
        ).await()
        return doc.id
    }

    /**
     * The watcher never reads the household document to check the code -- that would mean
     * anyone who learned the household id could read it. Instead it writes the code it scanned
     * as `claimCode` and the security rules compare it server-side, require the household to be
     * unclaimed and unexpired, and require the write to burn `pairingCode` in the same update.
     * A denial is the only signal we get back, which is the right amount.
     */
    override suspend fun joinHousehold(
        householdId: String,
        pairingCode: String,
        watcherUid: String,
    ): Boolean {
        val doc = household(householdId) ?: return false
        return runCatching {
            doc.update(
                mapOf(
                    "watcherUid" to watcherUid,
                    "claimCode" to pairingCode,
                    "pairingCode" to null,
                    "pairedAt" to System.currentTimeMillis(),
                    "unpairedAt" to null,
                ),
            ).await()
            true
        }.onFailure { Log.i(TAG, "join refused (wrong, used or expired code)", it) }
            .getOrDefault(false)
    }

    override suspend fun registerDeviceToken(householdId: String, uid: String, token: String) {
        household(householdId)?.collection(DEVICES)?.document(uid)
            ?.set(mapOf("fcmToken" to token, "updatedAt" to System.currentTimeMillis()))
            ?.await()
    }

    override suspend fun publishSettings(householdId: String, payload: Map<String, Any?>) {
        guard(payload)
        household(householdId)?.set(mapOf("settings" to payload), mergeOptions())?.await()
    }

    override suspend fun publishSlots(householdId: String, slots: List<Map<String, Any?>>) {
        val db = db ?: return
        val doc = household(householdId) ?: return
        slots.forEach(::guard)
        val batch = db.batch()
        val collection = doc.collection(SLOTS)
        val keep = slots.mapNotNull { it["id"] as? String }.toSet()
        // Remove slots she deleted, so the watcher does not keep timing a dose that is gone.
        runCatching { collection.get().await() }.getOrNull()?.documents?.forEach { existing ->
            if (existing.id !in keep) batch.delete(existing.reference)
        }
        slots.forEach { slot ->
            val id = slot["id"] as? String ?: return@forEach
            batch.set(collection.document(id), slot.withoutNulls())
        }
        runCatching { batch.commit().await() }
            .onFailure { Log.w(TAG, "slot publish failed", it) }
    }

    override suspend fun publishScheduleChange(
        householdId: String,
        id: String,
        payload: Map<String, Any?>,
    ) {
        guard(payload)
        household(householdId)?.collection(CHANGES)?.document(id)
            ?.set(payload.withoutNulls())?.await()
    }

    override suspend fun publishEvent(
        householdId: String,
        id: String,
        payload: Map<String, Any?>,
    ): Long? {
        guard(payload)
        val doc = household(householdId)?.collection(EVENTS)?.document(id) ?: return null
        return runCatching {
            doc.set(payload.withoutNulls() + ("serverTime" to com.google.firebase.firestore.FieldValue.serverTimestamp()))
                .await()
            doc.get().await().getTimestamp("serverTime")?.toDate()?.time
        }.onFailure { Log.w(TAG, "event publish failed (will retry via worker)", it) }.getOrNull()
    }

    override suspend fun unpair(householdId: String) {
        household(householdId)?.update(
            mapOf(
                "watcherUid" to null,
                "unpairedAt" to System.currentTimeMillis(),
            ),
        )?.await()
    }

    override fun observeHousehold(householdId: String): Flow<Map<String, Any?>?> {
        val doc = household(householdId) ?: return flowOf(null)
        return callbackFlow {
            val registration = doc.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "household listener", error)
                    return@addSnapshotListener
                }
                trySend(snapshot?.data)
            }
            awaitClose { registration.remove() }
        }
    }

    override fun observeSlots(householdId: String): Flow<List<Map<String, Any?>>> =
        collectionFlow(householdId, SLOTS) { it }

    override fun observeEvents(
        householdId: String,
        sinceMillis: Long,
    ): Flow<List<Map<String, Any?>>> = collectionFlow(householdId, EVENTS) { query ->
        query.whereGreaterThanOrEqualTo("scheduledAt", sinceMillis)
    }

    override fun observeScheduleChanges(
        householdId: String,
        sinceMillis: Long,
    ): Flow<List<Map<String, Any?>>> = collectionFlow(householdId, CHANGES) { query ->
        query.whereGreaterThanOrEqualTo("changedAt", sinceMillis)
    }

    override suspend fun fetchEventsOnce(
        householdId: String,
        sinceMillis: Long,
    ): List<Map<String, Any?>> {
        val collection = household(householdId)?.collection(EVENTS) ?: return emptyList()
        return runCatching {
            collection.whereGreaterThanOrEqualTo("scheduledAt", sinceMillis).get().await()
                .documents.mapNotNull { it.data }
        }.onFailure { Log.w(TAG, "one-shot event fetch failed", it) }.getOrDefault(emptyList())
    }

    private fun collectionFlow(
        householdId: String,
        name: String,
        build: (Query) -> Query,
    ): Flow<List<Map<String, Any?>>> {
        val collection = household(householdId)?.collection(name) ?: return flowOf(emptyList())
        return callbackFlow {
            val registration = build(collection).addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "$name listener", error)
                    return@addSnapshotListener
                }
                trySend(snapshot?.documents?.mapNotNull { it.data } ?: emptyList())
            }
            awaitClose { registration.remove() }
        }
    }

    private fun mergeOptions() = com.google.firebase.firestore.SetOptions.merge()

    /** Last line of defence: a payload carrying a forbidden key is a bug, not a warning. */
    private fun guard(payload: Map<String, Any?>) {
        val leaked = payload.keys.intersect(RelayPayloads.FORBIDDEN_KEYS)
        require(leaked.isEmpty()) { "refusing to relay private fields: $leaked" }
    }

    private fun Map<String, Any?>.withoutNulls(): Map<String, Any> =
        filterValues { it != null }.mapValues { it.value!! }

    private companion object {
        const val TAG = "FirebaseRelay"
        const val HOUSEHOLDS = "households"
        const val SLOTS = "slots"
        const val EVENTS = "events"
        const val CHANGES = "changes"
        const val DEVICES = "devices"
        const val PAIRING_WINDOW_MS = 10 * 60 * 1000L
    }
}

/** Used when no google-services.json is bundled. Everything local keeps working. */
class NoOpRelay : Relay {
    override val isConfigured = false
    override suspend fun signIn(): String? = null
    override suspend fun createHousehold(patientUid: String, pairingCode: String): String =
        error("relay not configured")

    override suspend fun joinHousehold(
        householdId: String,
        pairingCode: String,
        watcherUid: String,
    ) = false

    override suspend fun registerDeviceToken(householdId: String, uid: String, token: String) = Unit
    override suspend fun publishSettings(householdId: String, payload: Map<String, Any?>) = Unit
    override suspend fun publishSlots(householdId: String, slots: List<Map<String, Any?>>) = Unit
    override suspend fun publishScheduleChange(
        householdId: String,
        id: String,
        payload: Map<String, Any?>,
    ) = Unit

    override suspend fun publishEvent(
        householdId: String,
        id: String,
        payload: Map<String, Any?>,
    ): Long? = null

    override suspend fun unpair(householdId: String) = Unit
    override fun observeHousehold(householdId: String) = flowOf<Map<String, Any?>?>(null)
    override fun observeSlots(householdId: String) = flowOf(emptyList<Map<String, Any?>>())
    override fun observeEvents(householdId: String, sinceMillis: Long) =
        flowOf(emptyList<Map<String, Any?>>())

    override fun observeScheduleChanges(householdId: String, sinceMillis: Long) =
        flowOf(emptyList<Map<String, Any?>>())

    override suspend fun fetchEventsOnce(householdId: String, sinceMillis: Long) =
        emptyList<Map<String, Any?>>()
}
