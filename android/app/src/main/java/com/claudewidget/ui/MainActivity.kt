package com.claudewidget.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.unit.dp
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.claudewidget.auth.CredentialStore
import com.claudewidget.auth.WebViewData
import com.claudewidget.auth.LoginActivity
import com.claudewidget.data.PaidMode
import com.claudewidget.data.PaidUsage
import com.claudewidget.data.ProductUsage
import com.claudewidget.data.PromoCredit
import com.claudewidget.data.Quota
import com.claudewidget.data.RefreshFailure
import com.claudewidget.data.RefreshResult
import com.claudewidget.data.UsageData
import com.claudewidget.data.UsageRepository
import com.claudewidget.data.UsageSnapshot
import com.claudewidget.settings.SettingsStore
import com.claudewidget.widget.STALE_THRESHOLD_MS
import com.claudewidget.widget.forceWidgetUpdate
import com.claudewidget.worker.StaleCheckWorker
import com.claudewidget.worker.UsageFetchWorker
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.util.Date
import java.util.concurrent.TimeUnit

internal class UiState {
    var isLoggedIn by mutableStateOf(false)
    var usage by mutableStateOf<UsageData?>(null)
    var refreshing by mutableStateOf(false)
    /** "Now" for time-left text, taken on every refresh attempt so it recomputes each time. */
    var clock by mutableStateOf(Instant.now())
    /** The last refresh failed (app refreshes only); cleared by the next success. */
    var failure by mutableStateOf<FailedRefresh?>(null)
}

