package com.claudewidget.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.claudewidget.auth.CredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

val Context.usageDataStore: DataStore<Preferences> by preferencesDataStore(name = "usage_data")

object UsageRepository {

    private val KEY_RESPONSE_JSON = stringPreferencesKey("response_json")
    private val KEY_FETCHED_AT = longPreferencesKey("fetched_at")
    private val KEY_CANARY = stringPreferencesKey("canary")

    private val httpClient = OkHttpClient.Builder()
        .certificatePinner(
            CertificatePinner.Builder()
                .add("claude.ai", "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=") // ISRG Root X1
                .add("claude.ai", "sha256/diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=") // ISRG Root X2
                .add("claude.ai", "sha256/sCkq5UWXjg+7mKu9lMhhYF5bGLsy7VI/UNW3tccdR7w=") // ISRG Root YE
                .build()
        )
        .build()

    /** Write a test value -- used in Phase 1 to verify DataStore is accessible */
    suspend fun writeCanary(context: Context, value: String) {
        context.usageDataStore.edit { prefs ->
            prefs[KEY_CANARY] = value
        }
    }

    /** Read back the canary value -- returns null if never written */
    suspend fun readCanary(context: Context): String? {
        val prefs = context.usageDataStore.data.first()
        return prefs[KEY_CANARY]
    }

    /**
     * Persist the raw response body. Storing the body (not a fixed model) keeps
     * quotas the app doesn't know about yet; older caches written as
     * {five_hour, seven_day} still parse, so an in-place upgrade keeps its data.
     */
    private suspend fun saveRaw(context: Context, body: String, fetchedAt: Long) {
        context.usageDataStore.edit { prefs ->
            prefs[KEY_RESPONSE_JSON] = body
            prefs[KEY_FETCHED_AT] = fetchedAt
        }
    }

    /** Clear cached usage data (called on sign-out) */
    suspend fun clearCache(context: Context) {
        context.usageDataStore.edit { it.clear() }
    }

    /**
     * The cached usage response body exactly as received (for "Copy raw data").
     * Only the JSON body is stored here; cookies and headers never are.
     */
    suspend fun getCachedRaw(context: Context): String? =
        context.usageDataStore.data.first()[KEY_RESPONSE_JSON]

    /** Read cached UsageData -- returns null if nothing is stored yet */
    suspend fun getCached(context: Context): UsageData? {
        val prefs = context.usageDataStore.data.first()
        val responseJson = prefs[KEY_RESPONSE_JSON] ?: return null
        val fetchedAt = prefs[KEY_FETCHED_AT] ?: System.currentTimeMillis()
        return try {
            UsageData(snapshot = UsageParser.parse(responseJson), fetchedAt = fetchedAt)
        } catch (e: Exception) {
            null
        }
    }

    // MARK: - Network

    suspend fun fetchAndStore(context: Context): Result<UsageData> = withContext(Dispatchers.IO) {
        val cookie = CredentialStore.loadSessionCookie(context)
            ?: return@withContext Result.failure(IllegalStateException("No session cookie"))
        val orgId = CredentialStore.loadOrgId(context)
            ?: return@withContext Result.failure(IllegalStateException("No org ID"))

        val url = "https://claude.ai/api/organizations/$orgId/usage"
        val request = Request.Builder()
            .url(url)
            .addHeader("Cookie", cookie)
            .build()

        return@withContext try {
            val response = httpClient.newCall(request).execute()
            response.use { r ->
                when (r.code) {
                    401, 403 -> {
                        CredentialStore.clear(context)
                        postAuthExpiredNotification(context)
                        Result.failure(IOException("Auth expired: ${r.code}"))
                    }
                    in 200..299 -> {
                        val body = r.body?.string()
                            ?: return@use Result.failure(IOException("Empty response body"))
                        val data = UsageData(snapshot = UsageParser.parse(body))
                        saveRaw(context, body, data.fetchedAt)
                        Result.success(data)
                    }
                    else -> Result.failure(IOException("HTTP ${r.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun postAuthExpiredNotification(context: Context) {
        val channelId = "auth_expired"
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            channelId, "Authentication Alerts", NotificationManager.IMPORTANCE_HIGH
        )
        manager.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Claude session expired")
            .setContentText("Tap to sign in again")
            .setAutoCancel(true)
            .build()
        manager.notify(1001, notification)
    }
}
