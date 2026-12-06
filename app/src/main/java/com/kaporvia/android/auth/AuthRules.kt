package com.kaporvia.android.auth

/** Pure rules, kept independent of Android and the network. */
object AuthRules {
    const val MIN_PASSWORD_LENGTH = 8
    const val MAX_NAME_LENGTH = 100
    fun validName(value: String) = value.trim().length in 1..MAX_NAME_LENGTH
    fun validEmail(value: String): Boolean {
        val email = value.trim()
        return email.length in 3..254 && Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(email)
    }
    fun validPassword(value: String) = value.length >= MIN_PASSWORD_LENGTH
    fun needsRefresh(expiresAtSeconds: Long, nowSeconds: Long) = expiresAtSeconds <= nowSeconds + 60
    fun validBackend(url: String, key: String) =
        Regex("https://[a-z0-9]+[.]supabase[.]co").matches(url) &&
            Regex("sb_publishable_[A-Za-z0-9_-]+").matches(key)
}
