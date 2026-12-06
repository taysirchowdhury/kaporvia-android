package com.kaporvia.android.auth

import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal data class CachedProfile(val profile: Profile, val verifiedAt: Long)

internal object OfflineAccess {
    // Local access policy; this is NOT the lifetime of a server access token.
    const val MAX_AGE_SECONDS = 24L * 60 * 60

    fun isFresh(verifiedAt: Long, now: Long): Boolean =
        verifiedAt > 0 && now >= verifiedAt && now - verifiedAt < MAX_AGE_SECONDS

    fun isTransportFailure(error: Throwable): Boolean {
        val chain = generateSequence(error) { it.cause }.take(8).toList()
        if (chain.any { it is ApiFailure || it is SSLException }) return false
        return error is UnknownHostException || error is SocketException ||
            error is InterruptedIOException
    }
}
