package com.rishiruben.showup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class PayloadTest {
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun `steps are one total a day, stamped at local noon`() {
        val body = Payload.build(listOf(DaySteps(LocalDate.of(2026, 12, 22), 8123)), emptyList(), zone, "2.0.0")
        val day = body.getJSONArray("steps").getJSONObject(0)
        assertEquals(8123, day.getInt("count"))
        assertEquals("2026-12-22T12:00:00-05:00", day.getString("start_time"))
        assertEquals("day:2026-12-22", day.getJSONObject("metadata").getString("id"))
    }

    @Test
    fun `without steps the list is left out`() {
        assertFalse(Payload.build(emptyList(), emptyList(), zone, "2.0.0").has("steps"))
    }

    @Test
    fun `a workout keeps the time zone it was done in`() {
        val start = Instant.parse("2026-12-22T01:30:00Z")
        val run = Workout("w1", 56, " ", start, ZoneOffset.ofHours(1), start.plusSeconds(1800), ZoneOffset.ofHours(1), 5012.34, "com.example.watch")
        val o = Payload.build(emptyList(), listOf(run), zone, "2.0.0").getJSONArray("exercise").getJSONObject(0)
        assertEquals("2026-12-22T02:30:00+01:00", o.getString("start_time"))
        assertEquals(1800, o.getInt("duration_seconds"))
        assertEquals(5012.3, o.getDouble("distance_meters"), 0.001)
        assertFalse(o.has("title"))
    }
}
