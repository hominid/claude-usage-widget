package com.claudewidget.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.ui.graphics.Color
import com.claudewidget.data.ExtraUsage
import com.claudewidget.data.Money
import com.claudewidget.data.PaidMode
import com.claudewidget.data.PaidUsage
import com.claudewidget.data.ProductUsage
import com.claudewidget.data.PromoCredit
import com.claudewidget.data.Quota
import com.claudewidget.data.RefreshFailure
import com.claudewidget.data.Spend
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Duration
import java.util.Currency
import java.time.Instant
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

/** "10:27 AM", always with minutes; 24 h "10:27". */
fun formatClock(
    at: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String = at.atZone(zone).format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale))

/** The reason part of the refresh banner. */
fun refreshFailureText(reason: RefreshFailure): String = when (reason) {
    RefreshFailure.NoConnection -> "no connection"
    RefreshFailure.RateLimited -> "claude.ai is rate-limiting"
    is RefreshFailure.ServerError -> "claude.ai error ${reason.code}"
    RefreshFailure.SecurityCheck -> "security check failed"
    RefreshFailure.UnexpectedData -> "unexpected data"
    // These sign the app out, so the banner normally never shows them.
    RefreshFailure.NotSignedIn -> "not signed in"
    is RefreshFailure.AuthExpired -> "session expired"
}

