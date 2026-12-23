package com.riyaz.rssmoneymanager

import android.content.Context
import android.provider.Settings
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** RSS KIT account adapter; RSS Core is the authoritative server behind it. */
class RssKitAccountClient @JvmOverloads constructor(
    private val context: Context,
    private val baseUrl: String = BASE_URL
) {
    companion object {
        const val BASE_URL = "https://rsscore.cv"
        private const val PROJECT_KEY = "rss-money-manager"
        private const val PREFS = "money_manager_account"
        private const val KEY_EMAIL = "email"
        private const val KEY_NAME = "display_name"
        private const val KEY_APP_KEY = "app_key"
        private const val KEY_CUSTOMER_ID = "customer_id"
        private const val KEY_VERIFICATION_EXPIRES = "verification_expires_at"
    }

    data class Result(
        val ok: Boolean,
        val message: String,
        val verificationPending: Boolean = false,
        val verified: Boolean = false,
        val registered: Boolean = false,
        val email: String = "",
        val displayName: String = "",
        val appKey: String = "",
        val customerId: String = "",
        val networkReachable: Boolean = true
    )

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun register(displayName: String, email: String, termsAccepted: Boolean): Result {
        val otp = requestOtp(email, displayName, "register", termsAccepted = termsAccepted)
        return Result(
            ok = otp.ok,
            message = otp.message,
            verificationPending = otp.ok,
            verified = false,
            registered = otp.ok,
            email = email.trim(),
            displayName = displayName.trim(),
            appKey = appKey(),
            customerId = customerId(),
            networkReachable = otp.retryAfterSeconds == 0
        )
    }

    data class OtpResult(
        val ok: Boolean,
        val message: String,
        val expiresInSeconds: Int = 0,
        val retryAfterSeconds: Int = 0,
        val email: String = "",
        val displayName: String = "",
        val appKey: String = "",
        val customerId: String = "",
        val resetToken: String = ""
    )

    /** Request an OTP generated, stored, delivered and rate-limited exclusively by RSS Core. */
    @JvmOverloads
    fun requestOtp(
        email: String,
        displayName: String,
        purpose: String,
        termsAccepted: Boolean = false
    ): OtpResult = runCatching {
        if (purpose == "register" && !termsAccepted) {
            return OtpResult(false, "Please accept the Terms & Privacy Policy.")
        }
        val payload = JSONObject()
            .put("email", email.trim())
            .put("display_name", displayName.trim())
            .put("purpose", purpose)
            .put("project_key", PROJECT_KEY)
            .put("device_model", AuthEmailService.resolveDeviceModelLabel())
            .put("os_system", AuthEmailService.resolveOsSystemLabel())
            .put("local_time", AuthEmailService.formatLocalDateTimeWithTimeZone())
        if (purpose == "register") {
            payload.put("terms_accepted", true)
        }
        val response = postJson("/api/v1/money-manager/otp/send", payload)
        OtpResult(
            ok = response.optBoolean("ok", false),
            message = response.optString("error").ifBlank { "A verification code was sent to your email." },
            expiresInSeconds = response.optInt("expiresInSeconds", 0),
            retryAfterSeconds = response.optInt("retryAfterSeconds", 0),
            email = response.optString("email", email.trim())
        )
    }.getOrElse { error ->
        OtpResult(false, error.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core is unavailable.")
    }

    /** Verify the challenge on RSS Core; the app never stores or compares an OTP. */
    fun verifyOtp(email: String, otp: String, purpose: String): OtpResult = runCatching {
        val response = postJson(
            "/api/v1/money-manager/otp/verify",
            JSONObject()
                .put("email", email.trim())
                .put("otp", otp.trim())
                .put("purpose", purpose)
                .put("project_key", PROJECT_KEY)
        )
        if (response.optBoolean("ok", false)) {
            saveAccount(response, fallbackEmail = email.trim(), fallbackName = response.optString("display_name"))
        }
        OtpResult(
            ok = response.optBoolean("ok", false),
            message = response.optString("error").ifBlank { "Email verification successful." },
            email = response.optString("email", email.trim()),
            displayName = response.optString("display_name"),
            appKey = response.optString("app_key"),
            customerId = response.optString("customer_id"),
            resetToken = response.optString("reset_token")
        )
    }.getOrElse { error ->
        OtpResult(false, error.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core is unavailable.")
    }

    /** Change the shared RSS Core password using the one-time reset authorization returned by OTP verification. */
    fun resetPassword(email: String, resetToken: String, newPassword: String): Result = runCatching {
        val response = postJson(
            "/api/v1/customer-auth/reset-password",
            JSONObject()
                .put("email", email.trim())
                .put("reset_token", resetToken)
                .put("new_password", newPassword)
                .put("project_key", PROJECT_KEY)
        )
        Result(
            ok = response.optBoolean("ok", false),
            message = response.optString("error").ifBlank { response.optString("message", "Password reset failed.") }
        )
    }.getOrElse { error ->
        Result(false, error.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core password reset service is unavailable.", networkReachable = false)
    }

    /** Authenticate against RSS Core; the password is never stored on this device. */
    fun loginWithPassword(email: String, password: String): Result = runCatching {
        require(validLoginEmail(email) && password.length in 8..256) {
            "Enter a valid email address and password (8-256 characters)."
        }
        val response = postJson(
            "/api/v1/customer-auth/login",
            JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .put("project_key", PROJECT_KEY)
        )
        if (!response.optBoolean("ok", false)) {
            return Result(
                ok = false,
                message = response.optString("error").ifBlank { "Incorrect username or password." }
            )
        }
        val user = response.optJSONObject("user") ?: JSONObject()
        val license = response.optJSONObject("license") ?: JSONObject()
        val resolvedEmail = user.optString("email").ifBlank { email.trim() }
        val resolvedName = user.optString("name")
        saveAccount(
            JSONObject()
                .put("email", resolvedEmail)
                .put("display_name", resolvedName)
                .put("app_key", license.optString("app_key"))
                .put("customer_id", user.optString("id"))
        )
        Result(
            ok = true,
            message = "RSS Core password sign-in successful.",
            verified = user.optBoolean("email_verified", false),
            registered = true,
            email = resolvedEmail,
            displayName = resolvedName,
            appKey = license.optString("app_key"),
            customerId = user.optString("id")
        )
    }.getOrElse { error ->
        Result(false, error.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core sign-in is unavailable.", networkReachable = false)
    }

    private fun validLoginEmail(value: String): Boolean =
        android.util.Patterns.EMAIL_ADDRESS.matcher(value.trim()).matches()

    /** Submit a support message through RSS Core; Android never calls Resend directly. */
    fun sendSupportMessage(name: String, email: String, subject: String, message: String): Result = runCatching {
        val response = postJson(
            "/api/v1/money-manager/support",
            JSONObject()
                .put("name", name.trim())
                .put("email", email.trim())
                .put("subject", subject.trim())
                .put("message", message.trim())
        )
        Result(
            ok = response.optBoolean("ok", false),
            message = response.optString("error").ifBlank { response.optString("message", "Support message delivery failed.") }
        )
    }.getOrElse { error ->
        Result(false, error.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core support service is unavailable.", networkReachable = false)
    }

    /**
     * Looks up an existing RSS Core account by email without requiring prior local preferences.
     * Used during Sign In and Forgot Password after reinstalls or device switches.
     */
    fun lookupAccount(targetEmail: String): Result {
        val cleaned = targetEmail.trim()
        if (cleaned.isBlank()) return Result(false, "Enter your RSS KIT account email.")
        return runCatching {
            val encoded = URLEncoder.encode(cleaned, "UTF-8")
            val response = getJson("/api/v1/license/verification-status?email=$encoded&project_key=$PROJECT_KEY")
            val hasHttpError = response.has("error") && response.optString("error").isNotBlank()
            val verified = response.optBoolean("email_verified", false)
            val returnedAppKey = response.optString("app_key", "")
            val returnedCustomerId = response.optString("customer_id", "")
            val registered = response.optBoolean("registered", false) ||
                verified ||
                returnedAppKey.isNotBlank() ||
                returnedCustomerId.isNotBlank()
            val resolvedEmail = response.optString("email").ifBlank { cleaned }
            val resolvedName = response.optString("display_name", "")
            if (registered) {
                saveAccount(response, fallbackEmail = resolvedEmail, fallbackName = resolvedName)
            }
            val pending = registered && !verified
            val message = when {
                verified -> "RSS KIT account verified."
                pending -> "RSS KIT account found (email verification pending)."
                hasHttpError -> response.optString("error")
                else -> "RSS KIT account was not found."
            }
            val authoritativeLookup = !response.optBoolean("_network_error", false) && (!hasHttpError || registered)
            Result(
                ok = registered,
                message = message,
                verificationPending = pending,
                verified = verified,
                registered = registered,
                email = resolvedEmail,
                displayName = resolvedName,
                appKey = returnedAppKey,
                customerId = returnedCustomerId,
                networkReachable = authoritativeLookup
            )
        }.getOrElse { err ->
            Result(
                ok = false,
                message = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core service unreachable.",
                email = cleaned,
                networkReachable = false
            )
        }
    }

    /**
     * Registers on RSS Core or retrieves an already-registered RSS Core record cleanly.
     */
    fun registerOrSyncAccount(displayName: String, email: String, termsAccepted: Boolean = true): Result {
        val existingRemote = lookupAccount(email)
        if (existingRemote.registered) {
            if (existingRemote.appKey.isNotBlank()) {
                createSession()
            }
            return existingRemote
        }
        val registered = register(displayName, email, termsAccepted)
        if (registered.ok || registered.registered) {
            return registered
        }
        return lookupAccount(email).let { afterLookup ->
            if (afterLookup.registered) afterLookup else registered
        }
    }

    fun checkStatus(): Result {
        val email = prefs.getString(KEY_EMAIL, null).orEmpty()
        if (email.isBlank()) return Result(false, "Enter your RSS KIT account email.")
        return lookupAccount(email)
    }

    fun resendVerification(): Result {
        val email = prefs.getString(KEY_EMAIL, "").orEmpty()
        val otp = requestOtp(email, displayName(), "register", termsAccepted = true)
        return Result(
            ok = otp.ok,
            message = otp.message,
            verificationPending = otp.ok,
            email = email,
            displayName = displayName(),
            networkReachable = otp.retryAfterSeconds == 0
        )
    }

    fun createSession(): Result {
        val email = prefs.getString(KEY_EMAIL, "").orEmpty()
        val appKey = prefs.getString(KEY_APP_KEY, "").orEmpty()
        if (email.isBlank() || appKey.isBlank()) {
            return Result(false, "RSS KIT account details are incomplete. Register or verify first.")
        }
        return runCatching {
            val response = postJson(
                "/api/v1/license/session",
                JSONObject()
                    .put("email", email)
                    .put("project_key", PROJECT_KEY)
                    .put("device_id", deviceId())
                    .put("app_key", appKey)
            )
            saveAccount(response, fallbackEmail = email)
            val verified = response.optBoolean("email_verified", false)
            Result(
                ok = response.optBoolean("ok", false),
                message = if (verified) "RSS KIT sign-in successful." else "Verify your RSS KIT email first.",
                verificationPending = false,
                verified = verified,
                registered = true,
                email = email,
                displayName = displayName(),
                appKey = appKey(),
                customerId = customerId(),
                networkReachable = true
            )
        }.getOrElse { err ->
            Result(
                ok = false,
                message = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core service unreachable.",
                email = email,
                networkReachable = false
            )
        }
    }

    fun email(): String = prefs.getString(KEY_EMAIL, "").orEmpty()

    fun displayName(): String = prefs.getString(KEY_NAME, "").orEmpty()

    fun appKey(): String = prefs.getString(KEY_APP_KEY, "").orEmpty()

    fun customerId(): String = prefs.getString(KEY_CUSTOMER_ID, "").orEmpty()

    fun clearSession() {
        prefs.edit()
            .remove(KEY_EMAIL)
            .remove(KEY_NAME)
            .remove(KEY_APP_KEY)
            .remove(KEY_CUSTOMER_ID)
            .remove(KEY_VERIFICATION_EXPIRES)
            .apply()
    }

    private fun saveAccount(
        json: JSONObject,
        fallbackEmail: String = "",
        fallbackName: String = ""
    ) {
        val editor = prefs.edit()
        json.optString("app_key").takeIf { it.isNotBlank() }?.let { editor.putString(KEY_APP_KEY, it) }
        json.optString("customer_id").takeIf { it.isNotBlank() }?.let { editor.putString(KEY_CUSTOMER_ID, it) }
        json.optLong("verification_expires_at", 0L).takeIf { it > 0L }?.let { editor.putLong(KEY_VERIFICATION_EXPIRES, it) }
        val resolvedEmail = json.optString("email").takeIf { it.isNotBlank() } ?: fallbackEmail.takeIf { it.isNotBlank() }
        resolvedEmail?.let { editor.putString(KEY_EMAIL, it) }
        val resolvedName = json.optString("display_name").takeIf { it.isNotBlank() } ?: fallbackName.takeIf { it.isNotBlank() }
        resolvedName?.let { editor.putString(KEY_NAME, it) }
        editor.apply()
    }

    private fun deviceId(): String =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() }
            ?: ("android-" + android.os.Build.FINGERPRINT.hashCode())

    private fun getJson(path: String): JSONObject {
        val connection = open(path, "GET")
        return readResponse(connection)
    }

    private fun postJson(path: String, body: JSONObject): JSONObject {
        val connection = open(path, "POST")
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use {
            it.write(body.toString().toByteArray(Charsets.UTF_8))
        }
        return readResponse(connection)
    }

    private fun open(path: String, method: String): HttpURLConnection =
        (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 15_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-RSS-App-Id", PROJECT_KEY)
        }

    private fun readResponse(connection: HttpURLConnection): JSONObject {
        return try {
            connection.connect()
            val code = connection.responseCode
            val stream = if (code in 200..399) connection.inputStream else connection.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse {
                JSONObject().put("error", text.ifBlank { "RSS KIT account service unavailable" })
            }
            if (code !in 200..399 && !json.has("error")) {
                json.put("error", "RSS KIT account request failed ($code)")
            }
            json
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}