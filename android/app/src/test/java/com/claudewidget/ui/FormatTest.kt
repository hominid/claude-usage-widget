package com.claudewidget.ui

import org.junit.Assert.assertEquals
import com.claudewidget.data.Money
import com.claudewidget.data.ProductUsage
import com.claudewidget.data.Spend
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale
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

    @Test
    fun `money uses amount_minor and exponent with locale currency format`() {
        assertEquals("$0.00", formatMoney(Money(0L, "USD", 2), Locale.US))
        assertEquals("$12.40", formatMoney(Money(1240L, "USD", 2), Locale.US))
    }

    @Test
    fun `extra usage comes from spend`() {
        assertEquals("Extra usage off", formatExtraUsage(Spend(false, Money(0L, "USD", 2), null), null, Locale.US))
        assertEquals(
            "Extra usage $12.40 of $75.00",
            formatExtraUsage(Spend(true, Money(1240L, "USD", 2), Money(7500L, "USD", 2)), null, Locale.US)
        )
        assertEquals("Extra usage $0.00", formatExtraUsage(Spend(true, Money(0L, "USD", 2), null), null, Locale.US))
        assertNull(formatExtraUsage(null, null, Locale.US))
    }

    @Test
    fun `product line shortens Claude Code and skips zero rows`() {
        val rows = listOf(
            ProductUsage("claude_code", "Claude Code", 36.0, 9.0),
            ProductUsage("chats", "Chats", 0.0, 0.0),
            ProductUsage("cowork", "Cowork", 64.0, 15.0),
            ProductUsage("other", "Other", 0.0, 0.0)
        )
        assertEquals("Code 9% · Cowork 15%", formatProductLine(rows))
        assertNull(formatProductLine(rows.filter { it.limitPercent == 0 }))
        assertNull(formatProductLine(emptyList()))
    }
}
