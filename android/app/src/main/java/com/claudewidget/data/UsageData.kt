package com.claudewidget.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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

/**
 * One rate-limit window: from the `limits` list (session, weekly_all, weekly_scoped, …)
 * or, for older responses, the top-level five_hour / seven_day / seven_day_* fields.
 */
data class Quota(
    val key: String,
    val label: String,
    val utilization: Double,
    val resetsAt: Instant?,
    /** Window length for the elapsed marker; null when the limit's group is unknown (no marker). */
    val period: Duration?,
    /** utilization_precise when the API sends it (e.g. 23.6 vs utilization 24.0). */
    val utilizationPrecise: Double? = null,
    /**
     * A per-model or per-surface limit (or any limit that isn't the session or the
     * all-models week). Shown as a row; never drives the rings or paid mode.
     */
    val scoped: Boolean = false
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
        val p = period ?: return null
        val remaining = Duration.between(now, reset).toMillis().toDouble()
        return (1.0 - remaining / p.toMillis()).coerceIn(0.0, 1.0).toFloat()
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
data class Spend(
    val enabled: Boolean,
    val used: Money?,
    val limit: Money?,
    /** spend.balance: prepaid credits left, when sent in the same shape as used; else null. */
    val balance: Money? = null
)

/**
 * A promotional dollar credit ("Covered for you"): a top-level codename object with
 * limit_dollars and used_dollars. Only known codenames are read; see [UsageParser.PROMO_LABELS].
 */
data class PromoCredit(
    val key: String,
    val label: String,
    val usedDollars: Double,
    val limitDollars: Double,
    /** resets_at: when the credit expires, or its next reset when [endsAt] is set. */
    val resetsAt: Instant?,
    /** ends_at: the promotion's last day, for credits that reset on a schedule. */
    val endsAt: Instant?
) {
    val fraction: Float get() = (usedDollars / limitDollars).coerceIn(0.0, 1.0).toFloat()

    /** Used share for the 75/90 colours. */
    val percent: Int get() = (usedDollars * 100.0 / limitDollars).toInt().coerceIn(0, 100)
}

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
    val planResetsAt: Instant? = null,
    /** Prepaid credits left (spend.balance), or null when the API doesn't send one. */
    val balance: Money? = null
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
    /**
     * The 5-hour limit. Null on a plan without one (Ultra, see [noSessionLimit]) or when
     * the response doesn't say (then the session shows as unknown, "—").
     */
    val session: Quota?,
    /** seven_day (all models) first, then the scoped rows: per-model, per-surface, other kinds. */
    val weekly: List<Quota>,
    val extra: ExtraUsage?,
    /** seven_day_breakdown.rows; empty when the field is missing or null. */
    val products: List<ProductUsage> = emptyList(),
    val spend: Spend? = null,
    /**
     * The plan has no 5-hour limit (Ultra): the `limits` list is present and has no
     * kind == "session" entry. A missing (or empty) list never means Ultra.
     */
    val noSessionLimit: Boolean = false,
    /** "Covered for you" promotional credits, known codenames only; empty hides the card. */
    val promos: List<PromoCredit> = emptyList()
) {
    val week: Quota? get() = weekly.firstOrNull { it.key == "seven_day" }

    /** Rows that never drive a ring: per-model and per-surface weekly limits and unknown kinds. */
    val scoped: List<Quota> get() = weekly.filter { it.scoped }

    /** No 5-hour limit but an all-models week: the rings show the week instead (Ultra). */
    val weekIsPrimary: Boolean get() = noSessionLimit && session == null && week != null

    /**
     * What the 1×1, 2×2 and tile ring shows: the session, or the week when there's no
     * session limit. Null when the session is unknown: the ring then shows "—".
     */
    val primary: Quota? get() = if (weekIsPrimary) week else session

    /**
     * Highest scoped % when it's at 90 or more, for the 1×1 badge; null otherwise.
     * Uses the displayed (rounded) percent, like the ring colors.
     */
    val scopedAlertPercent: Int? get() = scoped.maxOfOrNull { it.percent }?.takeIf { it >= 90 }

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
        planResetsAt = if (resets.size == exhausted.size) resets.maxOrNull() else null,
        balance = s.spend?.balance
    )
}

/**
 * The 4×2's weekly rows when only [max] fit: non-scoped rows (All models) first, then
 * the most constrained scoped rows (highest %), shown in their original order.
 * With room for everything, [rows] is returned unchanged.
 */
fun plannerRows(rows: List<Quota>, max: Int): List<Quota> {
    if (rows.size <= max) return rows
    if (max <= 0) return emptyList()
    val main = rows.indices.filter { !rows[it].scoped }
    // sortedByDescending is stable: ties keep the API's order.
    val scoped = rows.indices.filter { rows[it].scoped }.sortedByDescending { rows[it].exact }
    val chosen = (main + scoped).take(max).toSet()
    return rows.filterIndexed { i, _ -> i in chosen }
}

