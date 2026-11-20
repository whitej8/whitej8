package com.pillcheck.data.repo

import com.pillcheck.data.local.AlarmStateDao
import com.pillcheck.domain.AlarmState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * Doses in flight. Everything here is deleted when the dose closes, which is what keeps delays,
 * retakes and whether they were away out of the doctor log.
 */
class AlarmStateRepository(private val dao: AlarmStateDao) {

    fun observeOpen(): Flow<List<AlarmState>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun open(): List<AlarmState> = dao.all().map { it.toDomain() }

    suspend fun get(eventId: String): AlarmState? = dao.byId(eventId)?.toDomain()

    suspend fun waitingForHome(): List<AlarmState> = dao.waitingForHome().map { it.toDomain() }

    suspend fun put(state: AlarmState) = dao.upsert(state.toEntity())

    suspend fun clear(eventId: String) = dao.delete(eventId)

    /** Idempotent: the alarm at T and an early capture converge on the same open dose. */
    suspend fun ensure(
        eventId: String,
        slotId: String,
        scheduledAt: Instant,
        missedCutoffAt: Instant,
        nextAlarmAt: Instant?,
    ): AlarmState {
        dao.byId(eventId)?.let { return it.toDomain() }
        val state = AlarmState(
            eventId = eventId,
            slotId = slotId,
            scheduledAt = scheduledAt,
            nextAlarmAt = nextAlarmAt,
            missedCutoffAt = missedCutoffAt,
        )
        dao.upsert(state.toEntity())
        return state
    }
}
