package com.kaporvia.android

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.kaporvia.android.auth.AuthViewModel
import com.kaporvia.android.auth.Screen
import com.kaporvia.android.auth.UiState
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    private val model: AuthViewModel by viewModels()
    private var rendered: Screen? = null
    private lateinit var host: ViewGroup
    private val appearancePrefs by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = appearancePrefs.getInt("mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        host = findViewById(R.id.page_host)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, max(bars.bottom, ime.bottom))
            insets
        }
        findViewById<View>(R.id.appearance).setOnClickListener { chooseAppearance() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val state = model.state.value
                if (state.busy) return
                when (state.screen) {
                    Screen.LOGIN, Screen.REGISTER -> model.navigate(Screen.WELCOME)
                    Screen.PROFILE -> model.navigate(Screen.HOME)
                    else -> finish()
                }
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect { render(it) } }
        }
    }
    private fun chooseAppearance() {
        val modes = intArrayOf(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES)
        val labels = arrayOf(getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark))
        val current = modes.indexOf(appearancePrefs.getInt("mode", modes[0])).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this).setTitle(R.string.appearance_title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                appearancePrefs.edit().putInt("mode", modes[which]).apply()
                dialog.dismiss()
                delegate.localNightMode = modes[which]
            }.setNegativeButton(R.string.cancel, null).show()
    }
    private fun text(id: Int) = host.findViewById<TextView>(id)
    private fun input(id: Int) = host.findViewById<TextInputEditText>(id)
    private fun click(id: Int, action: () -> Unit) { host.findViewById<View>(id).setOnClickListener { action() } }
    private fun hideKeyboard() {
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0); it.clearFocus() }
    }
    private fun confirmSignOut() {
        MaterialAlertDialogBuilder(this).setTitle(R.string.confirm_logout)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.sign_out) { _, _ -> hideKeyboard(); model.signOut() }.show()
    }
    private fun render(state: UiState) {
        if (rendered != state.screen) {
            hideKeyboard()
            val layout = when (state.screen) {
                Screen.LOADING -> R.layout.screen_loading
                Screen.WELCOME -> R.layout.screen_welcome
                Screen.LOGIN, Screen.REGISTER -> R.layout.screen_auth
                Screen.HOME -> R.layout.screen_home
                Screen.PROFILE -> R.layout.screen_profile
                Screen.RESTORE -> R.layout.screen_restore
            }
            val inlineHeader = state.screen == Screen.WELCOME || state.screen == Screen.LOGIN || state.screen == Screen.REGISTER
            findViewById<View>(R.id.top_header).isVisible = !inlineHeader
            findViewById<View>(R.id.header_divider).isVisible = !inlineHeader
            host.removeAllViews()
            layoutInflater.inflate(layout, host, true)
            rendered = state.screen
            bind(state)
            animatePage()
        }
        if (state.screen == Screen.HOME) {
            val account = state.account ?: return
            text(R.id.account_name).text = account.profile.name.ifBlank { account.email }
            text(R.id.account_email).text = account.email
        }
        findViewById<View>(R.id.busy_bar).visibility = if (state.busy) View.VISIBLE else View.INVISIBLE
        val status = findViewById<TextView>(R.id.status_message)
        status.isVisible = state.message != null
        status.setTextColor(ContextCompat.getColor(this, if (state.isError) R.color.error else R.color.muted))
        if (state.message != null) status.setText(state.message) else status.text = ""
        findViewById<View>(R.id.appearance).isEnabled = !state.busy
        setInteractive(host, !state.busy)
        if (state.screen == Screen.HOME) {
            val offline = state.account?.offline == true
            host.findViewById<View>(R.id.offline_notice).isVisible = offline
            host.findViewById<View>(R.id.reconnect_account).isVisible = offline
            host.findViewById<View>(R.id.edit_profile).isEnabled = !state.busy && !offline
        }
    }
    private fun setInteractive(view: View, enabled: Boolean) {
        // Only interactive controls are affected; keep scroll and readable content available.
        if (view is android.widget.Button || view is android.widget.EditText || view is com.google.android.material.textfield.TextInputLayout) view.isEnabled = enabled
        if (view is ViewGroup) for (i in 0 until view.childCount) setInteractive(view.getChildAt(i), enabled)
    }
    private fun bind(state: UiState) {
        when (state.screen) {
            Screen.WELCOME -> {
                click(R.id.welcome_appearance) { chooseAppearance() }
                click(R.id.create_account) { model.navigate(Screen.REGISTER) }
                click(R.id.sign_in) { model.navigate(Screen.LOGIN) }
            }
            Screen.LOGIN, Screen.REGISTER -> {
                click(R.id.auth_appearance) { chooseAppearance() }
                val register = state.screen == Screen.REGISTER
                host.findViewById<View>(R.id.full_name_layout).isVisible = register
                host.findViewById<View>(R.id.confirm_password_layout).isVisible = register
                text(R.id.auth_kicker).setText(if (register) R.string.register_kicker else R.string.login_kicker)
                text(R.id.auth_title).setText(if (register) R.string.register_title else R.string.login_title)
                text(R.id.auth_body).setText(if (register) R.string.register_body else R.string.login_body)
                text(R.id.submit_auth).setText(if (register) R.string.create_account else R.string.sign_in)
                text(R.id.switch_auth).setText(if (register) R.string.switch_login else R.string.switch_register)
                input(R.id.password).setAutofillHints(if (register) "newPassword" else View.AUTOFILL_HINT_PASSWORD)
                if (register) host.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.password_layout).helperText = getString(R.string.password_hint)
                click(R.id.auth_back) { model.navigate(Screen.WELCOME) }
                click(R.id.switch_auth) { model.navigate(if (register) Screen.LOGIN else Screen.REGISTER) }
                click(R.id.submit_auth) {
                    hideKeyboard()
                    model.submit(input(R.id.full_name).text.toString(), input(R.id.email).text.toString(),
                        input(R.id.password).text.toString(), input(R.id.confirm_password).text.toString())
                }
            }
            Screen.HOME -> {
                click(R.id.edit_profile) { model.navigate(Screen.PROFILE) }
                click(R.id.reconnect_account) { model.restore() }
                click(R.id.sign_out) { confirmSignOut() }
            }
            Screen.PROFILE -> {
                val account = state.account ?: return
                input(R.id.profile_name).setText(account.profile.name)
                text(R.id.profile_email).text = account.email
                click(R.id.profile_back) { model.navigate(Screen.HOME) }
                click(R.id.save_profile) { hideKeyboard(); model.saveProfile(input(R.id.profile_name).text.toString()) }
            }
            Screen.RESTORE -> {
                click(R.id.retry) { model.restore() }
                click(R.id.restore_logout) { confirmSignOut() }
            }
            Screen.LOADING -> Unit
        }
    }
    private fun animatePage() {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val group = host.findViewById<ViewGroup>(R.id.page_content) ?: return
        val distance = 14f * resources.displayMetrics.density
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            child.alpha = 0f
            child.translationY = distance
            child.animate().alpha(1f).translationY(0f).setDuration(270L)
                .setStartDelay((i * 32L).coerceAtMost(180L)).start()
        }
    }
}
