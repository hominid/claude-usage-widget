package com.claudewidget.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.claudewidget.R
import com.claudewidget.auth.CredentialStore
import com.claudewidget.data.PaidMode
import com.claudewidget.data.PaidUsage
import com.claudewidget.data.Quota
import com.claudewidget.data.UsageData
import com.claudewidget.data.UsageRepository
import com.claudewidget.data.plannerRows
import com.claudewidget.settings.SettingsStore
import com.claudewidget.ui.MainActivity
import com.claudewidget.ui.UsageColors
import com.claudewidget.ui.formatDuration
import com.claudewidget.ui.formatExtraUsage
import com.claudewidget.ui.formatHoursApprox
import com.claudewidget.ui.formatLimitDay
import com.claudewidget.ui.formatMoneyShort
import com.claudewidget.ui.formatPaidRingLine
import com.claudewidget.ui.formatResetClock
import com.claudewidget.ui.formatRingPercent
import com.claudewidget.ui.formatRingTimeLine
import com.claudewidget.ui.formatSpendLine
import com.claudewidget.ui.paidLevelPercent
import com.claudewidget.ui.formatProductLine
import com.claudewidget.ui.formatResetDay
import com.claudewidget.ui.formatUpdatedAgo
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min
import androidx.glance.color.ColorProvider as DayNight

const val STALE_THRESHOLD_MS = 2 * 60 * 60 * 1000L // 2 hours

/** Max edge of a ring bitmap. Keeps the RemoteViews update well under the binder limit. */
private const val MAX_RING_PX = 220

/** Dash count for the paid-mode ring. */
private const val PAID_RING_DASHES = 20

/**
 * One responsive widget for all three picker entries (1×1 ring, 2×2, 4×2 planner).
 * The layout is chosen from the real size, so any instance can be resized.
 */
class ClaudeUsageWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val hasCreds = CredentialStore.loadSessionCookie(context) != null
        val cached = UsageRepository.getCached(context)
        val dynamic = SettingsStore.dynamicColorSupported && SettingsStore.wallpaperColors(context)
        provideContent {
            GlanceTheme {
                WidgetRoot(hasCreds = hasCreds, data = cached, dynamic = dynamic)
            }
        }
    }
}

private class Palette(
    val bg: ColorProvider,
    val onSurface: ColorProvider,
    val primary: ColorProvider,
    val track: ColorProvider,
    val amber: ColorProvider,
    val red: ColorProvider
) {
    fun level(percent: Int): ColorProvider = when (UsageColors.level(percent)) {
        UsageColors.Level.Normal -> primary
        UsageColors.Level.Warn -> amber
        UsageColors.Level.Critical -> red
    }

    /** Ring colour: primary while credits pay (not red: nothing is blocked), red when capped. */
    fun ring(percent: Int, paid: PaidMode): ColorProvider = when (paid) {
        PaidMode.Paid -> primary
        PaidMode.Capped -> red
        PaidMode.Off -> level(percent)
    }
}

/** Ring fill: full in paid and capped mode, else the session fraction. */
private fun ringFraction(session: Quota?, paid: PaidUsage): Float =
    if (paid.active) 1f else session?.fraction ?: 0f

/** Ring %: paid mode means a window is at 100%, so the ring says 100% even if the session doesn't. */
private fun ringPercent(session: Quota?, paid: PaidUsage): Int =
    if (paid.active) 100 else session?.percent ?: 0

@Composable
private fun palette(dynamic: Boolean): Palette {
    val amber = DayNight(day = UsageColors.AmberLight, night = UsageColors.AmberDark)
    val red = DayNight(day = UsageColors.RedLight, night = UsageColors.RedDark)
    return if (dynamic) {
        Palette(
            bg = GlanceTheme.colors.widgetBackground,
            onSurface = GlanceTheme.colors.onSurface,
            primary = GlanceTheme.colors.primary,
            track = GlanceTheme.colors.secondaryContainer,
            amber = amber, red = red
        )
    } else {
        Palette(
            bg = DayNight(day = UsageColors.NeutralBgLight, night = UsageColors.NeutralBgDark),
            onSurface = DayNight(day = UsageColors.NeutralOnSurfaceLight, night = UsageColors.NeutralOnSurfaceDark),
            primary = DayNight(day = UsageColors.NeutralPrimaryLight, night = UsageColors.NeutralPrimaryDark),
            track = DayNight(day = UsageColors.NeutralTrackLight, night = UsageColors.NeutralTrackDark),
            amber = amber, red = red
        )
    }
}

