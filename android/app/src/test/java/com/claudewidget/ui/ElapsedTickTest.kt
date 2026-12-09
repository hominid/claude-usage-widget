package com.claudewidget.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** The radial elapsed tick on the rings: where it points, how far it reaches, and that it fits. */
class ElapsedTickTest {

    private val eps = 0.001f

    // A 200 px bitmap with the 4×2's stroke ratio, laid out like drawRing does it.
    private val size = 200f
    private val stroke = size * 0.095f
    private val cx = size / 2f
    private val cy = size / 2f
    private val r = size / 2f - RingTick.inset(stroke)

    private fun dist(x: Float, y: Float) = hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()

    @Test
    fun `at the start the tick is vertical at 12 o'clock`() {
        val t = RingTick.geometry(cx, cy, r, stroke, 0f).tick
        assertEquals(cx, t.x0, eps)
        assertEquals(cx, t.x1, eps)
        assertTrue("inner end is below the outer end", t.y0 > t.y1)
        assertTrue(t.y1 < cy - r)
    }

    @Test
    fun `a quarter of the window points to 3 o'clock, half to 6 o'clock`() {
        val q = RingTick.geometry(cx, cy, r, stroke, 0.25f).tick
        assertEquals(cy, q.y0, eps)
        assertEquals(cy, q.y1, eps)
        assertTrue(q.x1 > cx + r)
        val h = RingTick.geometry(cx, cy, r, stroke, 0.5f).tick
        assertEquals(cx, h.x0, eps)
        assertTrue(h.y1 > cy + r)
    }

    @Test
    fun `the tick crosses the track and overshoots both edges`() {
        val t = RingTick.geometry(cx, cy, r, stroke, 0.37f).tick
        val inner = dist(t.x0, t.y0)
        val outer = dist(t.x1, t.y1)
        val overshoot = stroke * RingTick.OVERSHOOT
        assertEquals(r - stroke / 2f - overshoot, inner, 0.01f)
        assertEquals(r + stroke / 2f + overshoot, outer, 0.01f)
        assertTrue(overshoot > 0f)
        assertEquals(stroke * RingTick.WIDTH, t.width, eps)
    }

    @Test
    fun `the halo is wider and longer than the tick on every side`() {
        val g = RingTick.geometry(cx, cy, r, stroke, 0.6f)
        val halo = stroke * RingTick.HALO
        assertEquals(g.tick.width + 2 * halo, g.halo.width, eps)
        assertEquals(dist(g.tick.x0, g.tick.y0) - halo, dist(g.halo.x0, g.halo.y0), 0.01f)
        assertEquals(dist(g.tick.x1, g.tick.y1) + halo, dist(g.halo.x1, g.halo.y1), 0.01f)
    }

    @Test
    fun `elapsed outside 0 to 1 is clamped`() {
        assertEquals(RingTick.geometry(cx, cy, r, stroke, 0f), RingTick.geometry(cx, cy, r, stroke, -0.3f))
        assertEquals(RingTick.geometry(cx, cy, r, stroke, 1f), RingTick.geometry(cx, cy, r, stroke, 1.7f))
    }

    @Test
    fun `tick and halo fit inside the unchanged ring inset`() {
        // Old dot inset: max(stroke/2, 0.62·stroke + 0.2·stroke) + 1 px. Ring sizes must not change.
        for (s in listOf(8f, 18.7f, 20.9f, 40f)) {
            assertEquals(maxOf(s / 2f, s * 0.62f + s * 0.2f) + 1f, RingTick.inset(s), 0.001f)
            // Defaults (1×1, 4×2, app) and the 2×2's thinner tick.
            assertTrue(RingTick.reach(s) <= RingTick.inset(s))
            assertTrue(RingTick.reach(s, haloRatio = 0.07f) <= RingTick.inset(s))
        }
        // At every angle the halo's outer end stays inside the bitmap.
        for (i in 0..100) {
            val h = RingTick.geometry(cx, cy, r, stroke, i / 100f).halo
            assertTrue(h.x1 in 0f..size && h.y1 in 0f..size)
            assertTrue(dist(h.x1, h.y1) <= size / 2f + eps)
        }
    }
}
