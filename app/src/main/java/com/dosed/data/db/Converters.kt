package com.dosed.data.db

import androidx.room.TypeConverter
import com.dosed.domain.CaregiverMessageKind
import com.dosed.domain.DoseStatus
import com.dosed.domain.MedicationForm
import com.dosed.domain.OutboundState
import com.dosed.domain.ReferenceFace

/**
 * Enums are stored as their names, not their ordinals, so reordering one is not a silent data
 * change. An unknown name reads back as the safest value rather than throwing, because a row that
 * cannot be read is a dose that cannot be cleared.
 */
class Converters {
    @TypeConverter fun fromDoseStatus(value: DoseStatus): String = value.name

    @TypeConverter fun toDoseStatus(value: String): DoseStatus =
        runCatching { DoseStatus.valueOf(value) }.getOrDefault(DoseStatus.OPEN)

    @TypeConverter fun fromMedicationForm(value: MedicationForm): String = value.name

    @TypeConverter fun toMedicationForm(value: String): MedicationForm =
        runCatching { MedicationForm.valueOf(value) }.getOrDefault(MedicationForm.UNKNOWN)

    @TypeConverter fun fromReferenceFace(value: ReferenceFace): String = value.name

    @TypeConverter fun toReferenceFace(value: String): ReferenceFace =
        runCatching { ReferenceFace.valueOf(value) }.getOrDefault(ReferenceFace.FRONT)

    @TypeConverter fun fromCaregiverMessageKind(value: CaregiverMessageKind): String = value.name

    @TypeConverter fun toCaregiverMessageKind(value: String): CaregiverMessageKind =
        runCatching { CaregiverMessageKind.valueOf(value) }
            .getOrDefault(CaregiverMessageKind.DOSE_MISSED)

    @TypeConverter fun fromOutboundState(value: OutboundState): String = value.name

    @TypeConverter fun toOutboundState(value: String): OutboundState =
        runCatching { OutboundState.valueOf(value) }.getOrDefault(OutboundState.PENDING)
}
