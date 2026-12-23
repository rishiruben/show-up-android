package com.rishiruben.showup

import androidx.health.connect.client.time.TimeRangeFilter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HealthTest {
    private fun between(start: String, end: String) = TimeRangeFilter.between(Instant.parse(start), Instant.parse(end))

    @Test
    fun `a day runs from midnight to midnight on the phone's clock`() {
        val day = LocalDate.of(2026, 12, 22)
        assertEquals(between("2026-12-22T05:00:00Z", "2026-12-23T05:00:00Z"), dayRange(day, ZoneId.of("America/New_York")))
        assertEquals(between("2026-12-21T18:30:00Z", "2026-12-22T18:30:00Z"), dayRange(day, ZoneId.of("Asia/Kolkata")))
    }

    @Test
    fun `the day the clocks go forward has 23 hours`() {
        assertEquals(between("2027-03-14T05:00:00Z", "2027-03-15T04:00:00Z"), dayRange(LocalDate.of(2027, 3, 14), ZoneId.of("America/New_York")))
    }
}
