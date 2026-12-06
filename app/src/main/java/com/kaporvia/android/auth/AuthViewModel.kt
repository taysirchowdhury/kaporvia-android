package com.kaporvia.android.auth

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kaporvia.android.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

internal enum class Screen { LOADING, WELCOME, LOGIN, REGISTER, HOME, PROFILE, RESTORE }
internal data class UiState(val screen: Screen = Screen.LOADING, val busy: Boolean = false,
                            val account: Account? = null, val message: Int? = null,
                            val isError: Boolean = true)

internal class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = AuthRepository(app)
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    init { restore() }
    fun navigate(screen: Screen) {
        val current = mutable.value
        if (current.busy) return
        val allowed = when (current.screen) {
            Screen.WELCOME -> screen == Screen.LOGIN || screen == Screen.REGISTER
            Screen.LOGIN, Screen.REGISTER -> screen in setOf(Screen.LOGIN, Screen.REGISTER, Screen.WELCOME)
            Screen.HOME -> screen == Screen.PROFILE && current.account?.offline == false
            Screen.PROFILE -> screen == Screen.HOME
            else -> false
        }
        if (allowed) mutable.value = current.copy(screen = screen, message = null)
    }
    private fun error(id: Int) { mutable.value = mutable.value.copy(message = id, isError = true) }
    private fun home(account: Account, message: Int? = null) {
        mutable.value = UiState(Screen.HOME, account = account, message = message, isError = false)
    }
    private fun begin(action: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: SessionExpired) { mutable.value = UiState(Screen.LOGIN, message = R.string.session_expired) }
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
            try { home(repository.updateProfile(name.trim(), old.profile.revision), R.string.profile_saved) }
            catch (_: ProfileConflict) {
                val latest = repository.reloadProfile()
                // Return to home to show the latest server value before the user edits again.
                mutable.value = UiState(Screen.HOME, account = latest, message = R.string.profile_conflict)
            }
        }
    }
    fun signOut() = begin {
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
