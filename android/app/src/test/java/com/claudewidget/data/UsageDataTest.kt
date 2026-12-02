package com.claudewidget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class UsageDataTest {

    private val sampleJson = """
        {
            "five_hour": { "utilization": 42.5, "resets_at": "2026-03-23T13:00:00.886839+00:00" },
            "seven_day": { "utilization": 78.0, "resets_at": "2026-03-30T00:00:00.000000+00:00" },
            "seven_day_opus": { "utilization": 12.0, "resets_at": null },
            "seven_day_sonnet": { "utilization": 30.0, "resets_at": "2026-03-30T00:00:00+00:00" },
            "seven_day_oauth_apps": null,
            "iguana_necktie": null,
            "extra_usage": { "is_enabled": true, "used_credits": 120.5, "monthly_limit": 500 }
        }
    """.trimIndent()

    @Test
    fun `parses known and dynamic quotas and ignores nulls`() {
        val s = UsageParser.parse(sampleJson)
        assertEquals(42.5, s.session!!.utilization, 0.001)
        assertEquals(listOf("seven_day", "seven_day_opus", "seven_day_sonnet"), s.weekly.map { it.key })
        assertEquals(listOf("All models", "Opus", "Sonnet"), s.weekly.map { it.label })
        assertNull(s.weekly[1].resetsAt)
        assertEquals(true, s.extra!!.isEnabled)
        assertEquals(500.0, s.extra!!.monthlyLimit!!, 0.001)
    }

    @Test
    fun `old cached shape still parses`() {
        val s = UsageParser.parse("""{"five_hour":{"utilization":5.0,"resets_at":null},"seven_day":{"utilization":9.0,"resets_at":null}}""")
        assertNotNull(s.session)
        assertEquals(1, s.weekly.size)
        assertNull(s.extra)
    }

    @Test
    fun `unknown suffix label is humanised`() {
        assertEquals("Oauth thing", UsageParser.labelFor("seven_day_oauth_thing"))
        assertEquals("OAuth apps", UsageParser.labelFor("seven_day_oauth_apps"))
    }

    private fun week(util: Double, hoursLeft: Long, now: Instant) =
        Quota("seven_day", "All models", util, now.plus(Duration.ofHours(hoursLeft)), Duration.ofDays(7))

    @Test
    fun `elapsed fraction uses period`() {
        val now = Instant.parse("2026-03-25T00:00:00Z")
        val q = week(10.0, 84, now) // half the week left
        assertEquals(0.5f, q.elapsedFraction(now)!!, 0.001f)
        assertNull(q.copy(resetsAt = null).elapsedFraction(now))
    }

    @Test
    fun `alert when limit is within 24h and before reset`() {
        val now = Instant.parse("2026-03-25T00:00:00Z")
        // 84h elapsed, 80% used -> rate 0.952%/h -> 21h to limit, 84h to reset
        val pace = computePace(week(80.0, 84, now), now)
        assertTrue(pace.alert)
        assertEquals(21.0, pace.hoursToLimit!!, 0.01)
        assertNotNull(pace.limitAt)
    }

    @Test
    fun `no alert when on pace or too early`() {
        val now = Instant.parse("2026-03-25T00:00:00Z")
        assertFalse(computePace(week(30.0, 84, now), now).alert)
        assertNull(computePace(week(30.0, 84, now), now).limitAt)
        // only ~3% of the week elapsed -> no projection
        assertNull(computePace(week(20.0, 163, now), now).hoursToLimit)
    }
}
