package com.pillcheck.pairing

import java.security.SecureRandom

/**
 * The QR code the patient phone shows and the watcher phone scans.
 *
 * Format: `pillcheck://pair/1?h=<householdId>&c=<code>`
 *
 * The code is one-shot and expires; the relay burns it on a successful join, so a QR left on
 * screen or photographed later is useless.
 */
object PairingCodec {

    const val VERSION = 1
    private const val SCHEME = "pillcheck"
    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val CODE_LENGTH = 10

    data class Payload(val householdId: String, val code: String)

    fun newCode(random: SecureRandom = SecureRandom()): String =
        (1..CODE_LENGTH).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }
            .joinToString("")

    fun encode(payload: Payload): String =
        "$SCHEME://pair/$VERSION?h=${payload.householdId}&c=${payload.code}"

    fun decode(raw: String): Payload? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("$SCHEME://pair/")) return null
        val afterPrefix = trimmed.removePrefix("$SCHEME://pair/")
        val version = afterPrefix.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        if (version != VERSION) return null
        val query = afterPrefix.substringAfter('?', "")
        if (query.isEmpty()) return null
        val params = query.split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx) to part.substring(idx + 1)
        }.toMap()
        val household = params["h"]?.takeIf { it.isNotBlank() } ?: return null
        val code = params["c"]?.takeIf { it.isNotBlank() } ?: return null
        return Payload(household, code)
    }
}
