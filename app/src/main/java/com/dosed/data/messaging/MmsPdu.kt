package com.dosed.data.messaging

import java.io.ByteArrayOutputStream

/**
 * The bytes of a picture message, encoded by hand.
 *
 * Android has one public way to send a picture message without the person tapping anything:
 * `SmsManager.sendMultimediaMessage`, which takes a **file containing an already-encoded
 * M-Send.req PDU** and does the carrier transport itself. Nothing in the SDK will build that
 * file, so this builds it: WAP-230 for the encoding primitives and WAP-209 for the MMS headers.
 *
 * It is pure Kotlin over a byte array on purpose. Every rule below is an exact byte, so the
 * encoding is unit-testable without a phone, a SIM or a carrier. What cannot be tested here is
 * whether a given carrier's MMSC accepts the result; a rejection comes back as a failure on the
 * outbox row, which Today reports, because a message that silently did not send is the worst
 * failure this app can have (SPEC.md section 6).
 */
object MmsPdu {

    // Header field codes, WAP-209 table 8. The high bit marks a well-known field.
    private const val FIELD_MESSAGE_TYPE = 0x8C.toByte()
    private const val FIELD_TRANSACTION_ID = 0x98.toByte()
    private const val FIELD_MMS_VERSION = 0x8D.toByte()
    private const val FIELD_FROM = 0x89.toByte()
    private const val FIELD_TO = 0x97.toByte()
    private const val FIELD_SUBJECT = 0x96.toByte()
    private const val FIELD_CONTENT_TYPE = 0x84.toByte()

    /** m-send-req: the one message type this builds. */
    private const val MESSAGE_TYPE_SEND_REQ = 0x80.toByte()

    /** MMS 1.2, which every carrier that still carries MMS speaks. */
    private const val MMS_VERSION_1_2 = 0x92.toByte()

    /** "Insert my own number here": the handset does not know it and the MMSC fills it in. */
    private const val INSERT_ADDRESS_TOKEN = 0x81.toByte()

    // Well-known content types, WSP table 40, encoded as the value with the high bit set.
    private const val TYPE_MULTIPART_RELATED = 0xB3.toByte()
    private const val TYPE_TEXT_PLAIN = 0x83.toByte()
    private const val TYPE_IMAGE_JPEG = 0x9E.toByte()

    // Well-known parameters, WSP table 38.
    private const val PARAM_CHARSET = 0x81.toByte()
    private const val PARAM_TYPE = 0x89.toByte()
    private const val PARAM_START = 0x8A.toByte()

    /** UTF-8, IANA MIBenum 106, as a short integer. */
    private const val CHARSET_UTF_8 = 0xEA.toByte()

    // Part header codes.
    private const val PART_CONTENT_LOCATION = 0x8E.toByte()
    private const val PART_CONTENT_ID = 0xC0.toByte()

    private const val SMIL_CONTENT_ID = "<smil>"
    private const val SMIL_LOCATION = "smil.xml"
    private const val TEXT_LOCATION = "text.txt"
    private const val IMAGE_LOCATION = "image.jpg"

    /**
     * The presentation part. Carriers vary in how much they care about it, and some reject a
     * multipart/related with no SMIL at all, so it is always included and kept minimal: the
     * picture above, the words below.
     */
    internal fun smil(): String =
        """<smil><head><layout><root-layout/>""" +
            """<region id="Image" top="0" left="0" height="80%" width="100%"/>""" +
            """<region id="Text" top="80%" left="0" height="20%" width="100%"/>""" +
            """</layout></head><body><par dur="8000ms">""" +
            """<img src="$IMAGE_LOCATION" region="Image"/>""" +
            """<text src="$TEXT_LOCATION" region="Text"/>""" +
            """</par></body></smil>"""