private fun ColorProvider.argb(context: Context): Int = getColor(context).toArgb()

@Composable
private fun WidgetRoot(hasCreds: Boolean, data: UsageData?, dynamic: Boolean) {
    val p = palette(dynamic)
    val context = LocalContext.current
    val size = LocalSize.current
    val w = if (size.width.value > 0f) size.width.value else 110f
    val h = if (size.height.value > 0f) size.height.value else 110f
    val open: Action = actionStartActivity(Intent(context, MainActivity::class.java))

    val compact = w < 140f || h < 120f
    when {
        !hasCreds -> Message(p, open, if (compact) "Sign in" else "Tap to sign in", compact)
        data == null -> Message(p, open, "Loading…", compact)
        compact -> RingSmall(p, open, data, w, h)
        w >= 250f && h >= 130f -> Planner(p, open, data, w, h)
        else -> Medium(p, open, data, w, h)
    }
}

private fun text(p: Palette, sizeSp: Float, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Start) =
    TextStyle(color = p.onSurface, fontSize = sizeSp.sp, fontWeight = weight, textAlign = align)

@Composable
private fun Message(p: Palette, open: Action, msg: String, compact: Boolean) {
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .cornerRadius(if (compact) 999.dp else 24.dp)
            .background(p.bg).clickable(open),
        contentAlignment = Alignment.Center
    ) {
        Text(msg, style = text(p, if (compact) 11f else 13f, align = TextAlign.Center))
    }
}

// ─── 1×1: circular ring ─────────────────────────────────────────────

@Composable
private fun RingSmall(p: Palette, open: Action, data: UsageData, w: Float, h: Float) {
    val context = LocalContext.current
    val now = Instant.now()
    // The session, or the week on a plan with no session limit (Ultra).
    val session = data.snapshot.primary
    val weekRing = data.snapshot.weekIsPrimary
    val pace = data.snapshot.pace(now)
    val paid = data.snapshot.paid
    val scopedAlert = data.snapshot.scopedAlertPercent
    val d = (min(w, h) - 4f).coerceAtLeast(40f)
    val px = (d * context.resources.displayMetrics.density).toInt().coerceAtMost(MAX_RING_PX)
    val pct = ringPercent(session, paid)
    // "—" when the session is unknown (no limits list and no five_hour).
    val pctText = formatRingPercent(session, paid)

    // Badges are moot once a limit is reached and paid for. The weekly pace alert
    // (red) wins; otherwise a per-model limit at 90%+ shows amber, red when used up.
    val badge = when {
        paid.active -> null
        pace.alert -> p.red
        scopedAlert != null -> if (scopedAlert >= 100) p.red else p.amber
        else -> null
    }
    val bmp = drawRing(
        sizePx = px,
        fraction = ringFraction(session, paid),
        elapsed = session?.elapsedFraction(now),
        trackColor = p.track.argb(context),
        arcColor = p.ring(pct, paid.mode).argb(context),
        tickColor = p.onSurface.argb(context),
        haloColor = p.bg.argb(context),
        fillColor = p.bg.argb(context),
        badgeColor = badge?.argb(context),
        strokeRatio = 0.085f,
        dashes = if (paid.mode == PaidMode.Paid) PAID_RING_DASHES else 0
    )
    val line = formatPaidRingLine(paid)
        ?: if (pace.alert && pace.hoursToLimit != null) "Week ${formatHoursApprox(pace.hoursToLimit)}"
        else formatRingTimeLine(session, now, week = weekRing)
    val big = d >= 70f
    val description = when {
        paid.mode == PaidMode.Paid -> "Plan limit reached, paid usage $line"
        weekRing -> "Week $pct%, ${formatDuration(session?.timeLeft(now))} left"
        session == null -> "Session unknown"
        else -> "Session $pct%, $line"
    } + (if (scopedAlert != null && !paid.active) ", a model limit is at $scopedAlert%" else "")

    Box(modifier = GlanceModifier.fillMaxSize().clickable(open), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(bmp),
            contentDescription = description,
            modifier = GlanceModifier.size(d.dp),
            contentScale = ContentScale.Fit
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(pctText, style = text(p, if (big) 17f else 14f, FontWeight.Medium, TextAlign.Center), maxLines = 1)
            Text(line, style = text(p, if (big) 10f else 9f, align = TextAlign.Center), maxLines = 1)
        }
    }
}

