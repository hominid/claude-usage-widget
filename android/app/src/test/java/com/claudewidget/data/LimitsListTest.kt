package com.claudewidget.data

import com.claudewidget.ui.UsageColors
import com.claudewidget.ui.formatRingPercent
import com.claudewidget.ui.formatRingTimeLine
import com.claudewidget.ui.formatTileSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Locale

/**
 * The `limits` list: per-model weekly limits (Max), no session limit (Ultra) and odd
 * shapes. The *-synthetic.json fixtures are edits of the real 2026-12-02 response;
 * each one's _comment says how it was made.
 */
class LimitsListTest {

    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private fun parse(name: String) = UsageParser.parse(resource(name))

    private val dec2Json by lazy { resource("usage-sample-2026-12-02.json") }
    private val dec2 by lazy { UsageParser.parse(dec2Json) }

    private val weekReset = Instant.parse("2026-12-09T05:00:00Z")
    private val now = Instant.parse("2026-12-02T21:00:00Z")

    /** Replaces exactly one occurrence, so a fixture change can't make a test pass silently. */
    private fun String.swapOnce(old: String, new: String): String {
        assertEquals("occurrences of $old", 1, split(old).size - 1)
        return replace(old, new)
    }

    /** The same response with the limits list nulled out: what v2.9 parsed. */
    private fun withoutLimits(json: String): String =
        json.replace(Regex("\"limits\":\\[.*?\\],\"spend\""), "\"limits\":null,\"spend\"")
            .also { assertTrue(it.contains("\"limits\":null")) }

    // ─── Pro: unchanged ─────────────────────────────────────────────

    @Test
    fun `real fixtures parse the same with or without the limits list`() {
        assertEquals(UsageParser.parse(withoutLimits(dec2Json)), dec2)
        val paid = resource("usage-sample-2026-12-07-paid.json")
        assertEquals(UsageParser.parse(withoutLimits(paid)), UsageParser.parse(paid))
        assertEquals(listOf("seven_day"), dec2.weekly.map { it.key })
        assertTrue(dec2.scoped.isEmpty())
        assertFalse(dec2.weekIsPrimary)
        assertSame(dec2.session, dec2.primary)
    }

    // ─── (a) Max with a Fable limit at 42% ──────────────────────────

    @Test
    fun `max fable at 42 adds a scoped row and nothing else changes`() {
        val s = parse("usage-sample-2026-12-02-fable-42-synthetic.json")
        assertEquals(listOf("seven_day", "seven_day_fable"), s.weekly.map { it.key })
        assertEquals(listOf("All models", "Fable only"), s.weekly.map { it.label })
        val fable = s.scoped.single()
        assertEquals(42, fable.percent)
        assertEquals(42.0, fable.exact, 0.001)
        assertEquals(weekReset, fable.resetsAt)
        assertEquals(Duration.ofDays(7), fable.period)
        assertEquals(UsageColors.Level.Normal, UsageColors.level(fable.percent))
        assertNull(s.scopedAlertPercent)
        // Session, week (precise 23.6 from the top level) and paid mode as in the real response.
        assertEquals(dec2.session, s.session)
        assertEquals(dec2.week, s.week)
        assertEquals(23.6, s.week!!.exact, 0.001)
        assertEquals(PaidMode.Off, s.paid.mode)
        assertSame(s.session, s.primary)
    }

    // ─── (b) Max with Fable used up ─────────────────────────────────

    @Test
    fun `max fable at 100 is a red row but never drives the ring or paid mode`() {
        val s = parse("usage-sample-2026-12-02-fable-100-synthetic.json")
        val fable = s.scoped.single()
        assertEquals("Fable only", fable.label)
        assertEquals(100, fable.percent)
        assertEquals(UsageColors.Level.Critical, UsageColors.level(fable.percent))
        assertEquals(100, s.scopedAlertPercent)
        // The session ring keeps its own value and colour.
        assertSame(s.session, s.primary)
        assertEquals(90, s.primary!!.percent)
        assertEquals(dec2.session, s.session)
        assertEquals(PaidMode.Off, s.paid.mode)
        assertFalse(s.paid.active)
    }

    @Test
    fun `fable at 100 with credits on is still not paid`() {
        val json = resource("usage-sample-2026-12-02-fable-100-synthetic.json")
            .swapOnce("\"enabled\":false", "\"enabled\":true")
        val s = UsageParser.parse(json)
        assertTrue(s.spend!!.enabled)
        assertEquals(PaidMode.Off, s.paid.mode)
    }

