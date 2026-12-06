package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** Checks GitHub Releases and presents version/build comparisons and release notes. */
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
        if (manualCheck) onStatusChanged?.invoke("Checking for the latest RSS Money Manager release…")
        Thread {
            val result = runCatching { fetchLatestApkRelease() }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess { release ->
                    if (release == null) {
                        val message = "No published APK release was found."
                        onStatusChanged?.invoke(message)
                        if (manualCheck) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle("No Release Found")
                                .setMessage(message)
                                .setPositiveButton("OK", null)
                                .show()
                        }
                        return@onSuccess
                    }

                    when {
                        release.buildNumber > BuildConfig.VERSION_CODE -> {
                            onStatusChanged?.invoke("Update available: ${release.versionLabel} • Build ${release.buildNumber}")
                            if (manualCheck || isAutoUpdateEnabled()) showUpdateDialog(activity, release)
                        }
                        release.buildNumber == BuildConfig.VERSION_CODE -> {
                            onStatusChanged?.invoke("You're using the latest release (Build ${BuildConfig.VERSION_CODE}).")
                            if (shouldShowWhatsNew(release)) {
                                showWhatsNewDialog(activity, release)
                            } else if (manualCheck) {
                                showUpToDateDialog(activity, release)
                            }
                        }
                        else -> {
                            onStatusChanged?.invoke("Installed build is newer than the latest published release.")
                            if (manualCheck) showUpToDateDialog(activity, release, installedIsNewer = true)
                        }
                    }
                }.onFailure { error ->
                    val message = "Unable to check updates: ${error.localizedMessage ?: "network error"}"
                    onStatusChanged?.invoke(message)
                    if (manualCheck) {
                        MaterialAlertDialogBuilder(activity)
                            .setTitle("Update Check Failed")
                            .setMessage(message)
                            .setPositiveButton("Retry") { _, _ -> checkForUpdates(activity, true) }
                            .setNegativeButton("Close", null)
                            .show()
                    }
                }
            }
        }.start()
    }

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
                    if (asset.optString("name") != APK_ASSET_NAME) continue
                    val downloadUrl = asset.optString("browser_download_url")
                    if (!downloadUrl.startsWith(RELEASE_DOWNLOAD_PREFIX)) continue

                    val body = release.optString("body")
                    val version = Regex("(?im)^Version:\\s*([^\\r\\n]+)")
                        .find(body)?.groupValues?.get(1)?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: Regex("(?i)version\\s+([0-9]+(?:\\.[0-9A-Za-z-]+)+)")
                            .find(release.optString("name"))?.groupValues?.get(1)
                        ?: "Not published"
                    return ApkRelease(
                        versionName = version,
                        buildNumber = build,
                        notes = extractReleaseNotes(body),
                        downloadUrl = downloadUrl,
                        releaseUrl = release.optString("html_url")
                    )
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun extractReleaseNotes(body: String): String {
        val heading = Regex("(?im)^#+\\s*What'?s New\\s*$").find(body)
        if (heading != null) {
            val section = body.substring(heading.range.last + 1)
            val nextHeading = Regex("(?m)^##\\s+").find(section)?.range?.first ?: section.length
            val notes = section.substring(0, nextHeading).lineSequence()
                .filterNot { it.startsWith("Commit:", ignoreCase = true) }
                .joinToString("\n").trim()
            return notes.ifBlank { "No release notes were provided for this build." }
        }
        val cleaned = body.lineSequence()
            .filterNot { it.startsWith("Version:", ignoreCase = true) }
            .filterNot { it.startsWith("Build:", ignoreCase = true) }
            .filterNot { it.startsWith("Commit:", ignoreCase = true) }
            .filterNot { it.startsWith("Automatic APK release", ignoreCase = true) }
            .filterNot { it.contains("Download this APK directly", ignoreCase = true) }
            .joinToString("\n").trim()
        return cleaned.ifBlank { "No release notes were provided for this build." }
    }

    private fun shouldShowWhatsNew(release: ApkRelease): Boolean =
        release.buildNumber == BuildConfig.VERSION_CODE &&
            prefs.getInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, 0) < release.buildNumber

    private fun versionComparisonText(release: ApkRelease): String =
        "Installed version: ${BuildConfig.VERSION_NAME}\n" +
            "Installed build: ${BuildConfig.VERSION_CODE}\n\n" +
            "Latest version: ${release.versionName}\n" +
            "Latest build: ${release.buildNumber}"

    private fun showUpdateDialog(activity: Activity, release: ApkRelease) {
        val message = versionComparisonText(release) +
            "\n\nWhat's New\n${release.notes}" +
            "\n\nDownload the APK to update. Android will ask you to confirm installation."
        MaterialAlertDialogBuilder(activity)
            .setTitle("RSS Money Manager Update Available")
            .setMessage(message)
            .setNegativeButton("Later", null)
            .setNeutralButton("Release Notes") { _, _ -> openReleasePage(activity, release.releaseUrl) }
            .setPositiveButton("Download APK") { _, _ ->
                onStatusChanged?.invoke("Opening APK download for Build ${release.buildNumber}")
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)))
                }.onFailure {
                    onStatusChanged?.invoke("Could not open the GitHub APK download.")
                }
            }
            .show()
    }

    private fun showWhatsNewDialog(activity: Activity, release: ApkRelease) {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("What's New in RSS Money Manager")
            .setMessage("Version ${release.versionName} • Build ${release.buildNumber}\n\n${release.notes}")
            .setPositiveButton("Got it") { _, _ ->
                prefs.edit().putInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, release.buildNumber).apply()
            }
            .create()
        dialog.setOnDismissListener {
            if (prefs.getInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, 0) < release.buildNumber) {
                prefs.edit().putInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, release.buildNumber).apply()
            }
        }
        dialog.show()
    }

    private fun showUpToDateDialog(
        activity: Activity,
        release: ApkRelease,
        installedIsNewer: Boolean = false
    ) {
        val status = if (installedIsNewer) {
            "Your installed build is newer than the latest published release."
        } else {
            "You're already using the latest published version."
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(if (installedIsNewer) "Installed Build Is Newer" else "You're Up to Date")
            .setMessage(versionComparisonText(release) + "\n\n" + status + "\n\nWhat's New\n${release.notes}")
            .setNeutralButton("Release Notes") { _, _ -> openReleasePage(activity, release.releaseUrl) }
            .setPositiveButton("OK", null)
            .show()
    }

    private fun openReleasePage(activity: Activity, url: String) {
        if (!url.startsWith(RELEASE_PAGE_PREFIX)) return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private data class ApkRelease(
        val versionName: String,
        val buildNumber: Int,
        val notes: String,
        val downloadUrl: String,
        val releaseUrl: String
    )

    companion object {
        private const val PREFS_NAME = "rss_app_updates"
        private const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
        private const val KEY_LAST_SEEN_WHATS_NEW_BUILD = "last_seen_whats_new_build"
        private const val RELEASES_API = "https://api.github.com/repos/riyazamra1/RSS-Money-Manager/releases?per_page=20"
        private const val RELEASE_DOWNLOAD_PREFIX = "https://github.com/riyazamra1/RSS-Money-Manager/releases/"
        private const val RELEASE_PAGE_PREFIX = "https://github.com/riyazamra1/RSS-Money-Manager/releases/"
        private const val APK_ASSET_NAME = "app-debug.apk"
    }
}