// ─── 2×2: session ring + weekly bar ─────────────────────────────────

@Composable
private fun Medium(p: Palette, open: Action, data: UsageData, w: Float, h: Float) {
    val context = LocalContext.current
    val now = Instant.now()
    // The session, or the week on a plan with no session limit (Ultra).
    val session = data.snapshot.primary
    val weekRing = data.snapshot.weekIsPrimary
    // When the ring already shows the week, the bar under it would repeat it.
    val week = data.snapshot.week?.takeIf { !weekRing }
    val pad = 12f
    val contentW = w - 2 * pad
    val weekBlock = if (week != null) 6f + 15f + 3f + 8f else 0f
    val ringDp = min(contentW, h - 2 * pad - weekBlock).coerceIn(48f, 140f)
    val px = (ringDp * context.resources.displayMetrics.density).toInt().coerceAtMost(MAX_RING_PX)
    val paid = data.snapshot.paid
    val pct = ringPercent(session, paid)
    val pctText = formatRingPercent(session, paid)

    val bmp = drawRing(
        sizePx = px,
        fraction = ringFraction(session, paid),
        elapsed = session?.elapsedFraction(now),
        trackColor = p.track.argb(context),
        arcColor = p.ring(pct, paid.mode).argb(context),
        tickColor = p.onSurface.argb(context),
        haloColor = p.bg.argb(context),
        // 2x2 only: the ring is drawn larger, so a thinner tick (about 2.5 dp at 140 dp)
        // and a proportional halo keep it as fine as the other rings' ticks.
        tickWidthRatio = 0.18f,
        tickHaloRatio = 0.07f,
        dashes = if (paid.mode == PaidMode.Paid) PAID_RING_DASHES else 0
    )
    val line = formatPaidRingLine(paid) ?: formatRingTimeLine(session, now, week = weekRing)
    // "of $75" only when the large ring leaves room for a third line inside it.
    val ofLimit = paid.limit?.takeIf { paid.mode == PaidMode.Paid && ringDp >= 90f }
        ?.let { "of ${formatMoneyShort(it)}" }

    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp)
            .background(p.bg).padding(pad.dp).clickable(open),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(bmp),
                contentDescription = when {
                    paid.mode == PaidMode.Paid -> "Plan limit reached, paid usage $line"
                    weekRing -> "Week $pct%"
                    session == null -> "Session unknown"
                    else -> "Session $pct%"
                },
                modifier = GlanceModifier.size(ringDp.dp),
                contentScale = ContentScale.Fit
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(pctText, style = text(p, if (ringDp >= 90f) 22f else 17f, FontWeight.Medium, TextAlign.Center), maxLines = 1)
                Text(line, style = text(p, 11f, align = TextAlign.Center), maxLines = 1)
                if (ofLimit != null) {
                    Text(ofLimit, style = text(p, 10f, align = TextAlign.Center), maxLines = 1)
                }
            }
        }
        if (week != null) {
            Spacer(GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Week", style = text(p, 11f), maxLines = 1)
                Spacer(GlanceModifier.defaultWeight())
                Text("${week.percent}%", style = text(p, 11f, FontWeight.Medium), maxLines = 1)
            }
            Spacer(GlanceModifier.height(3.dp))
            Bar(p, week, contentW, 8f, now)
        }
    }
}

// ─── 4×2: weekly planner ────────────────────────────────────────────