/** App banner under the title: "Couldn't refresh at 10:27 AM · no connection". */
fun formatRefreshBanner(
    failedAt: Instant,
    reason: RefreshFailure,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String = "Couldn't refresh at ${formatClock(failedAt, zone, locale, is24Hour)} · ${refreshFailureText(reason)}"

/** App header while the refresh banner is up: "Data from 10:21 AM", the time the shown data was fetched. */
fun formatDataFrom(
    fetchedAt: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String = "Data from ${formatClock(Instant.ofEpochMilli(fetchedAt), zone, locale, is24Hour)}"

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

/** Run-out moment rounded to the nearest hour in [zone] (7:36 PM → 8 PM, 11:40 PM → next day 12 AM). */
internal fun roundToHour(at: Instant, zone: ZoneId): ZonedDateTime {
    val t = at.atZone(zone)
    val floor = t.truncatedTo(ChronoUnit.HOURS)
    return if (t.minute >= 30) floor.plusHours(1) else floor
}

/**
 * App headline time: "today ~9 PM", "tomorrow ~9 AM", or the full weekday,
 * "Friday ~9 PM". The hour is rounded and the day is the rounded time's local date.
 */
fun formatRunOut(
    at: Instant,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String {
    val t = roundToHour(at, zone)
    val clock = t.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h a", locale))
    val day = when (ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), t.toLocalDate())) {
        0L -> "today"
        1L -> "tomorrow"
        else -> t.format(DateTimeFormatter.ofPattern("EEEE", locale))
    }
    return "$day ~$clock"
}

/** 4×2 "~Fri": short day name of the same hour-rounded run-out time. */
fun formatLimitDay(at: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    roundToHour(at, zone).format(DateTimeFormatter.ofPattern("EEE", locale))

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

/** Like [formatMoney] but drops the fraction of a whole amount: 7500/USD/2 → "$75", 7550 → "$75.50". */
fun formatMoneyShort(m: Money, locale: Locale = Locale.getDefault()): String {
    val exp = m.exponent.coerceAtLeast(0)
    var unit = 1L
    repeat(exp) { unit *= 10 }
    if (exp == 0 || m.amountMinor % unit != 0L) return formatMoney(m, locale)
    return formatMoney(Money(m.amountMinor / unit, m.currency, 0), locale)
}

/** Whole dollars without cents, others to the cent: 100.0 → "$100", 6.373537 → "$6.37". */
fun formatDollars(amount: Double, locale: Locale = Locale.getDefault()): String {
    val cents = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).movePointRight(2).toLong()
    return formatMoneyShort(Money(cents, "USD", 2), locale)
}

/** "Covered for you" row amount: "$6.37 of $100". */
fun formatPromoAmount(p: PromoCredit, locale: Locale = Locale.getDefault()): String =
    "${formatDollars(p.usedDollars, locale)} of ${formatDollars(p.limitDollars, locale)}"

/**
 * Line under a "Covered for you" bar. With ends_at (a credit that resets until the
 * promotion ends): "Resets Tue 11 PM · ends Jan 9". Otherwise "Expires Tue Dec 15, 8:32 AM"
 * from resets_at. Null with neither date.
 */
fun formatPromoDates(
    p: PromoCredit,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String? {
    val reset = p.resetsAt?.atZone(zone)
    val end = p.endsAt?.atZone(zone)
    fun fmt(t: ZonedDateTime, pattern: String) = t.format(DateTimeFormatter.ofPattern(pattern, locale))
    if (end != null) {
        val ends = "ends " + fmt(end, "MMM d")
        if (reset == null) return ends.replaceFirstChar { it.titlecase(locale) }
        val clock = when {
            is24Hour -> "EEE HH:mm"
            reset.minute == 0 -> "EEE h a"
            else -> "EEE h:mm a"
        }
        return "Resets ${fmt(reset, clock)} · $ends"
    }
    if (reset == null) return null
    return "Expires " + fmt(reset, if (is24Hour) "EEE MMM d, HH:mm" else "EEE MMM d, h:mm a")
}

/** "$1.80 of $75.00", "$1.80" without a limit; null when the spend amount is unknown. */
fun formatSpendLine(paid: PaidUsage, locale: Locale = Locale.getDefault()): String? {
    val used = paid.used ?: return null
    val limit = paid.limit ?: return formatMoney(used, locale)
    return "${formatMoney(used, locale)} of ${formatMoney(limit, locale)}"
}

/**
 * Line under the % on the 1×1 and 2×2 rings: the spend ("$1.80") in paid mode,
 * "Cap hit" when capped, null otherwise (the ring keeps its time-left line).
 */
fun formatPaidRingLine(paid: PaidUsage, locale: Locale = Locale.getDefault()): String? = when (paid.mode) {
    PaidMode.Capped -> "Cap hit"
    PaidMode.Paid -> paid.used?.let { formatMoney(it, locale) } ?: "Paid"
    PaidMode.Off -> null
}

/** Paid-usage card: "Credits left $12.40", or null when spend.balance isn't sent. */
fun formatCreditsLeft(paid: PaidUsage, locale: Locale = Locale.getDefault()): String? =
    paid.balance?.let { "Credits left ${formatMoney(it, locale)}" }

/** Time to the plan reset: "51 min remaining" under an hour, else "1h 5m remaining". */
fun formatRemaining(d: Duration): String {
    val mins = d.toMinutes().coerceAtLeast(0)
    return if (mins < 60) "$mins min remaining" else "${mins / 60}h ${mins % 60}m remaining"
}

/**
 * App headline in paid mode: "Using paid credits until 4:30 PM, 51 min remaining";
 * "Using paid credits" when the plan reset is unknown. Null outside paid mode.
 */
fun formatPaidHeadline(
    paid: PaidUsage,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String? {
    if (paid.mode != PaidMode.Paid) return null
    val at = paid.planResetsAt ?: return "Using paid credits"
    return "Using paid credits until ${formatResetClock(at, now, zone, locale, is24Hour)}, " +
        formatRemaining(Duration.between(now, at))
}

/** Spend percent for the 75/90 colors, or null without a comparable limit. */
fun paidLevelPercent(paid: PaidUsage): Int? = paid.percent?.toInt()?.coerceIn(0, 100)

/** "4:30 PM" when [at] is today, otherwise "Tue 11 PM"; 24 h: "16:30", "Tue 23:00". */
fun formatResetClock(
    at: Instant,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean = false
): String {
    val t = at.atZone(zone)
    val clock = when {
        is24Hour -> "HH:mm"
        t.minute == 0 -> "h a"
        else -> "h:mm a"
    }
    val today = t.toLocalDate() == now.atZone(zone).toLocalDate()
    return t.format(DateTimeFormatter.ofPattern(if (today) clock else "EEE $clock", locale))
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
 * % in the middle of a ring: "100%" in paid or capped mode (a window is at 100%), the
 * quota's % otherwise, or "—" when the session is unknown (no `limits` list and no five_hour).
 */
fun formatRingPercent(q: Quota?, paid: PaidUsage = PaidUsage.OFF): String = when {
    paid.active -> "100%"
    q == null -> "—"
    else -> "${q.percent}%"
}

/**
 * Time line under the % on the 1×1 and 2×2 rings: "2h 30m" for the session, or
 * "Week 6d 8h" when the ring shows the week because the plan has no session limit.
 * "Session" under a "—" when the session is unknown.
 */
fun formatRingTimeLine(q: Quota?, now: Instant = Instant.now(), week: Boolean = false): String {
    if (q == null && !week) return "Session"
    val left = formatDuration(q?.timeLeft(now))
    return if (week) "Week $left" else left
}

/**
 * Session % with one decimal ("23.6%") from [Quota.exact], clamped to 0..100. Without
 * utilization_precise it stays a whole number ("24%"), so a missing decimal means the API
 * didn't send one. For the tile and the app's session row; rings and weekly limits stay whole.
 */
fun formatSessionPercent(q: Quota, locale: Locale = Locale.getDefault()): String =
    if (q.utilizationPrecise == null) "${q.percent}%"
    else String.format(locale, "%.1f%%", q.exact.coerceIn(0.0, 100.0))

/**
 * Quick Settings tile subtitle: "15.4% · 4h 2m" ([formatSessionPercent]) and the same
 * [formatDuration] the widgets show. "Tap to sign in" when signed out or there's no cached data.
 * Paid mode: "100% · $1.80 paid" (a window is at 100% by definition); capped: "Cap hit".
 * [weekly]: the ring shows the week (no session limit), so "Week 24% · 6d 8h".
 * [hasData] with a null [session]: the session is unknown, "Session —".
 */
fun formatTileSubtitle(
    signedIn: Boolean,
    session: Quota?,
    now: Instant = Instant.now(),
    paid: PaidUsage = PaidUsage.OFF,
    locale: Locale = Locale.getDefault(),
    weekly: Boolean = false,
    hasData: Boolean = session != null
): String {
    if (!signedIn || !hasData) return "Tap to sign in"
    return when (paid.mode) {
        PaidMode.Capped -> "Cap hit"
        PaidMode.Paid -> paid.used?.let { "100% · ${formatMoney(it, locale)} paid" } ?: "100% · paid"
        PaidMode.Off -> if (session == null) "Session —"
            else (if (weekly) "Week ${session.percent}%" else formatSessionPercent(session, locale)) +
                " · ${formatDuration(session.timeLeft(now))}"
    }
}
