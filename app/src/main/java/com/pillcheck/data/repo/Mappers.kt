package com.pillcheck.data.repo

import com.pillcheck.data.local.AlarmStateEntity
import com.pillcheck.data.local.DayMask
import com.pillcheck.data.local.DoseEventEntity
import com.pillcheck.data.local.DoseLineEntity
import com.pillcheck.data.local.DoseSignatureEntity
import com.pillcheck.data.local.DoseSlotEntity
import com.pillcheck.data.local.DoseSlotItemEntity
import com.pillcheck.data.local.EventWithLines
import com.pillcheck.data.local.FloatArrayCodec
import com.pillcheck.data.local.MedicationEntity
import com.pillcheck.data.local.OrganizerCompartmentEntity
import com.pillcheck.data.local.OrganizerEntity
import com.pillcheck.data.local.OutboundTextEntity
import com.pillcheck.data.local.PlaceEntity
import com.pillcheck.data.local.SlotWithItems
import com.pillcheck.data.local.SmsRecipientEntity
import com.pillcheck.domain.AlarmState
import com.pillcheck.domain.AlertType
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseLine
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.MedicineType
import com.pillcheck.domain.Medication
import com.pillcheck.domain.MissedHandling
import com.pillcheck.domain.Organizer
import com.pillcheck.domain.OutboundText
import com.pillcheck.domain.Place
import com.pillcheck.domain.SmsRecipient
import com.pillcheck.domain.TravelEnd
import com.pillcheck.vision.DoseSignature
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

internal fun Long?.toInstantOrNull(): Instant? = this?.let(Instant::ofEpochMilli)
internal fun Long?.toLocalDateOrNull(): LocalDate? = this?.let(LocalDate::ofEpochDay)

internal fun MedicationEntity.toDomain(
    referenceCount: Int = 0,
    lookalikeWith: List<String> = emptyList(),
) = Medication(
    id = id,
    name = name,
    strength = strength,
    type = runCatching { MedicineType.valueOf(type) }.getOrDefault(MedicineType.PILL),
    countOnHand = countOnHand,
    refillThresholdDays = refillThresholdDays,
    missedHandling = runCatching { MissedHandling.valueOf(missedHandling) }
        .getOrDefault(MissedHandling.SKIP),
    active = active,
    referenceCount = referenceCount,
    lookalikeWith = lookalikeWith,
    prescriber = prescriber,
    instructions = instructions,
    sourceLine = sourceLine,
    prescribedOn = prescribedOn.toLocalDateOrNull(),
    daySupply = daySupply,
    refills = refills,
    endsOn = endsOn.toLocalDateOrNull(),
)

internal fun Medication.toEntity(
    refillPromptedOn: Long? = null,
    createdAt: Long = System.currentTimeMillis(),
) = MedicationEntity(
    id = id,
    name = name,
    strength = strength,
    type = type.name,
    countOnHand = countOnHand,
    refillThresholdDays = refillThresholdDays,
    missedHandling = missedHandling.name,
    active = active,
    refillPromptedOn = refillPromptedOn,
    createdAt = createdAt,
    prescriber = prescriber,
    instructions = instructions,
    sourceLine = sourceLine,
    prescribedOn = prescribedOn?.toEpochDay(),
    daySupply = daySupply,
    refills = refills,
    endsOn = endsOn?.toEpochDay(),
)

internal fun SlotWithItems.toDomain() = DoseSlot(
    id = slot.id,
    timeOfDay = LocalTime.ofSecondOfDay(slot.minuteOfDay * 60L),
    daysOfWeek = DayMask.decode(slot.daysOfWeekMask),
    items = items.map { DoseItem(it.medId, it.count) },
    active = slot.active,
)

internal fun DoseSlot.toEntity() = DoseSlotEntity(
    id = id,
    minuteOfDay = timeOfDay.toSecondOfDay() / 60,
    daysOfWeekMask = DayMask.encode(daysOfWeek),
    active = active,
)

internal fun DoseSlot.itemEntities(): List<DoseSlotItemEntity> =
    items.map { DoseSlotItemEntity(slotId = id, medId = it.medId, count = it.count) }

internal fun EventWithLines.toDomain() = DoseEvent(
    id = event.id,
    slotId = event.slotId,
    scheduledAt = Instant.ofEpochMilli(event.scheduledAt),
    lines = lines.map {
        DoseLine(
            medId = it.medId,
            prescribed = it.prescribed,
            taken = it.taken,
            takenAt = it.takenAt.toInstantOrNull(),
        )
    },
    closedAt = Instant.ofEpochMilli(event.closedAt),
)

internal fun DoseEvent.toEventEntity() = DoseEventEntity(
    id = id,
    slotId = slotId,
    scheduledAt = scheduledAt.toEpochMilli(),
    status = status.name,
    closedAt = closedAt.toEpochMilli(),
)

internal fun DoseEvent.toLineEntities(): List<DoseLineEntity> = lines.map {
    DoseLineEntity(
        eventId = id,
        medId = it.medId,
        prescribed = it.prescribed,
        taken = it.taken,
        takenAt = it.takenAt?.toEpochMilli(),
    )
}

