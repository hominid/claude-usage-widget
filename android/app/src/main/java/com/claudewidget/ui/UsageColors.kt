package com.claudewidget.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.ui.graphics.Color
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Shared color rules for the app and widgets. */
object UsageColors {
    // Fixed warning colors (spec): dark theme amber/red, light theme amber/red.
    val AmberDark = Color(0xFFFFB300)
    val RedDark = Color(0xFFFF5449)
    val AmberLight = Color(0xFF9A5B00)
    val RedLight = Color(0xFFC62828)

    // Neutral fallback when wallpaper colors are off or unavailable (< Android 12).
    val NeutralPrimaryLight = Color(0xFF455A64)
    val NeutralPrimaryDark = Color(0xFFB0BEC5)
    val NeutralBgLight = Color(0xFFF1F3F4)
    val NeutralBgDark = Color(0xFF1F2124)
    val NeutralOnSurfaceLight = Color(0xFF1B1C1E)
    val NeutralOnSurfaceDark = Color(0xFFE3E3E6)
    val NeutralTrackLight = Color(0xFFDCE0E3)
    val NeutralTrackDark = Color(0xFF3A3D42)

    enum class Level { Normal, Warn, Critical }

    /** primary below 75%, amber 75–89%, red 90%+. */
    fun level(percent: Int): Level = when {
        percent >= 90 -> Level.Critical
        percent >= 75 -> Level.Warn
        else -> Level.Normal
    }

    fun amber(dark: Boolean) = if (dark) AmberDark else AmberLight
    fun red(dark: Boolean) = if (dark) RedDark else RedLight
}

/** "2h 10m", "45m", "3d 4h". */
fun formatDuration(d: Duration?): String {
    if (d == null) return "—"
    val totalMin = d.toMinutes().coerceAtLeast(0)
    val days = totalMin / (60 * 24)
    val hours = (totalMin / 60) % 24
    val mins = totalMin % 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${mins}m"
        else -> "${mins}m"
    }
}

/** "~18h" style rounding for the pace alert. */
fun formatHoursApprox(hours: Double): String =
    if (hours < 1.0) "<1h" else "~${Math.round(hours)}h"

fun formatUpdatedAgo(fetchedAt: Long, now: Long = System.currentTimeMillis()): String {
    val mins = ((now - fetchedAt) / 60_000L).coerceAtLeast(0)
    return when {
        mins < 1 -> "Updated just now"
        mins < 60 -> "Updated ${mins}m ago"
        else -> "Updated ${mins / 60}h ago"
    }
}

/** "Resets Tue 11 PM", "Resets Tue 11:30 PM", or 24 h "Resets Tue 23:30". */
fun formatResetDay(context: Context, reset: Instant?): String {
    if (reset == null) return "Not started"
    val t = reset.atZone(ZoneId.systemDefault())
    val pattern = when {
        DateFormat.is24HourFormat(context) -> "EEE HH:mm"
        t.minute == 0 -> "EEE h a"
        else -> "EEE h:mm a"
    }
    return "Resets " + t.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

/** "this afternoon", "tonight", "tomorrow morning", "Sat morning". */
fun formatRunOut(at: Instant, now: Instant = Instant.now()): String {
    val zone = ZoneId.systemDefault()
    val t = at.atZone(zone)
    val part = when (t.hour) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..20 -> "evening"
        else -> "night"
    }
    val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), t.toLocalDate())
    return when (days) {
        0L -> if (part == "night") "tonight" else "this $part"
        1L -> "tomorrow $part"
        else -> t.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) + " " + part
    }
}

/** "12.5 of 500 used", "on", "off". Units are whatever the API reports. */
fun formatExtraUsage(isEnabled: Boolean, used: Double?, limit: Double?): String {
    if (!isEnabled) return "Extra usage off"
    fun n(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format("%.2f", v)
    return when {
        used != null && limit != null -> "Extra usage ${n(used)} of ${n(limit)}"
        used != null -> "Extra usage on · ${n(used)} used"
        else -> "Extra usage on"
    }
}