object UsageParser {
    private val json = Json { ignoreUnknownKeys = true }

    private val ONE_DAY: Duration = Duration.ofDays(1)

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

        val topSession = quota(root, "five_hour", FIVE_HOURS)
        val topWeek = quota(root, "seven_day", SEVEN_DAYS)
        // quota() requires an object with a numeric "utilization", so seven_day_breakdown
        // (rows, no utilization) and null seven_day_* keys never become quotas.
        val topScoped = root.keys.filter { it.startsWith("seven_day_") }.sorted()
            .mapNotNull { key -> quota(root, key, SEVEN_DAYS)?.copy(scoped = true) }

        val fromLimits = limitRows(root)
        // Ultra only when the list is really there (at least one usable entry) and none of
        // its entries is the session. Without the list, a null five_hour is just unknown.
        val noSessionLimit = fromLimits.isNotEmpty() &&
            (root["limits"] as JsonArray).none { (it as? JsonObject)?.let { o -> string(o["kind"]) } == "session" }
        val session: Quota?
        val weekly: List<Quota>
        if (fromLimits.isEmpty()) {
            // Older responses (and cached bodies) have no limits list.
            session = topSession
            weekly = listOfNotNull(topWeek) + topScoped
        } else {
            // A top-level field is the same limit with utilization_precise, so it wins.
            session = topSession ?: fromLimits.firstOrNull { it.key == "five_hour" }
            val week = topWeek ?: fromLimits.firstOrNull { it.key == "seven_day" }
            val rows = fromLimits.filter { it.scoped }.map { row ->
                val top = topScoped.firstOrNull { it.key == row.key } ?: return@map row
                row.copy(
                    utilization = top.utilization,
                    utilizationPrecise = top.utilizationPrecise ?: row.utilizationPrecise,
                    resetsAt = top.resetsAt ?: row.resetsAt
                )
            }
            // Top-level seven_day_* the list doesn't mention stay visible.
            weekly = listOfNotNull(week) + rows + topScoped.filter { t -> rows.none { it.key == t.key } }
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
            Spend(enabled = enabled, used = used, limit = money(obj["limit"]), balance = strictMoney(obj["balance"]))
        }

