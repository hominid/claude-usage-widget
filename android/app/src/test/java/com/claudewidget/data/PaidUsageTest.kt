package com.claudewidget.data

import com.claudewidget.ui.formatCreditsLeft
import com.claudewidget.ui.formatMoney
import com.claudewidget.ui.formatMoneyShort
import com.claudewidget.ui.formatPaidHeadline
import com.claudewidget.ui.formatPaidRingLine
import com.claudewidget.ui.formatRemaining
import com.claudewidget.ui.formatResetClock
import com.claudewidget.ui.formatSpendLine
import com.claudewidget.ui.formatTileSubtitle
import com.claudewidget.ui.paidLevelPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Paid mode against the real response captured on 2026-12-07 at 15:39 CST, while
 * usage credits were paying for a session at 100% (no IDs or credentials).
 */
class PaidUsageTest {

    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    private val paidJson: String by lazy { resource("usage-sample-2026-12-07-paid.json") }
    private val sample: UsageSnapshot by lazy { UsageParser.parse(paidJson) }

    private val chicago = ZoneId.of("America/Chicago")
    private val capturedAt = Instant.parse("2026-12-07T21:39:00Z")

    /** Replaces exactly one occurrence, so a fixture change can't make a test pass silently. */
    private fun String.swapOnce(old: String, new: String): String {
        assertEquals("occurrences of $old", 1, split(old).size - 1)
        return replace(old, new)
    }

    @Test
    fun `paid fixture parses`() {
        assertEquals(100.0, sample.session!!.utilization, 0.001)
        assertEquals(62.0, sample.week!!.utilization, 0.001)
        assertTrue(sample.spend!!.enabled)
        assertTrue(sample.extra!!.isEnabled)
        assertFalse(sample.extra!!.spendLimitReached)
    }

    @Test
    fun `session at 100 with credits on is paid until the session reset`() {
        val paid = sample.paid
        assertEquals(PaidMode.Paid, paid.mode)
        assertTrue(paid.active)
        assertEquals(Instant.parse("2026-12-07T22:30:00Z"), paid.planResetsAt)
        assertEquals(2.4, paid.percent!!, 0.001)
        assertEquals(2, paidLevelPercent(paid))
    }

    @Test
    fun `spend formats as dollars`() {
        val paid = sample.paid
        assertEquals("$1.80", formatMoney(paid.used!!, Locale.US))
        assertEquals("$75.00", formatMoney(paid.limit!!, Locale.US))
        assertEquals("$1.80 of $75.00", formatSpendLine(paid, Locale.US))
        assertEquals("$75", formatMoneyShort(paid.limit!!, Locale.US))
        assertEquals("$1.80", formatMoneyShort(paid.used!!, Locale.US))
        assertEquals("$1.80", formatPaidRingLine(paid, Locale.US))
    }

    @Test
    fun `null locked_reason is harmless`() {
        // five_hour, seven_day and maple_sundial all send locked_reason null while credits pay.
        assertEquals(3, paidJson.split("\"locked_reason\":null").size - 1)
        assertEquals(PaidMode.Paid, sample.paid.mode)
        // A non-null value on five_hour (the first one) doesn't change the result either.
        val locked = UsageParser.parse(
            paidJson.replaceFirst("\"locked_reason\":null", "\"locked_reason\":\"session_limit\"")
        )
        assertEquals(PaidMode.Paid, locked.paid.mode)
    }

    @Test
    fun `tile subtitle in paid mode`() {
        assertEquals("100% · $1.80 paid", formatTileSubtitle(true, sample.session, capturedAt, sample.paid, Locale.US))
    }

    @Test
    fun `spend_limit_reached is capped`() {
        val capped = UsageParser.parse(
            paidJson.swapOnce("\"spend_limit_reached\":false", "\"spend_limit_reached\":true")
        )
        assertEquals(PaidMode.Capped, capped.paid.mode)
        assertTrue(capped.paid.active)
        assertEquals("Cap hit", formatPaidRingLine(capped.paid, Locale.US))
        assertEquals("Cap hit", formatTileSubtitle(true, capped.session, capturedAt, capped.paid, Locale.US))
    }

    @Test
    fun `credits off at 100 percent is not paid`() {
        val off = UsageParser.parse(paidJson.swapOnce("\"enabled\":true", "\"enabled\":false"))
        assertEquals(PaidMode.Off, off.paid.mode)
        assertNull(formatPaidRingLine(off.paid, Locale.US))
    }

    @Test
    fun `weekly limit at 100 is paid until the weekly reset`() {
        val json = paidJson
            .swapOnce(
                "\"five_hour\":{\"utilization\":100.0,\"utilization_precise\":100.0",
                "\"five_hour\":{\"utilization\":40.0,\"utilization_precise\":40.0"
            )
            .swapOnce(
                "\"seven_day\":{\"utilization\":62.0,\"utilization_precise\":62.0",
                "\"seven_day\":{\"utilization\":100.0,\"utilization_precise\":100.0"
            )
        val s = UsageParser.parse(json)
        assertEquals(PaidMode.Paid, s.paid.mode)
        assertEquals(Instant.parse("2026-12-09T05:00:00Z"), s.paid.planResetsAt)
    }

