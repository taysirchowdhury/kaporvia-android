package com.kaporvia.android

import com.kaporvia.android.auth.ApiFailure
import com.kaporvia.android.auth.OfflineAccess
import org.junit.Assert.*
import org.junit.Test
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.net.ConnectException
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

class OfflineAccessTest {
    @Test fun recentVerificationOnly() {
        val verified = 1_000_000L
        assertTrue(OfflineAccess.isFresh(verified, verified))
        assertTrue(OfflineAccess.isFresh(verified, verified + OfflineAccess.MAX_AGE_SECONDS - 1))
        assertFalse(OfflineAccess.isFresh(verified, verified + OfflineAccess.MAX_AGE_SECONDS))
        assertFalse(OfflineAccess.isFresh(verified, verified - 1))
        assertFalse(OfflineAccess.isFresh(0, verified))
    }
    @Test fun transportFailuresPermitLocalFallback() {
        assertTrue(OfflineAccess.isTransportFailure(UnknownHostException()))
        assertTrue(OfflineAccess.isTransportFailure(SocketTimeoutException()))
        assertTrue(OfflineAccess.isTransportFailure(ConnectException()))
    }
    @Test fun serverAndTlsFailuresDoNotPermitLocalFallback() {
        for (status in listOf(400, 401, 403, 429, 500)) {
            assertFalse(OfflineAccess.isTransportFailure(ApiFailure(status, "test")))
        }
        assertFalse(OfflineAccess.isTransportFailure(SSLHandshakeException("test")))
        assertFalse(OfflineAccess.isTransportFailure(IOException("unknown")))
        val wrapped = SocketTimeoutException().apply { initCause(SSLHandshakeException("test")) }
        assertFalse(OfflineAccess.isTransportFailure(wrapped))
    }
}
