package com.kaporvia.android

import com.kaporvia.android.auth.NavigationRules
import com.kaporvia.android.auth.Screen
import org.junit.Assert.*
import org.junit.Test

class NavigationRulesTest {
    private val primary = listOf(Screen.HOME, Screen.COLLECTIONS, Screen.STUDIO, Screen.PLANNER, Screen.ACCOUNT)

    @Test fun allPrimaryDestinationsAreReachableOnlineAndOffline() {
        for (offline in listOf(false, true)) for (from in primary) for (to in primary) {
            assertEquals(from != to, NavigationRules.canNavigate(from, to, true, offline))
        }
    }
    @Test fun unsignedUsersCannotNavigateBetweenPrivateDestinations() {
        for (from in primary) for (to in primary) assertFalse(NavigationRules.canNavigate(from, to, false, false))
        for (from in listOf(Screen.LOADING, Screen.WELCOME, Screen.LOGIN, Screen.REGISTER, Screen.RESTORE))
            for (to in primary) assertFalse(NavigationRules.canNavigate(from, to, false, false))
    }
    @Test fun collectionTabSharesWardrobeSelection() {
        assertEquals(Screen.HOME, NavigationRules.selectedDestination(Screen.COLLECTIONS))
        for (screen in primary) assertTrue(NavigationRules.hasBottomNavigation(screen))
        for (screen in Screen.values().filterNot { it in primary }) {
            assertFalse(NavigationRules.hasBottomNavigation(screen))
            assertNull(NavigationRules.selectedDestination(screen))
        }
    }
    @Test fun profileEditorRemainsOnlineAndAccountScoped() {
        assertTrue(NavigationRules.canNavigate(Screen.ACCOUNT, Screen.PROFILE, true, false))
        assertFalse(NavigationRules.canNavigate(Screen.ACCOUNT, Screen.PROFILE, true, true))
        assertFalse(NavigationRules.canNavigate(Screen.HOME, Screen.PROFILE, true, false))
        assertTrue(NavigationRules.canNavigate(Screen.PROFILE, Screen.ACCOUNT, true, true))
        assertFalse(NavigationRules.canNavigate(Screen.PROFILE, Screen.HOME, true, false))
    }
    @Test fun authenticationRoutesRemainUnchanged() {
        assertTrue(NavigationRules.canNavigate(Screen.WELCOME, Screen.LOGIN, false, false))
        assertTrue(NavigationRules.canNavigate(Screen.WELCOME, Screen.REGISTER, false, false))
        assertTrue(NavigationRules.canNavigate(Screen.LOGIN, Screen.REGISTER, false, false))
        assertTrue(NavigationRules.canNavigate(Screen.REGISTER, Screen.WELCOME, false, false))
        assertFalse(NavigationRules.canNavigate(Screen.RESTORE, Screen.LOGIN, false, false))
    }
}
