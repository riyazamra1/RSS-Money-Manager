package com.riyaz.rssmoneymanager

import com.google.android.gms.common.api.ApiException

/**
 * Turns Google Sign-In failures into actionable messages. In particular, status 10
 * points to an Android OAuth package/SHA-1 mismatch, not a transaction or backup issue.
 */
object GoogleDriveSignInDiagnostics {
    fun describe(error: Throwable, signingSha1: String? = null): String {
        val apiError = error as? ApiException
        if (apiError == null) {
            val detail = error.localizedMessage?.takeIf { it.isNotBlank() }
            return buildString {
                append("Google Drive sign-in failed (").append(error.javaClass.simpleName).append(").")
                if (detail != null) append(" ").append(detail)
            }
        }
        return messageForStatusCode(apiError.statusCode, apiError.localizedMessage, signingSha1)
    }

    internal fun messageForStatusCode(
        statusCode: Int,
        detail: String? = null,
        signingSha1: String? = null
    ): String {
        val message = when (statusCode) {
            10 -> "Google Sign-In developer configuration error (10). In Google Cloud Console, verify an Android OAuth client for package com.riyaz.rssmoneymanager and the SHA-1 of the certificate used to sign this installed APK."
            7 -> "Google Sign-In could not reach Google services (network error 7). Check the internet connection and try again."
            8 -> "Google Sign-In returned an internal error (8). Try again; if it continues, check Google Play services on this device."
            12500 -> "Google Sign-In failed (12500). Check the OAuth consent screen, test-user access, enabled Google Drive API, and Android OAuth client configuration."
            12501 -> "Google Sign-In was cancelled. No Google Drive account was connected."
            else -> "Google Sign-In failed with status code $statusCode."
        }
        val fingerprint = if (statusCode == 10) {
            signingSha1?.takeIf { it.isNotBlank() && it != "Unavailable" }
                ?.let { " Installed APK SHA-1: $it" }.orEmpty()
        } else ""
        val safeDetail = detail?.trim()?.takeIf { it.isNotBlank() && it !in message }
        return buildString {
            append(message)
            append(fingerprint)
            if (safeDetail != null) append(" Details: ").append(safeDetail)
        }
    }
}
