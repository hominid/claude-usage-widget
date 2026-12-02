package com.claudewidget.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

/** One rate-limit window from the usage endpoint (five_hour, seven_day, seven_day_*). */
data class Quota(
    val key: String,
    val label: String,
    val utilization: Double,
    val resetsAt: Instant?,
    val period: Duration
) {
    val percent: Int get() = utilization.toInt().coerceIn(0, 100)
    val fraction: Float get() = (utilization / 100.0).coerceIn(0.0, 1.0).toFloat()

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
    val monthlyLimit: Double?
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

data class UsageSnapshot(
    val session: Quota?,
    /** seven_day first, then every seven_day_* that carries a utilization. */
    val weekly: List<Quota>,
    val extra: ExtraUsage?
) {
    val week: Quota? get() = weekly.firstOrNull { it.key == "seven_day" }

    fun pace(now: Instant = Instant.now()): WeeklyPace = computePace(week, now)
}

/** Parsed usage plus the local time it was fetched. */
data class UsageData(
    val snapshot: UsageSnapshot,
    val fetchedAt: Long = System.currentTimeMillis()
)

private val FIVE_HOURS: Duration = Duration.ofHours(5)
private val SEVEN_DAYS: Duration = Duration.ofDays(7)

/**
 * Pace rule: rate = utilization / elapsed hours (only once more than 5% of the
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
    val rate = week.utilization / elapsedHours
    if (rate <= 0.0) return none
    val hoursToLimit = ((100.0 - week.utilization) / rate).coerceAtLeast(0.0)
    val hoursToReset = left.toMinutes() / 60.0
    val beforeReset = hoursToLimit < hoursToReset
    val limitAt = if (beforeReset) now.plusSeconds((hoursToLimit * 3600).toLong()) else null
    return WeeklyPace(hoursToLimit, limitAt, beforeReset && hoursToLimit < 24.0)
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
        root.keys.filter { it.startsWith("seven_day_") }.sorted().forEach { key ->
            quota(root, key, SEVEN_DAYS)?.let { weekly += it }
        }

        val extra = (root["extra_usage"] as? JsonObject)?.let { obj ->
            val enabled = (obj["is_enabled"] as? JsonPrimitive)?.booleanOrNull ?: return@let null
            ExtraUsage(
                isEnabled = enabled,
                usedCredits = (obj["used_credits"] as? JsonPrimitive)?.doubleOrNull,
                monthlyLimit = (obj["monthly_limit"] as? JsonPrimitive)?.doubleOrNull
            )
        }

        return UsageSnapshot(session = session, weekly = weekly, extra = extra)
    }

    private fun quota(root: JsonObject, key: String, period: Duration): Quota? {
        val obj = root[key] as? JsonObject ?: return null
        val util = (obj["utilization"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val resetRaw = (obj["resets_at"] as? JsonPrimitive)?.contentOrNull
        return Quota(
            key = key,
            label = labelFor(key),
            utilization = util,
            resetsAt = resetRaw?.let(::parseInstant),
            period = period
        )
    }

    private fun parseInstant(raw: String): Instant? = try {
        OffsetDateTime.parse(raw).toInstant()
    } catch (_: Exception) {
        try { Instant.parse(raw) } catch (_: Exception) { null }
    }
}
