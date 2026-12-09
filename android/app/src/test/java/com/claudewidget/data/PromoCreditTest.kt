package com.claudewidget.data

import com.claudewidget.ui.formatDollars
import com.claudewidget.ui.formatPromoAmount
import com.claudewidget.ui.formatPromoDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * "Covered for you" promotional credits, against the real response captured on
 * 2026-12-09 at 10:27 CST (no IDs or credentials): harbor_lantern is a $100 credit
 * with $6.37 used; maple_sundial is listed but not started.
 */
class PromoCreditTest {

    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    private val json: String by lazy { resource("usage-sample-2026-12-09-promo.json") }
    private val sample: UsageSnapshot by lazy { UsageParser.parse(json) }

    private val chicago = ZoneId.of("America/Chicago")

    /** Replaces exactly one occurrence, so a fixture change can't make a test pass silently. */
    private fun String.swapOnce(old: String, new: String): String {
        assertEquals("occurrences of $old", 1, split(old).size - 1)
        return replace(old, new)
    }

    private val harbor = "\"harbor_lantern\":{\"utilization\":6.373537"
    private val maple = "\"maple_sundial\":{\"utilization\":0.0"

    @Test
    fun `fixture parses like the other real responses`() {
        assertEquals(67, sample.session!!.percent)
        assertEquals(66.8, sample.session!!.exact, 0.001)
        assertEquals(listOf("seven_day"), sample.weekly.map { it.key })
        assertEquals(10.5, sample.week!!.exact, 0.001)
        // weekly_all says is_active false at 10.5%: not a reason to hide or change anything.
        assertTrue(json.contains("\"percent_precise\":10.5}"))
        assertFalse(sample.noSessionLimit)
        assertEquals(PaidMode.Off, sample.paid.mode)
        // spend.balance is null today: no "Credits left" line.
        assertNull(sample.spend!!.balance)
        assertEquals(listOf("Claude Code", "Cowork"), sample.activeProducts.map { it.displayName })
    }

    @Test
    fun `projects credit is shown at 6_37 of 100`() {
        val p = sample.promos.single()
        assertEquals("harbor_lantern", p.key)
        assertEquals("Projects credit", p.label)
        assertEquals("$6.37 of $100", formatPromoAmount(p, Locale.US))
        assertEquals(0.0637f, p.fraction, 0.0001f)
        assertEquals(6, p.percent)
        assertNull(p.endsAt)
        // resets_at 2026-12-15T14:31:50Z, rounded to the minute like every reset time.
        assertEquals(Instant.parse("2026-12-15T14:32:00Z"), p.resetsAt)
        assertEquals("Expires Tue Dec 15, 8:32 AM", formatPromoDates(p, chicago, Locale.US))
        assertEquals("Expires Tue Dec 15, 08:32", formatPromoDates(p, chicago, Locale.US, is24Hour = true))
    }

    @Test
    fun `duet credit is hidden while listed only and not started`() {
        assertTrue(json.contains("\"started\":false"))
        assertTrue(json.contains("\"listed_only\":true"))
        assertTrue(sample.promos.none { it.key == "maple_sundial" })
    }

    @Test
    fun `duet credit shows once started, with its reset and end dates`() {
        val started = UsageParser.parse(json.swapOnce("\"started\":false", "\"started\":true"))
        val duet = started.promos.single { it.key == "maple_sundial" }
        assertEquals(listOf("Projects credit", "Claude Duet credit"), started.promos.map { it.label })
        assertEquals("$0 of $500", formatPromoAmount(duet, Locale.US))
        // resets 2026-12-16T05:00Z = Tue 11 PM in Chicago; ends 2027-01-09T07:59:59Z, rounded to 08:00Z.
        assertEquals("Resets Tue 11 PM · ends Jan 9", formatPromoDates(duet, chicago, Locale.US))
        assertEquals("Resets Tue 23:00 · ends Jan 9", formatPromoDates(duet, chicago, Locale.US, is24Hour = true))
        // Ends at midnight Pacific: still Jan 9 there, not 11:59 PM on Jan 8.
        assertEquals("Resets Tue 9 PM · ends Jan 9", formatPromoDates(duet, ZoneId.of("America/Los_Angeles"), Locale.US))
        // Not listed_only: shown even though not started.
        val listed = UsageParser.parse(json.swapOnce("\"listed_only\":true", "\"listed_only\":false"))
        assertTrue(listed.promos.any { it.key == "maple_sundial" })
    }

    @Test
    fun `card is hidden when both credits are null`() {
        val none = json
            .swapOnce(json.substring(json.indexOf(harbor), json.indexOf("},", json.indexOf(harbor)) + 1), "\"harbor_lantern\":null")
            .let { it.swapOnce(it.substring(it.indexOf(maple), it.indexOf("},", it.indexOf(maple)) + 1), "\"maple_sundial\":null") }
        assertTrue(none.contains("\"harbor_lantern\":null,\"maple_sundial\":null"))
        val s = UsageParser.parse(none)
        assertTrue(s.promos.isEmpty())
        // Everything else unchanged.
        assertEquals(sample.copy(promos = emptyList()), s)
    }

    @Test
    fun `unknown codenames and odd shapes are skipped`() {
        val s = UsageParser.parse(
            """{"five_hour":null,
                "nimbus_quill":{"limit_dollars":50,"used_dollars":1.0,"resets_at":"2026-12-15T00:00:00Z"},
                "harbor_lantern":{"limit_dollars":null,"used_dollars":2.0},
                "maple_sundial":{"limit_dollars":0,"used_dollars":0.0}}"""
        )
        assertTrue(s.promos.isEmpty())
        // used_dollars as a numeric string, no dates.
        val t = UsageParser.parse("""{"harbor_lantern":{"limit_dollars":"25","used_dollars":"12.5"}}""")
        val p = t.promos.single()
        assertEquals("$12.50 of $25", formatPromoAmount(p, Locale.US))
        assertNull(formatPromoDates(p, chicago, Locale.US))
        assertEquals("Ends Jan 9", formatPromoDates(p.copy(endsAt = Instant.parse("2027-01-09T08:00:00Z")), chicago, Locale.US))
    }

    @Test
    fun `dollar amounts drop zero cents`() {
        assertEquals("$100", formatDollars(100.0, Locale.US))
        assertEquals("$6.37", formatDollars(6.373537, Locale.US))
        assertEquals("$93.63", formatDollars(93.626463, Locale.US))
        assertEquals("$0", formatDollars(0.0, Locale.US))
        assertEquals("$0.01", formatDollars(0.005, Locale.US))
    }
}
