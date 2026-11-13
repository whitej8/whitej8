package com.pillcheck.data.repo

import com.pillcheck.data.local.DayMask
import com.pillcheck.data.local.DoseEventEntity
import com.pillcheck.data.local.DoseSlotEntity
import com.pillcheck.data.local.DoseSlotItemEntity
import com.pillcheck.data.local.HomePlaceEntity
import com.pillcheck.data.local.HouseholdEntity
import com.pillcheck.data.local.MatchDetailCodec
import com.pillcheck.data.local.MedicationEntity
import com.pillcheck.data.local.SlotWithItems
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.HomePlace
import com.pillcheck.domain.Household
import com.pillcheck.domain.Medication
import com.pillcheck.domain.OverrideReason
import com.pillcheck.domain.PillMatchDetail
import java.time.Instant
import java.time.LocalTime

internal fun Long?.toInstantOrNull(): Instant? = this?.let(Instant::ofEpochMilli)

internal fun MedicationEntity.toDomain(
    referenceCount: Int = 0,
    lookalikeWith: List<String> = emptyList(),
) = Medication(
    id = id,
    name = name,
    strength = strength,
    color = color,
    shape = shape,
    imprint = imprint,
    halfPillAllowed = halfPillAllowed,
    active = active,
    referenceCount = referenceCount,
    lookalikeWith = lookalikeWith,
)

internal fun Medication.toEntity(createdAt: Long = System.currentTimeMillis()) = MedicationEntity(
    id = id,
    name = name,
    strength = strength,
    color = color,
    shape = shape,
    imprint = imprint,
    halfPillAllowed = halfPillAllowed,
    active = active,
    createdAt = createdAt,
)

internal fun SlotWithItems.toDomain() = DoseSlot(
    id = slot.id,
    label = slot.label,
    timeOfDay = LocalTime.ofSecondOfDay(slot.minuteOfDay * 60L),
    daysOfWeek = DayMask.decode(slot.daysOfWeekMask),
    items = items.map { DoseItem(it.medId, it.qty) },
    earlyWindowMinutes = slot.earlyWindowMinutes,
    alertDelayOverrideMinutes = slot.alertDelayOverrideMinutes,
    hardDeadlineMinutes = slot.hardDeadlineMinutes,
    active = slot.active,
)

internal fun DoseSlot.toEntity(sortOrder: Int = 0) = DoseSlotEntity(
    id = id,
    label = label,
    minuteOfDay = timeOfDay.toSecondOfDay() / 60,
    daysOfWeekMask = DayMask.encode(daysOfWeek),
    earlyWindowMinutes = earlyWindowMinutes,
    alertDelayOverrideMinutes = alertDelayOverrideMinutes,
    hardDeadlineMinutes = hardDeadlineMinutes,
    active = active,
    sortOrder = sortOrder,
)

internal fun DoseSlot.itemEntities(): List<DoseSlotItemEntity> =
    items.map { DoseSlotItemEntity(slotId = id, medId = it.medId, qty = it.qty) }

internal fun DoseEventEntity.toDomain() = DoseEvent(
    id = id,
    slotId = slotId,
    scheduledAt = scheduledAt.toInstantOrNull(),
    status = runCatching { DoseStatus.valueOf(status) }.getOrDefault(DoseStatus.PENDING),
    loggedAt = loggedAt.toInstantOrNull(),
    deviceTime = deviceTime.toInstantOrNull(),
    serverTime = serverTime.toInstantOrNull(),
    nextAlarmAt = nextAlarmAt.toInstantOrNull(),
    hardDeadlineAt = hardDeadlineAt.toInstantOrNull(),
    homeArrivalAt = homeArrivalAt.toInstantOrNull(),
    reason = OverrideReason.fromName(reason),
    reasonNote = reasonNote,
    matchDetail = MatchDetailCodec.decode(matchDetailJson),
    photoUri = photoUri,
    retakeCount = retakeCount,
    synced = synced,
)

internal fun DoseEvent.toEntity() = DoseEventEntity(
    id = id,
    slotId = slotId,
    scheduledAt = scheduledAt?.toEpochMilli(),
    status = status.name,
    loggedAt = loggedAt?.toEpochMilli(),
    deviceTime = deviceTime?.toEpochMilli(),
    serverTime = serverTime?.toEpochMilli(),
    nextAlarmAt = nextAlarmAt?.toEpochMilli(),
    hardDeadlineAt = hardDeadlineAt?.toEpochMilli(),
    homeArrivalAt = homeArrivalAt?.toEpochMilli(),
    reason = reason?.name,
    reasonNote = reasonNote,
    matchDetailJson = MatchDetailCodec.encode(matchDetail),
    photoUri = photoUri,
    retakeCount = retakeCount,
    synced = synced,
)

internal fun HouseholdEntity.toDomain() = Household(
    id = id,
    patientUid = patientUid,
    watcherUid = watcherUid,
    pairedAt = Instant.ofEpochMilli(pairedAt),
    unpairedAt = unpairedAt.toInstantOrNull(),
)

internal fun HomePlaceEntity.toDomain() = HomePlace(
    id = id,
    label = label,
    wifiSsid = wifiSsid,
    wifiBssid = wifiBssid,
    latitude = latitude,
    longitude = longitude,
    radiusMeters = radiusMeters,
    bluetoothDeviceAddress = bluetoothDeviceAddress,
    isTrip = isTrip,
    expiresAt = expiresAt.toInstantOrNull(),
)

internal fun HomePlace.toEntity(createdAt: Long = System.currentTimeMillis()) = HomePlaceEntity(
    id = id,
    label = label,
    wifiSsid = wifiSsid,
    wifiBssid = wifiBssid,
    latitude = latitude,
    longitude = longitude,
    radiusMeters = radiusMeters,
    bluetoothDeviceAddress = bluetoothDeviceAddress,
    isTrip = isTrip,
    expiresAt = expiresAt?.toEpochMilli(),
    createdAt = createdAt,
)

/** Human wording for the Result screen and for the watcher's alert line. */
fun summarizeMismatch(details: List<PillMatchDetail>): String? {
    val problems = details.filter { it.verdict != PillMatchDetail.Verdict.MATCH }
    if (problems.isEmpty()) return null
    val parts = problems.mapNotNull { detail ->
        val name = detail.medName?.let { " ($it)" } ?: ""
        when (detail.verdict) {
            PillMatchDetail.Verdict.MISSING -> "${-detail.delta} missing$name"
            PillMatchDetail.Verdict.EXTRA -> "${detail.delta} extra$name"
            PillMatchDetail.Verdict.UNKNOWN -> "${detail.detected} unknown"
            PillMatchDetail.Verdict.COUNT_ONLY -> null
            PillMatchDetail.Verdict.MATCH -> null
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
}
