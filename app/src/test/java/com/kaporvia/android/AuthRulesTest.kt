package com.kaporvia.android

import com.kaporvia.android.auth.AuthRules
import org.junit.Assert.*
import org.junit.Test

class AuthRulesTest {
    @Test fun nameLimits() {
        assertFalse(AuthRules.validName("   "))
        assertTrue(AuthRules.validName("  Amina  "))
        assertTrue(AuthRules.validName("x".repeat(100)))
        assertFalse(AuthRules.validName("x".repeat(101)))
    }
    @Test fun emailValidation() {
        assertTrue(AuthRules.validEmail("person+test@example.com"))
        assertFalse(AuthRules.validEmail("not-an-email"))
        assertFalse(AuthRules.validEmail("a b@example.com"))
        assertFalse(AuthRules.validEmail("a@b"))
    }
    @Test fun passwordLength() {
        assertFalse(AuthRules.validPassword("1234567"))
        assertTrue(AuthRules.validPassword("12345678"))
    }
    @Test fun refreshWindow() {
        assertTrue(AuthRules.needsRefresh(1060, 1000))
        assertFalse(AuthRules.needsRefresh(1061, 1000))
        assertTrue(AuthRules.needsRefresh(999, 1000))
    }
    @Test fun rejectsPrivilegedOrNonHostedConfiguration() {
        assertTrue(AuthRules.validBackend("https://abc.supabase.co", "sb_publishable_example"))
        assertFalse(AuthRules.validBackend("https://abc.supabase.co", "sb_secret_example"))
        assertFalse(AuthRules.validBackend("http://abc.supabase.co", "sb_publishable_example"))
        assertFalse(AuthRules.validBackend("https://abc.supabase.co.evil.example", "sb_publishable_example"))
        assertFalse(AuthRules.validBackend("", ""))
    }
}
