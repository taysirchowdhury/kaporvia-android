package com.kaporvia.android

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.LinearLayout
import android.content.res.ColorStateList
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.chip.Chip
import com.kaporvia.android.data.WardrobeFilter
import com.kaporvia.android.data.WardrobeSearch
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
import com.kaporvia.android.auth.NavigationRules
import com.kaporvia.android.auth.UiState
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlin.math.max
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.work.WorkInfo
import com.kaporvia.android.wardrobe.*
import com.kaporvia.android.data.local.ClothingItemEntity

class MainActivity : AppCompatActivity() {
    private val model: AuthViewModel by viewModels()
    private val wardrobe: WardrobeViewModel by viewModels()
    private var wardrobeAdapter: WardrobeAdapter? = null
    private var collectionAdapter: CollectionAdapter? = null
    private var studioController: StudioController? = null
    private var plannerController: com.kaporvia.android.planner.PlannerController? = null
    private val notificationPermission=registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        plannerController?.render(wardrobe.state.value, model.state.value.account?.userId, !model.state.value.busy && !wardrobe.state.value.busy && !wardrobe.state.value.loading && wardrobe.state.value.error==null)
    }
    private var chipKey: List<Any?> = emptyList()
    private val photos by lazy { com.kaporvia.android.data.photo.PhotoFiles(this) }
    private lateinit var wardrobeDialogs: WardrobeDialogs
    private data class PendingCreation(val owner: String, val screen: Screen, val button: Int)
    private var pendingCreation: PendingCreation? = null
    private var quickAddDialog: androidx.appcompat.app.AlertDialog? = null
    private var rendered: Screen? = null
    private lateinit var host: ViewGroup
    private val appearancePrefs by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = appearancePrefs.getInt("mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        host = findViewById(R.id.page_host)
        wardrobeDialogs = WardrobeDialogs(this, wardrobe) { model.restore() }
        findViewById<View>(R.id.nav_wardrobe).setOnClickListener { navigatePrimary(Screen.HOME) }
        findViewById<View>(R.id.nav_studio).setOnClickListener { navigatePrimary(Screen.STUDIO) }
        findViewById<View>(R.id.nav_planner).setOnClickListener { navigatePrimary(Screen.PLANNER) }
        findViewById<View>(R.id.nav_account).setOnClickListener { navigatePrimary(Screen.ACCOUNT) }
        findViewById<View>(R.id.nav_add).setOnClickListener { quickAdd() }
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
                if (state.busy || wardrobe.state.value.busy) return
                if (state.screen == Screen.PLANNER && plannerController?.back() == true) return
                when (state.screen) {
                    Screen.LOGIN, Screen.REGISTER -> model.navigate(Screen.WELCOME)
                    Screen.PROFILE -> model.navigate(Screen.ACCOUNT)
                    Screen.ACCOUNT, Screen.COLLECTIONS, Screen.STUDIO, Screen.PLANNER -> model.navigate(Screen.HOME)
                    else -> finish()
                }
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.state.collect { render(it) } }
                launch { wardrobe.state.collect { renderWardrobe(it) } }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        model.recheckAccount()
        if(rendered==Screen.PLANNER) renderWardrobe(wardrobe.state.value)
    }
    override fun onDestroy() {
        quickAddDialog?.dismiss()
        if (::wardrobeDialogs.isInitialized) wardrobeDialogs.dismiss()
        studioController?.close()
        plannerController?.close()
        super.onDestroy()
    }
    private fun navigatePrimary(screen: Screen) {
        if (model.state.value.busy || wardrobe.state.value.busy) return
        pendingCreation = null
        model.navigate(screen)
    }
    private fun canCreate(owner: String): Boolean {
        val auth = model.state.value
        val data = wardrobe.state.value
        return auth.account?.userId == owner && data.owner == owner &&
            NavigationRules.hasBottomNavigation(auth.screen) && !auth.busy && !data.busy && !data.loading && data.error == null
    }
    private fun quickAdd() {
        val owner = model.state.value.account?.userId ?: return
        if (!canCreate(owner)) return
        val labels = intArrayOf(R.string.add_clothing, R.string.collection_new, R.string.studio_new, R.string.nav_schedule_label, R.string.packing_new)
        quickAddDialog?.dismiss()
        quickAddDialog = MaterialAlertDialogBuilder(this).setTitle(R.string.nav_create_title)
            .setItems(labels.map { getString(it) }.toTypedArray()) { _, which ->
                if (canCreate(owner)) when (which) {
                    0 -> openClothing(null)
                    1 -> openCollection(null)
                    2 -> launchCreation(owner, Screen.STUDIO, R.id.studio_new)
                    3 -> launchCreation(owner, Screen.PLANNER, R.id.planner_edit)
                    4 -> launchCreation(owner, Screen.PLANNER, R.id.packing_new)
                }
            }.setNegativeButton(R.string.cancel, null).create()
        quickAddDialog?.show()
    }
    private fun launchCreation(owner: String, screen: Screen, button: Int) {
        if (!canCreate(owner)) return
        if (rendered == screen && model.state.value.screen == screen) {
            host.findViewById<View>(button)?.takeIf { it.isEnabled }?.performClick()
        } else {
            pendingCreation = PendingCreation(owner, screen, button)
            model.navigate(screen)
            if (model.state.value.screen != screen) pendingCreation = null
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
        if (pendingCreation?.owner != state.account?.userId || !NavigationRules.hasBottomNavigation(state.screen)) pendingCreation = null
        wardrobe.bind(state.account?.userId)
        if (rendered != state.screen) {
            quickAddDialog?.dismiss()
            wardrobeDialogs.dismiss()
            wardrobeAdapter = null
            collectionAdapter = null
            studioController?.close()
            studioController = null
            plannerController?.close()
            plannerController = null
            chipKey = emptyList()
            hideKeyboard()
            val layout = when (state.screen) {
                Screen.LOADING -> R.layout.screen_loading
                Screen.WELCOME -> R.layout.screen_welcome
                Screen.LOGIN, Screen.REGISTER -> R.layout.screen_auth
                Screen.HOME -> R.layout.screen_home
                Screen.COLLECTIONS -> R.layout.screen_collections
                Screen.STUDIO -> R.layout.screen_studio
                Screen.PLANNER -> R.layout.screen_planner
                Screen.ACCOUNT -> R.layout.screen_account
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
            if (state.screen != Screen.HOME) animatePage()
        }
        if (state.screen == Screen.ACCOUNT) {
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
        val showNav = NavigationRules.hasBottomNavigation(state.screen)
        findViewById<View>(R.id.wardrobe_nav).isVisible = showNav
        val selected = NavigationRules.selectedDestination(state.screen)
        for ((id, destination) in listOf(R.id.nav_wardrobe to Screen.HOME, R.id.nav_studio to Screen.STUDIO,
            R.id.nav_planner to Screen.PLANNER, R.id.nav_account to Screen.ACCOUNT)) {
            findViewById<View>(id).isSelected = selected == destination
        }
        if (showNav) {
            val offline = state.account?.offline == true
            host.findViewById<View>(R.id.offline_notice).isVisible = offline
            host.findViewById<View>(R.id.reconnect_account).isVisible = offline
            if (state.screen == Screen.ACCOUNT) host.findViewById<View>(R.id.edit_profile).isEnabled = !state.busy && !offline
            renderWardrobe(wardrobe.state.value)
            pendingCreation?.let { pending ->
                pendingCreation = null
                if (pending.screen == state.screen && canCreate(pending.owner)) {
                    host.findViewById<View>(pending.button)?.takeIf { it.isEnabled }?.performClick()
                }
            }
        }
    }
    private fun openCollection(card: com.kaporvia.android.data.CollectionCard?) {
        val owner = model.state.value.account?.userId ?: return
        val data = wardrobe.state.value
        if (model.state.value.busy || data.busy || data.loading || data.owner != owner || data.error != null) return
        if (card != null && card.snapshot.collection.userId != owner) return
        wardrobeDialogs.collection(owner,card,data.items)
    }
    private fun openClothing(item: ClothingItemEntity?) {
        val account = model.state.value.account ?: return
        val data = wardrobe.state.value
        if (model.state.value.busy || data.busy || data.loading || data.owner != account.userId || data.error != null) return
        if (item != null && item.userId != account.userId) return
        wardrobeDialogs.item(account.userId, item, data.categories)
    }
    private fun renderWardrobe(data: WardrobeState) {
        val auth = model.state.value
        val matching = data.owner != null && data.owner == auth.account?.userId
        val enabled = matching && !auth.busy && !data.busy && !data.loading && data.error == null
        findViewById<View>(R.id.nav_add).isEnabled = enabled
        findViewById<View>(R.id.nav_add).alpha = if (enabled) 1f else 0.45f
        for (id in intArrayOf(R.id.nav_wardrobe, R.id.nav_studio, R.id.nav_planner, R.id.nav_account)) {
            findViewById<View>(id).isEnabled = !auth.busy && !data.busy
        }
        if (rendered == Screen.PLANNER && auth.screen == Screen.PLANNER) {
            plannerController?.render(data,auth.account?.userId,enabled)
            host.findViewById<View>(R.id.sync_now).isEnabled=matching && !auth.busy && !data.busy
            renderSyncStatus(data,!matching || data.loading)
            return
        }
        if (rendered == Screen.STUDIO && auth.screen == Screen.STUDIO) {
            studioController?.render(data,enabled,matching)
            host.findViewById<View>(R.id.sync_now).isEnabled = matching && !auth.busy && !data.busy
            renderSyncStatus(data,!matching || data.loading)
            return
        }
        if (rendered == Screen.COLLECTIONS && auth.screen == Screen.COLLECTIONS) {
            val owner = data.owner
            val cards = if (owner != null && owner == auth.account?.userId) com.kaporvia.android.data.CollectionRules.cards(owner,data.collections,data.memberships,data.items) else emptyList()
            val loading = !matching || data.loading
            host.findViewById<View>(R.id.collection_progress).isVisible = loading
            host.findViewById<View>(R.id.collection_empty).isVisible = !loading && cards.isEmpty() && data.error == null
            host.findViewById<View>(R.id.collection_grid).isVisible = !loading && cards.isNotEmpty()
            host.findViewById<View>(R.id.collection_new).isEnabled = enabled
            host.findViewById<View>(R.id.wardrobe_tab_all).isEnabled = !auth.busy && !data.busy
            host.findViewById<View>(R.id.open_collections).isEnabled = !auth.busy && !data.busy
            host.findViewById<View>(R.id.sync_now).isEnabled = matching && !auth.busy && !data.busy
            text(R.id.collection_count).text = if (loading) getString(R.string.wardrobe_loading) else resources.getQuantityString(R.plurals.collection_count,cards.size,cards.size)
            collectionAdapter?.submitList(cards.map { card -> CollectionTile(card,card.items.firstOrNull { photos.ready(it.userId,it.id,it.photoStoragePath) }) })
            renderSyncStatus(data,loading)
            return
        }
        if (rendered != Screen.HOME || auth.screen != Screen.HOME) return
        host.findViewById<View>(R.id.open_collections).isEnabled = !auth.busy && !data.busy
        host.findViewById<View>(R.id.wardrobe_tab_all).isEnabled = !auth.busy && !data.busy
        val allItems = if (matching) data.items else emptyList()
        val filter = if (matching) data.filter else WardrobeFilter()
        val categories = if (matching) data.categories else emptyList()
        val items = WardrobeSearch.select(allItems, categories, filter)
        val search = input(R.id.wardrobe_search)
        if (search.text.toString() != filter.query) { search.setText(filter.query); search.setSelection(filter.query.length) }
        search.isEnabled = enabled
        host.findViewById<View>(R.id.wardrobe_filters).isEnabled = enabled
        host.findViewById<View>(R.id.clear_wardrobe_filters).isEnabled = enabled
        host.findViewById<View>(R.id.clear_wardrobe_filters).isVisible = filter != WardrobeFilter()
        val nextKey = listOf(data.owner, categories.map { it.id to it.name }, filter.categoryId, enabled)
        val chips = host.findViewById<LinearLayout>(R.id.wardrobe_category_chips)
        if (chipKey != nextKey) {
            chipKey = nextKey
            chips.removeAllViews()
            val choices = listOf<Pair<String?, String>>(null to getString(R.string.wardrobe_all)) + categories.map { it.id to it.name }
            for ((id, title) in choices) {
                val selected = filter.categoryId == id
                val chip = Chip(this).apply {
                    text = title
                    isCheckable = false
                    isSelected = selected
                    isEnabled = enabled
                    chipBackgroundColor = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, if (selected) R.color.accent else R.color.surface))
                    setTextColor(ContextCompat.getColor(this@MainActivity, if (selected) R.color.on_accent else R.color.ink))
                    chipStrokeColor = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.line))
                    chipStrokeWidth = resources.displayMetrics.density
                    setOnClickListener { data.owner?.let { owner -> wardrobe.filter(owner) { it.copy(categoryId = id) } } }
                }
                chips.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * resources.displayMetrics.density).toInt() })
            }
        }
        val loading = !matching || data.loading
        text(R.id.wardrobe_count).text = if (loading) getString(R.string.wardrobe_loading)
            else if (filter.active) getString(R.string.wardrobe_filtered_count, items.size, allItems.size)
            else resources.getQuantityString(R.plurals.wardrobe_pieces, allItems.size, allItems.size)
        host.findViewById<View>(R.id.wardrobe_progress).isVisible = loading
        host.findViewById<View>(R.id.wardrobe_empty).isVisible = !loading && allItems.isEmpty() && !filter.active && data.error == null
        host.findViewById<View>(R.id.wardrobe_no_results).isVisible = !loading && items.isEmpty() && filter.active && data.error == null
        text(R.id.wardrobe_filter_summary).apply {
            isVisible = filter.color != null || filter.occasion != null
            text = listOfNotNull(filter.color, filter.occasion).joinToString(" · ")
        }
        host.findViewById<View>(R.id.wardrobe_grid).isVisible = !loading && items.isNotEmpty()
        host.findViewById<View>(R.id.new_category).isEnabled = enabled
        host.findViewById<View>(R.id.wardrobe_empty_add).isEnabled = enabled
        host.findViewById<View>(R.id.sync_now).isEnabled = matching && !auth.busy && !data.busy
        val cats = data.categories.associate { it.id to it.name }
        wardrobeAdapter?.submitList(items.map { WardrobeCard(it, cats[it.categoryId] ?: getString(R.string.wardrobe_category_archived), photos.ready(it.userId,it.id,it.photoStoragePath)) })
        renderSyncStatus(data,loading)
    }
    private fun renderSyncStatus(data: WardrobeState, loading: Boolean) {
        val work = data.work
        val latest = work.filter { it.state.isFinished }.maxByOrNull { it.outputData.getLong("completedAt", 0L) }
        text(R.id.wardrobe_sync_status).text = when {
            data.error != null -> getString(data.error)
            loading -> ""
            work.any { it.state == WorkInfo.State.RUNNING } -> getString(R.string.wardrobe_syncing)
            data.pending > 0 && latest?.outputData?.getString("issue") == "conflict" -> getString(R.string.wardrobe_sync_conflict)
            data.pending > 0 -> getString(R.string.wardrobe_sync_pending, data.pending)
            work.any { !it.state.isFinished } -> getString(R.string.wardrobe_sync_queued)
            latest?.state == WorkInfo.State.FAILED -> getString(R.string.wardrobe_sync_failed)
            else -> getString(R.string.wardrobe_no_pending)
        }
    }
    private fun setInteractive(view: View, enabled: Boolean) {
        // Only interactive controls are affected; keep scroll and readable content available.
        if (view is android.widget.Button || view is android.widget.ImageButton || view is android.widget.EditText || view is com.google.android.material.textfield.TextInputLayout) view.isEnabled = enabled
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
                wardrobeAdapter = WardrobeAdapter(lifecycleScope) { openClothing(it) }
                host.findViewById<RecyclerView>(R.id.wardrobe_grid).apply {
                    layoutManager = GridLayoutManager(this@MainActivity, 2)
                    adapter = wardrobeAdapter
                }
                input(R.id.wardrobe_search).doAfterTextChanged { editable ->
                    val data = wardrobe.state.value
                    val value = editable?.toString().orEmpty()
                    if (value != data.filter.query) data.owner?.let { owner -> wardrobe.filter(owner) { it.copy(query = value) } }
                }
                click(R.id.wardrobe_filters) {
                    val data = wardrobe.state.value
                    data.owner?.let { owner -> wardrobeDialogs.filters(owner, data.items, data.filter) }
                }
                click(R.id.clear_wardrobe_filters) { wardrobe.state.value.owner?.let { owner -> wardrobe.filter(owner) { WardrobeFilter() } } }
                click(R.id.wardrobe_empty_add) { openClothing(null) }
                host.findViewById<View>(R.id.wardrobe_tab_all).isSelected = true
                click(R.id.wardrobe_tab_all) { navigatePrimary(Screen.HOME) }
                click(R.id.open_collections) { navigatePrimary(Screen.COLLECTIONS) }
                click(R.id.new_category) {
                    val owner = model.state.value.account?.userId
                    if (owner != null && wardrobe.state.value.owner == owner && !wardrobe.state.value.busy)
                        wardrobeDialogs.manageCategories(owner, wardrobe.state.value.categories)
                }
                click(R.id.sync_now) { model.state.value.account?.userId?.let { wardrobe.sync(it) } }
                click(R.id.reconnect_account) { model.restore() }
            }
            Screen.COLLECTIONS -> {
                collectionAdapter = CollectionAdapter(lifecycleScope) { openCollection(it) }
                host.findViewById<RecyclerView>(R.id.collection_grid).apply {
                    layoutManager = GridLayoutManager(this@MainActivity, 2)
                    adapter = collectionAdapter
                }
                host.findViewById<View>(R.id.open_collections).isSelected = true
                click(R.id.wardrobe_tab_all) { navigatePrimary(Screen.HOME) }
                click(R.id.open_collections) { navigatePrimary(Screen.COLLECTIONS) }
                click(R.id.collection_new) { openCollection(null) }
                click(R.id.sync_now) { model.state.value.account?.userId?.let { wardrobe.sync(it) } }
                click(R.id.reconnect_account) { model.restore() }
            }
            Screen.PLANNER -> {
                plannerController=com.kaporvia.android.planner.PlannerController(this,host,wardrobe,{ model.restore() }) {
                    if(android.os.Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED &&
                        (!appearancePrefs.getBoolean("notification_requested",false) || shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS))) {
                        appearancePrefs.edit().putBoolean("notification_requested",true).apply()
                        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName))
                }
                click(R.id.sync_now) { model.state.value.account?.userId?.let { wardrobe.sync(it) } }
                click(R.id.reconnect_account) { model.restore() }
            }
            Screen.STUDIO -> {
                studioController = StudioController(this,host,wardrobe,lifecycleScope) { model.restore() }
                click(R.id.sync_now) { model.state.value.account?.userId?.let { wardrobe.sync(it) } }
                click(R.id.reconnect_account) { model.restore() }
            }
            Screen.ACCOUNT -> {
                click(R.id.edit_profile) { model.navigate(Screen.PROFILE) }
                click(R.id.reconnect_account) { model.restore() }
                click(R.id.sign_out) { confirmSignOut() }
            }
            Screen.PROFILE -> {
                val account = state.account ?: return
                input(R.id.profile_name).setText(account.profile.name)
                text(R.id.profile_email).text = account.email
                click(R.id.profile_back) { model.navigate(Screen.ACCOUNT) }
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
