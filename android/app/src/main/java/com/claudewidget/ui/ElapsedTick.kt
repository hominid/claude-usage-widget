package com.claudewidget.ui

import kotlin.math.cos
import kotlin.math.sin

/** A straight stroke from (x0, y0) to (x1, y1), drawn with butt caps. */
data class TickSegment(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val width: Float)

/** The elapsed marker on a ring: the halo (background colour) is drawn first, the tick over it. */
data class ElapsedTick(val halo: TickSegment, val tick: TickSegment)

/**
 * The elapsed marker on every ring (1×1, 2×2, 4×2 widgets and the app's session ring):
 * a radial tick that crosses the track and overshoots both of its edges a little, over a
 * halo in the background colour so it reads on the arc and on the track alike. Same
 * meaning as the tick on the weekly bars: how much of the window has passed.
 *
 * Ratios are fractions of the ring's stroke width.
 */
object RingTick {
    /** Default tick width (1×1, 4×2): about 2 dp on a launcher-sized ring, like the bar tick. */
    const val WIDTH = 0.32f
    /** How far the tick reaches past each edge of the track. */
    const val OVERSHOOT = 0.2f
    /** Halo added around the tick on every side. */
    const val HALO = 0.12f

    /**
     * Space kept between the bitmap edge and the track's centre line, as before the tick
     * (when it fitted the old dot), so ring sizes are unchanged: stroke × 0.82 + 1 px.
     */
    const val INSET_RATIO = 0.82f

    fun inset(stroke: Float): Float = stroke * INSET_RATIO + 1f

    /** Distance from the track's centre line to the outer end of the halo. */
    fun reach(stroke: Float, overshootRatio: Float = OVERSHOOT, haloRatio: Float = HALO): Float =
        stroke * (0.5f + overshootRatio + haloRatio)

    /**
     * Tick and halo for [elapsed] (0..1, clockwise from 12 o'clock) on a ring centred at
     * ([cx], [cy]) whose track has centre-line [radius] and width [stroke].
     */
    fun geometry(
        cx: Float,
        cy: Float,
        radius: Float,
        stroke: Float,
        elapsed: Float,
        widthRatio: Float = WIDTH,
        overshootRatio: Float = OVERSHOOT,
        haloRatio: Float = HALO
    ): ElapsedTick {
        val a = Math.toRadians(-90.0 + 360.0 * elapsed.coerceIn(0f, 1f))
        val ux = cos(a).toFloat()
        val uy = sin(a).toFloat()
        val reach = stroke * (0.5f + overshootRatio)
        val halo = stroke * haloRatio
        fun seg(inner: Float, outer: Float, width: Float) =
            TickSegment(cx + ux * inner, cy + uy * inner, cx + ux * outer, cy + uy * outer, width)
        return ElapsedTick(
            halo = seg(radius - reach - halo, radius + reach + halo, stroke * widthRatio + 2 * halo),
            tick = seg(radius - reach, radius + reach, stroke * widthRatio)
        )
    }
}
