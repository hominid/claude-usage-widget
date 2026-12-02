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
    fun `case 1 - 26_9 percent at 23_27Z runs out Fri evening`() {
        val now = Instant.parse("2026-12-02T23:27:21Z")
        val pace = computePace(week(27.0, 26.9), now)
        // elapsed 18.46 h, rate 1.457 %/h, ~50.2 h to limit
        assertEquals(50.2, pace.hoursToLimit!!, 0.1)
        val at = pace.limitAt!!
        assertNear(Instant.parse("2026-12-05T01:36:00Z"), at)
        assertEquals(LocalDate.of(2026, 12, 4), at.atZone(chicago).toLocalDate())
        assertEquals("Fri evening", formatRunOut(at, now, chicago, Locale.US))
        assertEquals("Fri", formatLimitDay(at, chicago, Locale.US))
        assertFalse(pace.alert)
    }

    @Test
    fun `case 2 - 23_6 percent at 20_16Z runs out Fri afternoon`() {
        val now = Instant.parse("2026-12-02T20:16:48Z")
        val pace = computePace(week(24.0, 23.6), now)
        val at = pace.limitAt!!
        assertNear(Instant.parse("2026-12-04T21:44:00Z"), at) // ~3:44 PM Chicago
        assertEquals("Fri afternoon", formatRunOut(at, now, chicago, Locale.US))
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
    fun `small hours count as the previous day night`() {
        val now = Instant.parse("2026-12-02T23:27:21Z") // Wed 5:27 PM Chicago
        val friLate = Instant.parse("2026-12-05T05:59:00Z") // Fri 11:59 PM Chicago, Sat in UTC
        val satEarly = Instant.parse("2026-12-05T06:30:00Z") // Sat 12:30 AM Chicago
        val satLast = Instant.parse("2026-12-05T10:59:00Z") // Sat 4:59 AM Chicago
        val satMorning = Instant.parse("2026-12-05T11:00:00Z") // Sat 5:00 AM Chicago
        assertEquals("Fri", formatLimitDay(friLate, chicago, Locale.US))
        assertEquals("Fri night", formatRunOut(friLate, now, chicago, Locale.US))
        assertEquals("Fri", formatLimitDay(satEarly, chicago, Locale.US))
        assertEquals("Fri night", formatRunOut(satEarly, now, chicago, Locale.US))
        assertEquals("Fri night", formatRunOut(satLast, now, chicago, Locale.US))
        assertEquals("Sat", formatLimitDay(satMorning, chicago, Locale.US))
        assertEquals("Sat morning", formatRunOut(satMorning, now, chicago, Locale.US))
    }

    @Test
    fun `tonight and tomorrow use the same 5 AM boundary for now`() {
        val at = Instant.parse("2026-12-03T06:30:00Z") // Thu 12:30 AM Chicago -> Wed night
        // Wed 11:59 PM Chicago (already Thu in UTC): still tonight.
        assertEquals("tonight", formatRunOut(at, Instant.parse("2026-12-03T05:59:00Z"), chicago, Locale.US))
        // Thu 12:01 AM Chicago: also still tonight (both before 5 AM).
        assertEquals("tonight", formatRunOut(at, Instant.parse("2026-12-03T06:01:00Z"), chicago, Locale.US))
        // Wed 5:27 PM: 1:30 AM Thu is tonight, not tomorrow.
        assertEquals("tonight", formatRunOut(Instant.parse("2026-12-03T07:30:00Z"), Instant.parse("2026-12-02T23:27:21Z"), chicago, Locale.US))
        // Wed 5:27 PM: Thu 9 AM is tomorrow morning.
        assertEquals("tomorrow morning", formatRunOut(Instant.parse("2026-12-03T15:00:00Z"), Instant.parse("2026-12-02T23:27:21Z"), chicago, Locale.US))
    }
}
