package com.riyaz.rssmoneymanager

import android.content.Context
import androidx.biometric.BiometricManager
import java.security.MessageDigest

/**
 * Manages PIN code protection, Biometric (Fingerprint/Face) unlock preference,
 * and configurable Auto-Lock Interval starting from Immediately (0 seconds).
 */
class SecurityManager(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    data class LockIntervalOption(val millis: Long, val label: String)

    fun isPinLockSwitchOn(): Boolean = prefs.getBoolean(KEY_PIN_ENABLED, false)

    fun setPinLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PIN_ENABLED, enabled).apply {
            if (!enabled) remove(KEY_SESSION_UNLOCKED)
        }.apply()
    }

    fun markSessionUnlocked() {
        prefs.edit().putBoolean(KEY_SESSION_UNLOCKED, true).apply()
    }

    fun hasUnlockedSession(): Boolean =
        isPinEnabled() && prefs.getBoolean(KEY_SESSION_UNLOCKED, false)

    fun isPinEnabled(): Boolean = isPinLockSwitchOn() && hasPin()

    fun hasPin(): Boolean = prefs.getString(KEY_PIN_HASH, null) != null

    fun getPinLength(): Int = prefs.getInt(KEY_PIN_LENGTH, 4).let { if (it in 4..6) it else 4 }

    fun setPinLength(length: Int): Boolean {
        if (length !in 4..6) return false
        prefs.edit().putInt(KEY_PIN_LENGTH, length).apply()
        return true
    }

    fun setPin(pin: String, length: Int = getPinLength()): Boolean {
        if (length !in 4..6 || pin.length != length || pin.any { !it.isDigit() }) return false
        val hash = hashPin(pin)
        prefs.edit()
            .putString(KEY_PIN_HASH, hash)
            .putInt(KEY_PIN_LENGTH, length)
            .putBoolean(KEY_PIN_ENABLED, true)
            .putBoolean(KEY_SESSION_UNLOCKED, true)
            .apply()
        return true
    }

    fun verifyPin(pin: String): Boolean {
        val storedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false
        return storedHash == hashPin(pin)
    }

    fun disablePin(): Boolean {
        prefs.edit()
            .putBoolean(KEY_PIN_ENABLED, false)
            .putBoolean(KEY_BIOMETRIC_ENABLED, false)
            .remove(KEY_PIN_HASH)
            .remove(KEY_LAST_BACKGROUND_AT)
            .remove(KEY_MINIMIZED_LOCKED)
            .remove(KEY_SESSION_UNLOCKED)
            .apply()
        return true
    }

    fun isBiometricEnabled(): Boolean =
        prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun isBiometricAvailableOnDevice(): Boolean = runCatching {
        val manager = BiometricManager.from(context)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    /**
     * Lock interval in milliseconds. Defaults to 0L ("Immediately").
     */
    fun getLockIntervalMillis(): Long =
        prefs.getLong(KEY_LOCK_INTERVAL_MILLIS, 0L).coerceAtLeast(0L)

    fun setLockIntervalMillis(intervalMillis: Long) {
        prefs.edit().putLong(KEY_LOCK_INTERVAL_MILLIS, intervalMillis.coerceAtLeast(0L)).apply()
    }

    fun getLockIntervalLabel(): String {
        val current = getLockIntervalMillis()
        return LOCK_INTERVAL_OPTIONS.firstOrNull { it.millis == current }?.label ?: "Immediately"
    }

    fun recordBackgroundTimestamp(timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_BACKGROUND_AT, timestampMillis).apply()
    }

    fun clearBackgroundTimestamp() {
        prefs.edit().remove(KEY_LAST_BACKGROUND_AT).apply()
    }

    fun markMinimized() {
        if (isPinEnabled()) {
            prefs.edit()
                .putBoolean(KEY_MINIMIZED_LOCKED, true)
                .putLong(KEY_LAST_BACKGROUND_AT, System.currentTimeMillis())
                .apply()
        }
    }

    fun clearMinimized() {
        prefs.edit()
            .remove(KEY_MINIMIZED_LOCKED)
            .remove(KEY_LAST_BACKGROUND_AT)
            .apply()
    }

    fun shouldRequireUnlockOnResume(
        isSessionCurrentlyUnlocked: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isPinEnabled()) return false
        if (!isSessionCurrentlyUnlocked) return true

        val wasMinimized = prefs.getBoolean(KEY_MINIMIZED_LOCKED, false)
        val lastBg = prefs.getLong(KEY_LAST_BACKGROUND_AT, 0L)
        if (!wasMinimized && lastBg <= 0L) return false

        val interval = getLockIntervalMillis()
        if (interval == LOCK_INTERVAL_IMMEDIATELY) return true
        if (lastBg <= 0L) return false

        val elapsed = (nowMillis - lastBg).coerceAtLeast(0L)
        return elapsed >= interval
    }

    fun getSecuritySummary(): String {
        if (!isPinEnabled()) return "Off (Tap to set PIN & Biometric)"
        val bio = if (isBiometricEnabled()) "PIN + Fingerprint" else "PIN code"
        return "$bio • Lock: ${getLockIntervalLabel()}"
    }

    private fun hashPin(pin: String): String {
        val salt = "rss_money_mgr_salt_2026"
        val bytes = MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "money_manager_security"
        private const val KEY_PIN_ENABLED = "pin_lock_enabled"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_LENGTH = "pin_length"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_LOCK_INTERVAL_MILLIS = "lock_interval_millis"
        private const val KEY_LAST_BACKGROUND_AT = "last_background_at"
        private const val KEY_MINIMIZED_LOCKED = "min_locked_on_minimize"
        private const val KEY_SESSION_UNLOCKED = "session_unlocked"

        const val LOCK_INTERVAL_IMMEDIATELY = 0L
        const val LOCK_INTERVAL_30_SECONDS = 30_000L

        val LOCK_INTERVAL_OPTIONS = listOf(
            LockIntervalOption(LOCK_INTERVAL_IMMEDIATELY, "Immediately"),
            LockIntervalOption(LOCK_INTERVAL_30_SECONDS, "After 30 seconds"),
            LockIntervalOption(60_000L, "After 1 minute"),
            LockIntervalOption(300_000L, "After 5 minutes"),
            LockIntervalOption(900_000L, "After 15 minutes")
        )

        @Volatile
        private var INSTANCE: SecurityManager? = null

        fun getInstance(context: Context): SecurityManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: SecurityManager(context.applicationContext).also { INSTANCE = it }
            }
    }
}
