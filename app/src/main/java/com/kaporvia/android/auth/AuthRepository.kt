package com.kaporvia.android.auth

import android.content.Context
import android.net.ConnectivityManager
import java.io.IOException
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import com.kaporvia.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class Account(val userId: String, val email: String, val profile: Profile,
                            val offline: Boolean = false)

/** Serializes token rotation and stores refreshed credentials before subsequent requests. */
internal class AuthRepository private constructor(context: Context) {
    companion object {
        @Volatile private var instance: AuthRepository? = null
        fun get(context: Context): AuthRepository = instance ?: synchronized(this) {
            instance ?: AuthRepository(context.applicationContext).also { instance = it }
        }
    }
    private val invalid = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val invalidatedOwner = invalid.asStateFlow()

    private val api = AuthApi()
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private fun noNetwork() = connectivity?.let { it.activeNetwork == null } == true
    private fun now() = System.currentTimeMillis() / 1000
    private val store = SessionStore(context.applicationContext, BuildConfig.SUPABASE_URL)
    private val mutex = Mutex()
    @Volatile private var session: Session? = null
    fun networkAvailable() = !noNetwork()

    private suspend fun <T> io(block: () -> T): T = mutex.withLock { withContext(Dispatchers.IO) { block() } }
    private fun persist(next: Session): Session {
        // Keep the new token in memory if persistence fails, enabling explicit sign-out/retry.
        session = next
        store.save(next)
        return next
    }
    private fun refresh(current: Session): Session {
        try { return persist(api.refresh(current).withCache(current.cachedProfile)) }
        catch (e: ApiFailure) {
            if (e.code in setOf("refresh_token_not_found", "refresh_token_already_used", "session_not_found", "session_expired", "user_not_found", "invalid_grant") || e.status == 401 || e.status == 403) {
                invalid.value = current.userId
                session = null
                store.clear()
                throw SessionExpired()
            }
            throw e
        } catch (e: SessionExpired) {
            invalid.value = current.userId
            session = null
            store.clear()
            throw e
        }
    }
    private fun current(): Session {
        val active = session ?: throw SessionExpired()
        return if (AuthRules.needsRefresh(active.expiresAt, System.currentTimeMillis() / 1000)) refresh(active) else active
    }
    private fun <T> authenticated(block: (Session) -> T): T {
        val active = current()
        return try {
            try { block(active) }
            catch (e: ApiFailure) {
                if (e.status != 401) throw e
                discardCache()
                block(refresh(active.withCache(null)))
            }
        } catch (e: ApiFailure) {
            if (e.status == 401 || e.status == 403) { invalid.value = active.userId; discardCache() }
            throw e
        } catch (e: ProfileMissing) {
            invalid.value = active.userId
            discardCache()
            throw e
        }
    }
    private fun verifiedAccount(active: Session, profile: Profile): Account {
        persist(active.withCache(CachedProfile(profile, now())))
        invalid.value = null
        return Account(active.userId, active.email, profile)
    }
    private fun account(): Account = authenticated { verifiedAccount(it, api.profile(it)) }
    private fun offlineAccount(active: Session): Account? {
        val cache = active.cachedProfile ?: return null
        if (!OfflineAccess.isFresh(cache.verifiedAt, now())) return null
        return Account(active.userId, active.email, cache.profile, offline = true)
    }
    private fun discardCache() {
        session?.takeIf { it.cachedProfile != null }?.let { persist(it.withCache(null)) }
    }
    suspend fun restore(): Account? = io {
        if (!api.configured) throw ConfigurationFailure()
        val saved = session ?: store.load()
        if (saved == null) null else {
            session = saved
            if (noNetwork()) {
                offlineAccount(saved) ?: throw IOException("No network and no recent verified account")
            } else {
                try {
                    refresh(saved)
                    account()
                } catch (e: ApiFailure) {
                    // Explicit HTTP rejection is never treated as offline authorization.
                    discardCache()
                    throw e
                } catch (e: ProfileMissing) {
                    discardCache()
                    throw e
                } catch (e: IOException) {
                    if (!OfflineAccess.isTransportFailure(e)) throw e
                    session?.let { offlineAccount(it) } ?: throw e
                }
            }
        }
    }
    suspend fun signIn(email: String, password: String): Account = io {
        persist(api.signIn(email, password)); account()
    }
    suspend fun signUp(name: String, email: String, password: String): Account = io {
        persist(api.signUp(name, email, password)); account()
    }
    suspend fun updateProfile(name: String, revision: Int): Account = io {
        authenticated { verifiedAccount(it, api.updateProfile(it, name, revision)) }
    }
    suspend fun reloadProfile(): Account = io { account() }
    suspend fun hasSession(): Boolean = io { session != null }
    // Workers never use another account's tokens or an offline-only authorization to call REST.
    private fun requireOwner(owner: String): Session {
        val active = session ?: store.load() ?: throw SessionExpired()
        if (active.userId != owner) throw SessionExpired()
        session = active
        return active
    }
    suspend fun verifyForSync(owner: String) = io {
        val active = requireOwner(owner)
        try {
            refresh(active)
            account()
        } catch (e: ApiFailure) {
            if (e.status in 400..499 && e.status != 429) {
                invalid.value = owner
                discardCache()
            }
            throw e
        }
    }
    suspend fun wardrobeRequest(owner: String, method: String, table: String, query: String,
                                body: JSONObject? = null): JSONArray = io {
        requireOwner(owner)
        val active = current()
        try { api.wardrobe(active, method, table, query, body) }
        catch (e: ApiFailure) {
            if (e.status != 401) throw e
            val fresh = refresh(active)
            try { api.wardrobe(fresh, method, table, query, body) }
            catch (second: ApiFailure) {
                if (second.status == 401) { invalid.value = owner; discardCache() }
                throw second
            }
        }
    }
    suspend fun photoRequest(owner: String, path: String, bytes: ByteArray? = null): ByteArray = io {
        requireOwner(owner)
        val active = current()
        try { api.photo(active,path,bytes) }
        catch (e: ApiFailure) {
            if (e.status != 401) throw e
            val fresh = refresh(active)
            try { api.photo(fresh,path,bytes) }
            catch (second: ApiFailure) {
                if (second.status == 401) { invalid.value = owner; discardCache() }
                throw second
            }
        }
    }
    // Bound to the current account; no network call here. This enforces the offline cache
    // limit when the app stays open and before a local wardrobe mutation.
    fun localAccess(owner: String): Boolean {
        // Authenticated UI already holds an in-memory session. Never block a local edit on HTTP.
        val active = session ?: return false
        return invalid.value != owner && active.userId == owner && active.cachedProfile?.let { OfflineAccess.isFresh(it.verifiedAt, now()) } == true
    }
    suspend fun sessionOwner(): String? = io { (session ?: store.load())?.userId }
    suspend fun signOut(): Boolean = io {
        // Even if the network is down, remove private local credentials. Report remote failure.
        val loaded = runCatching { session ?: store.load() }
        val active = loaded.getOrNull()
        session = null
        store.clear()
        // Local logout takes precedence. Never recreate cached credentials after clearing them.
        if (active == null) loaded.isSuccess else if (noNetwork()) false else runCatching {
            val fresh = if (AuthRules.needsRefresh(active.expiresAt, now())) api.refresh(active) else active
            api.signOut(fresh)
        }.isSuccess
    }
}