@Composable
private fun Planner(p: Palette, open: Action, data: UsageData, w: Float, h: Float) {
    val context = LocalContext.current
    val now = Instant.now()
    val s = data.snapshot
    val session = s.session
    val padH = 16f
    val padV = 12f
    val contentW = w - 2 * padH
    val headerH = 28f
    val footerH = 16f
    val bodyH = h - 2 * padV - headerH - 6f - 4f - footerH

    // No session limit (Ultra): no 5-hour ring, the weekly bars take the full width.
    val showRing = !s.weekIsPrimary
    val ringColW = 100f
    val captionH = 32f // two 10sp lines: "5-hour" + "resets 4:30 PM"
    val ringDp = min(bodyH - captionH, 76f).coerceAtLeast(40f)
    val px = (ringDp * context.resources.displayMetrics.density).toInt().coerceAtMost(MAX_RING_PX)
    val paid = s.paid
    // This ring is labelled "5-hour", so it takes the paid style only when the session
    // itself is at 100%. A weekly limit shows in the Paid usage block alone.
    val sessionPaid = if (paid.active && (session?.utilization ?: 0.0) >= 100.0) paid.mode else PaidMode.Off
    val pct = session?.percent ?: 0
    val bmp = if (!showRing) null else drawRing(
        sizePx = px,
        fraction = session?.fraction ?: 0f,
        elapsed = session?.elapsedFraction(now),
        trackColor = p.track.argb(context),
        arcColor = p.ring(pct, sessionPaid).argb(context),
        tickColor = p.onSurface.argb(context),
        haloColor = p.bg.argb(context),
        dashes = if (sessionPaid == PaidMode.Paid) PAID_RING_DASHES else 0
    )

    val barRowH = 14f + 2f + 6f + 2f + 13f + 6f // label, bar, "Resets Tue 11 PM", gap
    val spendLine = formatSpendLine(paid)
    val spendLevel = paidLevelPercent(paid)
    val paidResets = paid.planResetsAt?.let {
        "Plan resets " + formatResetClock(it, now, is24Hour = android.text.format.DateFormat.is24HourFormat(context))
    } ?: "Plan limit reached"
    // Gap, "Paid usage  $1.80 of $75.00", thin bar (when there's a limit), "Plan resets 4:30 PM".
    val paidBlockH = if (paid.active) 6f + 14f + (if (spendLevel != null) 2f + 4f else 0f) + 2f + 13f else 0f
    // One extra 10sp line under the All-models bar when any product is above 0% of the limit.
    // In paid mode the Paid usage block gets the space first; otherwise unchanged.
    val productLine = formatProductLine(s.products)
        ?.takeIf { !paid.active || bodyH - paidBlockH - barRowH >= 2f + 13f }
    val productLineH = if (productLine != null) 2f + 13f else 0f
    val maxBars = floor((bodyH - productLineH - paidBlockH) / barRowH).toInt().coerceAtLeast(1)
    // Short on space: All models plus the most constrained per-model rows.
    val bars = plannerRows(s.weekly, maxBars)
    val barW = if (showRing) contentW - ringColW - 12f else contentW

    val pace = s.pace(now)
    val paceText = pace.limitAt?.let { "At this pace: weekly limit ~${formatLimitDay(it)}" }
        ?: "On pace"
    val footer = listOfNotNull(
        paceText,
        // In paid mode the spend has its own block above.
        if (paid.active) null else formatExtraUsage(s.spend, s.extra)
    ).joinToString(" · ")
    val resetText = when {
        session == null -> "—" // unknown: no limits list and no five_hour
        else -> session.resetsAt?.let {
            "resets " + android.text.format.DateFormat.getTimeFormat(context).format(Date.from(it))
        } ?: "not started"
    }

    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp)
            .background(p.bg).padding(horizontal = padH.dp, vertical = padV.dp).clickable(open)
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth().height(headerH.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Claude usage", style = text(p, 13f, FontWeight.Medium), maxLines = 1)
            Spacer(GlanceModifier.defaultWeight())
            Text(formatUpdatedAgo(data.fetchedAt), style = text(p, 11f), maxLines = 1)
            Spacer(GlanceModifier.width(4.dp))
            Image(
                provider = ImageProvider(R.drawable.ic_refresh),
                contentDescription = "Refresh",
                modifier = GlanceModifier.size(28.dp).padding(5.dp).clickable(actionRunCallback<ForceRefreshAction>()),
                colorFilter = ColorFilter.tint(p.onSurface)
            )
        }
        Spacer(GlanceModifier.height(6.dp))
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            if (bmp != null) {
                Column(
                    modifier = GlanceModifier.width(ringColW.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = GlanceModifier.size(ringDp.dp), contentAlignment = Alignment.Center) {
                        Image(
                            provider = ImageProvider(bmp),
                            contentDescription = if (session == null) "Session unknown" else "Session $pct%",
                            modifier = GlanceModifier.size(ringDp.dp),
                            contentScale = ContentScale.Fit
                        )
                        Text(formatRingPercent(session), style = text(p, if (ringDp >= 64f) 16f else 13f, FontWeight.Medium, TextAlign.Center), maxLines = 1)
                    }
                    Spacer(GlanceModifier.height(2.dp))
                    Text("5-hour", style = text(p, 10f, align = TextAlign.Center), maxLines = 1)
                    Text(resetText, style = text(p, 10f, align = TextAlign.Center), maxLines = 1)
                }
                Spacer(GlanceModifier.width(12.dp))
            }
            // Explicit fill + center so a short list of bars sits mid-height, not at the top.
            Column(
                modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bars.forEachIndexed { i, q ->
                    if (i > 0) Spacer(GlanceModifier.height(6.dp))
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(q.label, style = text(p, 11f), maxLines = 1)
                        Spacer(GlanceModifier.defaultWeight())
                        Text("${q.percent}%", style = text(p, 11f, FontWeight.Medium), maxLines = 1)
                    }
                    Spacer(GlanceModifier.height(2.dp))
                    Bar(p, q, barW, 6f, now)
                    Spacer(GlanceModifier.height(2.dp))
                    Text(formatResetDay(context, q.resetsAt), style = text(p, 10f), maxLines = 1)
                    if (q.key == "seven_day" && productLine != null) {
                        Spacer(GlanceModifier.height(2.dp))
                        Text(productLine, style = text(p, 10f), maxLines = 1)
                    }
                }
                if (paid.active) {
                    Spacer(GlanceModifier.height(6.dp))
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (paid.mode == PaidMode.Capped) "Cap hit" else "Paid usage", style = text(p, 11f), maxLines = 1)
                        Spacer(GlanceModifier.defaultWeight())
                        if (spendLine != null) {
                            Text(spendLine, style = text(p, 11f, FontWeight.Medium), maxLines = 1)
                        }
                    }
                    if (spendLevel != null) {
                        Spacer(GlanceModifier.height(2.dp))
                        FractionBar(p, (paid.percent!! / 100.0).toFloat(), p.level(spendLevel), barW, 4f)
                    }
                    Spacer(GlanceModifier.height(2.dp))
                    Text(paidResets, style = text(p, 10f), maxLines = 1)
                }
            }
        }
        Spacer(GlanceModifier.height(4.dp))
        Text(footer, style = text(p, 11f), maxLines = 1, modifier = GlanceModifier.fillMaxWidth().height(footerH.dp))
    }
}