        return UsageSnapshot(
            session = session, weekly = weekly, extra = extra,
            products = products, spend = spend,
            noSessionLimit = noSessionLimit,
            promos = promoCredits(root)
        )
    }

    /**
     * Known promotional-credit codenames and their labels. The API names these objects
     * with internal codenames and sends no display name, so the labels are hard-coded;
     * any other codename is skipped, even with limit_dollars and used_dollars.
     */
    internal val PROMO_LABELS: Map<String, String> = linkedMapOf(
        "harbor_lantern" to "Projects credit",
        "maple_sundial" to "Claude Duet credit"
    )

    /**
     * Credits from the known codename objects that have numeric limit_dollars (> 0) and
     * used_dollars. Hidden while only announced: listed_only true and started false.
     */
    private fun promoCredits(root: JsonObject): List<PromoCredit> = PROMO_LABELS.mapNotNull { (key, label) ->
        val o = root[key] as? JsonObject ?: return@mapNotNull null
        val limit = number(o["limit_dollars"])?.takeIf { it > 0.0 } ?: return@mapNotNull null
        val used = number(o["used_dollars"])?.coerceAtLeast(0.0) ?: return@mapNotNull null
        if (boolean(o["listed_only"]) == true && boolean(o["started"]) == false) return@mapNotNull null
        PromoCredit(
            key = key, label = label, usedDollars = used, limitDollars = limit,
            resetsAt = instant(o["resets_at"]), endsAt = instant(o["ends_at"])
        )
    }

    /**
     * The `limits` list as quotas. session → key five_hour, weekly_all → seven_day (both
     * non-scoped); weekly_scoped → "<model or surface> only", keyed seven_day_<slug> so a
     * top-level field of the same name merges with it; any other kind → a scoped row named
     * from scope.display_name or the kind. Entries that aren't objects or have no kind are
     * skipped; the first entry wins when two map to the same key.
     */
    private fun limitRows(root: JsonObject): List<Quota> {
        val arr = root["limits"] as? JsonArray ?: return emptyList()
        val out = LinkedHashMap<String, Quota>()
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val kind = string(o["kind"]) ?: continue
            val group = string(o["group"])
            val scope = o["scope"] as? JsonObject
            val percent = number(o["percent"])
            val precise = number(o["percent_precise"])
            val resetsAt = instant(o["resets_at"])
            val q = when (kind) {
                "session" -> percent?.let {
                    Quota("five_hour", labelFor("five_hour"), it, resetsAt, FIVE_HOURS, precise)
                }
                "weekly_all" -> percent?.let {
                    Quota("seven_day", labelFor("seven_day"), it, resetsAt, SEVEN_DAYS, precise)
                }
                "weekly_scoped" -> {
                    val name = scopeName(scope, preferDisplayName = false)
                    // An "all models" scope would duplicate the weekly_all row.
                    if (name != null && slug(name) == "all_models") null
                    else Quota(
                        key = if (name != null) "seven_day_${slug(name)}" else "limit_${slug(kind)}",
                        label = name?.let { "$it only" } ?: prettify(kind),
                        // Shown at 0% before first use, when percent may be missing.
                        utilization = percent ?: 0.0,
                        resetsAt = resetsAt,
                        period = periodFor(group) ?: SEVEN_DAYS,
                        utilizationPrecise = precise,
                        scoped = true
                    )
                }
                else -> {
                    val name = scopeName(scope, preferDisplayName = true)
                    Quota(
                        key = "limit_${slug(kind)}" + (name?.let { "_${slug(it)}" } ?: ""),
                        label = name ?: prettify(kind),
                        utilization = percent ?: 0.0,
                        resetsAt = resetsAt,
                        period = periodFor(group),
                        utilizationPrecise = precise,
                        scoped = true
                    )
                }
            } ?: continue
            out.putIfAbsent(q.key, q)
        }
        return out.values.toList()
    }

    /** scope.model.display_name, else scope.surface (a name or an object with one); scope.display_name first or last. */
    private fun scopeName(scope: JsonObject?, preferDisplayName: Boolean): String? {
        if (scope == null) return null
        val own = string(scope["display_name"])
        val model = string((scope["model"] as? JsonObject)?.get("display_name"))
        val surfaceEl = scope["surface"]
        val surface = (surfaceEl as? JsonObject)?.let { string(it["display_name"]) } ?: string(surfaceEl)
        return if (preferDisplayName) own ?: model ?: surface else model ?: surface ?: own
    }

    /** group → window length for the elapsed marker; null (no marker) for an unknown group. */
    private fun periodFor(group: String?): Duration? = when (group) {
        "session" -> FIVE_HOURS
        "weekly" -> SEVEN_DAYS
        "daily" -> ONE_DAY
        else -> null
    }

    /** "fable" from "Fable", "claude_code" from "Claude Code". */
    internal fun slug(s: String): String =
        s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')

    /** "weekly_opus_extra" → "Weekly opus extra". */
    internal fun prettify(kind: String): String =
        kind.replace('_', ' ').replace('-', ' ').trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }

    /** A non-blank string; null for JSON null, numbers or objects. */
    private fun string(el: JsonElement?): String? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull || !p.isString) return null
        return p.content.trim().ifEmpty { null }
    }

    /** true / false; null for anything else. */
    private fun boolean(el: JsonElement?): Boolean? = (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    /** A finite number, sent either as a JSON number or a numeric string ("11"). */
    private fun number(el: JsonElement?): Double? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.content.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** ISO-8601 string, or epoch seconds (number or numeric string; milliseconds if that large); null otherwise. */
    private fun instant(el: JsonElement?): Instant? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        val raw = p.content.trim()
        val t = raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { v ->
            if (v > 1e11) Instant.ofEpochMilli(v.toLong()) else Instant.ofEpochMilli((v * 1000).toLong())
        } ?: if (p.isString) parseInstant(raw) else null
        return t?.let(::roundToMinute)
    }

    private fun money(el: kotlinx.serialization.json.JsonElement?): Money? {
        val o = el as? JsonObject ?: return null
        val minor = (o["amount_minor"] as? JsonPrimitive)?.longOrNull ?: return null
        val currency = (o["currency"] as? JsonPrimitive)?.contentOrNull ?: return null
        val exponent = (o["exponent"] as? JsonPrimitive)?.intOrNull ?: 2
        return Money(minor, currency, exponent)
    }

    /**
     * Only the exact used/limit shape: an object with an integer amount_minor, a currency
     * string and an integer exponent, all present. Anything else (null, a bare number,
     * a missing exponent, extra nesting) is skipped rather than guessed at.
     */
    private fun strictMoney(el: JsonElement?): Money? {
        val o = el as? JsonObject ?: return null
        val minor = (o["amount_minor"] as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.longOrNull ?: return null
        val currency = string(o["currency"]) ?: return null
        val exponent = (o["exponent"] as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.intOrNull
            ?.takeIf { it in 0..6 } ?: return null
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
