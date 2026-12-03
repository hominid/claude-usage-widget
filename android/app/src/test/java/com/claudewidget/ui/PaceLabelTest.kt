package com.claudewidget.ui

import com.claudewidget.data.Quota
import com.claudewidget.data.computePace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Pace label with an injected clock and zone. Note: 2026-12-04 is a FRIDAY, so a
 * run-out on the evening of Dec 4 in Chicago is correctly labelled "Fri".
 */
class PaceLabelTest {

    private val chicago = ZoneId.of("America/Chicago")
    private val reset = Instant.parse("2026-12-09T05:00:00Z") // window start 2026-12-02T05:00Z

    private fun week(util: Double, precise: Double) =
        Quota("seven_day", "All models", util, reset, Duration.ofDays(7), utilizationPrecise = precise)

    private fun assertNear(expected: Instant, actual: Instant, minutes: Long = 5) =
        assertTrue("expected ~$expected, got $actual",
            Duration.between(expected, actual).abs() <= Duration.ofMinutes(minutes))

    @Test
    fun `calendar check - Dec 4 2026 is a Friday`() {
        assertEquals(DayOfWeek.FRIDAY, LocalDate.of(2026, 12, 4).dayOfWeek)
    }

    @Test
    fun `case 1 - 26_9 percent at 23_27Z runs out Friday ~8 PM`() {
        val now = Instant.parse("2026-12-02T23:27:21Z")
        val pace = computePace(week(27.0, 26.9), now)
        // elapsed 18.46 h, rate 1.457 %/h, ~50.2 h to limit
        assertEquals(50.2, pace.hoursToLimit!!, 0.1)
        val at = pace.limitAt!!
        assertNear(Instant.parse("2026-12-05T01:36:00Z"), at)
        assertEquals(LocalDate.of(2026, 12, 4), at.atZone(chicago).toLocalDate())
        assertEquals("Friday ~8 PM", formatRunOut(at, now, chicago, Locale.US)) // 7:36 PM rounds to 8
        assertEquals("Fri", formatLimitDay(at, chicago, Locale.US))
        assertFalse(pace.alert)
    }

    @Test
    fun `case 2 - 23_6 percent at 20_16Z runs out Friday ~4 PM`() {
        val now = Instant.parse("2026-12-02T20:16:48Z")
        val pace = computePace(week(24.0, 23.6), now)
        val at = pace.limitAt!!
        assertNear(Instant.parse("2026-12-04T21:44:00Z"), at) // ~3:44 PM Chicago
        assertEquals("Friday ~4 PM", formatRunOut(at, now, chicago, Locale.US)) // 3:44 PM rounds to 4
        assertEquals("Fri", formatLimitDay(at, chicago, Locale.US))
    }

    @Test
    fun `precise value drives the pace, not the rounded one`() {
        val now = Instant.parse("2026-12-02T23:27:21Z")
        val precise = computePace(week(27.0, 26.9), now).hoursToLimit!!
        val rounded = computePace(week(27.0, 27.0), now).hoursToLimit!!
        assertTrue(precise > rounded)
    }

    @Test
    fun `around midnight the actual day and rounded hour are shown`() {
        val now = Instant.parse("2026-12-02T23:27:21Z") // Wed 5:27 PM Chicago
        val friLate = Instant.parse("2026-12-05T05:20:00Z") // Fri 11:20 PM Chicago
        val friLast = Instant.parse("2026-12-05T05:59:00Z") // Fri 11:59 PM -> rounds into Sat 12 AM
        val satEarly = Instant.parse("2026-12-05T06:50:00Z") // Sat 12:50 AM -> 1 AM
        val satSmall = Instant.parse("2026-12-05T10:10:00Z") // Sat 4:10 AM -> 4 AM
        assertEquals("Friday ~11 PM", formatRunOut(friLate, now, chicago, Locale.US))
        assertEquals("Fri", formatLimitDay(friLate, chicago, Locale.US))
        assertEquals("Saturday ~12 AM", formatRunOut(friLast, now, chicago, Locale.US))
        assertEquals("Sat", formatLimitDay(friLast, chicago, Locale.US))
        assertEquals("Saturday ~1 AM", formatRunOut(satEarly, now, chicago, Locale.US))
        assertEquals("Sat", formatLimitDay(satEarly, chicago, Locale.US))
        assertEquals("Saturday ~4 AM", formatRunOut(satSmall, now, chicago, Locale.US))
    }

    @Test
    fun `today and tomorrow use the local date`() {
        val wedEvening = Instant.parse("2026-12-02T23:27:21Z") // Wed 5:27 PM Chicago
        // Wed 8:50 PM -> today ~9 PM
        assertEquals("today ~9 PM", formatRunOut(Instant.parse("2026-12-03T02:50:00Z"), wedEvening, chicago, Locale.US))
        // Thu 9:10 AM -> tomorrow ~9 AM
        assertEquals("tomorrow ~9 AM", formatRunOut(Instant.parse("2026-12-03T15:10:00Z"), wedEvening, chicago, Locale.US))
        // Thu 12:30 AM rounds to 1 AM Thursday: tomorrow at Wed 11:59 PM, today just after midnight.
        val at = Instant.parse("2026-12-03T06:30:00Z")
        assertEquals("tomorrow ~1 AM", formatRunOut(at, Instant.parse("2026-12-03T05:59:00Z"), chicago, Locale.US))
        assertEquals("today ~1 AM", formatRunOut(at, Instant.parse("2026-12-03T06:01:00Z"), chicago, Locale.US))
        // 24-hour clocks get HH:mm.
        assertEquals("today ~21:00", formatRunOut(Instant.parse("2026-12-03T02:50:00Z"), wedEvening, chicago, Locale.US, is24Hour = true))
    }
}
