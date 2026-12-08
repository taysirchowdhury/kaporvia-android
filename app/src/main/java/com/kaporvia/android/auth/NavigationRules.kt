package com.kaporvia.android.auth

internal enum class Screen { LOADING, WELCOME, LOGIN, REGISTER, HOME, COLLECTIONS, STUDIO, PLANNER, ACCOUNT, PROFILE, RESTORE }

/** HOME is the Wardrobe screen, not a separate dashboard. PROFILE is the profile editor. */
internal object NavigationRules {
    private val destinations = setOf(Screen.HOME, Screen.COLLECTIONS, Screen.STUDIO, Screen.PLANNER, Screen.ACCOUNT)
    fun hasBottomNavigation(screen: Screen) = screen in destinations
    fun selectedDestination(screen: Screen): Screen? = when (screen) {
        Screen.COLLECTIONS -> Screen.HOME
        in destinations -> screen
        else -> null
    }
    fun canNavigate(from: Screen, to: Screen, signedIn: Boolean, offline: Boolean): Boolean {
        if (from == to) return false
        return when (from) {
            Screen.WELCOME -> to == Screen.LOGIN || to == Screen.REGISTER
            Screen.LOGIN, Screen.REGISTER -> to in setOf(Screen.LOGIN, Screen.REGISTER, Screen.WELCOME)
            in destinations -> signedIn && (to in destinations ||
                (from == Screen.ACCOUNT && to == Screen.PROFILE && !offline))
            Screen.PROFILE -> signedIn && to == Screen.ACCOUNT
            else -> false
        }
    }
}
