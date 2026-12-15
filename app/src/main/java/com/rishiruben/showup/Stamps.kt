// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Timestamps with the phone's local offset; the server reads the local date straight from the text. */
object Stamps {
    private val ISO_OFFSET: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

    /** Noon on [date], so a daylight-saving change or travel can't move the total to another day. */
    fun day(date: LocalDate, zone: ZoneId): String = ISO_OFFSET.format(date.atTime(12, 0).atZone(zone))

    fun at(instant: Instant, offset: ZoneOffset): String = ISO_OFFSET.format(instant.atOffset(offset))
}
