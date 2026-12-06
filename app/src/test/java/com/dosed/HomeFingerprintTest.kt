package com.dosed

import com.dosed.domain.HomeFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home, told apart from everywhere else without a single location permission.
 *
 * The failures that matter are in one direction: releasing a held dose at a café is worse than
 * failing to release one at home, because the second is visible and the first is silent.
 */
class HomeFingerprintTest {

    private val home = HomeFingerprint(
        gateway = "192.168.0.1",
        dhcpServer = "192.168.0.1",
        dnsServers = listOf("192.168.0.1", "8.8.8.8"),
        domain = "lan",
    )

    @Test
    fun `the same network matches itself`() {
        assertTrue(home.matches(home.copy()))
    }

    @Test
    fun `the DNS servers match as a set, whatever order they arrive in`() {
        assertTrue(home.matches(home.copy(dnsServers = listOf("8.8.8.8", "192.168.0.1"))))
    }

    @Test
    fun `a different router is a different place`() {
        assertFalse(home.matches(home.copy(gateway = "10.0.0.1", dhcpServer = "10.0.0.1")))
    }

    @Test
    fun `the same gateway with different DNS is not assumed to be home`() {
        // A café on 192.168.0.1 is the realistic collision, and this is where it is caught.
        assertFalse(home.matches(home.copy(dnsServers = listOf("1.1.1.1"))))
    }

    @Test
    fun `without a gateway on both sides there is no match`() {
        assertFalse(home.matches(home.copy(gateway = null)))
        assertFalse(home.copy(gateway = null).matches(home))
        assertFalse(home.matches(null))
    }

    @Test
    fun `a field only one side has is not compared`() {
        // The DHCP server is not exposed before API 30, and a network may have no search
        // domain. Demanding either would mean home stops being recognised on some phones.
        assertTrue(home.copy(dhcpServer = null).matches(home))
        assertTrue(home.copy(domain = null).matches(home))
        assertTrue(home.copy(dnsServers = emptyList()).matches(home))
    }

    @Test
    fun `an empty reading matches nothing, including another empty one`() {
        val nothing = HomeFingerprint(gateway = null, dhcpServer = "192.168.0.1")
        assertFalse(nothing.isUsable)
        assertFalse(nothing.matches(nothing))
        assertFalse(home.matches(nothing))
    }

    @Test
    fun `a gateway alone is enough to be worth storing`() {
        val sparse = HomeFingerprint(gateway = "192.168.1.1", dhcpServer = null)
        assertTrue(sparse.isUsable)
        assertTrue(sparse.matches(HomeFingerprint(gateway = "192.168.1.1", dhcpServer = null)))
    }

    @Test
    fun `what is stored reads back as what was stored`() {
        val read = HomeFingerprint.of(home.stored())

        assertEquals(home, read)
        assertTrue(home.matches(read))
    }

    @Test
    fun `nothing readable is no fingerprint rather than an empty one`() {
        assertNull(HomeFingerprint.of(null))
        assertNull(HomeFingerprint.of(""))
        assertNull(HomeFingerprint.of("gw=|dhcp=|dns=|domain="))
        assertNull(HomeFingerprint.of("nonsense"))
    }
}
