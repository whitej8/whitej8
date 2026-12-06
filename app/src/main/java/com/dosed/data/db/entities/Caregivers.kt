package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dosed.domain.CaregiverMessageKind
import com.dosed.domain.OutboundState

/**
 * The caregiver. A name and a phone number.
 *
 * The name is not decoration: it is what the Call button on a failed check is labelled with, so
 * someone stuck at the camera reads a person's name rather than the word "caregiver" (SPEC.md
 * section 6).
 *
 * This is a table rather than three preferences because the model carries a **list**: setup asks
 * for one and shows no list, and a second caregiver later should not be a schema migration.
 */
@Entity(tableName = "caregivers")
data class CaregiverEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val mobileNumber: String,
    /**
     * Unused, and nothing asks for it.
     *
     * **Messages go by text.** Sending email without the person tapping anything means the app
     * holding a mail password, and nothing in Dosed leaves the phone except a text message
     * (user, 2026-12-02). The column stays because dropping one means rebuilding the table, and
     * rebuilding a table that holds the only way to reach a caregiver is not worth a column of
     * nulls.
     */
    val email: String? = null,
    /** Dose problems always go out. Kept explicit so a second caregiver can differ. */
    val doseProblems: Boolean = true,
    /** Reorder warnings, on by default (SPEC.md section 6, and open item 4). */
    val reorderWarnings: Boolean = true,
    val sortOrder: Int = 0,
)

/**
 * The outbox.
 *
 * An alert that silently failed to send is the worst failure this app can have, because silence
 * is indistinguishable from a dose taken on time. So a send is a row that retries with
 * exponential backoff, and if it cannot be sent at all the app says so on Today (SPEC.md
 * section 6).
 */
@Entity(
    tableName = "outbound_messages",
    foreignKeys = [
        ForeignKey(
            entity = CaregiverEntity::class,
            parentColumns = ["id"],
            childColumns = ["caregiverId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("caregiverId"), Index("state")],
)
data class OutboundMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val caregiverId: Long,
    val kind: CaregiverMessageKind,
    /** The text as it will be sent, including the check's own words verbatim. */
    val body: String,
    /** The override photo, when one goes with it. Carried as MMS. */
    val imagePath: String? = null,
    val createdUtcMillis: Long,
    val state: OutboundState = OutboundState.PENDING,
    val attempts: Int = 0,
    val nextAttemptUtcMillis: Long? = null,
    val sentUtcMillis: Long? = null,
    val lastError: String? = null,
)