internal fun AlarmStateEntity.toDomain() = AlarmState(
    eventId = eventId,
    slotId = slotId,
    scheduledAt = Instant.ofEpochMilli(scheduledAt),
    delays = delays,
    nextAlarmAt = nextAlarmAt.toInstantOrNull(),
    waitingForHome = waitingForHome,
    homeArrivalAt = homeArrivalAt.toInstantOrNull(),
    wrongPhotoCount = wrongPhotoCount,
    lateTextSent = lateTextSent,
    missedCutoffAt = Instant.ofEpochMilli(missedCutoffAt),
)

internal fun AlarmState.toEntity() = AlarmStateEntity(
    eventId = eventId,
    slotId = slotId,
    scheduledAt = scheduledAt.toEpochMilli(),
    delays = delays,
    nextAlarmAt = nextAlarmAt?.toEpochMilli(),
    waitingForHome = waitingForHome,
    homeArrivalAt = homeArrivalAt?.toEpochMilli(),
    wrongPhotoCount = wrongPhotoCount,
    lateTextSent = lateTextSent,
    missedCutoffAt = missedCutoffAt.toEpochMilli(),
)

internal fun DoseSignatureEntity.toDomain() = DoseSignature(
    slotId = slotId,
    mean = FloatArrayCodec.decode(mean),
    m2 = FloatArrayCodec.decode(m2),
    sampleCount = sampleCount,
)

internal fun DoseSignature.toEntity() = DoseSignatureEntity(
    slotId = slotId,
    mean = FloatArrayCodec.encode(mean),
    m2 = FloatArrayCodec.encode(m2),
    sampleCount = sampleCount,
    updatedAt = System.currentTimeMillis(),
)

internal fun PlaceEntity.toDomain() = Place(
    id = id,
    label = label,
    wifiSsid = wifiSsid,
    wifiBssid = wifiBssid,
    latitude = latitude,
    longitude = longitude,
    radiusMeters = radiusMeters,
    bluetoothDeviceAddress = bluetoothDeviceAddress,
    isTravel = isTravel,
    endDate = endDate.toLocalDateOrNull(),
    endKind = endKind?.let { name -> runCatching { TravelEnd.valueOf(name) }.getOrNull() },
)

internal fun Place.toEntity(createdAt: Long = System.currentTimeMillis()) = PlaceEntity(
    id = id,
    label = label,
    wifiSsid = wifiSsid,
    wifiBssid = wifiBssid,
    latitude = latitude,
    longitude = longitude,
    radiusMeters = radiusMeters,
    bluetoothDeviceAddress = bluetoothDeviceAddress,
    isTravel = isTravel,
    endDate = endDate?.toEpochDay(),
    endKind = endKind?.name,
    createdAt = createdAt,
)

internal fun OrganizerEntity.toDomain(compartments: List<OrganizerCompartmentEntity>) = Organizer(
    days = days,
    compartments = compartments.map { Organizer.Compartment(it.dayIndex, it.slotId) },
    refillDate = refillDate.toLocalDateOrNull(),
    reminderLeadMinutes = reminderLeadMinutes,
    earlyNoticeDays = earlyNoticeDays,
    verifiedThrough = verifiedThrough.toLocalDateOrNull(),
    lastVerifiedAt = lastVerifiedAt.toInstantOrNull(),
    enabled = enabled,
)

internal fun Organizer.toEntity(remindedOn: Long? = null) = OrganizerEntity(
    id = 1,
    enabled = enabled,
    days = days,
    refillDate = refillDate?.toEpochDay(),
    reminderLeadMinutes = reminderLeadMinutes,
    earlyNoticeDays = earlyNoticeDays,
    verifiedThrough = verifiedThrough?.toEpochDay(),
    lastVerifiedAt = lastVerifiedAt?.toEpochMilli(),
    remindedOn = remindedOn,
)

internal fun Organizer.compartmentEntities(): List<OrganizerCompartmentEntity> {
    val perDay = LinkedHashMap<Int, Int>()
    return compartments.map { compartment ->
        val order = perDay.getOrDefault(compartment.dayIndex, 0)
        perDay[compartment.dayIndex] = order + 1
        OrganizerCompartmentEntity(
            dayIndex = compartment.dayIndex,
            orderIndex = order,
            slotId = compartment.slotId,
            needsRecheck = false,
        )
    }
}

internal fun SmsRecipientEntity.toDomain(): SmsRecipient {
    val disabled = disabledAlerts.split(',')
        .mapNotNull { AlertType.fromName(it.trim()) }
        .toSet()
    return SmsRecipient(
        id = id,
        number = number,
        label = label,
        enabledAlerts = AlertType.all - disabled,
    )
}

internal fun SmsRecipient.toEntity() = SmsRecipientEntity(
    id = id,
    number = number,
    label = label,
    disabledAlerts = (AlertType.all - enabledAlerts).joinToString(",") { it.name },
)

internal fun OutboundTextEntity.toDomain() = OutboundText(
    id = id,
    number = number,
    body = body,
    alert = AlertType.fromName(alert) ?: AlertType.DOSE_LATE,
    queuedAt = Instant.ofEpochMilli(queuedAt),
    attempts = attempts,
    sentAt = sentAt.toInstantOrNull(),
)