    @Test
    fun `planner keeps all models and the most constrained scoped row`() {
        val week = Quota("seven_day", "All models", 30.0, weekReset, Duration.ofDays(7))
        fun scoped(name: String, pct: Double) =
            Quota("seven_day_$name", "$name only", pct, weekReset, Duration.ofDays(7), scoped = true)
        val rows = listOf(week, scoped("a", 10.0), scoped("b", 80.0), scoped("c", 40.0))
        assertEquals(rows, plannerRows(rows, 4))
        assertEquals(listOf("seven_day", "seven_day_b"), plannerRows(rows, 2).map { it.key })
        // Original order kept: c comes after b.
        assertEquals(listOf("seven_day", "seven_day_b", "seven_day_c"), plannerRows(rows, 3).map { it.key })
        assertEquals(listOf("seven_day"), plannerRows(rows, 1).map { it.key })
        // The real Fable fixture at 2 rows keeps both.
        val s = parse("usage-sample-2026-12-02-fable-100-synthetic.json")
        assertEquals(s.weekly, plannerRows(s.weekly, 2))
    }

    // ─── (c) Ultra: no session limit ────────────────────────────────

    @Test
    fun `ultra uses the week as the primary ring`() {
        val s = parse("usage-sample-ultra-synthetic.json")
        assertNull(s.session)
        assertTrue(s.weekIsPrimary)
        assertSame(s.week, s.primary)
        val p = s.primary!!
        assertEquals(24, p.percent)
        assertEquals(Duration.ofDays(7), p.period)
        // Elapsed in weekly terms: 152 h of 168 h left.
        assertEquals(16f / 168f, p.elapsedFraction(now)!!, 0.001f)
        assertEquals("Week 6d 8h", formatRingTimeLine(p, now, week = true))
        assertEquals("Week 24% · 6d 8h", formatTileSubtitle(true, p, now, s.paid, Locale.US, weekly = true))
        assertEquals(PaidMode.Off, s.paid.mode)
    }

    // ─── Ultra rule: only a present limits list without a session entry ──

    private val ultraJson by lazy { resource("usage-sample-ultra-synthetic.json") }
    private val ultraLimits = Regex("\"limits\":\\[.*?\\],\"spend\"")

    @Test
    fun `limits present without a session entry is Ultra`() {
        val s = UsageParser.parse(ultraJson)
        assertTrue(ultraJson.contains("\"five_hour\":null"))
        assertTrue(s.noSessionLimit)
        assertTrue(s.weekIsPrimary)
        assertSame(s.week, s.primary)
    }

    @Test
    fun `limits absent and five_hour null is an unknown session, not Ultra`() {
        val nulled = ultraJson.replace(ultraLimits, "\"limits\":null,\"spend\"")
            .also { assertTrue(it.contains("\"limits\":null")) }
        val removed = ultraJson.replace(ultraLimits, "\"spend\"")
            .also { assertFalse(it.contains("\"limits\"")) }
        // An empty list says nothing either (it already fell back to the top-level fields).
        val empty = ultraJson.replace(ultraLimits, "\"limits\":[],\"spend\"")
        for (json in listOf(nulled, removed, empty)) {
            val s = UsageParser.parse(json)
            assertNull(s.session)
            assertFalse(s.noSessionLimit)
            assertFalse(s.weekIsPrimary)
            // Normal layout: no week in the ring, the session shows as unknown.
            assertNull(s.primary)
            assertEquals(24, s.week!!.percent)
            assertEquals("—", formatRingPercent(s.primary, s.paid))
            assertEquals("Session", formatRingTimeLine(s.primary, now))
            assertEquals("Session —", formatTileSubtitle(true, s.primary, now, s.paid, Locale.US, hasData = true))
            // Still asks to sign in without data.
            assertEquals("Tap to sign in", formatTileSubtitle(true, null, now, s.paid, Locale.US))
        }
    }

    @Test
    fun `limits present with a session entry is the normal layout`() {
        assertFalse(dec2.noSessionLimit)
        assertFalse(dec2.weekIsPrimary)
        assertSame(dec2.session, dec2.primary)
        assertEquals("90%", formatRingPercent(dec2.primary, dec2.paid))
        // A session entry whose percent didn't parse still rules out Ultra.
        val s = UsageParser.parse(
            """{"five_hour":null,"seven_day":{"utilization":20.0,"resets_at":"2026-12-09T05:00:00+00:00"},
                "limits":[{"kind":"session","group":"session","percent":null,"scope":null},
                          {"kind":"weekly_all","group":"weekly","percent":20,"resets_at":"2026-12-09T05:00:00+00:00","scope":null}]}"""
        )
        assertNull(s.session)
        assertFalse(s.noSessionLimit)
        assertNull(s.primary)
        // A top-level five_hour with a list that omits the session: the session is shown.
        val t = UsageParser.parse(
            ultraJson.replace("\"five_hour\":null", "\"five_hour\":{\"utilization\":30.0,\"resets_at\":\"2026-12-02T22:30:00+00:00\"}")
        )
        assertEquals(30, t.session!!.percent)
        assertFalse(t.weekIsPrimary)
        assertSame(t.session, t.primary)
    }

