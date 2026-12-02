package com.claudewidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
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
    strokeRatio: Float = 0.095f
): Bitmap {
    val size = sizePx.coerceAtLeast(16)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f
    val stroke = size * strokeRatio
    val dotR = stroke * 0.62f

    fillColor?.let {
        c.drawCircle(cx, cy, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it })
    }

    val inset = if (fillColor != null) stroke * 1.25f else maxOf(stroke / 2f, dotR + stroke * 0.2f) + 1f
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
        c.drawArc(rect, -90f, 360f * f, false, ringPaint)
    }

    if (elapsed != null) {
        val angle = Math.toRadians((-90.0 + 360.0 * elapsed.coerceIn(0f, 1f)))
        val dx = cx + r * cos(angle).toFloat()
        val dy = cy + r * sin(angle).toFloat()
        c.drawCircle(dx, dy, dotR + stroke * 0.22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotOutlineColor })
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