/** A failed refresh: when it happened and why. */
internal data class FailedRefresh(val at: Instant, val reason: RefreshFailure)

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private val ui = UiState()

    /** Bumped on every onStart and after login; each bump triggers a refresh. */
    private val refreshRequests = mutableIntStateOf(0)

    private val loginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            Log.i(TAG, "Login successful")
            refreshRequests.intValue++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Read before the first frame so a signed-in user doesn't see the sign-in screen flash.
        ui.isLoggedIn = runBlocking { CredentialStore.loadSessionCookie(this@MainActivity) } != null

        setContent {
            val context = LocalContext.current
            val wallpaperFlow = remember { SettingsStore.wallpaperColorsFlow(context) }
            val wallpaper by wallpaperFlow.collectAsState(initial = true)
            val scope = rememberCoroutineScope()
            val tick = refreshRequests.intValue

            // Launched in the screen scope so a new request can't cancel a fetch in flight.
            LaunchedEffect(tick) { scope.launch { refresh() } }

            AppTheme(dynamic = wallpaper && SettingsStore.dynamicColorSupported) {
                DashboardScreen(
                    ui = ui,
                    wallpaperColors = wallpaper,
                    onWallpaperColors = { enabled ->
                        scope.launch {
                            SettingsStore.setWallpaperColors(context, enabled)
                            forceWidgetUpdate(context)
                        }
                    },
                    onLogin = { loginLauncher.launch(Intent(context, LoginActivity::class.java)) },
                    onRefresh = { scope.launch { refresh() } },
                    onLogout = {
                        scope.launch {
                            CredentialStore.clear(context)
                            WebViewData.clear()
                            UsageRepository.clearCache(context)
                            forceWidgetUpdate(context)
                            ui.isLoggedIn = false
                            ui.usage = null
                            ui.failure = null
                        }
                    },
                    onCopyRaw = { scope.launch { copyRawData() } }
                )
            }
        }

        scheduleUsageFetch()
    }

    /** Opening the app (or returning to it from a widget tap) always refreshes. */
    override fun onStart() {
        super.onStart()
        refreshRequests.intValue++
    }

    private suspend fun refresh() {
        ui.clock = Instant.now()
        ui.isLoggedIn = CredentialStore.loadSessionCookie(this) != null
        if (ui.usage == null) ui.usage = UsageRepository.getCached(this)
        if (!ui.isLoggedIn || ui.refreshing) return
        ui.refreshing = true
        try {
            fetchOnce()
        } finally {
            ui.clock = Instant.now()
            ui.refreshing = false
        }
    }

    /** Copies the cached usage response body only; cookies and headers are never stored with it. */
    private suspend fun copyRawData() {
        val raw = UsageRepository.getCachedRaw(this)
        if (raw == null) {
            Toast.makeText(this, "No usage data yet", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Claude usage JSON", raw))
        Toast.makeText(this, "Usage data copied", Toast.LENGTH_SHORT).show()
    }

    private suspend fun fetchOnce() {
        when (val result = UsageRepository.fetchAndStore(this)) {
            is RefreshResult.Success -> {
                ui.usage = result.data
                ui.failure = null
                forceWidgetUpdate(this)
                val staleCheck = OneTimeWorkRequestBuilder<StaleCheckWorker>()
                    .setInitialDelay(STALE_THRESHOLD_MS, TimeUnit.MILLISECONDS)
                    .build()
                WorkManager.getInstance(this).enqueueUniqueWork(
                    "stale_check", ExistingWorkPolicy.REPLACE, staleCheck
                )
            }
            is RefreshResult.Failure -> {
                Log.w(TAG, "Refresh failed: ${result.reason}")
                if (CredentialStore.loadSessionCookie(this) == null) {
                    ui.isLoggedIn = false
                    ui.usage = null
                    ui.failure = null
                } else {
                    ui.failure = FailedRefresh(Instant.now(), result.reason)
                }
            }
        }
    }

    private fun scheduleUsageFetch() {
        val request = PeriodicWorkRequestBuilder<UsageFetchWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            UsageFetchWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}

// ─── Theme ──────────────────────────────────────────────────────────

@Composable
internal fun AppTheme(dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = UsageColors.NeutralPrimaryDark,
            background = Color(0xFF121314),
            surface = Color(0xFF121314),
            surfaceContainerLow = UsageColors.NeutralBgDark,
            secondaryContainer = UsageColors.NeutralTrackDark,
            onSurface = UsageColors.NeutralOnSurfaceDark,
            onBackground = UsageColors.NeutralOnSurfaceDark
        )
        else -> lightColorScheme(
            primary = UsageColors.NeutralPrimaryLight,
            background = Color(0xFFFAFAFB),
            surface = Color(0xFFFAFAFB),
            surfaceContainerLow = UsageColors.NeutralBgLight,
            secondaryContainer = UsageColors.NeutralTrackLight,
            onSurface = UsageColors.NeutralOnSurfaceLight,
            onBackground = UsageColors.NeutralOnSurfaceLight
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun levelColor(percent: Int): Color {
    val dark = isSystemInDarkTheme()
    return when (UsageColors.level(percent)) {
        UsageColors.Level.Normal -> MaterialTheme.colorScheme.primary
        UsageColors.Level.Warn -> UsageColors.amber(dark)
        UsageColors.Level.Critical -> UsageColors.red(dark)
    }
}

// ─── Screen ─────────────────────────────────────────────────────────

@Composable
private fun DashboardScreen(
    ui: UiState,
    wallpaperColors: Boolean,
    onWallpaperColors: (Boolean) -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onCopyRaw: () -> Unit
) {
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // Sized to fit a Pixel 9 Pro at default font/display size; still scrolls for larger fonts.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val data = ui.usage
            val is24 = android.text.format.DateFormat.is24HourFormat(context)
            val failure = ui.failure?.takeIf { ui.isLoggedIn }
            // Title row: "Updated …", "Refreshing…", or "Data from 10:21 AM" while the
            // refresh banner is up, right-aligned, small.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Claude usage", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                val status = when {
                    !ui.isLoggedIn -> null
                    ui.refreshing -> "Refreshing…"
                    failure != null -> data?.let { formatDataFrom(it.fetchedAt, is24Hour = is24) }
                    data != null -> formatUpdatedAgo(data.fetchedAt)
                    else -> null
                }
                if (status != null) {
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 8.dp).widthIn(max = 200.dp)
                    )
                }
            }

            if (failure != null) {
                RefreshBanner(formatRefreshBanner(failure.at, failure.reason, is24Hour = is24))
            }

            if (!ui.isLoggedIn) {
                AppCard {
                    Text("Sign in to see your usage", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Your Claude session stays on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            } else if (data != null) {
                val paid = data.snapshot.paid
                val headline = when (paid.mode) {
                    // "…until 4:30 PM, 51 min remaining", recomputed on each refresh.
                    PaidMode.Paid -> formatPaidHeadline(paid, ui.clock, is24Hour = is24)
                    PaidMode.Capped -> "Spend cap hit" +
                        (paid.planResetsAt?.let { ". Plan resets " + formatResetClock(it, is24Hour = is24) } ?: "")
                    // Only when the projection reaches 100% before the weekly reset.
                    PaidMode.Off -> data.snapshot.pace().limitAt?.let { at ->
                        "At this pace you'll run out " + formatRunOut(at, is24Hour = is24)
                    }
                }
                if (headline != null) {
                    Text(
                        headline,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
                // No session limit (Ultra): no session card, the week card says it all.
                if (!data.snapshot.weekIsPrimary) SessionCard(data)
                if (paid.active) PaidCard(paid)
                WeekCard(data.snapshot)
                // Promotional credits; hidden when none survive (unknown codenames, only announced).
                if (data.snapshot.promos.isNotEmpty()) PromoCard(data.snapshot.promos)
            } else {
                AppCard {
                    Text(if (ui.refreshing) "Loading…" else "No data yet", style = MaterialTheme.typography.bodyMedium)
                }
            }

            WallpaperRow(wallpaperColors, onWallpaperColors)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (ui.isLoggedIn) {
                    Button(onClick = onRefresh, enabled = !ui.refreshing, modifier = Modifier.weight(1f)) {
                        Text("Refresh now")
                    }
                    OutlinedButton(onClick = onLogout, modifier = Modifier.weight(1f)) {
                        Text("Sign out")
                    }
                } else {
                    Button(onClick = onLogin, modifier = Modifier.weight(1f)) { Text("Sign in") }
                }
            }

            // Long-press copies the cached usage JSON (response body only; no cookies or headers).
            val haptics = LocalHapticFeedback.current
            Text(
                "Refreshes every 15 min and whenever you open the app or tap a widget. " +
                    "Unofficial app, not made by Anthropic. Your data stays on this phone.\n" +
                    "Based on claude-widget by Stefanos Kontopoulos (MIT).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCopyRaw()
                        })
                    }
                    .semantics {
                        onLongClick(label = "Copy raw usage data") { onCopyRaw(); true }
                    }
            )
        }
    }
}

