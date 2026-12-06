package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * Direct repository updater. It reads the newest APK release from GitHub Releases,
 * compares the release build number with this installation, and opens the APK asset
 * download when a newer build exists. Android handles the package installation
 * confirmation for security.
 */
class AppUpdateController(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var onStatusChanged: ((String) -> Unit)? = null

    fun isAutoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE_ENABLED, true)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE_ENABLED, enabled).apply()
    }

    fun startListening(statusCallback: ((String) -> Unit)? = null) {
        onStatusChanged = statusCallback
    }

    fun stopListening() {
        onStatusChanged = null
    }

    fun checkForUpdates(activity: Activity, manualCheck: Boolean = false) {
        if (manualCheck) onStatusChanged?.invoke("Checking GitHub repository for updates...")
        Thread {
            val result = runCatching { fetchLatestApkRelease() }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess { release ->
                    if (release == null || release.buildNumber <= BuildConfig.VERSION_CODE) {
                        val msg = "You're on the latest repository build (Build ${BuildConfig.VERSION_CODE})."
                        onStatusChanged?.invoke(msg)
                        if (manualCheck) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle("Up to Date")
                                .setMessage("RSS Money Manager Build ${BuildConfig.VERSION_CODE} is already the latest APK in the GitHub repository.")
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    } else {
                        onStatusChanged?.invoke("Repository update available (Build ${release.buildNumber})")
                        if (manualCheck || isAutoUpdateEnabled()) {
                            showUpdateDialog(activity, release)
                        }
                    }
                }.onFailure { error ->
                    val msg = "Unable to check GitHub updates: ${error.localizedMessage ?: "network error"}"
                    onStatusChanged?.invoke(msg)
                    if (manualCheck) {
                        MaterialAlertDialogBuilder(activity)
                            .setTitle("Update Check Failed")
                            .setMessage(msg)
                            .setPositiveButton("Retry") { _, _ -> checkForUpdates(activity, true) }
                            .setNegativeButton("Close", null)
                            .show()
                    }
                }
            }
        }.start()
    }

    // The repository release API is public and contains a direct browser download URL.
    private fun fetchLatestApkRelease(): ApkRelease? {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 12000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "RSS-Money-Manager-Android")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("GitHub API returned HTTP ${connection.responseCode}")
            }
            val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            for (i in 0 until releases.length()) {
                val release = releases.getJSONObject(i)
                if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) continue
                val tag = release.optString("tag_name")
                val build = Regex("(?:debug-|build-)?(\\d+)$", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val assets = release.optJSONArray("assets") ?: continue
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    if (asset.optString("name") == APK_ASSET_NAME) {
                        val downloadUrl = asset.optString("browser_download_url")
                        if (downloadUrl.startsWith("https://github.com/riyazamra1/RSS-Money-Manager/releases/")) {
                            return ApkRelease(build, tag, downloadUrl)
                        }
                    }
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun showUpdateDialog(activity: Activity, release: ApkRelease) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("RSS Money Manager Update Available")
            .setMessage(
                "A newer APK is available directly from the GitHub repository.\n\n" +
                    "Installed build: ${BuildConfig.VERSION_CODE}\n" +
                    "Latest build: ${release.buildNumber}\n\n" +
                    "Download the update now. Your app data remains stored on this device. " +
                    "Android will ask you to confirm installation."
            )
            .setNegativeButton("Later", null)
            .setPositiveButton("Download APK") { _, _ ->
                onStatusChanged?.invoke("Opening repository APK download (Build ${release.buildNumber})")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl))
                runCatching { activity.startActivity(intent) }
                    .onFailure { onStatusChanged?.invoke("Could not open the GitHub APK download.") }
            }
            .show()
    }

    private data class ApkRelease(val buildNumber: Int, val tag: String, val downloadUrl: String)

    companion object {
        private const val PREFS_NAME = "rss_app_updates"
        private const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
        private const val RELEASES_API = "https://api.github.com/repos/riyazamra1/RSS-Money-Manager/releases?per_page=20"
        private const val APK_ASSET_NAME = "app-debug.apk"
    }
}