    @Test
    fun `session rings keep their old lines`() {
        val q = dec2.session!!
        val at = Instant.parse("2026-12-02T20:00:00Z")
        assertEquals("2h 30m", formatRingTimeLine(q, at, week = false))
        // The session has utilization_precise, so the tile shows one decimal.
        assertEquals("90.0% · 2h 30m", formatTileSubtitle(true, q, at, locale = java.util.Locale.US))
    }

    // ─── (d) Odd shapes ─────────────────────────────────────────────

    @Test
    fun `odd shapes are tolerated`() {
        val s = parse("usage-sample-odd-limits-synthetic.json")
        assertEquals(
            listOf("All models", "Fable only", "Claude Code only", "Daily burst", "Cowork"),
            s.weekly.map { it.label }
        )
        assertEquals(dec2.session, s.session)
        assertEquals(dec2.week, s.week)

        val (fable, code, daily, cowork) = s.scoped
        // percent "11" and resets_at as epoch seconds.
        assertEquals(11.0, fable.utilization, 0.001)
        assertEquals(weekReset, fable.resetsAt)
        // resets_at null: shown at 0%, no tick.
        assertEquals(0, code.percent)
        assertNull(code.resetsAt)
        assertNull(code.elapsedFraction(now))
        // scope null, unknown kind: label from the kind, period from group "daily".
        assertEquals("limit_daily_burst", daily.key)
        assertEquals(Duration.ofDays(1), daily.period)
        assertEquals(5.5, daily.exact, 0.001)
        // Unknown group: no elapsed marker even with a reset time.
        assertNull(cowork.period)
        assertNull(cowork.elapsedFraction(now))
        assertEquals(Instant.parse("2026-12-31T00:00:00Z"), cowork.resetsAt)

        assertTrue(s.scoped.all { it.scoped })
        assertNull(s.scopedAlertPercent)
        assertEquals(PaidMode.Off, s.paid.mode)
    }

    @Test
    fun `empty or useless limits fall back to the top-level fields`() {
        val base = UsageParser.parse(withoutLimits(dec2Json))
        val empty = dec2Json.replace(Regex("\"limits\":\\[.*?\\],\"spend\""), "\"limits\":[],\"spend\"")
        assertEquals(base, UsageParser.parse(empty))
        val junk = dec2Json.replace(Regex("\"limits\":\\[.*?\\],\"spend\""), "\"limits\":[1,null,{\"percent\":5}],\"spend\"")
        assertEquals(base, UsageParser.parse(junk))
    }

    @Test
    fun `limits alone are enough when the top-level fields are missing`() {
        val s = UsageParser.parse(
            """{"limits":[
                {"kind":"session","group":"session","percent":"37","percent_precise":36.6,"resets_at":"2026-12-02T22:30:00+00:00","scope":null},
                {"kind":"weekly_all","group":"weekly","percent":12,"resets_at":"2026-12-09T05:00:00+00:00","scope":null}
            ]}"""
        )
        assertEquals(37, s.session!!.percent)
        assertEquals(36.6, s.session!!.exact, 0.001)
        assertEquals(Duration.ofHours(5), s.session!!.period)
        assertEquals(12, s.week!!.percent)
        assertFalse(s.weekIsPrimary)
    }

    @Test
    fun `a top-level field merges with the scoped entry of the same model`() {
        val s = UsageParser.parse(
            """{"five_hour":{"utilization":10.0,"resets_at":"2026-12-02T22:30:00+00:00"},
                "seven_day":{"utilization":20.0,"resets_at":"2026-12-09T05:00:00+00:00"},
                "seven_day_opus":{"utilization":43.0,"utilization_precise":42.7,"resets_at":"2026-12-09T05:00:00+00:00"},
                "seven_day_sonnet":{"utilization":5.0,"resets_at":"2026-12-09T05:00:00+00:00"},
                "limits":[
                  {"kind":"weekly_all","group":"weekly","percent":20,"resets_at":"2026-12-09T05:00:00+00:00","scope":null},
                  {"kind":"weekly_scoped","group":"weekly","percent":43,"resets_at":"2026-12-09T05:00:00+00:00",
                   "scope":{"model":{"id":null,"display_name":"Opus"},"surface":null}}
                ]}"""
        )
        assertEquals(listOf("All models", "Opus only", "Sonnet"), s.weekly.map { it.label })
        assertEquals(42.7, s.weekly[1].exact, 0.001)
        assertTrue(s.weekly.drop(1).all { it.scoped })
    }
}
