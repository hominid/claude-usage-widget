package com.claudewidget.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/** One rate-limit window from the usage endpoint (five_hour, seven_day, seven_day_*). */
data class Quota(
    val key: String,
    val label: String,
    val utilization: Double,
    val resetsAt: Instant?,
    val period: Duration,
    /** utilization_precise when the API sends it (e.g. 23.6 vs utilization 24.0). */
    val utilizationPrecise: Double? = null
) {
    /** Best available value: utilization_precise, falling back to utilization. */
    val exact: Double get() = utilizationPrecise ?: utilization

    /** Displayed % stays the API's own rounded utilization, matching claude.ai. */
    val percent: Int get() = utilization.toInt().coerceIn(0, 100)

    /** Ring/bar fill uses the precise value. */
    val fraction: Float get() = (exact / 100.0).coerceIn(0.0, 1.0).toFloat()

    /** 1 - (resets_at - now) / period, clamped to 0..1. Null when resets_at is unknown. */
    fun elapsedFraction(now: Instant = Instant.now()): Float? {
        val reset = resetsAt ?: return null
        val remaining = Duration.between(now, reset).toMillis().toDouble()
        return (1.0 - remaining / period.toMillis()).coerceIn(0.0, 1.0).toFloat()
    }

    fun timeLeft(now: Instant = Instant.now()): Duration? {
        val reset = resetsAt ?: return null
        val d = Duration.between(now, reset)
        return if (d.isNegative) Duration.ZERO else d
    }
}

data class ExtraUsage(
    val isEnabled: Boolean,
    val usedCredits: Double?,
    val monthlyLimit: Double?,
    /** extra_usage.spend_limit_reached: the monthly cap is used up, so credits stop paying. */
    val spendLimitReached: Boolean = false
)

/** Weekly pace projection from seven_day. */
data class WeeklyPace(
    /** Hours until 100% at the current average rate, or null if not projectable yet. */
    val hoursToLimit: Double?,
    /** Moment the limit would be hit, or null if it won't be hit before the reset. */
    val limitAt: Instant?,
    /** True when the limit is projected within 24 h and before the reset. */
    val alert: Boolean
)

/** One row of seven_day_breakdown: a product's share of weekly usage and of the limit. */
data class ProductUsage(
    val key: String?,
    val displayName: String,
    /** Share of this week's usage, 0..100. */
    val percent: Double,
    /** Share of the weekly limit, 0..100. */
    val percentOfLimit: Double
) {
    val limitPercent: Int get() = Math.round(percentOfLimit).toInt().coerceIn(0, 100)
}

/** A money amount as sent by the API: amount_minor in 10^-exponent units of currency. */
data class Money(val amountMinor: Long, val currency: String, val exponent: Int)

/** The spend object (extra usage billing). */
data class Spend(val enabled: Boolean, val used: Money?, val limit: Money?)

enum class PaidMode {
    /** Plan usage is left, or credits are off: the normal display. */
    Off,
    /** A plan window is at 100% and usage credits are paying. */
    Paid,
    /** A plan window is at 100% and the monthly credit cap is used up: blocked. */
    Capped
}

/** Paid-usage state for every surface. Build it with [computePaidUsage]. */
data class PaidUsage(
    val mode: PaidMode,
    val used: Money? = null,
    val limit: Money? = null,
    /** When plan usage is back: the latest reset among the windows at 100%. */
    val planResetsAt: Instant? = null
) {
    val active: Boolean get() = mode != PaidMode.Off

    /** used / limit × 100, or null without a limit or when the two amounts aren't comparable. */
    val percent: Double?
        get() {
            val u = used ?: return null
            val l = limit ?: return null
            if (l.amountMinor <= 0L || u.currency != l.currency || u.exponent != l.exponent) return null
            return u.amountMinor * 100.0 / l.amountMinor
        }

    companion object {
        val OFF = PaidUsage(PaidMode.Off)
    }
}

