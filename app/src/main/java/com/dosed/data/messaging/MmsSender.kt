package com.dosed.data.messaging

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import com.dosed.DosedApp
import com.dosed.domain.OutboundState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Sends the dose photograph to a caregiver as a picture message, with nothing for the person to
 * tap.
 *
 * A manual review is the one dose where the photograph matters most: the check did not agree and
 * somebody else may want to look. So it goes out by itself (user, 2026-12-02). The system does
 * the carrier transport; what this does is build the message, hand it over, and make sure a
 * rejection ends up on the outbox row rather than nowhere.
 *
 * The photograph is shrunk first. A phone camera frame is several megabytes and carriers drop a
 * picture message well below that, so a message that was never going to arrive is not worth
 * sending.
 */
class MmsSender(private val app: DosedApp) {

    /**
     * @return success once the system has accepted the message for sending. Whether the carrier
     *   then accepted it comes back later, through [MmsSentReceiver].
     */
    fun send(rowId: Long, number: String, body: String, photo: File): Result<Unit> = runCatching {
        val jpeg = shrink(photo) ?: error("The photograph could not be read")

        val pdu = MmsPdu.sendRequest(
            to = number,
            text = body,
            jpeg = jpeg,
            transactionId = "dosed-$rowId-${System.currentTimeMillis()}",
        )

        val folder = File(app.cacheDir, SHARED_FOLDER).apply { mkdirs() }
        val file = File(folder, "mms-$rowId.pdu")
        file.writeBytes(pdu)

        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        // The telephony stack reads the file out of our process, so it needs the grant: without
        // it the send fails with a permission error from inside the system.
        for (target in TELEPHONY_PACKAGES) {
            runCatching {
                app.grantUriPermission(target, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val manager = app.getSystemService(SmsManager::class.java)
            ?: error("No SMS service on this phone")
        manager.sendMultimediaMessage(app, uri, null, null, sentIntent(rowId))
    }

    private fun sentIntent(rowId: Long): PendingIntent = PendingIntent.getBroadcast(
        app,
        rowId.toInt(),
        Intent(app, MmsSentReceiver::class.java).putExtra(MmsSentReceiver.EXTRA_ROW_ID, rowId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * The photograph, small enough to send: no wider than [MAX_EDGE] and no heavier than
     * [MAX_BYTES], re-encoded down in quality steps until it fits.
     *
     * This copy exists only to be sent. The dose photograph kept in the log is untouched, which
     * is the one that is evidence of what was in the hand.
     */
    private fun shrink(photo: File): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.absolutePath, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null

        var sample = 1
        while (longest / sample > MAX_EDGE) sample *= 2

        val bitmap = BitmapFactory.decodeFile(
            photo.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

        return try {
            var quality = 80
            var bytes = bitmap.toJpeg(quality)
            while (bytes.size > MAX_BYTES && quality > 35) {
                quality -= 15
                bytes = bitmap.toJpeg(quality)
            }
            bytes.takeIf { it.size <= MAX_BYTES }
        } finally {
            bitmap.recycle()
        }
    }

    private fun Bitmap.toJpeg(quality: Int): ByteArray =
        ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, quality, it) }
            .toByteArray()

    private companion object {
        /** Declared in res/xml/file_paths.xml, which is what makes the PDU shareable at all. */
        const val SHARED_FOLDER = "shared/mms"

        /** Comfortably under what carriers accept, which is commonly 300 KB. */
        const val MAX_BYTES = 240_000

        const val MAX_EDGE = 1280

        /** Who actually reads the PDU, which differs by phone, so both are granted. */
        val TELEPHONY_PACKAGES = listOf("com.android.phone", "com.android.mms.service")
    }
}

/**
 * What the carrier said about a picture message, once it has said it.
 *
 * The send is marked as sent when the system takes it, because that is when it has left. This is
 * the correction: a rejection downgrades the row to failed with the reason, and Today reports it,
 * so a photograph that did not arrive is never mistaken for one that did (SPEC.md section 6).
 */
class MmsSentReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val rowId = intent.getLongExtra(EXTRA_ROW_ID, -1L)
        if (rowId < 0) return
        // RESULT_OK is the only good answer; everything else is a reason it did not go.
        if (resultCode == android.app.Activity.RESULT_OK) return

        val app = DosedApp.from(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val row = app.database.outbox().byId(rowId) ?: return@launch
                // The words are the alert, and they went inside the picture message that was
                // just refused, so they have not arrived. Put the row back as a plain text
                // without the photograph: the caregiver learns about the manual review, and the
                // record says the picture could not go with it.
                app.database.outbox().update(
                    row.copy(
                        imagePath = null,
                        state = OutboundState.PENDING,
                        nextAttemptUtcMillis = System.currentTimeMillis(),
                        sentUtcMillis = null,
                        lastError = "The carrier would not take the picture (code $resultCode), " +
                            "so the words go as a text",
                    ),
                )
                app.caregiver.send()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_ROW_ID = "rowId"
    }
}
