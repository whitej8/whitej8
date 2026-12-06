package com.dosed.domain

/**
 * Which network the phone is on, without asking Android where the phone is.
 *
 * **The app never reads the network's name.** Since Android 10 the SSID and the router's BSSID
 * are location data as far as the platform is concerned, and reading them costs fine location,
 * plus background location to read them from an alarm, which is where this app reads them. None
 * of that is wanted for a medication reminder, and the permission dialogue it forces is one a
 * person is right to refuse.
 *
 * So the network identifies itself by what the connection already exposes to any app: the
 * gateway it routes through, the server that handed out the lease, the DNS servers it was given
 * and the search domain. None of that is location-gated.
 *
 * **The trade, stated rather than discovered:** a BSSID is unique to one router, and this is not.
 * Two networks with identical gateway, DHCP server and DNS could match each other. Matching
 * requires being joined to the other network, which requires its password, so the realistic
 * confusion is between two networks somebody already has access to. For telling home from a
 * café it is as good, and it costs no permission at all (SPEC.md section 10).
 */
data class HomeFingerprint(
    /** The router this connection goes through, as an address. */
    val gateway: String?,
    /** Whatever handed out the lease, which on a home network is usually the router. */
    val dhcpServer: String?,
    /** In the order given, because the order is part of how a network is set up. */
    val dnsServers: List<String> = emptyList(),
    /** The search domain, where there is one. */
    val domain: String? = null,
) {

    /** Enough of a network to tell it from another one. Nothing matches an empty reading. */
    val isUsable: Boolean get() = !gateway.isNullOrBlank()

    /**
     * The same place as [other].
     *
     * **The gateway must be there on both sides and must agree.** Everything else is compared
     * only when both readings have it, because what a connection exposes varies by Android
     * version and by network: the DHCP server is unavailable before API 30, and a network with
     * no search domain is ordinary. Demanding a field one side never had would mean home stops
     * being recognised on some phones, which is a dose that never sounds again.
     *
     * What is compared is compared strictly. Two networks sharing a gateway address, which is
     * the realistic collision because 192.168.0.1 is everywhere, are separated by their DNS
     * servers.
     */
    fun matches(other: HomeFingerprint?): Boolean {
        if (other == null || !isUsable || !other.isUsable) return false
        if (!sameAddress(gateway, other.gateway)) return false

        if (!dhcpServer.isNullOrBlank() && !other.dhcpServer.isNullOrBlank() &&
            !sameAddress(dhcpServer, other.dhcpServer)
        ) {
            return false
        }

        if (dnsServers.isNotEmpty() && other.dnsServers.isNotEmpty() &&
            dnsServers.map(String::lowercase).toSet() !=
            other.dnsServers.map(String::lowercase).toSet()
        ) {
            return false
        }

        if (domain != null && other.domain != null &&
            !domain.equals(other.domain, ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    /** One line, which is what gets stored and what a migration can carry forward. */
    fun stored(): String = listOf(
        "gw=${gateway.orEmpty()}",
        "dhcp=${dhcpServer.orEmpty()}",
        "dns=${dnsServers.joinToString(",")}",
        "domain=${domain.orEmpty()}",
    ).joinToString("|")

    private fun sameAddress(one: String?, other: String?): Boolean =
        !one.isNullOrBlank() && !other.isNullOrBlank() && one.equals(other, ignoreCase = true)

    companion object {

        /** Reads back what [stored] wrote. An unreadable line is no fingerprint, never a match. */
        fun of(stored: String?): HomeFingerprint? {
            if (stored.isNullOrBlank()) return null
            val fields = stored.split("|")
                .mapNotNull { part ->
                    val index = part.indexOf('=')
                    if (index <= 0) null else part.take(index) to part.drop(index + 1)
                }
                .toMap()
            val fingerprint = HomeFingerprint(
                gateway = fields["gw"]?.takeIf { it.isNotBlank() },
                dhcpServer = fields["dhcp"]?.takeIf { it.isNotBlank() },
                dnsServers = fields["dns"].orEmpty().split(",").filter { it.isNotBlank() },
                domain = fields["domain"]?.takeIf { it.isNotBlank() },
            )
            return fingerprint.takeIf { it.isUsable }
        }
    }
}