data class UsageSnapshot(
    val session: Quota?,
    /** seven_day first, then every seven_day_* that carries a utilization. */
    val weekly: List<Quota>,
    val extra: ExtraUsage?,
    /** seven_day_breakdown.rows; empty when the field is missing or null. */
    val products: List<ProductUsage> = emptyList(),
    val spend: Spend? = null
) {
    val week: Quota? get() = weekly.firstOrNull { it.key == "seven_day" }

    /** Product rows that round to more than 0% of the limit. */
    val activeProducts: List<ProductUsage> get() = products.filter { it.limitPercent > 0 }

    fun pace(now: Instant = Instant.now()): WeeklyPace = computePace(week, now)

    val paid: PaidUsage get() = computePaidUsage(this)
}

/** Parsed usage plus the local time it was fetched. */
data class UsageData(
    val snapshot: UsageSnapshot,
    val fetchedAt: Long = System.currentTimeMillis()
)

private val FIVE_HOURS: Duration = Duration.ofHours(5)
private val SEVEN_DAYS: Duration = Duration.ofDays(7)

/**
 * Pace rule (on utilization_precise when present): rate = utilization / elapsed hours (only once more than 5% of the
 * week has passed); hours to limit = (100 - utilization) / rate. Alert when that
 * is under 24 h and before the reset.
 */
fun computePace(week: Quota?, now: Instant = Instant.now()): WeeklyPace {
    val none = WeeklyPace(null, null, false)
    if (week == null) return none
    val elapsed = week.elapsedFraction(now) ?: return none
    val left = week.timeLeft(now) ?: return none
    if (elapsed <= 0.05f) return none
    val elapsedHours = elapsed * (SEVEN_DAYS.toMinutes() / 60.0)
    val rate = week.exact / elapsedHours
    if (rate <= 0.0) return none
    val hoursToLimit = ((100.0 - week.exact) / rate).coerceAtLeast(0.0)
    val hoursToReset = left.toMinutes() / 60.0
    val beforeReset = hoursToLimit < hoursToReset
    val limitAt = if (beforeReset) now.plusSeconds((hoursToLimit * 3600).toLong()) else null
    return WeeklyPace(hoursToLimit, limitAt, beforeReset && hoursToLimit < 24.0)
}

/**
 * Paid mode: (five_hour ≥ 100 or seven_day ≥ 100) and spend.enabled and not
 * extra_usage.spend_limit_reached. Capped: a window at 100% and spend_limit_reached.
 *
 * locked_reason is deliberately not used: it stays null while credits are paying
 * (seen in the 2026-12-07 response), so it can't tell paid from blocked.
 */
fun computePaidUsage(s: UsageSnapshot): PaidUsage {
    val exhausted = listOfNotNull(s.session, s.week).filter { it.utilization >= 100.0 }
    if (exhausted.isEmpty()) return PaidUsage.OFF
    val capped = s.extra?.spendLimitReached == true
    val mode = when {
        capped -> PaidMode.Capped
        s.spend?.enabled == true -> PaidMode.Paid
        else -> return PaidUsage.OFF
    }
    // With both windows at 100%, plan usage is back only after the later reset.
    val resets = exhausted.mapNotNull { it.resetsAt }
    return PaidUsage(
        mode = mode,
        used = s.spend?.used,
        limit = s.spend?.limit,
        planResetsAt = if (resets.size == exhausted.size) resets.maxOrNull() else null
    )
}

object UsageParser {
    private val json = Json { ignoreUnknownKeys = true }

    private val LABELS = mapOf(
        "sonnet" to "Sonnet",
        "opus" to "Opus",
        "haiku" to "Haiku",
        "oauth_apps" to "OAuth apps"
    )