    @Test
    fun `plan reset clock shows the day only when it isn't today`() {
        assertEquals("4:30 PM", formatResetClock(sample.paid.planResetsAt!!, capturedAt, chicago, Locale.US))
        assertEquals("16:30", formatResetClock(sample.paid.planResetsAt!!, capturedAt, chicago, Locale.US, is24Hour = true))
        // 2026-12-09T05:00Z is Tuesday Dec 8, 11 PM in Chicago.
        assertEquals("Tue 11 PM", formatResetClock(sample.week!!.resetsAt!!, capturedAt, chicago, Locale.US))
    }

    // ─── Credit balance (spend.balance) ─────────────────────────────

    @Test
    fun `balance in the used shape shows credits left`() {
        assertNull(sample.spend!!.balance)
        assertNull(formatCreditsLeft(sample.paid, Locale.US))
        val s = UsageParser.parse(
            paidJson.swapOnce("\"balance\":null", "\"balance\":{\"amount_minor\":1240,\"currency\":\"USD\",\"exponent\":2}")
        )
        assertEquals(Money(1240L, "USD", 2), s.spend!!.balance)
        assertEquals(Money(1240L, "USD", 2), s.paid.balance)
        assertEquals("Credits left $12.40", formatCreditsLeft(s.paid, Locale.US))
        // Everything else is as before.
        assertEquals(sample.paid.copy(balance = Money(1240L, "USD", 2)), s.paid)
    }

    @Test
    fun `balance in any other shape is skipped`() {
        for (odd in listOf(
            "12.4",
            "\"12.40\"",
            "{\"amount_minor\":1240,\"currency\":\"USD\"}",
            "{\"amount_minor\":1240,\"exponent\":2}",
            "{\"amount_minor\":\"1240\",\"currency\":\"USD\",\"exponent\":2}",
            "{\"amount_minor\":12.4,\"currency\":\"USD\",\"exponent\":2}",
            "{\"money\":{\"amount_minor\":1240,\"currency\":\"USD\",\"exponent\":2}}",
            "[1240]"
        )) {
            val s = UsageParser.parse(paidJson.swapOnce("\"balance\":null", "\"balance\":$odd"))
            assertNull(odd, s.spend!!.balance)
            assertNull(odd, formatCreditsLeft(s.paid, Locale.US))
            // The rest of spend still parses.
            assertEquals(PaidMode.Paid, s.paid.mode)
        }
    }

    // ─── Paid headline: time left to the plan reset ────────────────

    @Test
    fun `remaining time under an hour in minutes, otherwise hours and minutes`() {
        assertEquals("59 min remaining", formatRemaining(Duration.ofMinutes(59)))
        assertEquals("59 min remaining", formatRemaining(Duration.ofSeconds(59 * 60 + 59)))
        assertEquals("1h 0m remaining", formatRemaining(Duration.ofMinutes(60)))
        assertEquals("1h 5m remaining", formatRemaining(Duration.ofMinutes(65)))
        assertEquals("4h 30m remaining", formatRemaining(Duration.ofMinutes(270)))
        assertEquals("0 min remaining", formatRemaining(Duration.ofMinutes(-3)))
    }

    @Test
    fun `paid headline adds the time remaining`() {
        // Captured 3:39 PM, plan resets 4:30 PM.
        assertEquals(
            "Using paid credits until 4:30 PM, 51 min remaining",
            formatPaidHeadline(sample.paid, capturedAt, chicago, Locale.US)
        )
        // Recomputed from the refresh time: an hour earlier it's over an hour.
        assertEquals(
            "Using paid credits until 4:30 PM, 1h 51m remaining",
            formatPaidHeadline(sample.paid, capturedAt.minus(Duration.ofHours(1)), chicago, Locale.US)
        )
        assertEquals(
            "Using paid credits until 16:30, 51 min remaining",
            formatPaidHeadline(sample.paid, capturedAt, chicago, Locale.US, is24Hour = true)
        )
        assertEquals("Using paid credits", formatPaidHeadline(sample.paid.copy(planResetsAt = null), capturedAt, chicago, Locale.US))
        assertNull(formatPaidHeadline(PaidUsage.OFF, capturedAt, chicago, Locale.US))
    }

    @Test
    fun `earlier fixtures are not paid`() {
        val dec2 = resource("usage-sample-2026-12-02.json")
        assertEquals(PaidMode.Off, UsageParser.parse(dec2).paid.mode)
        // Dec 2 with the session pushed to 100%: credits are off there, so still not paid.
        val dec2Full = dec2.swapOnce(
            "\"five_hour\":{\"utilization\":90.0,\"utilization_precise\":90.0",
            "\"five_hour\":{\"utilization\":100.0,\"utilization_precise\":100.0"
        )
        assertEquals(PaidMode.Off, UsageParser.parse(dec2Full).paid.mode)
        // The inline shapes from UsageDataTest.
        val extraOn = """{"five_hour":{"utilization":42.5,"resets_at":"2026-03-23T13:00:00.886839+00:00"},
            "seven_day":{"utilization":78.0,"resets_at":"2026-03-30T00:00:00.000000+00:00"},
            "extra_usage":{"is_enabled":true,"used_credits":120.5,"monthly_limit":500}}"""
        assertEquals(PaidMode.Off, UsageParser.parse(extraOn).paid.mode)
        val oldShape = """{"five_hour":{"utilization":5.0,"resets_at":null},"seven_day":{"utilization":9.0,"resets_at":null}}"""
        assertEquals(PaidMode.Off, UsageParser.parse(oldShape).paid.mode)
    }
}