    /**
     * An M-Send.req carrying one line of text and one JPEG.
     *
     * @param to the caregiver's number, as it was typed
     * @param text the message body, the same words the text-only version would carry
     * @param jpeg the photograph, already small enough to send
     * @param transactionId a handle for this send, echoed back by the MMSC
     */
    fun sendRequest(
        to: String,
        text: String,
        jpeg: ByteArray,
        transactionId: String,
        subject: String? = null,
    ): ByteArray {
        val out = ByteArrayOutputStream()

        out.write(byteArrayOf(FIELD_MESSAGE_TYPE, MESSAGE_TYPE_SEND_REQ))
        out.write(FIELD_TRANSACTION_ID.toInt())
        out.writeTextString(transactionId)
        out.write(byteArrayOf(FIELD_MMS_VERSION, MMS_VERSION_1_2))

        // From: one byte of value, the token that tells the MMSC to insert the sender.
        out.write(FIELD_FROM.toInt())
        out.write(1)
        out.write(INSERT_ADDRESS_TOKEN.toInt())

        out.write(FIELD_TO.toInt())
        out.writeTextString(address(to))

        subject?.takeIf { it.isNotBlank() }?.let {
            out.write(FIELD_SUBJECT.toInt())
            out.writeTextString(it)
        }

        // Content-Type is the last header: everything after it is the body.
        out.write(FIELD_CONTENT_TYPE.toInt())
        out.writeValueLength(multipartContentType())
        out.write(multipartContentType())

        // The body: a part count, then each part.
        out.writeUintVar(3)
        out.writePart(
            contentType = byteArrayOf(),
            contentTypeText = "application/smil",
            location = SMIL_LOCATION,
            contentId = SMIL_CONTENT_ID,
            data = smil().toByteArray(Charsets.US_ASCII),
        )
        out.writePart(
            contentType = byteArrayOf(TYPE_TEXT_PLAIN, PARAM_CHARSET, CHARSET_UTF_8),
            contentTypeText = null,
            location = TEXT_LOCATION,
            contentId = "<$TEXT_LOCATION>",
            data = text.toByteArray(Charsets.UTF_8),
        )
        out.writePart(
            contentType = byteArrayOf(TYPE_IMAGE_JPEG),
            contentTypeText = null,
            location = IMAGE_LOCATION,
            contentId = "<$IMAGE_LOCATION>",
            data = jpeg,
        )
        return out.toByteArray()
    }

    /**
     * A phone number as an MMS address: the number, then the network it is on.
     *
     * Spaces, brackets and dashes are how a number gets typed and not how it gets sent, so they
     * come out here rather than being left to the MMSC to forgive.
     */
    internal fun address(number: String): String {
        val cleaned = number.filter { it.isDigit() || it == '+' }
        return "$cleaned/TYPE=PLMN"
    }

    /** multipart/related, with the SMIL part named as the presentation. */
    private fun multipartContentType(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(TYPE_MULTIPART_RELATED.toInt())
        out.write(PARAM_TYPE.toInt())
        out.writeTextString("application/smil")
        out.write(PARAM_START.toInt())
        out.writeTextString(SMIL_CONTENT_ID)
        return out.toByteArray()
    }

    /**
     * One part: how long its headers are, how long its data is, then the headers and the data.
     *
     * The content type is counted inside the header length, which is the one part of the WSP
     * multipart encoding that is easy to get wrong and silently produces an unreadable message.
     */
    private fun ByteArrayOutputStream.writePart(
        contentType: ByteArray,
        contentTypeText: String?,
        location: String,
        contentId: String,
        data: ByteArray,
    ) {
        val headers = ByteArrayOutputStream()
        val type = if (contentTypeText != null) {
            val text = ByteArrayOutputStream()
            text.writeTextString(contentTypeText)
            text.toByteArray()
        } else {
            contentType
        }
        headers.writeValueLength(type)
        headers.write(type)
        headers.write(PART_CONTENT_LOCATION.toInt())
        headers.writeTextString(location)
        headers.write(PART_CONTENT_ID.toInt())
        headers.writeTextString(contentId)

        val headerBytes = headers.toByteArray()
        writeUintVar(headerBytes.size)
        writeUintVar(data.size)
        write(headerBytes)
        write(data)
    }

    /** A null-terminated string, which is how WSP writes text. */
    private fun ByteArrayOutputStream.writeTextString(value: String) {
        write(value.toByteArray(Charsets.UTF_8))
        write(0)
    }

    /**
     * How many bytes of value follow: a single byte up to 30, and an escape plus a length for
     * anything longer. 31 is the escape itself, so it can never be a short length.
     */
    private fun ByteArrayOutputStream.writeValueLength(value: ByteArray) {
        if (value.size < 31) {
            write(value.size)
        } else {
            write(0x1F)
            writeUintVar(value.size)
        }
    }

    /** Seven bits of the number per byte, high bit set on every byte but the last. */
    internal fun ByteArrayOutputStream.writeUintVar(value: Int) {
        require(value >= 0) { "A length cannot be negative" }
        if (value == 0) {
            write(0)
            return
        }
        var remaining = value
        val bytes = ArrayDeque<Int>()
        while (remaining > 0) {
            bytes.addFirst(remaining and 0x7F)
            remaining = remaining ushr 7
        }
        bytes.forEachIndexed { index, part ->
            write(if (index == bytes.size - 1) part else part or 0x80)
        }
    }

    /** The same encoding on its own, so a test can read a length back out. */
    fun uintVar(value: Int): ByteArray =
        ByteArrayOutputStream().also { it.writeUintVar(value) }.toByteArray()
}
