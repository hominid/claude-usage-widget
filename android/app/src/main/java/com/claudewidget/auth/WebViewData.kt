package com.claudewidget.auth

import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage

/**
 * Wipes what the sign-in WebView keeps on disk: cookies (including the claude.ai session
 * cookie, which otherwise stays in plaintext in the WebView cookie database) and web storage.
 * The app's own copy of the cookie lives only in [CredentialStore].
 */
object WebViewData {
    private const val TAG = "WebViewData"

    /** Call on the main thread. [onDone] runs once cookies are removed and flushed to disk. */
    fun clear(onDone: () -> Unit = {}) {
        try {
            WebStorage.getInstance().deleteAllData()
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                cookieManager.flush()
                onDone()
            }
        } catch (e: Exception) {
            // No WebView provider (being updated or disabled): nothing of ours to clear.
            Log.w(TAG, "Couldn't clear WebView data", e)
            onDone()
        }
    }
}