/** Thin track-and-fill bar with no elapsed tick, for the paid-usage spend. */
@Composable
private fun FractionBar(p: Palette, fraction: Float, fill: ColorProvider, widthDp: Float, heightDp: Float) {
    val wDp = widthDp.coerceAtLeast(20f)
    val fillW = wDp * fraction.coerceIn(0f, 1f)
    Box(
        modifier = GlanceModifier.width(wDp.dp).height(heightDp.dp)
            .cornerRadius((heightDp / 2f).dp).background(p.track)
    ) {
        if (fillW > 0f) {
            Box(
                modifier = GlanceModifier.width(fillW.coerceAtLeast(heightDp).dp).fillMaxHeight()
                    .cornerRadius((heightDp / 2f).dp).background(fill)
            ) {}
        }
    }
}

/**
 * Progress bar built from Glance boxes (no bitmap): track, fill sized to the
 * fraction of the known width, and a 2dp tick at the elapsed position.
 */
@Composable
private fun Bar(p: Palette, q: Quota, widthDp: Float, heightDp: Float, now: Instant) {
    val wDp = widthDp.coerceAtLeast(20f)
    val fillW = wDp * q.fraction
    val tick = q.elapsedFraction(now)
    Box(
        modifier = GlanceModifier.width(wDp.dp).height(heightDp.dp)
            .cornerRadius((heightDp / 2f).dp).background(p.track)
    ) {
        if (fillW >= 1f) {
            Box(
                modifier = GlanceModifier.width(fillW.coerceAtLeast(heightDp).dp).fillMaxHeight()
                    .cornerRadius((heightDp / 2f).dp).background(p.level(q.percent))
            ) {}
        }
        if (tick != null) {
            Row(modifier = GlanceModifier.fillMaxSize()) {
                Spacer(GlanceModifier.width((wDp * tick - 1f).coerceIn(0f, wDp - 2f).dp))
                Box(modifier = GlanceModifier.width(2.dp).fillMaxHeight().background(p.onSurface)) {}
            }
        }
    }
}
