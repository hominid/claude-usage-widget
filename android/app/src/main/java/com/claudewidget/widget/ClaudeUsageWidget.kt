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
import com.claudewidget.data.Quota
import com.claudewidget.data.UsageData
import com.claudewidget.data.UsageRepository
import com.claudewidget.settings.SettingsStore
import com.claudewidget.ui.MainActivity
import com.claudewidget.ui.UsageColors
import com.claudewidget.ui.formatDuration
import com.claudewidget.ui.formatExtraUsage
import com.claudewidget.ui.formatHoursApprox
import com.claudewidget.ui.formatResetDay
import com.claudewidget.ui.formatUpdatedAgo
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min
import androidx.glance.color.ColorProvider as DayNight

const val STALE_THRESHOLD_MS = 2 * 60 * 60 * 1000L // 2 hours

/** Max edge of a ring bitmap. Keeps the RemoteViews update well under the binder limit. */
private const val MAX_RING_PX = 220

/** 1×1 ring cap: 256² ARGB ≈ 256 KB per layout; Exact sends ~2 layouts, so ≈ 0.5 MB worst case. */
private const val MAX_SMALL_RING_PX = 256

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
}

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
    val session = data.snapshot.session
    val pace = data.snapshot.pace(now)
    // D = smaller reported edge minus the 5dp margin on each side. The bitmap is
    // drawn at D, but shown with fillMaxSize + Fit, so the ring follows the real
    // cell even when the launcher reports a smaller size than it draws.
    val d = (min(w, h) - 10f).coerceAtLeast(36f)
    val px = (d * context.resources.displayMetrics.density).toInt().coerceAtMost(MAX_SMALL_RING_PX)
    val pct = session?.percent ?: 0
    // Text sized from D, in dp terms: Glance only takes sp, so divide out the
    // user's font scale or large-font settings would push the text past the ring.
    val fontScale = context.resources.configuration.fontScale.coerceAtLeast(0.5f)
    val pctSp = 0.27f * d / fontScale
    val lineSp = 0.13f * d / fontScale
    val showLine = d >= 64f

    val bmp = drawRing(
        sizePx = px,
        fraction = session?.fraction ?: 0f,
        elapsed = session?.elapsedFraction(now),
        trackColor = p.track.argb(context),
        arcColor = p.level(pct).argb(context),
        dotColor = p.onSurface.argb(context),
        dotOutlineColor = p.bg.argb(context),
        fillColor = p.bg.argb(context),
        badgeColor = if (pace.alert) p.red.argb(context) else null,
        strokeRatio = 0.07f
    )
    val line = if (pace.alert && pace.hoursToLimit != null) "Week ${formatHoursApprox(pace.hoursToLimit)}"
    else formatDuration(session?.timeLeft(now))
    // The second line sits on a narrower chord of the inner circle; 0.13·D fits ~7
    // characters ("2h 30m"), so longer text ("Week ~18h") shrinks proportionally.
    val lineSpFit = if (line.length > 7) lineSp * 7f / line.length else lineSp

    Box(
        modifier = GlanceModifier.fillMaxSize().padding(5.dp).clickable(open),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(bmp),
            contentDescription = "Session $pct%, $line",
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$pct%", style = text(p, pctSp, FontWeight.Bold, TextAlign.Center), maxLines = 1)
            if (showLine) {
                Text(line, style = text(p, lineSpFit, align = TextAlign.Center), maxLines = 1)
            }
        }
    }
}

// ─── 2×2: session ring + weekly bar ─────────────────────────────────

@Composable
private fun Medium(p: Palette, open: Action, data: UsageData, w: Float, h: Float) {
    val context = LocalContext.current
    val now = Instant.now()
    val session = data.snapshot.session
    val week = data.snapshot.week
    val pad = 12f
    val contentW = w - 2 * pad
    val weekBlock = if (week != null) 6f + 15f + 3f + 8f else 0f
    val ringDp = min(contentW, h - 2 * pad - weekBlock).coerceIn(48f, 140f)
    val px = (ringDp * context.resources.displayMetrics.density).toInt().coerceAtMost(MAX_RING_PX)
    val pct = session?.percent ?: 0

    val bmp = drawRing(
        sizePx = px,
        fraction = session?.fraction ?: 0f,
        elapsed = session?.elapsedFraction(now),
        trackColor = p.track.argb(context),
        arcColor = p.level(pct).argb(context),
        dotColor = p.onSurface.argb(context),
        dotOutlineColor = p.bg.argb(context)
    )

    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp)
            .background(p.bg).padding(pad.dp).clickable(open),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(bmp),
                contentDescription = "Session $pct%",
                modifier = GlanceModifier.size(ringDp.dp),
                contentScale = ContentScale.Fit
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$pct%", style = text(p, if (ringDp >= 90f) 22f else 17f, FontWeight.Medium, TextAlign.Center), maxLines = 1)
                Text(formatDuration(session?.timeLeft(now)), style = text(p, 11f, align = TextAlign.Center), maxLines = 1)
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

    val ringColW = 100f
    val captionH = 32f // two 10sp lines: "5-hour" + "resets 4:30 PM"
    val ringDp = min(bodyH - captionH, 76f).coerceAtLeast(40f)
    val px = (ringDp * context.resources.displayMetrics.density).toInt().coerceAtMost(MAX_RING_PX)
    val pct = session?.percent ?: 0
    val bmp = drawRing(
        sizePx = px,
        fraction = session?.fraction ?: 0f,
        elapsed = session?.elapsedFraction(now),
        trackColor = p.track.argb(context),
        arcColor = p.level(pct).argb(context),
        dotColor = p.onSurface.argb(context),
        dotOutlineColor = p.bg.argb(context)
    )

    val barRowH = 14f + 2f + 6f + 2f + 13f + 6f // label, bar, "Resets Tue 11 PM", gap
    val maxBars = floor(bodyH / barRowH).toInt().coerceAtLeast(1)
    val bars = s.weekly.take(maxBars)
    val barW = contentW - ringColW - 12f

    val pace = s.pace(now)
    val paceText = pace.limitAt?.let { "At this pace: weekly limit ~${SimpleDateFormat("EEE", Locale.getDefault()).format(Date.from(it))}" }
        ?: "On pace"
    val footer = listOfNotNull(
        paceText,
        s.extra?.let { formatExtraUsage(it.isEnabled, it.usedCredits, it.monthlyLimit) }
    ).joinToString(" · ")
    val resetText = session?.resetsAt?.let {
        "resets " + android.text.format.DateFormat.getTimeFormat(context).format(Date.from(it))
    } ?: "not started"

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
            Column(
                modifier = GlanceModifier.width(ringColW.dp).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = GlanceModifier.size(ringDp.dp), contentAlignment = Alignment.Center) {
                    Image(
                        provider = ImageProvider(bmp),
                        contentDescription = "Session $pct%",
                        modifier = GlanceModifier.size(ringDp.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text("$pct%", style = text(p, if (ringDp >= 64f) 16f else 13f, FontWeight.Medium, TextAlign.Center), maxLines = 1)
                }
                Spacer(GlanceModifier.height(2.dp))
                Text("5-hour", style = text(p, 10f, align = TextAlign.Center), maxLines = 1)
                Text(resetText, style = text(p, 10f, align = TextAlign.Center), maxLines = 1)
            }
            Spacer(GlanceModifier.width(12.dp))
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
                }
            }
        }
        Spacer(GlanceModifier.height(4.dp))
        Text(footer, style = text(p, 11f), maxLines = 1, modifier = GlanceModifier.fillMaxWidth().height(footerH.dp))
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
