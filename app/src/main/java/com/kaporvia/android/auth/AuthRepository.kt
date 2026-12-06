package com.kaporvia.android.auth

import android.content.Context
import com.kaporvia.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class Account(val userId: String, val email: String, val profile: Profile)

/** Serializes token rotation and stores refreshed credentials before subsequent requests. */
internal class AuthRepository(context: Context) {
    private val api = AuthApi()
    private val store = SessionStore(context.applicationContext, BuildConfig.SUPABASE_URL)
    private val mutex = Mutex()
    private var session: Session? = null

    private suspend fun <T> io(block: () -> T): T = mutex.withLock { withContext(Dispatchers.IO) { block() } }
    private fun persist(next: Session): Session {
        // Keep the new token in memory if persistence fails, enabling explicit sign-out/retry.
        session = next
        store.save(next)
        return next
    }
    private fun refresh(current: Session): Session {
        try { return persist(api.refresh(current)) }
        catch (e: ApiFailure) {
            if (e.code in setOf("refresh_token_not_found", "refresh_token_already_used", "session_not_found", "session_expired", "user_not_found", "invalid_grant") || e.status == 401 || e.status == 403) {
                session = null
                store.clear()
                throw SessionExpired()
            }
            throw e
        } catch (e: SessionExpired) {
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
        return try { block(active) }
        catch (e: ApiFailure) { if (e.status == 401) block(refresh(active)) else throw e }
    }
    private fun account(): Account = authenticated { Account(it.userId, it.email, api.profile(it)) }
    suspend fun restore(): Account? = io {
        if (!api.configured) throw ConfigurationFailure()
        val saved = session ?: store.load()
        if (saved == null) null else {
            // Restore only after the server validates and rotates the stored session.
            refresh(saved)
            account()
        }
    }
    suspend fun signIn(email: String, password: String): Account = io {
        persist(api.signIn(email, password)); account()
    }
    suspend fun signUp(name: String, email: String, password: String): Account = io {
        persist(api.signUp(name, email, password)); account()
    }
    suspend fun updateProfile(name: String, revision: Int): Account = io {
        authenticated { Account(it.userId, it.email, api.updateProfile(it, name, revision)) }
    }
    suspend fun reloadProfile(): Account = io { account() }
    suspend fun hasSession(): Boolean = io { session != null }
    suspend fun signOut(): Boolean = io {
        // Even if the network is down, remove private local credentials. Report remote failure.
        val loaded = runCatching { session ?: store.load() }
        val active = loaded.getOrNull()
        val revoked = if (active == null) loaded.isSuccess else runCatching {
            val fresh = if (AuthRules.needsRefresh(active.expiresAt, System.currentTimeMillis() / 1000)) api.refresh(active) else active
            api.signOut(fresh)
        }.isSuccess
        session = null
        store.clear()
        revoked
    }
}
