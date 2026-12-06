package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Automatic in-place updates:
 * - Play Store installs use the Play Core immediate in-app update flow.
 * - Direct APK installs download the signed APK into private app storage and invoke Android's installer.
 * Android controls final install consent; this app never attempts to bypass package/signature checks.
 */
class AppUpdateController(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var onStatusChanged: ((String) -> Unit)? = null
    private var downloadInProgress = false
    private var playUpdateManager: AppUpdateManager? = null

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
        if (!manualCheck && !isAutoUpdateEnabled()) return
        if (manualCheck) onStatusChanged?.invoke("Checking for RSS Money Manager updates…")

        if (usesPlayUpdateChannel()) {
            checkPlayStoreUpdate(activity, manualCheck)
            return
        }

        Thread {
            val result = runCatching { fetchLatestApkRelease() }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess { release ->
                    if (release == null) {
                        val message = "No published APK release was found."
                        onStatusChanged?.invoke(message)
                        if (manualCheck) showInfo(activity, "No Release Found", message)
                        return@onSuccess
                    }

                    when {
                        release.buildNumber > BuildConfig.VERSION_CODE -> {
                            onStatusChanged?.invoke("Update found. Downloading build ${release.buildNumber} automatically…")
                            showUpdateAvailableScreen(activity, release)
                            startAutomaticDownload(activity, release)
                        }
                        release.buildNumber == BuildConfig.VERSION_CODE -> {
                            onStatusChanged?.invoke("RSS Money Manager is up to date (Build ${BuildConfig.VERSION_CODE}).")
                            if (shouldShowWhatsNew(release)) showWhatsNewDialog(activity, release)
                            else if (manualCheck) showInfo(activity, "You're Up to Date", versionComparisonText(release))
                        }
                        else -> {
                            onStatusChanged?.invoke("Installed build is newer than the latest GitHub release.")
                            if (manualCheck) showInfo(activity, "Installed Build Is Newer", versionComparisonText(release))
                        }
                    }
                }.onFailure { error ->
                    val message = "Unable to check updates: ${error.localizedMessage ?: "network error"}"
                    onStatusChanged?.invoke(message)
                    if (manualCheck) showInfo(activity, "Update Check Failed", message)
                }
            }
        }.start()
    }

    /** Call from Activity.onResume to resume a Play immediate update or a pending APK install. */
    fun onResume(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (usesPlayUpdateChannel()) {
            resumePlayStoreUpdate(activity)
        } else {
            launchPendingInstallIfReady(activity)
        }
    }

    private fun usesPlayUpdateChannel(): Boolean =
        BuildConfig.FLAVOR == "play" || isInstalledFromPlayStore()

    private fun isInstalledFromPlayStore(): Boolean {
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                appContext.packageManager.getInstallSourceInfo(appContext.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getInstallerPackageName(appContext.packageName)
            }
        }.getOrNull()
        return installer == PLAY_STORE_PACKAGE
    }

    private fun checkPlayStoreUpdate(activity: Activity, manualCheck: Boolean) {
        val manager = playUpdateManager ?: AppUpdateManagerFactory.create(activity).also {
            playUpdateManager = it
        }
        manager.appUpdateInfo
            .addOnSuccessListener { info ->
                if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
                when {
                    info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> {
                        startPlayImmediateUpdate(activity, info)
                    }
                    info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                        info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> {
                        onStatusChanged?.invoke("A Google Play update is available. Starting in-app update…")
                        startPlayImmediateUpdate(activity, info)
                    }
                    manualCheck -> {
                        onStatusChanged?.invoke("Google Play reports that the app is up to date.")
                        showInfo(activity, "You're Up to Date", "Google Play reports that RSS Money Manager is up to date.")
                    }
                }
            }
            .addOnFailureListener { error ->
                val message = "Google Play update check failed: ${error.localizedMessage ?: "unknown error"}"
                onStatusChanged?.invoke(message)
                if (manualCheck) showInfo(activity, "Play Store Update Check", message)
            }
    }

    private fun resumePlayStoreUpdate(activity: Activity) {
        val manager = playUpdateManager ?: AppUpdateManagerFactory.create(activity).also {
            playUpdateManager = it
        }
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (!activity.isFinishing && !activity.isDestroyed &&
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            ) {
                startPlayImmediateUpdate(activity, info)
            }
        }
    }

    private fun startPlayImmediateUpdate(
        activity: Activity,
        info: com.google.android.play.core.appupdate.AppUpdateInfo
    ) {
        val manager = playUpdateManager ?: return
        runCatching {
            manager.startUpdateFlowForResult(
                info,
                activity,
                AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(),
                PLAY_UPDATE_REQUEST_CODE
            )
        }.onFailure { error ->
            onStatusChanged?.invoke("Could not start Google Play in-app update: ${error.localizedMessage}")
        }
    }

    private fun startAutomaticDownload(activity: Activity, release: ApkRelease) {
        if (downloadInProgress) return
        val existing = pendingApkFile()
        if (existing?.exists() == true && prefs.getInt(KEY_PENDING_BUILD, 0) == release.buildNumber) {
            prefs.edit().putBoolean(KEY_INSTALLER_LAUNCHED, false).apply()
            launchPendingInstallIfReady(activity, force = true)
            return
        }

        downloadInProgress = true
        Thread {
            val result = runCatching { downloadAndVerify(release) }
            activity.runOnUiThread {
                downloadInProgress = false
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess { apk ->
                    prefs.edit()
                        .putString(KEY_PENDING_APK_PATH, apk.absolutePath)
                        .putInt(KEY_PENDING_BUILD, release.buildNumber)
                        .putBoolean(KEY_INSTALLER_LAUNCHED, false)
                        .apply()
                    onStatusChanged?.invoke("Update downloaded and verified. Opening Android installer…")
                    launchPendingInstallIfReady(activity, force = true)
                }.onFailure { error ->
                    onStatusChanged?.invoke("Automatic update download failed: ${error.localizedMessage ?: "download error"}")
                    if (prefs.getBoolean(KEY_AUTO_UPDATE_ENABLED, true)) {
                        showInfo(activity, "Automatic Update Failed", error.localizedMessage ?: "Please check your internet connection and try again.")
                    }
                }
            }
        }.start()
    }

    private fun downloadAndVerify(release: ApkRelease): File {
        val folder = File(appContext.cacheDir, "app-updates").apply { mkdirs() }
        val target = File(folder, "rss-money-manager-${release.buildNumber}.apk")
        val temporary = File(folder, "update-${release.buildNumber}.part")
        val connection = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "RSS-Money-Manager-Android")
            setRequestProperty("Accept", "application/octet-stream")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("APK server returned HTTP $status")
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_APK_BYTES) throw IllegalStateException("APK exceeds the permitted size")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            val expected = release.sha256
            if (!expected.isNullOrBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw SecurityException("Downloaded APK SHA-256 verification failed")
                }
            }
            if (temporary.length() <= 0L) throw IllegalStateException("Downloaded APK is empty")
            if (target.exists()) target.delete()
            if (!temporary.renameTo(target)) throw IllegalStateException("Could not save downloaded update")
            return target
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun launchPendingInstallIfReady(activity: Activity, force: Boolean = false) {
        val path = prefs.getString(KEY_PENDING_APK_PATH, null) ?: return
        val build = prefs.getInt(KEY_PENDING_BUILD, 0)
        if (BuildConfig.VERSION_CODE >= build && build > 0) {
            clearPendingInstall()
            return
        }
        if (prefs.getBoolean(KEY_INSTALLER_LAUNCHED, false) && !force) return
        val apk = File(path)
        if (!apk.isFile || apk.length() <= 0L) {
            clearPendingInstall()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            val settingsAlreadyOpened = prefs.getBoolean(KEY_UNKNOWN_SOURCE_SETTINGS_OPENED, false)
            if (force || !settingsAlreadyOpened) {
                prefs.edit().putBoolean(KEY_UNKNOWN_SOURCE_SETTINGS_OPENED, true).apply()
                val settingsIntent = Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
                runCatching { activity.startActivity(settingsIntent) }
                    .onFailure { onStatusChanged?.invoke("Allow RSS Money Manager to install updates in Android settings.") }
            } else {
                onStatusChanged?.invoke("Enable 'Install unknown apps' for RSS Money Manager to finish the update.")
            }
            return
        }
        prefs.edit().remove(KEY_UNKNOWN_SOURCE_SETTINGS_OPENED).apply()

        runCatching {
            val uri = FileProvider.getUriForFile(
                activity,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                apk
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            prefs.edit().putBoolean(KEY_INSTALLER_LAUNCHED, true).apply()
            activity.startActivity(installIntent)
        }.onFailure { error ->
            prefs.edit().putBoolean(KEY_INSTALLER_LAUNCHED, false).apply()
            onStatusChanged?.invoke("Could not open Android package installer: ${error.localizedMessage}")
        }
    }

    private fun clearPendingInstall() {
        prefs.edit()
            .remove(KEY_PENDING_APK_PATH)
            .remove(KEY_PENDING_BUILD)
            .remove(KEY_INSTALLER_LAUNCHED)
            .remove(KEY_UNKNOWN_SOURCE_SETTINGS_OPENED)
            .apply()
    }

    private fun pendingApkFile(): File? =
        prefs.getString(KEY_PENDING_APK_PATH, null)?.let(::File)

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
                    val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                        ?.removePrefix("sha256:")
                    return ApkRelease(
                        versionName = version,
                        buildNumber = build,
                        notes = extractReleaseNotes(body),
                        downloadUrl = downloadUrl,
                        releaseUrl = release.optString("html_url"),
                        sha256 = digest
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
        "Installed version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})\n" +
            "Latest version: ${release.versionName} (Build ${release.buildNumber})\n\nWhat's New\n${release.notes}"

    private fun showUpdateAvailableScreen(activity: Activity, release: ApkRelease) {
        showReleaseExperience(activity, "Update Available", "Version ${release.versionName} • Build ${release.buildNumber}", release.notes, "Continue", "The update is downloading automatically. Android will ask you to approve installation when the download is ready.")
    }
    private fun showWhatsNewDialog(activity: Activity, release: ApkRelease) {
        showReleaseExperience(activity, "What's New", "RSS Money Manager • Version ${release.versionName}", release.notes, "Got it", "Your existing accounts and transactions stay on this device.") {
            prefs.edit().putInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, release.buildNumber).apply()
        }
    }
    private fun showReleaseExperience(activity: Activity, title: String, subtitle: String, notes: String, actionLabel: String, footer: String, onDismiss: () -> Unit = {}) {
        if (activity.isFinishing || activity.isDestroyed) return
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        fun themeColor(attribute: Int, fallback: Int): Int {
            val value = android.util.TypedValue()
            if (!activity.theme.resolveAttribute(attribute, value, true)) return fallback
            return if (value.resourceId != 0) androidx.core.content.ContextCompat.getColor(activity, value.resourceId) else value.data
        }
        val surface = themeColor(com.google.android.material.R.attr.colorSurface, android.graphics.Color.WHITE)
        val onSurface = themeColor(com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.BLACK)
        val muted = themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, onSurface)
        val accent = ThemeManager.getColorTheme(activity).accent
        val page = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL; setBackgroundColor(surface) }
        val scroll = android.widget.ScrollView(activity).apply { isFillViewport = true }
        val content = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(22), dp(24), dp(22), dp(20)) }
        val hero = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER; setPadding(dp(22), dp(26), dp(22), dp(26))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(accent, android.graphics.Color.rgb(30, 64, 110))).apply { cornerRadius = dp(24).toFloat() }
        }
        hero.addView(android.widget.ImageView(activity).apply { setImageResource(R.drawable.rss_logo); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; layoutParams = android.widget.LinearLayout.LayoutParams(dp(104), dp(104)).apply { bottomMargin = dp(14) } })
        hero.addView(android.widget.TextView(activity).apply { text = title; textSize = 25f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.WHITE); gravity = android.view.Gravity.CENTER })
        hero.addView(android.widget.TextView(activity).apply { text = subtitle; textSize = 13f; setTextColor(android.graphics.Color.WHITE); gravity = android.view.Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        content.addView(hero)
        content.addView(android.widget.TextView(activity).apply { text = if (title == "What's New") "Explore the latest improvements" else "A new version of RSS Money Manager is ready"; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(onSurface); setPadding(0, dp(22), 0, dp(8)) })
        val lines = notes.lineSequence().map { it.trim() }.filter { it.isNotBlank() && it != "---" }.toList()
        if (lines.isEmpty()) content.addView(android.widget.TextView(activity).apply { text = "Performance improvements, reliability updates and a smoother money-management experience."; textSize = 15f; setTextColor(onSurface); setPadding(0, dp(8), 0, dp(8)) })
        else lines.forEach { line -> content.addView(android.widget.TextView(activity).apply {
            text = "✦  " + line.removePrefix("-").removePrefix("*").trim(); textSize = 14f; setTextColor(onSurface); setPadding(dp(14), dp(14), dp(14), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply { setColor(themeColor(com.google.android.material.R.attr.colorSurfaceVariant, surface)); cornerRadius = dp(14).toFloat() }
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        }) }
        content.addView(android.widget.TextView(activity).apply { text = footer; textSize = 12f; setTextColor(muted); setPadding(0, dp(16), 0, dp(8)) })
        scroll.addView(content)
        page.addView(scroll, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        val dialog = MaterialAlertDialogBuilder(activity).setView(page).setPositiveButton(actionLabel, null).create()
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
    }
    private fun showInfo(activity: Activity, title: String, message: String) {
        MaterialAlertDialogBuilder(activity).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }
    private data class ApkRelease(
        val versionName: String,
        val buildNumber: Int,
        val notes: String,
        val downloadUrl: String,
        val releaseUrl: String,
        val sha256: String?
    )

    companion object {
        private const val PREFS_NAME = "rss_app_updates"
        private const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
        private const val KEY_LAST_SEEN_WHATS_NEW_BUILD = "last_seen_whats_new_build"
        private const val KEY_PENDING_APK_PATH = "pending_apk_path"
        private const val KEY_PENDING_BUILD = "pending_build"
        private const val KEY_INSTALLER_LAUNCHED = "installer_launched"
        private const val KEY_UNKNOWN_SOURCE_SETTINGS_OPENED = "unknown_source_settings_opened"
        private const val RELEASES_API = "https://api.github.com/repos/riyazamra1/RSS-Money-Manager/releases?per_page=20"
        private const val RELEASE_DOWNLOAD_PREFIX = "https://github.com/riyazamra1/RSS-Money-Manager/releases/"
        private const val APK_ASSET_NAME = "app-debug.apk"
        private const val PLAY_STORE_PACKAGE = "com.android.vending"
        private const val PLAY_UPDATE_REQUEST_CODE = 7401
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val MAX_APK_BYTES = 250L * 1024L * 1024L
    }
}
