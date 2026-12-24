package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class RegisteredAccount(
    val email: String,
    val displayName: String,
    val passwordHash: String,
    val salt: String,
    val verified: Boolean,
    val createdAtMillis: Long,
    val lastLoginAtMillis: Long
)

class AuthAccountStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        // One-time migration: remove legacy local password hashes/salts from existing installs.
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null).orEmpty()
        val parsed = runCatching { JSONArray(raw) }.getOrNull()
        if (parsed != null && (raw.contains("passwordHash") || raw.contains("\"salt\""))) {
            val sanitized = JSONArray()
            loadAccounts().forEach { account ->
                sanitized.put(JSONObject().apply {
                    put("email", account.email)
                    put("displayName", account.displayName)
                    put("verified", account.verified)
                    put("createdAtMillis", account.createdAtMillis)
                    put("lastLoginAtMillis", account.lastLoginAtMillis)
                })
            }
            prefs.edit().putString(KEY_ACCOUNTS_JSON, sanitized.toString()).apply()
        }
    }

    fun isOnboardingCompleted(): Boolean =
        prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    /** The product feature tour is shown after successful RSS Core registration/sign-in. */
    fun isFeatureTourCompleted(): Boolean =
        prefs.getBoolean(KEY_FEATURE_TOUR_DONE, false)

    fun setFeatureTourCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_FEATURE_TOUR_DONE, done).apply()
    }

    fun isSignedIn(): Boolean =
        prefs.getBoolean(KEY_SIGNED_IN, false) && currentEmail().isNotBlank()

    fun currentEmail(): String =
        prefs.getString(KEY_CURRENT_EMAIL, "").orEmpty()

    fun currentDisplayName(): String =
        prefs.getString(KEY_CURRENT_NAME, "").orEmpty()

    fun signOut() {
        prefs.edit()
            .putBoolean(KEY_SIGNED_IN, false)
            .remove(KEY_CURRENT_EMAIL)
            .remove(KEY_CURRENT_NAME)
            .apply()
        runCatching { RssKitAccountClient(appContext).clearSession() }
        runCatching { GoogleDriveSyncManager.clearConnectedAccount(appContext) }
    }

    fun findAccount(email: String): RegisteredAccount? {
        val normalized = normalizeEmail(email)
        return loadAccounts().firstOrNull { it.email == normalized }
    }

    /** Account identity cache only. RSS Core is the sign-in authority for both password and OTP authentication. */
    fun registerPendingAccount(displayName: String, email: String, @Suppress("UNUSED_PARAMETER") password: String = ""): RegisteredAccount {
        val normalized = normalizeEmail(email)
        val now = System.currentTimeMillis()
        val account = RegisteredAccount(
            email = normalized,
            displayName = displayName.trim(),
            passwordHash = "",
            salt = "",
            verified = false,
            createdAtMillis = now,
            lastLoginAtMillis = now
        )
        upsertAccount(account)
        return account
    }

    /** Legacy password verifiers are intentionally never used for Money Manager sign-in. */
    fun verifyPassword(@Suppress("UNUSED_PARAMETER") account: RegisteredAccount, @Suppress("UNUSED_PARAMETER") password: String): Boolean = false

    /** Passwords are not stored on-device; RSS Money Manager sign-in is OTP-only. */
    fun resetPassword(email: String, @Suppress("UNUSED_PARAMETER") newPassword: String): RegisteredAccount? {
        val existing = findAccount(email) ?: return null
        val updated = existing.copy(passwordHash = "", salt = "", verified = true)
        upsertAccount(updated)
        return updated
    }

    fun markAccountVerifiedAndSignIn(email: String): RegisteredAccount? {
        val existing = findAccount(email) ?: return null
        val updated = existing.copy(
            verified = true,
            lastLoginAtMillis = System.currentTimeMillis()
        )
        upsertAccount(updated)
        prefs.edit()
            .putBoolean(KEY_SIGNED_IN, true)
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putString(KEY_CURRENT_EMAIL, updated.email)
            .putString(KEY_CURRENT_NAME, updated.displayName)
            .apply()
        return updated
    }

    fun recordReturningSignIn(email: String): RegisteredAccount? {
        val existing = findAccount(email) ?: return null
        // This method is called only after RSS Core has authenticated the returning account.
        val updated = existing.copy(verified = true, lastLoginAtMillis = System.currentTimeMillis())
        upsertAccount(updated)
        prefs.edit()
            .putBoolean(KEY_SIGNED_IN, true)
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putString(KEY_CURRENT_EMAIL, updated.email)
            .putString(KEY_CURRENT_NAME, updated.displayName)
            .apply()
        return updated
    }

    /**
     * Restores or syncs an existing RSS Core / email-verified account into local device storage
     * after app reinstall, clear data, or switching phones so users never have to re-register.
     */
    fun restoreOrSyncAccount(
        email: String,
        displayName: String = "",
        @Suppress("UNUSED_PARAMETER") password: String? = null,
        verified: Boolean = true
    ): RegisteredAccount {
        val normalized = normalizeEmail(email)
        val existing = findAccount(normalized)
        val resolvedName = displayName.trim()
            .ifBlank { existing?.displayName.orEmpty().trim() }
            .ifBlank { deriveDisplayNameFromEmail(normalized) }
        val now = System.currentTimeMillis()
        val restored = RegisteredAccount(
            email = normalized,
            displayName = resolvedName,
            passwordHash = "",
            salt = "",
            verified = verified || (existing?.verified == true),
            createdAtMillis = existing?.createdAtMillis ?: now,
            lastLoginAtMillis = existing?.lastLoginAtMillis ?: now
        )
        upsertAccount(restored)
        return restored
    }

    fun deriveDisplayNameFromEmail(email: String): String {
        val localPart = normalizeEmail(email).substringBefore("@")
        val tokens = localPart.split('.', '_', '-', '+')
            .map { token -> token.trim() }
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return "RSS User"
        return tokens.joinToString(" ") { token ->
            token.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }
    }

    private fun upsertAccount(account: RegisteredAccount) {
        val accounts = loadAccounts().filterNot { it.email == account.email }.toMutableList()
        accounts.add(account)
        val array = JSONArray()
        accounts.forEach { a ->
            array.put(JSONObject().apply {
                put("email", a.email)
                put("displayName", a.displayName)
                put("verified", a.verified)
                put("createdAtMillis", a.createdAtMillis)
                put("lastLoginAtMillis", a.lastLoginAtMillis)
            })
        }
        prefs.edit().putString(KEY_ACCOUNTS_JSON, array.toString()).apply()
    }

    private fun loadAccounts(): List<RegisteredAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        RegisteredAccount(
                            email = obj.optString("email"),
                            displayName = obj.optString("displayName"),
                            passwordHash = "",
                            salt = "",
                            verified = obj.optBoolean("verified", false),
                            createdAtMillis = obj.optLong("createdAtMillis", 0L),
                            lastLoginAtMillis = obj.optLong("lastLoginAtMillis", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun normalizeEmail(email: String): String = email.trim().lowercase(Locale.US)

    companion object {
        private const val PREFS_NAME = "rss_auth_accounts"
        private const val KEY_ACCOUNTS_JSON = "accounts_json"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_FEATURE_TOUR_DONE = "feature_tour_completed"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val KEY_CURRENT_EMAIL = "current_email"
        private const val KEY_CURRENT_NAME = "current_name"

    }
}