    fun labelFor(key: String): String {
        if (key == "seven_day") return "All models"
        val suffix = key.removePrefix("seven_day_")
        LABELS[suffix]?.let { return it }
        return suffix.replace('_', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

    /** Throws if [body] is not a JSON object. Unknown or null keys are ignored. */
    fun parse(body: String): UsageSnapshot {
        val root = json.parseToJsonElement(body) as JsonObject

        val session = quota(root, "five_hour", FIVE_HOURS)

        val weekly = mutableListOf<Quota>()
        quota(root, "seven_day", SEVEN_DAYS)?.let { weekly += it }
        // quota() requires an object with a numeric "utilization", so seven_day_breakdown
        // (rows, no utilization) and null seven_day_* keys never become quotas.
        root.keys.filter { it.startsWith("seven_day_") }.sorted().forEach { key ->
            quota(root, key, SEVEN_DAYS)?.let { weekly += it }
        }

        val extra = (root["extra_usage"] as? JsonObject)?.let { obj ->
            val enabled = (obj["is_enabled"] as? JsonPrimitive)?.booleanOrNull ?: return@let null
            ExtraUsage(
                isEnabled = enabled,
                usedCredits = (obj["used_credits"] as? JsonPrimitive)?.doubleOrNull,
                monthlyLimit = (obj["monthly_limit"] as? JsonPrimitive)?.doubleOrNull,
                spendLimitReached = (obj["spend_limit_reached"] as? JsonPrimitive)?.booleanOrNull ?: false
            )
        }

        val products = ((root["seven_day_breakdown"] as? JsonObject)?.get("rows") as? JsonArray)
            ?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = (o["display_name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val ofLimit = (o["percent_of_limit"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                ProductUsage(
                    key = (o["key"] as? JsonPrimitive)?.contentOrNull,
                    displayName = name,
                    percent = (o["percent"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    percentOfLimit = ofLimit
                )
            } ?: emptyList()

        val spend = (root["spend"] as? JsonObject)?.let { obj ->
            val used = money(obj["used"])
            val enabled = (obj["enabled"] as? JsonPrimitive)?.booleanOrNull ?: return@let null
            Spend(enabled = enabled, used = used, limit = money(obj["limit"]))
        }

        return UsageSnapshot(
            session = session, weekly = weekly, extra = extra,
            products = products, spend = spend
        )
    }

    private fun money(el: kotlinx.serialization.json.JsonElement?): Money? {
        val o = el as? JsonObject ?: return null
        val minor = (o["amount_minor"] as? JsonPrimitive)?.longOrNull ?: return null
        val currency = (o["currency"] as? JsonPrimitive)?.contentOrNull ?: return null
        val exponent = (o["exponent"] as? JsonPrimitive)?.intOrNull ?: 2
        return Money(minor, currency, exponent)
    }

    private fun quota(root: JsonObject, key: String, period: Duration): Quota? {
        val obj = root[key] as? JsonObject ?: return null
        val util = (obj["utilization"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val resetRaw = (obj["resets_at"] as? JsonPrimitive)?.contentOrNull
        return Quota(
            key = key,
            label = labelFor(key),
            utilization = util,
            resetsAt = resetRaw?.let(::parseInstant)?.let(::roundToMinute),
            period = period,
            utilizationPrecise = (obj["utilization_precise"] as? JsonPrimitive)?.doubleOrNull
        )
    }

    /**
     * Reset times sometimes arrive just before the minute (…:29:59.9), which a
     * minute-truncating formatter shows as 9:29 where claude.ai shows 9:30. Rounding
     * here fixes every surface (widgets, app, tile) at once.
     */
    internal fun roundToMinute(t: Instant): Instant =
        t.plusSeconds(30).truncatedTo(ChronoUnit.MINUTES)

    private fun parseInstant(raw: String): Instant? = try {
        OffsetDateTime.parse(raw).toInstant()
    } catch (_: Exception) {
        try { Instant.parse(raw) } catch (_: Exception) { null }
    }
}
