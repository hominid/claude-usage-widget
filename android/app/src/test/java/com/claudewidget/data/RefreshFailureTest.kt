package com.claudewidget.data

import com.claudewidget.ui.formatDataFrom
import com.claudewidget.ui.formatRefreshBanner
import com.claudewidget.ui.formatUpdatedAgo
import com.claudewidget.ui.refreshFailureText
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import javax.net.ssl.SSLPeerUnverifiedException

/** Typed refresh failures: HTTP codes and exceptions to reasons, and the app's banner text. */
class RefreshFailureTest {

    private val chicago = ZoneId.of("America/Chicago")
    // 2026-12-09 10:27 AM in Chicago.
    private val failedAt = Instant.parse("2026-12-09T16:27:00Z")

    @Test
    fun `http codes map to reasons`() {
        assertNull(RefreshFailure.fromHttp(200))
        assertNull(RefreshFailure.fromHttp(204))
        assertEquals(RefreshFailure.AuthExpired(401), RefreshFailure.fromHttp(401))
        assertEquals(RefreshFailure.AuthExpired(403), RefreshFailure.fromHttp(403))
        assertEquals(RefreshFailure.RateLimited, RefreshFailure.fromHttp(429))
        assertEquals(RefreshFailure.ServerError(500), RefreshFailure.fromHttp(500))
        assertEquals(RefreshFailure.ServerError(503), RefreshFailure.fromHttp(503))
        // Other HTTP errors keep their code too.
        assertEquals(RefreshFailure.ServerError(404), RefreshFailure.fromHttp(404))
    }

    @Test
    fun `401 and 403 still sign out, nothing else does`() {
        assertTrue(RefreshFailure.fromHttp(401)!!.signedOut)
        assertTrue(RefreshFailure.fromHttp(403)!!.signedOut)
        assertTrue(RefreshFailure.NotSignedIn.signedOut)
        for (f in listOf(
            RefreshFailure.NoConnection, RefreshFailure.RateLimited, RefreshFailure.ServerError(502),
            RefreshFailure.SecurityCheck, RefreshFailure.UnexpectedData
        )) assertFalse(f.toString(), f.signedOut)
    }

    @Test
    fun `network exceptions map to reasons`() {
        assertEquals(RefreshFailure.NoConnection, RefreshFailure.fromNetwork(UnknownHostException("claude.ai")))
        assertEquals(RefreshFailure.NoConnection, RefreshFailure.fromNetwork(ConnectException("refused")))
        assertEquals(RefreshFailure.NoConnection, RefreshFailure.fromNetwork(SocketTimeoutException("timeout")))
        // Pin failure: OkHttp's CertificatePinner throws SSLPeerUnverifiedException (an IOException).
        assertEquals(
            RefreshFailure.SecurityCheck,
            RefreshFailure.fromNetwork(SSLPeerUnverifiedException("Certificate pinning failure!"))
        )
        // Other I/O while talking to the server is still a connection problem.
        assertEquals(RefreshFailure.NoConnection, RefreshFailure.fromNetwork(SocketException("Connection reset")))
        assertEquals(RefreshFailure.NoConnection, RefreshFailure.fromNetwork(EOFException()))
        assertEquals(RefreshFailure.NoConnection, RefreshFailure.fromNetwork(IOException("unexpected end of stream")))
        assertEquals(RefreshFailure.UnexpectedData, RefreshFailure.fromNetwork(IllegalStateException()))
    }

    @Test
    fun `bodies that don't parse are unexpected data`() {
        // What UsageParser throws for these; the repository maps any parse exception to UnexpectedData.
        for (body in listOf("", "<html>Just a moment…</html>", "[1,2]", "\"usage\"", "{\"five_hour\":")) {
            val thrown = runCatching { UsageParser.parse(body) }.exceptionOrNull()
            assertTrue("parse should throw for $body", thrown is SerializationException || thrown is ClassCastException)
        }
    }

    @Test
    fun `banner reasons`() {
        assertEquals("no connection", refreshFailureText(RefreshFailure.NoConnection))
        assertEquals("claude.ai is rate-limiting", refreshFailureText(RefreshFailure.RateLimited))
        assertEquals("claude.ai error 502", refreshFailureText(RefreshFailure.ServerError(502)))
        assertEquals("security check failed", refreshFailureText(RefreshFailure.SecurityCheck))
        assertEquals("unexpected data", refreshFailureText(RefreshFailure.UnexpectedData))
    }

    @Test
    fun `banner and header text`() {
        assertEquals(
            "Couldn't refresh at 10:27 AM · no connection",
            formatRefreshBanner(failedAt, RefreshFailure.NoConnection, chicago, Locale.US)
        )
        assertEquals(
            "Couldn't refresh at 10:27 · claude.ai error 503",
            formatRefreshBanner(failedAt, RefreshFailure.ServerError(503), chicago, Locale.US, is24Hour = true)
        )
        // The header names the time of the data still on screen, not of the failure.
        val fetchedAt = Instant.parse("2026-12-09T16:05:00Z").toEpochMilli()
        assertEquals("Data from 10:05 AM", formatDataFrom(fetchedAt, chicago, Locale.US))
        assertEquals("Data from 22:05", formatDataFrom(Instant.parse("2026-12-10T04:05:00Z").toEpochMilli(), chicago, Locale.US, is24Hour = true))
        // Normal state unchanged.
        assertEquals("Updated just now", formatUpdatedAgo(fetchedAt, fetchedAt + 30_000))
    }
}
