package com.dosed

import com.dosed.data.messaging.MmsPdu
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bytes of a picture message, read back out.
 *
 * `SmsManager.sendMultimediaMessage` is the only way to send the dose photograph to a caregiver
 * with nothing for the person to tap, and it takes an already-encoded PDU that no part of the SDK
 * will build. So the encoding is ours, and a mistake in it is a message that is silently dropped
 * by the carrier rather than a crash.
 *
 * The length fields are where that goes wrong: a part's header length counts its content type as
 * well as its headers, and getting it off by one makes the rest of the message unreadable while
 * looking fine. So these tests parse the PDU back by walking those lengths. If the lengths are
 * wrong the walk falls apart, which is the point.
 *
 * What cannot be tested here is whether a given carrier's MMSC accepts the result. That comes
 * back from the phone, and a rejection puts the words back in the outbox as a plain text.
 */
class MmsPduTest {

    private val jpeg = ByteArray(300) { (it % 251).toByte() }

    private fun pdu(
        to: String = "+15551234567",
        text: String = "Manual review at 9:00 AM.",
    ) = MmsPdu.sendRequest(to = to, text = text, jpeg = jpeg, transactionId = "dosed-7-1234")

    @Test
    fun `the headers are in the order the carrier expects`() {
        val read = Reader(pdu())

        // X-Mms-Message-Type: m-send-req.
        assertEquals(0x8C, read.byte())
        assertEquals(0x80, read.byte())
        // X-Mms-Transaction-Id.
        assertEquals(0x98, read.byte())
        assertEquals("dosed-7-1234", read.textString())
        // X-Mms-MMS-Version 1.2.
        assertEquals(0x8D, read.byte())
        assertEquals(0x92, read.byte())
        // From: one byte of value, the insert-address token.
        assertEquals(0x89, read.byte())
        assertEquals(1, read.byte())
        assertEquals(0x81, read.byte())
        // To.
        assertEquals(0x97, read.byte())
        assertEquals("+15551234567/TYPE=PLMN", read.textString())
        // Content-Type, which has to be the last header.
        assertEquals(0x84, read.byte())
    }

    @Test
    fun `the body is three parts and the picture survives byte for byte`() {
        val read = Reader(pdu())
        read.skipToBody()

        assertEquals(3, read.uintVar())

        val smil = read.part()
        val text = read.part()
        val image = read.part()

        assertTrue(String(smil), String(smil).startsWith("<smil>"))
        assertEquals("Manual review at 9:00 AM.", String(text))
        assertArrayEquals(jpeg, image)
        // Nothing trailing: the lengths accounted for every byte.
        assertTrue("${read.left()} bytes left over", read.left() == 0)
    }

    @Test
    fun `the words go in as they were written`() {
        val read = Reader(pdu(text = "Metformin dosage exceeded: 3 found, 2 expected."))
        read.skipToBody()
        read.uintVar()
        read.part()

        assertEquals("Metformin dosage exceeded: 3 found, 2 expected.", String(read.part()))
    }

    @Test
    fun `a number as it was typed becomes a number as it is sent`() {
        val read = Reader(pdu(to = "(555) 123-4567"))
        repeat(2) { read.byte() }
        read.byte(); read.textString()
        repeat(2) { read.byte() }
        repeat(3) { read.byte() }
        read.byte()

        assertEquals("5551234567/TYPE=PLMN", read.textString())
    }

    @Test
    fun `a length is seven bits of it per byte`() {
        assertArrayEquals(byteArrayOf(0), MmsPdu.uintVar(0))
        assertArrayEquals(byteArrayOf(1), MmsPdu.uintVar(1))
        assertArrayEquals(byteArrayOf(0x7F), MmsPdu.uintVar(127))
        // 128 does not fit in seven bits, so it takes two bytes and the first one is flagged.
        assertArrayEquals(byteArrayOf(0x81.toByte(), 0x00), MmsPdu.uintVar(128))
        assertArrayEquals(byteArrayOf(0x82.toByte(), 0x2C), MmsPdu.uintVar(300))
    }

    @Test
    fun `a photograph larger than a short length still measures correctly`() {
        // 300 bytes of picture needs the escape form of the length, which is the case that was
        // worth testing: the short form only reaches 30.
        val big = ByteArray(5_000) { (it % 97).toByte() }
        val read = Reader(
            MmsPdu.sendRequest(
                to = "+15551234567",
                text = "x",
                jpeg = big,
                transactionId = "t",
            ),
        )
        read.skipToBody()
        read.uintVar()
        read.part()
        read.part()

        assertArrayEquals(big, read.part())
    }

    /** Walks the PDU the way the carrier's stack does: by the lengths it was given. */
    private class Reader(private val bytes: ByteArray) {
        private var at = 0

        fun byte(): Int = bytes[at++].toInt() and 0xFF

        fun left(): Int = bytes.size - at

        fun uintVar(): Int {
            var value = 0
            while (true) {
                val b = byte()
                value = (value shl 7) or (b and 0x7F)
                if (b and 0x80 == 0) return value
            }
        }

        fun textString(): String {
            val start = at
            while (bytes[at] != 0.toByte()) at++
            return String(bytes, start, at - start).also { at++ }
        }

        fun valueLength(): Int {
            val first = byte()
            return if (first == 0x1F) uintVar() else first
        }

        /** Everything up to the body: the headers, ending with Content-Type and its value. */
        fun skipToBody() {
            while (byte() != 0x84) Unit
            // Read the length first and then move: `at += valueLength()` captures `at` before
            // the call advances it, which lands one byte short of the body.
            val length = valueLength()
            at += length
        }

        /** One part, returning its data and leaving the reader on the next part. */
        fun part(): ByteArray {
            val headersLength = uintVar()
            val dataLength = uintVar()
            at += headersLength
            return bytes.copyOfRange(at, at + dataLength).also { at += dataLength }
        }
    }
}
