package com.claudewidget.auth

import android.os.Bundle
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.claudewidget.settings.SettingsStore
import com.claudewidget.ui.AppTheme
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "LoginActivity"
        private const val LOGIN_URL = "https://claude.ai/login"
        val ORG_ID_REGEX = OrgIdPattern.REGEX

        // Hides the Google sign-in button (and the "or" divider) on the claude.ai login page.
        // Google OAuth doesn't work inside an embedded WebView, so the button only confuses.
        // Injected at document start where supported, so it runs before first paint: a CSS rule
        // hides anything carrying the marker class, and a MutationObserver marks matching
        // elements as React renders them. Observer callbacks run as microtasks, before the next
        // frame, so the button is never drawn. Guarded so the onPageFinished fallback is a no-op
        // when the document-start copy already ran.
        internal const val HIDE_GOOGLE_JS = """
            (function() {
              if (window.__cuwHideGoogle) return;
              window.__cuwHideGoogle = true;
              try {
                var CLS = 'cuw-hide-google';
                var STYLE_ID = 'cuw-hide-google-style';
                function ensureStyle() {
                  var root = document.head || document.documentElement;
                  if (!root || document.getElementById(STYLE_ID)) return;
                  var style = document.createElement('style');
                  style.id = STYLE_ID;
                  style.textContent = '.' + CLS + '{display:none !important;}';
                  root.appendChild(style);
                }
                function mark(el) {
                  if (!el.classList.contains(CLS)) el.classList.add(CLS);
                }
                function scan() {
                  ensureStyle();
                  var els = document.querySelectorAll('button, a, [role="button"]');
                  for (var i = 0; i < els.length; i++) {
                    if ((els[i].textContent || '').toLowerCase().indexOf('google') !== -1) mark(els[i]);
                  }
                  var dividers = document.querySelectorAll('p, span, div');
                  for (var j = 0; j < dividers.length; j++) {
                    if ((dividers[j].textContent || '').trim().toLowerCase() === 'or') mark(dividers[j]);
                  }
                }
                // Watches the document node itself, so it works before <html> exists. Marking
                // only unmarked elements means our own class changes settle after one pass.
                new MutationObserver(scan).observe(document, {
                  childList: true, subtree: true, characterData: true,
                  attributes: true, attributeFilter: ['class']
                });
                scan();
              } catch (e) {}
            })();
        """
    }

    private var capturedOrgId: String? = null
    private var loginHandled = false
    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        webView = WebView(this)
        setContent {
            val wallpaper by SettingsStore.wallpaperColorsFlow(applicationContext).collectAsState(initial = true)
            AppTheme(dynamic = wallpaper && SettingsStore.dynamicColorSupported) {
                LoginScreen(webView)
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true

        // Clear WebView cookies so the user can choose a different account
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url.toString()
                val match = ORG_ID_REGEX.find(url)
                if (match != null && capturedOrgId == null) {
                    capturedOrgId = match.groupValues[1]
                    Log.i(TAG, "Captured org ID: ${capturedOrgId?.take(8)}...")
                    // Org API calls prove the user is authenticated — save credentials
                    val cookie = CookieManager.getInstance().getCookie("https://claude.ai")
                    if (!cookie.isNullOrEmpty()) {
                        runOnUiThread { completeLogin(cookie) }
                    }
                }
                return null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Fallback for WebViews without document-start scripts (the button can flash
                // there). Where the document-start copy ran, the script's guard makes this a no-op.
                if (url != null && url.contains("claude.ai")) {
                    view?.evaluateJavascript(HIDE_GOOGLE_JS, null)
                }
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, HIDE_GOOGLE_JS, setOf("https://claude.ai"))
        }

        // Clear cache + history synchronously before we kick off cookie clearing
        webView.clearCache(true)
        webView.clearHistory()

        // removeAllCookies is async — loadUrl MUST run inside the callback so the
        // login page isn't loaded with stale session cookies (which cause claude.ai
        // to redirect to its marketing landing page instead of /login).
        cookieManager.removeAllCookies { _ ->
            cookieManager.flush()
            webView.loadUrl(LOGIN_URL)
        }
    }

    private fun completeLogin(cookie: String) {
        if (loginHandled) return
        loginHandled = true

        val orgId = capturedOrgId ?: return
        Log.i(TAG, "Saving credentials (org: ${orgId.take(8)}..., cookie length: ${cookie.length})")
        // Stop the page first so a late response can't set the cookie again.
        webView.stopLoading()
        webView.loadUrl("about:blank")
        lifecycleScope.launch {
            // Finish the write even if the activity is closed meanwhile.
            withContext(NonCancellable) { CredentialStore.save(applicationContext, cookie, orgId) }
            // The stored copy is the only one refreshes use, so drop the WebView's plaintext copy.
            webView.clearCache(true)
            WebViewData.clear {
                setResult(RESULT_OK)
                finish()
            }
        }
    }
}

/** The note sits above the page; the WebView takes the rest, clear of the system bars and keyboard. */
@Composable
private fun LoginScreen(webView: WebView) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Text(
                "Sign in with email or Apple. Google sign-in doesn't work inside apps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            )
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}
