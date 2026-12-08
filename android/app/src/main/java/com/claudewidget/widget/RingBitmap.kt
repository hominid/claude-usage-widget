package com.claudewidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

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
    dotColor: Int,
    dotOutlineColor: Int,
    fillColor: Int? = null,
    badgeColor: Int? = null,
    strokeRatio: Float = 0.095f,
    // Elapsed dot radius and halo, as fractions of the stroke. Defaults keep the
    // 1x1 and 4x2 rings unchanged; the 2x2 passes a smaller dot.
    dotRadiusRatio: Float = 0.62f,
    dotHaloRatio: Float = 0.22f,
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
    val dotR = stroke * dotRadiusRatio
    // Inset keeps using the default dot size so a smaller dot never changes the ring size.
    val insetDotR = stroke * 0.62f

    fillColor?.let {
        c.drawCircle(cx, cy, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it })
    }

    val inset = if (fillColor != null) stroke * 1.25f else maxOf(stroke / 2f, insetDotR + stroke * 0.2f) + 1f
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
        val angle = Math.toRadians((-90.0 + 360.0 * elapsed.coerceIn(0f, 1f)))
        val dx = cx + r * cos(angle).toFloat()
        val dy = cy + r * sin(angle).toFloat()
        c.drawCircle(dx, dy, dotR + stroke * dotHaloRatio, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotOutlineColor })
        c.drawCircle(dx, dy, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor })
    }

    if (badgeColor != null) {
        val br = size * 0.085f
        val bx = size * 0.84f
        val by = size * 0.16f
        c.drawCircle(bx, by, br + size * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotOutlineColor })
        c.drawCircle(bx, by, br, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeColor })
    }
    return bmp
}
