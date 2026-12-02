package com.claudewidget.ui

import com.claudewidget.data.Quota
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class TileSubtitleTest {

    private val now = Instant.parse("2026-12-02T18:00:00Z")

    private fun session(util: Double, left: Duration?) =
        Quota("five_hour", "Session", util, left?.let { now.plus(it) }, Duration.ofHours(5))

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
}
