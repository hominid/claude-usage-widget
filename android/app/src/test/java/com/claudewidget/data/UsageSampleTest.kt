package com.claudewidget.data

import com.claudewidget.ui.formatExtraUsage
import com.claudewidget.ui.formatMoney
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Locale

/** Parses the real usage response captured on 2026-12-02 (no IDs or credentials). */
class UsageSampleTest {

    private val sample: UsageSnapshot by lazy {
        val text = javaClass.classLoader!!.getResource("usage-sample-2026-12-02.json")!!.readText()
        UsageParser.parse(text)
    }

    @Test
    fun `session and week`() {
        assertEquals(90.0, sample.session!!.utilization, 0.001)
        assertEquals(24.0, sample.week!!.utilization, 0.001)
        assertEquals(23.6, sample.week!!.exact, 0.001)
    }

    @Test
    fun `no extra weekly bars from null or codename keys`() {
        // seven_day_* are all null; maple_sundial has a utilization but isn't seven_day_*.
        assertEquals(listOf("seven_day"), sample.weekly.map { it.key })
    }

    @Test
    fun `breakdown rows`() {
        assertEquals(listOf("Claude Code", "Chats", "Cowork", "Other"), sample.products.map { it.displayName })
        assertEquals(listOf(9, 0, 15, 0), sample.products.map { it.limitPercent })
        assertEquals(listOf("Claude Code", "Cowork"), sample.activeProducts.map { it.displayName })
    }

    @Test
    fun `spend disabled at zero and extra usage off`() {
        val spend = sample.spend!!
        assertFalse(spend.enabled)
        assertEquals("$0.00", formatMoney(spend.used!!, Locale.US))
        assertEquals("Extra usage off", formatExtraUsage(spend, sample.extra, Locale.US))
    }
}
