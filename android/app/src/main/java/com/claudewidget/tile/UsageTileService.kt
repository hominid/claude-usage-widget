package com.claudewidget.tile

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.claudewidget.auth.CredentialStore
import com.claudewidget.data.PaidMode
import com.claudewidget.data.PaidUsage
import com.claudewidget.data.UsageRepository
import com.claudewidget.ui.MainActivity
import com.claudewidget.ui.formatTileSubtitle
import com.claudewidget.widget.drawRing
import com.claudewidget.worker.UsageFetchWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/**
 * Quick Settings tile "Claude": session % and time left from the cached usage,
 * then a one-time refresh while the shade is open. Tapping opens the app, which
 * refreshes again.
 */
class UsageTileService : TileService() {

    companion object {
        private const val TILE_REFRESH_WORK = "tile_refresh"
        private const val REFRESH_TIMEOUT_MS = 30_000L
        private const val ICON_PX = 96
        /** Same threshold as amber on the widgets. */
        private const val ACTIVE_AT_PERCENT = 75
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = scope.launch {
            render()
            val signedIn = CredentialStore.loadSessionCookie(applicationContext) != null
            if (!signedIn) return@launch

            val wm = WorkManager.getInstance(applicationContext)
            wm.enqueueUniqueWork(
                TILE_REFRESH_WORK,
                // KEEP: pulling the shade repeatedly doesn't cancel a fetch in flight.
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<UsageFetchWorker>().build()
            )
            // Wait for that fetch to finish (success, failure or cancel), then redraw.
            // The worker retries with backoff on network errors, so cap the wait.
            withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                wm.getWorkInfosForUniqueWorkFlow(TILE_REFRESH_WORK)
                    .first { infos -> infos.isNotEmpty() && infos.all { it.state.isFinished } }
            }
            render()
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { openApp() } else openApp()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private suspend fun render() {
        val tile = qsTile ?: return
        val signedIn = CredentialStore.loadSessionCookie(applicationContext) != null
        val snapshot = if (signedIn) UsageRepository.getCached(applicationContext)?.snapshot else null
        // The session, or the week on a plan with no session limit (Ultra).
        val session = snapshot?.primary
        val weekly = snapshot?.weekIsPrimary == true
        val paid = snapshot?.paid ?: PaidUsage.OFF
        val now = Instant.now()
        // With cached data but no session (and not Ultra), the session is unknown: "Session —".
        val subtitle = formatTileSubtitle(signedIn, session, now, paid, weekly = weekly, hasData = snapshot != null)
        val pct = session?.percent

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.label = "Claude"
            tile.subtitle = subtitle
        } else {
            tile.label = "Claude · $subtitle"
        }
        tile.contentDescription = "Claude usage, $subtitle"
        // Paid and capped are always ACTIVE, even when only the weekly window is at 100%.
        tile.state = if (paid.active || (pct != null && pct >= ACTIVE_AT_PERCENT)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        // Monochrome ring: alpha only, the system tints it for the tile state.
        tile.icon = Icon.createWithBitmap(
            drawRing(
                sizePx = ICON_PX,
                fraction = if (paid.active) 1f else session?.fraction ?: 0f,
                elapsed = null,
                trackColor = 0x55FFFFFF,
                arcColor = 0xFFFFFFFF.toInt(),
                tickColor = 0,
                haloColor = 0,
                strokeRatio = 0.16f,
                // Fewer, larger dashes than the widgets: the icon is small and monochrome.
                dashes = if (paid.mode == PaidMode.Paid) 12 else 0
            )
        )
        tile.updateTile()
    }
}
