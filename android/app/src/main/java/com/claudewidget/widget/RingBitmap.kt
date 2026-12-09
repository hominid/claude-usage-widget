package com.claudewidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import com.claudewidget.ui.RingTick

/**
 * Glance can't draw arcs, so each ring is rendered to a small Bitmap.
 * Sizes are capped by the caller to keep the RemoteViews payload small.
 */
internal fun drawRing(
    sizePx: Int,
    fraction: Float,
    elapsed: Float?,
    trackColor: Int,
    arcColor: Int,
    tickColor: Int,
    // Background colour: the halo under the elapsed tick and the ring around the badge.
    haloColor: Int,
    fillColor: Int? = null,
    badgeColor: Int? = null,
    strokeRatio: Float = 0.095f,
    // Elapsed tick width, overshoot past each track edge, and halo, as fractions of the
    // stroke. Defaults are for the 1x1 and 4x2; the 2x2 passes a thinner tick.
    tickWidthRatio: Float = RingTick.WIDTH,
    tickOvershootRatio: Float = RingTick.OVERSHOOT,
    tickHaloRatio: Float = RingTick.HALO,
    // Paid mode: split the arc into this many dashes so a full ring that is being
    // paid for reads differently from a solid ring at 100%. 0 draws a solid arc.
    dashes: Int = 0
): Bitmap {
    val size = sizePx.coerceAtLeast(16)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f
    val stroke = size * strokeRatio

    fillColor?.let {
        c.drawCircle(cx, cy, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it })
    }

    // Same inset as before the tick, so ring sizes are unchanged; the tick and its halo fit inside it.
    val inset = if (fillColor != null) stroke * 1.25f else RingTick.inset(stroke)
    val r = size / 2f - inset
    val rect = RectF(cx - r, cy - r, cx + r, cy + r)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    ringPaint.color = trackColor
    c.drawArc(rect, 0f, 360f, false, ringPaint)

    val f = fraction.coerceIn(0f, 1f)
    if (f > 0.005f) {
        ringPaint.color = arcColor
        if (dashes > 0) {
            val seg = (2f * Math.PI.toFloat() * r) / dashes
            // Butt caps keep the gaps open; round caps would close them at small sizes.
            ringPaint.strokeCap = Paint.Cap.BUTT
            ringPaint.pathEffect = DashPathEffect(floatArrayOf(seg * 0.68f, seg * 0.32f), 0f)
        }
        c.drawArc(rect, -90f, 360f * f, false, ringPaint)
        ringPaint.pathEffect = null
        ringPaint.strokeCap = Paint.Cap.ROUND
    }

    if (elapsed != null) {
        val t = RingTick.geometry(cx, cy, r, stroke, elapsed, tickWidthRatio, tickOvershootRatio, tickHaloRatio)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.BUTT
        }
        for ((seg, col) in listOf(t.halo to haloColor, t.tick to tickColor)) {
            p.color = col
            p.strokeWidth = seg.width
            c.drawLine(seg.x0, seg.y0, seg.x1, seg.y1, p)
        }
    }

    if (badgeColor != null) {
        val br = size * 0.085f
        val bx = size * 0.84f
        val by = size * 0.16f
        c.drawCircle(bx, by, br + size * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = haloColor })
        c.drawCircle(bx, by, br, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeColor })
    }
    return bmp
}
