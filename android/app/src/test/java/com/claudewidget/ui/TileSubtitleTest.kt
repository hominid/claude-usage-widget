package com.claudewidget.ui

import com.claudewidget.data.Quota
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Locale

class TileSubtitleTest {

    private val now = Instant.parse("2026-12-02T18:00:00Z")

    private fun session(util: Double, left: Duration?, precise: Double? = null) =
        Quota("five_hour", "Session", util, left?.let { now.plus(it) }, Duration.ofHours(5), precise)

    @Test
    fun `percent and time left match the widget helpers`() {
        val s = session(15.0, Duration.ofMinutes(4 * 60 + 2))
        assertEquals("15% · 4h 2m", formatTileSubtitle(true, s, now))
        // Same pieces the widgets use.
        assertEquals("${s.percent}% · ${formatDuration(s.timeLeft(now))}", formatTileSubtitle(true, s, now))
    }

    @Test
    fun `under an hour shows minutes only`() {
        assertEquals("82% · 45m", formatTileSubtitle(true, session(82.4, Duration.ofMinutes(45)), now))
    }

    @Test
    fun `signed out or no data asks to sign in`() {
        assertEquals("Tap to sign in", formatTileSubtitle(false, session(15.0, Duration.ofHours(2)), now))
        assertEquals("Tap to sign in", formatTileSubtitle(true, null, now))
    }

    @Test
    fun `session percent has one decimal when the API sends utilization_precise`() {
        val s = session(24.0, Duration.ofHours(2), precise = 23.6)
        assertEquals("23.6%", formatSessionPercent(s, Locale.US))
        assertEquals("23.6% · 2h 0m", formatTileSubtitle(true, s, now, locale = Locale.US))
        // A precise whole value still shows its decimal.
        assertEquals("40.0%", formatSessionPercent(session(40.0, null, precise = 40.0), Locale.US))
    }

    @Test
    fun `session percent stays whole without utilization_precise`() {
        val s = session(24.0, Duration.ofHours(2))
        assertEquals("24%", formatSessionPercent(s, Locale.US))
        assertEquals("24% · 2h 0m", formatTileSubtitle(true, s, now, locale = Locale.US))
    }

    @Test
    fun `session percent at 100`() {
        assertEquals("100.0%", formatSessionPercent(session(100.0, null, precise = 100.0), Locale.US))
        assertEquals("100.0%", formatSessionPercent(session(100.0, null, precise = 100.4), Locale.US))
        assertEquals("100%", formatSessionPercent(session(100.0, null), Locale.US))
    }

    @Test
    fun `weekly tile percent stays whole`() {
        val w = Quota("seven_day", "Week", 24.0, now.plus(Duration.ofHours(30)), Duration.ofDays(7), 23.6)
        assertEquals("Week 24% · 1d 6h", formatTileSubtitle(true, w, now, weekly = true, locale = Locale.US))
    }
}
