package com.kaporvia.android.auth

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kaporvia.android.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import com.kaporvia.android.data.sync.WardrobeWork
import java.io.IOException

internal enum class Screen { LOADING, WELCOME, LOGIN, REGISTER, HOME, COLLECTIONS, STUDIO, ACCOUNT, PROFILE, RESTORE }
internal data class UiState(val screen: Screen = Screen.LOADING, val busy: Boolean = false,
                            val account: Account? = null, val message: Int? = null,
                            val isError: Boolean = true)

internal class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = AuthRepository.get(app)
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    private var lastNetwork = repository.networkAvailable()
    init {
        restore()
        viewModelScope.launch {
            repository.invalidatedOwner.collect { owner ->
                if (owner != null && mutable.value.account?.userId == owner) {
                    WardrobeWork.stop(getApplication(), owner)
                    mutable.value = UiState(Screen.RESTORE, message = R.string.session_expired)
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(5_000)
                recheckAccount()
            }
        }
    }
    // Local access is checked in the mutation path as well as periodically while the UI is active.
    fun recheckAccount() {
        val current = mutable.value
        val account = current.account ?: return
        val owner = account.userId
        if (current.busy) return
        if (!repository.localAccess(owner)) { restore(); return }
        val connected = repository.networkAvailable()
        val changed = connected != lastNetwork
        lastNetwork = connected
        if (!connected && account.offline == false) {
            val screen = if (current.screen == Screen.PROFILE) Screen.ACCOUNT else current.screen
            mutable.value = current.copy(screen = screen, account = account.copy(offline = true))
        } else if (connected && changed && account.offline) {
            // Revalidate on connectivity recovery without replacing the editor or discarding a draft.
            viewModelScope.launch {
                try {
                    val verified = repository.restore()
                    val latest = mutable.value
                    if (verified != null && !verified.offline && latest.account?.userId == owner && !latest.busy) {
                        mutable.value = latest.copy(account = verified)
                        WardrobeWork.enqueue(getApplication(), owner)
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    if (!repository.localAccess(owner) && mutable.value.account?.userId == owner && !mutable.value.busy) restore()
                }
            }
        }
    }
    fun navigate(screen: Screen) {
        val current = mutable.value
        if (current.busy) return
        val allowed = when (current.screen) {
            Screen.WELCOME -> screen == Screen.LOGIN || screen == Screen.REGISTER
            Screen.LOGIN, Screen.REGISTER -> screen in setOf(Screen.LOGIN, Screen.REGISTER, Screen.WELCOME)
            Screen.HOME -> screen in setOf(Screen.ACCOUNT, Screen.COLLECTIONS, Screen.STUDIO)
            Screen.COLLECTIONS, Screen.STUDIO -> screen == Screen.HOME || screen == Screen.ACCOUNT
            Screen.ACCOUNT -> screen == Screen.HOME || (screen == Screen.PROFILE && current.account?.offline == false)
            Screen.PROFILE -> screen == Screen.ACCOUNT
            else -> false
        }
        if (allowed) mutable.value = current.copy(screen = screen, message = null)
    }
    private fun error(id: Int) { mutable.value = mutable.value.copy(message = id, isError = true) }
    private fun home(account: Account, message: Int? = null, screen: Screen = Screen.HOME) {
        lastNetwork = repository.networkAvailable()
        mutable.value = UiState(screen, account = account, message = message, isError = false)
        WardrobeWork.start(getApplication(), account.userId)
    }
    private fun begin(action: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: SessionExpired) {
                mutable.value.account?.userId?.let { WardrobeWork.stop(getApplication(), it) }
                mutable.value = UiState(Screen.LOGIN, message = R.string.session_expired)
            }
            catch (e: Exception) {
                val page = mutable.value.screen
                val needsReconnect = page == Screen.LOADING || page == Screen.RESTORE ||
                    (page in setOf(Screen.LOGIN, Screen.REGISTER) && repository.hasSession())
                if (needsReconnect) mutable.value = UiState(Screen.RESTORE, message = messageFor(e, page))
                else error(messageFor(e, page))
            } finally { mutable.value = mutable.value.copy(busy = false) }
        }
    }
    fun restore() = begin {
        mutable.value = UiState(Screen.LOADING, busy = true)
        val account = repository.restore()
        if (account == null) mutable.value = UiState(Screen.WELCOME) else home(account)
    }
    fun submit(name: String, email: String, password: String, confirmation: String) {
        val page = mutable.value.screen
        if (mutable.value.busy || page !in setOf(Screen.LOGIN, Screen.REGISTER)) return
        val registering = page == Screen.REGISTER
        if (registering && !AuthRules.validName(name)) return error(R.string.invalid_name)
        if (!AuthRules.validEmail(email)) return error(R.string.invalid_email)
        if (!AuthRules.validPassword(password)) return error(R.string.invalid_password)
        if (registering && password != confirmation) return error(R.string.password_mismatch)
        begin {
            val account = if (registering) repository.signUp(name.trim(), email.trim(), password)
                else repository.signIn(email.trim(), password)
            home(account)
        }
    }
    fun saveProfile(name: String) {
        val old = mutable.value.account ?: return
        if (mutable.value.busy || mutable.value.screen != Screen.PROFILE || old.offline) return
        if (!AuthRules.validName(name)) return error(R.string.invalid_name)
        begin {
            try { home(repository.updateProfile(name.trim(), old.profile.revision), R.string.profile_saved, Screen.ACCOUNT) }
            catch (_: ProfileConflict) {
                val latest = repository.reloadProfile()
                // Return to home to show the latest server value before the user edits again.
                mutable.value = UiState(Screen.ACCOUNT, account = latest, message = R.string.profile_conflict)
            }
        }
    }
    fun signOut() = begin {
        val owner = mutable.value.account?.userId ?: runCatching { repository.sessionOwner() }.getOrNull()
        mutable.value = UiState(Screen.LOADING, busy = true)
        owner?.let { WardrobeWork.stop(getApplication(), it) }
        val revoked = repository.signOut()
        mutable.value = UiState(Screen.WELCOME, message = if (revoked) null else R.string.signed_out_local, isError = !revoked)
    }
    private fun messageFor(e: Exception, page: Screen): Int = when (e) {
        is ConfigurationFailure -> R.string.config_error
        is SessionStorageFailure -> R.string.session_storage_error
        is ConfirmationRequired -> R.string.confirmation_required
        is ProfileMissing -> R.string.profile_missing
        is ApiFailure -> when {
            e.status == 429 -> R.string.rate_limited
            e.code in setOf("user_already_exists", "email_exists") -> R.string.signup_conflict
            e.code == "weak_password" -> R.string.password_weak
            e.code == "signup_disabled" -> R.string.signup_unavailable
            page == Screen.LOGIN && (e.status == 400 || e.status == 401) -> R.string.login_invalid
            else -> R.string.generic_error
        }
        is IOException -> R.string.network_error
        else -> R.string.generic_error
    }
}
