package com.claudewidget.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class FormatTest {
    @Test
    fun `durations read like a Pixel clock`() {
        assertEquals("2h 10m", formatDuration(Duration.ofMinutes(130)))
        assertEquals("45m", formatDuration(Duration.ofMinutes(45)))
        assertEquals("3d 4h", formatDuration(Duration.ofHours(76)))
        assertEquals("—", formatDuration(null))
    }

    @Test
    fun `pace hours are approximate`() {
        assertEquals("~18h", formatHoursApprox(17.6))
        assertEquals("<1h", formatHoursApprox(0.4))
    }

    @Test
    fun `color levels switch at 75 and 90`() {
        assertEquals(UsageColors.Level.Normal, UsageColors.level(74))
        assertEquals(UsageColors.Level.Warn, UsageColors.level(75))
        assertEquals(UsageColors.Level.Warn, UsageColors.level(89))
        assertEquals(UsageColors.Level.Critical, UsageColors.level(90))
    }
}
