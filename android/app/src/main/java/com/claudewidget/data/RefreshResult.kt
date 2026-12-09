package com.claudewidget.data

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLPeerUnverifiedException

/** Why a refresh failed. Every surface keeps showing the last good data. */
sealed class RefreshFailure {
    /** No session cookie or org ID stored: signed out. */
    data object NotSignedIn : RefreshFailure()

    /** 401 or 403: the session expired. Credentials are cleared, as before. */
    data class AuthExpired(val code: Int) : RefreshFailure()

    /** DNS failure, refused connection, timeout, or the connection dropped mid-response. */
    data object NoConnection : RefreshFailure()

    /** 429. */
    data object RateLimited : RefreshFailure()

    /** Any other non-2xx status, 5xx included. */
    data class ServerError(val code: Int) : RefreshFailure()

    /** SSLPeerUnverifiedException: the certificate didn't match the pinned ISRG keys. */
    data object SecurityCheck : RefreshFailure()

    /** A 2xx response that isn't a usage JSON object (parse error or empty body). */
    data object UnexpectedData : RefreshFailure()

    /** Signed out by this failure (or never signed in): nothing changes until the next sign-in. */
    val signedOut: Boolean get() = this is NotSignedIn || this is AuthExpired

    companion object {
        /**
         * HTTP status → failure; null for 2xx. 401/403 → [AuthExpired], 429 → [RateLimited],
         * anything else (5xx, 404, 3xx that wasn't followed) → [ServerError] with its code.
         */
        fun fromHttp(code: Int): RefreshFailure? = when (code) {
            in 200..299 -> null
            401, 403 -> AuthExpired(code)
            429 -> RateLimited
            else -> ServerError(code)
        }

        /**
         * A network-phase exception (connecting, sending, reading the body).
         * SSLPeerUnverifiedException is OkHttp's pin failure, so it's checked before the
         * other IOExceptions. UnknownHost, Connect and SocketTimeout are the named cases;
         * any other IOException (connection reset, stream closed early) is also a network
         * problem and reads as [NoConnection]. Anything else is [UnexpectedData].
         */
        fun fromNetwork(e: Throwable): RefreshFailure = when (e) {
            is SSLPeerUnverifiedException -> SecurityCheck
            is UnknownHostException, is ConnectException, is SocketTimeoutException -> NoConnection
            is IOException -> NoConnection
            else -> UnexpectedData
        }
    }
}

sealed class RefreshResult {
    data class Success(val data: UsageData) : RefreshResult()
    data class Failure(val reason: RefreshFailure) : RefreshResult()
}
