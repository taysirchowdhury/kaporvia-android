package com.kaporvia.android.auth

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OfflineSessionFormatTest {
    @Test fun oldSessionWithoutCacheRemainsReadable() {
        val session = Session("synthetic-access", "synthetic-refresh", UUID.randomUUID().toString(), "test@example.com", 100)
        val decoded = Session.decode(session.encode())
        assertEquals(session.userId, decoded.userId)
        assertNull(decoded.cachedProfile)
    }
    @Test fun cacheRoundTripsAndCanBeRemoved() {
        val session = Session("synthetic-access", "synthetic-refresh", UUID.randomUUID().toString(), "test@example.com", 100)
        val cache = CachedProfile(Profile("Test", 3), 90)
        val decoded = Session.decode(session.withCache(cache).encode())
        assertEquals(cache, decoded.cachedProfile)
        assertEquals(session.userId, decoded.userId)
        assertNull(Session.decode(decoded.withCache(null).encode()).cachedProfile)
    }
}
