package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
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
    private val secureRandom = SecureRandom()

    fun isOnboardingCompleted(): Boolean =
        prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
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

    fun registerPendingAccount(displayName: String, email: String, password: String): RegisteredAccount {
        val normalized = normalizeEmail(email)
        val salt = generateSalt()
        val hash = sha256("$salt:$password")
        val now = System.currentTimeMillis()
        val account = RegisteredAccount(
            email = normalized,
            displayName = displayName.trim(),
            passwordHash = hash,
            salt = salt,
            verified = false,
            createdAtMillis = now,
            lastLoginAtMillis = now
        )
        upsertAccount(account)
        return account
    }

    fun verifyPassword(account: RegisteredAccount, password: String): Boolean {
        val candidate = sha256("${account.salt}:$password")
        return MessageDigest.isEqual(candidate.toByteArray(), account.passwordHash.toByteArray())
    }

    fun resetPassword(email: String, newPassword: String): RegisteredAccount? {
        val existing = findAccount(email) ?: return null
        val newSalt = generateSalt()
        val newHash = sha256("$newSalt:$newPassword")
        val updated = existing.copy(
            passwordHash = newHash,
            salt = newSalt,
            verified = true
        )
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
        // This method is called only after RSS Core has verified the purpose-bound login OTP.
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
        password: String? = null,
        verified: Boolean = true
    ): RegisteredAccount {
        val normalized = normalizeEmail(email)
        val existing = findAccount(normalized)
        val resolvedName = displayName.trim()
            .ifBlank { existing?.displayName.orEmpty().trim() }
            .ifBlank { deriveDisplayNameFromEmail(normalized) }
        val now = System.currentTimeMillis()
        val salt = if (!password.isNullOrBlank() || existing == null) generateSalt() else existing.salt
        val hash = when {
            !password.isNullOrBlank() -> sha256("$salt:$password")
            existing != null -> existing.passwordHash
            else -> sha256("$salt:${generateSalt()}")
        }
        val restored = RegisteredAccount(
            email = normalized,
            displayName = resolvedName,
            passwordHash = hash,
            salt = salt,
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
                put("passwordHash", a.passwordHash)
                put("salt", a.salt)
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
                            passwordHash = obj.optString("passwordHash"),
                            salt = obj.optString("salt"),
                            verified = obj.optBoolean("verified", false),
                            createdAtMillis = obj.optLong("createdAtMillis", 0L),
                            lastLoginAtMillis = obj.optLong("lastLoginAtMillis", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun normalizeEmail(email: String): String = email.trim().lowercase(Locale.US)

    companion object {
        private const val PREFS_NAME = "rss_auth_accounts"
        private const val KEY_ACCOUNTS_JSON = "accounts_json"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val KEY_CURRENT_EMAIL = "current_email"
        private const val KEY_CURRENT_NAME = "current_name"

    }
}
