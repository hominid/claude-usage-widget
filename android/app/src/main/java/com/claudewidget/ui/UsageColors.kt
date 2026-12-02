package com.claudewidget.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.ui.graphics.Color
import com.claudewidget.data.ExtraUsage
import com.claudewidget.data.Money
import com.claudewidget.data.ProductUsage
import com.claudewidget.data.Quota
import com.claudewidget.data.Spend
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Duration
import java.util.Currency
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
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

/** Hours 00:00–04:59 belong to the previous day's night (12:30 AM Sat is "Fri night"). */
private const val NIGHT_ENDS_HOUR = 5

/** The day a moment "belongs to" for people: before 5 AM counts as the previous day. */
internal fun effectiveDate(t: ZonedDateTime): LocalDate =
    if (t.hour < NIGHT_ENDS_HOUR) t.toLocalDate().minusDays(1) else t.toLocalDate()

/**
 * "this afternoon", "tonight", "tomorrow morning", "Fri night". Both [at] and [now] use
 * the 5 AM day boundary, so 12:30 AM Sat reads "Fri night", and at 12:01 AM a run-out
 * at 2 AM is still "tonight".
 */
fun formatRunOut(
    at: Instant,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault()
): String {
    val t = at.atZone(zone)
    val part = when (t.hour) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..20 -> "evening"
        else -> "night"
    }
    val days = ChronoUnit.DAYS.between(effectiveDate(now.atZone(zone)), effectiveDate(t))
    return when (days) {
        0L -> if (part == "night") "tonight" else "this $part"
        1L -> "tomorrow $part"
        else -> formatLimitDay(at, zone, locale) + " " + part
    }
}

/** Short day name of [at] with the same 5 AM boundary, e.g. "Fri" (4×2 "~Fri", app headline). */
fun formatLimitDay(at: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    effectiveDate(at.atZone(zone)).format(DateTimeFormatter.ofPattern("EEE", locale))

/** amount_minor × 10^-exponent in the locale's currency format, e.g. 1240/USD/2 → "$12.40". */
fun formatMoney(m: Money, locale: Locale = Locale.getDefault()): String {
    val amount = BigDecimal.valueOf(m.amountMinor, m.exponent.coerceAtLeast(0))
    val currency = (try { Currency.getInstance(m.currency) } catch (_: Exception) { null })
        ?: return "${amount.toPlainString()} ${m.currency}"
    val nf = NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = currency
        minimumFractionDigits = m.exponent.coerceAtLeast(0)
        maximumFractionDigits = m.exponent.coerceAtLeast(0)
    }
    return nf.format(amount)
}

/**
 * "Extra usage off", "Extra usage $12.40 of $75.00", "Extra usage $12.40".
 * Uses spend; when spend is absent, falls back to extra_usage's on/off only.
 * Null when the response has neither.
 */
fun formatExtraUsage(spend: Spend?, extra: ExtraUsage?, locale: Locale = Locale.getDefault()): String? {
    if (spend != null) {
        if (!spend.enabled) return "Extra usage off"
        val used = spend.used ?: return "Extra usage on"
        val limit = spend.limit
        return if (limit != null) "Extra usage ${formatMoney(used, locale)} of ${formatMoney(limit, locale)}"
        else "Extra usage ${formatMoney(used, locale)}"
    }
    if (extra != null) return if (extra.isEnabled) "Extra usage on" else "Extra usage off"
    return null
}

/** 4×2 widget name: "Claude Code" → "Code"; any other product keeps its display name. */
fun shortProductName(displayName: String): String =
    if (displayName == "Claude Code") "Code" else displayName

/** "Code 9% · Cowork 15%", or null when every row rounds to 0% of the limit. */
fun formatProductLine(products: List<ProductUsage>): String? {
    val active = products.filter { it.limitPercent > 0 }
    if (active.isEmpty()) return null
    return active.joinToString(" · ") { "${shortProductName(it.displayName)} ${it.limitPercent}%" }
}

/**
 * Quick Settings tile subtitle: "15% · 4h 2m", the same % and [formatDuration]
 * the widgets show. "Tap to sign in" when signed out or there's no session data.
 */
fun formatTileSubtitle(signedIn: Boolean, session: Quota?, now: Instant = Instant.now()): String {
    if (!signedIn || session == null) return "Tap to sign in"
    return "${session.percent}% · ${formatDuration(session.timeLeft(now))}"
}