/** Full-width banner under the title: "Couldn't refresh at 10:27 AM · no connection". */
@Composable
private fun RefreshBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun AppCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }
}

@Composable
private fun SessionCard(data: UsageData) {
    val context = LocalContext.current
    val now = Instant.now()
    val session = data.snapshot.session
    val paid = data.snapshot.paid
    // The session ring takes the paid style only when the session itself is at 100%.
    val ringPaid = if (paid.active && session != null && session.utilization >= 100.0) paid.mode else PaidMode.Off
    AppCard {
        Text("Session", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        if (session == null) Row(verticalAlignment = Alignment.CenterVertically) {
            // Unknown: the response has no limits list and no five_hour. Not Ultra.
            Box(contentAlignment = Alignment.Center) {
                Ring(null, now, Modifier.size(96.dp))
                Text("—", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.width(20.dp))
            Text("Session unknown", style = MaterialTheme.typography.titleMedium)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                Ring(session, now, Modifier.size(96.dp), ringPaid)
                Text(formatSessionPercent(session), style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.width(20.dp))
            Column {
                Text("${formatDuration(session.timeLeft(now))} left", style = MaterialTheme.typography.titleLarge)
                val reset = session.resetsAt?.let {
                    "Resets " + android.text.format.DateFormat.getTimeFormat(context).format(Date.from(it))
                } ?: "Not started"
                Text(reset, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun WeekCard(s: UsageSnapshot) {
    val context = LocalContext.current
    val now = Instant.now()
    AppCard {
        Text("This week", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        if (s.weekly.isEmpty()) {
            Text("No weekly data", style = MaterialTheme.typography.bodyMedium)
        }
        s.weekly.forEachIndexed { i, q ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(q.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text("${q.percent}%", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            Bar(q, now)
            Spacer(Modifier.height(2.dp))
            Text(formatResetDay(context, q.resetsAt), style = MaterialTheme.typography.bodySmall)
            if (q.key == "seven_day" && s.activeProducts.isNotEmpty()) {
                ProductList(s.activeProducts)
            }
        }
        // In paid mode the spend has its own card above.
        if (!s.paid.active) formatExtraUsage(s.spend, s.extra)?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(6.dp))
        Text("Ticks = how much of the session or week has passed.", style = MaterialTheme.typography.bodySmall)
    }
}

/** "Paid usage": spend this month, a thin bar in the 75/90 colors, and when plan usage is back. */
@Composable
private fun PaidCard(paid: PaidUsage) {
    val context = LocalContext.current
    AppCard {
        Text(
            if (paid.mode == PaidMode.Capped) "Paid usage · cap hit" else "Paid usage",
            style = MaterialTheme.typography.titleSmall
        )
        formatSpendLine(paid)?.let {
            Spacer(Modifier.height(6.dp))
            Text("$it this month", style = MaterialTheme.typography.bodyMedium)
        }
        // Only when spend.balance is sent in the used/limit shape.
        formatCreditsLeft(paid)?.let {
            Spacer(Modifier.height(2.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        val level = paidLevelPercent(paid)
        val pct = paid.percent
        if (level != null && pct != null) {
            Spacer(Modifier.height(6.dp))
            val fill = levelColor(level)
            val track = MaterialTheme.colorScheme.secondaryContainer
            val fraction = (pct / 100.0).coerceIn(0.0, 1.0).toFloat()
            Canvas(modifier = Modifier.fillMaxWidth().height(4.dp)) {
                val r = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(track, Offset.Zero, size, r)
                if (fraction > 0f) {
                    drawRoundRect(fill, Offset.Zero, Size(maxOf(size.width * fraction, size.height), size.height), r)
                }
            }
        }
        paid.planResetsAt?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                "Plan resets " + formatResetClock(it, is24Hour = android.text.format.DateFormat.is24HourFormat(context)),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** "Covered for you": promotional dollar credits, each with a thin bar and its expiry. */
@Composable
private fun PromoCard(promos: List<PromoCredit>) {
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    AppCard {
        Text("Covered for you", style = MaterialTheme.typography.titleSmall)
        promos.forEach { promo ->
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(promo.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(formatPromoAmount(promo), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            val fill = levelColor(promo.percent)
            val track = MaterialTheme.colorScheme.secondaryContainer
            Canvas(modifier = Modifier.fillMaxWidth().height(4.dp)) {
                val r = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(track, Offset.Zero, size, r)
                if (promo.fraction > 0f) {
                    drawRoundRect(fill, Offset.Zero, Size(maxOf(size.width * promo.fraction, size.height), size.height), r)
                }
            }
            formatPromoDates(promo, is24Hour = is24)?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** The app's one setting, as a plain row (no card or heading). */
@Composable
private fun WallpaperRow(wallpaperColors: Boolean, onChange: (Boolean) -> Unit) {
    val supported = SettingsStore.dynamicColorSupported
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Wallpaper colors", style = MaterialTheme.typography.bodyLarge)
            if (!supported) {
                Text("Needs Android 12 or later", style = MaterialTheme.typography.bodySmall)
            }
        }
        Switch(checked = wallpaperColors && supported, onCheckedChange = onChange, enabled = supported)
    }
}

/**
 * Session ring. Paid: full, dashed, primary (same look as the widgets). Capped: full and red.
 * A null quota (session unknown) draws the empty track only.
 */
@Composable
private fun Ring(q: Quota?, now: Instant, modifier: Modifier, paid: PaidMode = PaidMode.Off) {
    val arc = when (paid) {
        PaidMode.Paid -> MaterialTheme.colorScheme.primary
        PaidMode.Capped -> UsageColors.red(isSystemInDarkTheme())
        PaidMode.Off -> levelColor(q?.percent ?: 0)
    }
    val fraction = if (paid != PaidMode.Off) 1f else q?.fraction ?: 0f
    val track = MaterialTheme.colorScheme.secondaryContainer
    val tickColor = MaterialTheme.colorScheme.onSurface
    // The card's colour, so the halo separates the tick from the arc and the track.
    val halo = MaterialTheme.colorScheme.surfaceContainerLow
    val elapsed = q?.elapsedFraction(now)
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.09f
        val inset = RingTick.inset(stroke)
        val d = size.minDimension - 2 * inset
        val topLeft = Offset(inset, inset)
        val arcSize = Size(d, d)
        drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        if (paid == PaidMode.Paid) {
            val seg = (Math.PI * d).toFloat() / 20f
            val dashes = PathEffect.dashPathEffect(floatArrayOf(seg * 0.68f, seg * 0.32f))
            drawArc(arc, -90f, 360f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt, pathEffect = dashes))
        } else if (fraction > 0.005f) {
            drawArc(arc, -90f, 360f * fraction, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        if (elapsed != null) {
            // About 2 dp wide on the 96 dp ring, like the bar tick.
            val t = RingTick.geometry(size.width / 2f, size.height / 2f, d / 2f, stroke, elapsed, widthRatio = 0.25f)
            for ((seg, col) in listOf(t.halo to halo, t.tick to tickColor)) {
                drawLine(col, Offset(seg.x0, seg.y0), Offset(seg.x1, seg.y1), strokeWidth = seg.width, cap = StrokeCap.Butt)
            }
        }
    }
}

@Composable
private fun Bar(q: Quota, now: Instant) {
    val fill = levelColor(q.percent)
    val track = MaterialTheme.colorScheme.secondaryContainer
    val tickColor = MaterialTheme.colorScheme.onSurface
    val elapsed = q.elapsedFraction(now)
    Canvas(modifier = Modifier.fillMaxWidth().height(12.dp)) {
        val barH = 8.dp.toPx()
        val top = (size.height - barH) / 2f
        val r = CornerRadius(barH / 2f, barH / 2f)
        drawRoundRect(track, Offset(0f, top), Size(size.width, barH), r)
        if (q.fraction > 0.005f) {
            drawRoundRect(fill, Offset(0f, top), Size(maxOf(size.width * q.fraction, barH), barH), r)
        }
        if (elapsed != null) {
            val tw = 2.dp.toPx()
            val x = (size.width * elapsed - tw / 2f).coerceIn(0f, size.width - tw)
            drawRect(tickColor, Offset(x, 0f), Size(tw, size.height))
        }
    }
}

/** "By product" rows from seven_day_breakdown: name, "% of limit", and a thin bar on that share. */
@Composable
private fun ProductList(rows: List<ProductUsage>) {
    Spacer(Modifier.height(8.dp))
    Text("By product", style = MaterialTheme.typography.labelLarge)
    rows.forEach { row ->
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(row.displayName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text("${row.limitPercent}% of limit", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(4.dp))
        val fill = levelColor(row.limitPercent)
        val track = MaterialTheme.colorScheme.secondaryContainer
        val fraction = (row.percentOfLimit / 100.0).coerceIn(0.0, 1.0).toFloat()
        Canvas(modifier = Modifier.fillMaxWidth().height(4.dp)) {
            val r = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(track, Offset.Zero, size, r)
            drawRoundRect(fill, Offset.Zero, Size(maxOf(size.width * fraction, size.height), size.height), r)
        }
    }
}
