package com.pillcheck

import com.pillcheck.domain.AlertType
import com.pillcheck.domain.SmsRecipient
import com.pillcheck.sms.AlertComposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The texts are the only thing anyone else sees, so the exact wording is tested. */
class AlertComposerTest {

    private val zone: ZoneId = ZoneId.of("America/New_York")

    private fun at(time: String): Instant =
        LocalDate.parse("2026-11-16").atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    @Test
    fun `late text names the dose time and how late it is`() {
        val alert = AlertComposer.doseLate(at("09:00"), Duration.ofMinutes(30), zone)
        assertEquals("9:00 AM dose not taken, 30 min late", alert.body)
        assertEquals(AlertType.DOSE_LATE, alert.type)
    }

    @Test
    fun `missed text is short`() {
        val alert = AlertComposer.doseMissed(at("09:00"), zone)
        assertEquals("9:00 AM dose missed", alert.body)
        assertEquals(AlertType.DOSE_MISSED, alert.type)
    }

    @Test
    fun `taken-late text names both times`() {
        val alert = AlertComposer.takenLate(at("09:00"), at("09:47"), zone)
        assertEquals("9:00 AM dose taken late, 9:47 AM", alert.body)
    }

    @Test
    fun `partial text names what was not taken`() {
        val alert = AlertComposer.partialDose(at("09:00"), "Med B", zone)
        assertEquals("9:00 AM partial dose: Med B not taken", alert.body)
        assertEquals(AlertType.PARTIAL_DOSE, alert.type)
    }

    @Test
    fun `wrong-twice text names what was expected and what was seen`() {
        val alert = AlertComposer.wrongTwice(
            scheduledAt = at("09:00"),
            expected = listOf("Med A"),
            saw = listOf("Med D"),
            zone = zone,
        )
        assertEquals(
            "9:00 AM: wrong pills photographed twice (expected Med A, saw Med D)",
            alert.body,
        )
    }

    @Test
    fun `wrong-twice text still reads sensibly with nothing identified`() {
        val alert = AlertComposer.wrongTwice(at("09:00"), emptyList(), emptyList(), zone)
        assertTrue(alert.body.contains("expected this dose"))
        assertTrue(alert.body.contains("saw something else"))
    }

    @Test
    fun `pharmacy refill text names the medicine and the days left`() {
        val alert = AlertComposer.pharmacyRefill("Med A", 6)
        assertEquals("Med A pharmacy refill needed: 6 days left", alert.body)
        assertEquals(AlertType.PHARMACY_REFILL, alert.type)
    }

    @Test
    fun `reset text is the fixed sentence`() {
        assertEquals("Pill Check was reset on her phone", AlertComposer.appReset().body)
    }

    @Test
    fun `a recipient can be opted out of one alert type without losing the rest`() {
        val recipient = SmsRecipient(
            id = "r1",
            number = "+15550001111",
            enabledAlerts = AlertType.all - AlertType.PHARMACY_REFILL,
        )
        assertTrue(recipient.wants(AlertType.DOSE_LATE))
        assertTrue(recipient.wants(AlertType.DOSE_MISSED))
        assertFalse(recipient.wants(AlertType.PHARMACY_REFILL))
    }

    @Test
    fun `no text ever carries a location or a delay count`() {
        val bodies = listOf(
            AlertComposer.doseLate(at("09:00"), Duration.ofMinutes(45), zone).body,
            AlertComposer.doseMissed(at("09:00"), zone).body,
            AlertComposer.takenLate(at("09:00"), at("10:15"), zone).body,
            AlertComposer.partialDose(at("09:00"), "Med B", zone).body,
            AlertComposer.pharmacyRefill("Med A", 3).body,
            AlertComposer.appReset().body,
        )
        val forbidden = listOf("latitude", "longitude", "wifi", "ssid", "retake", "miles")
        bodies.forEach { body ->
            forbidden.forEach { word ->
                assertFalse("$body leaked $word", body.lowercase().contains(word))
            }
        }
    }
}
