package com.pillcheck

import com.pillcheck.pairing.PairingCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingCodecTest {

    @Test
    fun `round trips a payload`() {
        val payload = PairingCodec.Payload("household-123", "ABCDEFGHJK")
        assertEquals(payload, PairingCodec.decode(PairingCodec.encode(payload)))
    }

    @Test
    fun `tolerates surrounding whitespace from a scanner`() {
        val encoded = PairingCodec.encode(PairingCodec.Payload("h1", "C1"))
        assertEquals(PairingCodec.Payload("h1", "C1"), PairingCodec.decode("  $encoded \n"))
    }

    @Test
    fun `rejects anything that is not a pairing url`() {
        assertNull(PairingCodec.decode("https://example.com"))
        assertNull(PairingCodec.decode(""))
        assertNull(PairingCodec.decode("pillcheck://pair/1"))
        assertNull(PairingCodec.decode("pillcheck://pair/1?h=only-household"))
        assertNull(PairingCodec.decode("pillcheck://pair/1?c=only-code"))
    }

    @Test
    fun `rejects a different protocol version`() {
        assertNull(PairingCodec.decode("pillcheck://pair/2?h=h1&c=c1"))
    }

    @Test
    fun `generated codes avoid ambiguous characters`() {
        repeat(50) {
            val code = PairingCodec.newCode()
            assertEquals(10, code.length)
            assertTrue(code.none { it in "IO01" })
        }
    }

    @Test
    fun `generated codes differ`() {
        val codes = (1..100).map { PairingCodec.newCode() }.toSet()
        assertTrue(codes.size > 95)
    }
}
