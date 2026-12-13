package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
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
    private var releaseDetailsDialog: Dialog? = null
    private var releaseStatusView: TextView? = null
    private var downloadProgressDialog: Dialog? = null
    private var downloadProgressLabel: TextView? = null
    private var downloadProgressBar: ProgressBar? = null
    private var activeDownloadRelease: ApkRelease? = null
    @Volatile private var latestDownloadPercent: Int = 0
    @Volatile private var latestDownloadDetail: String = "Preparing download…"
    private var onDownloadProgressChanged: ((Boolean, Int) -> Unit)? = null

    fun isAutoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE_ENABLED, true)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE_ENABLED, enabled).apply()
    }

    fun startListening(
        statusCallback: ((String) -> Unit)? = null,
        downloadProgressCallback: ((Boolean, Int) -> Unit)? = null
    ) {
        onStatusChanged = statusCallback
        onDownloadProgressChanged = downloadProgressCallback
        onDownloadProgressChanged?.invoke(downloadInProgress, latestDownloadPercent)
    }

    /** Reopen the live download screen without starting or restarting the transfer. */
    fun openDownloadProgressScreen(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (downloadProgressDialog?.isShowing == true) return
        val current = activeDownloadRelease
        if (current != null && downloadInProgress) {
            showDownloadProgressDialog(activity, current)
            return
        }
        val owner = activity as? LifecycleOwner ?: return
        WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWorkLiveData(AppUpdateDownloadWorker.UNIQUE_WORK_NAME)
            .observe(owner) { infos ->
                val info = infos.firstOrNull {
                    it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING
                } ?: return@observe
                val url = prefs.getString(KEY_ACTIVE_DOWNLOAD_URL, "").orEmpty()
                val build = prefs.getInt(KEY_ACTIVE_DOWNLOAD_BUILD, 0)
                if (url.isBlank() || build <= 0 || downloadProgressDialog?.isShowing == true) return@observe
                val release = ApkRelease(
                    versionName = BuildConfig.VERSION_NAME,
                    buildNumber = build,
                    notes = "",
                    downloadUrl = url,
                    releaseUrl = "",
                    sha256 = prefs.getString(KEY_ACTIVE_DOWNLOAD_SHA256, null)
                )
                activeDownloadRelease = release
                downloadInProgress = true
                latestDownloadPercent = info.progress.getInt(AppUpdateDownloadWorker.KEY_PERCENT, 0)
                latestDownloadDetail = info.progress.getString(AppUpdateDownloadWorker.KEY_DETAIL) ?: "Preparing download…"
                showDownloadProgressDialog(activity, release)
            }
    }

    fun stopListening() {
        onStatusChanged = null
        onDownloadProgressChanged = null
    }

    fun checkForUpdates(activity: Activity, manualCheck: Boolean = false) {
        if (!manualCheck && !isAutoUpdateEnabled()) return
        if (!manualCheck) {
            val now = System.currentTimeMillis()
            val lastCheck = prefs.getLong(KEY_LAST_AUTO_CHECK_AT, 0L)
            if (now - lastCheck < AUTO_CHECK_INTERVAL_MS) return
            prefs.edit().putLong(KEY_LAST_AUTO_CHECK_AT, now).apply()
        }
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
                            onStatusChanged?.invoke("A new update is available. Review the details and choose Update Now or Later.")
                            if (!isUpdatePromptSnoozed(release)) {
                                showReleaseDetailsScreen(activity, release, updateAvailable = true)
                            }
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
            observeExistingDownload(activity)
            launchPendingInstallIfReady(activity)
        }
        // Re-check when the app returns to the foreground; the persisted throttle avoids duplicate requests.
        checkForUpdates(activity, manualCheck = false)
    }

    private fun isUpdatePromptSnoozed(release: ApkRelease): Boolean {
        val snoozedBuild = prefs.getInt(KEY_LATER_BUILD, 0)
        val snoozedUntil = prefs.getLong(KEY_LATER_UNTIL, 0L)
        return snoozedBuild == release.buildNumber && System.currentTimeMillis() < snoozedUntil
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
                        onStatusChanged?.invoke("A Google Play update is available. Review the Google Play confirmation to continue.")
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
            releaseStatusView?.text = "Update already downloaded and verified. Opening Android's secure installer…"
            releaseDetailsDialog?.dismiss()
            releaseDetailsDialog = null
            launchPendingInstallIfReady(activity, force = true)
            return
        }

        val request = OneTimeWorkRequestBuilder<AppUpdateDownloadWorker>()
            .setInputData(
                workDataOf(
                    AppUpdateDownloadWorker.KEY_URL to release.downloadUrl,
                    AppUpdateDownloadWorker.KEY_BUILD to release.buildNumber,
                    AppUpdateDownloadWorker.KEY_SHA256 to release.sha256
                )
            )
            .addTag(AppUpdateDownloadWorker.UNIQUE_WORK_NAME)
            .build()

        prefs.edit()
            .putInt(KEY_ACTIVE_DOWNLOAD_BUILD, release.buildNumber)
            .putString(KEY_ACTIVE_DOWNLOAD_URL, release.downloadUrl)
            .putString(KEY_ACTIVE_DOWNLOAD_SHA256, release.sha256)
            .putBoolean(KEY_UPDATE_ACCEPTED, true)
            .apply()
        downloadInProgress = true
        activeDownloadRelease = release
        latestDownloadPercent = 0
        latestDownloadDetail = "Preparing download…"
        onDownloadProgressChanged?.invoke(true, 0)
        showDownloadProgressDialog(activity, release)
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            AppUpdateDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
        observeDownloadWork(activity, release)
    }

    /** Observe WorkManager rather than an Activity-owned thread; the worker survives Activity/app dismissal. */
    private fun observeExistingDownload(activity: Activity) {
        val owner = activity as? LifecycleOwner ?: return
        WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWorkLiveData(AppUpdateDownloadWorker.UNIQUE_WORK_NAME)
            .observe(owner) { infos ->
                val info = infos.firstOrNull() ?: return@observe
                val build = prefs.getInt(KEY_ACTIVE_DOWNLOAD_BUILD, 0)
                val url = prefs.getString(KEY_ACTIVE_DOWNLOAD_URL, "").orEmpty()
                if (build > 0 && url.isNotBlank() &&
                    (info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.RUNNING)
                ) {
                    val release = ApkRelease(
                        versionName = BuildConfig.VERSION_NAME,
                        buildNumber = build,
                        notes = "",
                        downloadUrl = url,
                        releaseUrl = "",
                        sha256 = prefs.getString(KEY_ACTIVE_DOWNLOAD_SHA256, null)
                    )
                    activeDownloadRelease = release
                    downloadInProgress = true
                    val percent = info.progress.getInt(AppUpdateDownloadWorker.KEY_PERCENT, 0)
                    latestDownloadPercent = percent
                    latestDownloadDetail = info.progress.getString(AppUpdateDownloadWorker.KEY_DETAIL)
                        ?: "Preparing download…"
                    onDownloadProgressChanged?.invoke(true, percent)
                } else if (info.state.isFinished) {
                    prefs.edit().remove(KEY_ACTIVE_DOWNLOAD_BUILD).remove(KEY_ACTIVE_DOWNLOAD_URL).remove(KEY_ACTIVE_DOWNLOAD_SHA256).apply()
                    downloadInProgress = false
                    activeDownloadRelease = null
                    onDownloadProgressChanged?.invoke(false, 0)
                    if (info.state == WorkInfo.State.SUCCEEDED) {
                        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            launchPendingInstallIfReady(activity)
                        }
                    } else if (info.state == WorkInfo.State.FAILED) {
                        val message = info.outputData.getString(AppUpdateDownloadWorker.KEY_ERROR)
                            ?: "APK download failed. Please try again."
                        onStatusChanged?.invoke(message)
                    }
                }
            }
    }

    private fun observeDownloadWork(activity: Activity, release: ApkRelease) {
        val owner = activity as? LifecycleOwner ?: return
        WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWorkLiveData(AppUpdateDownloadWorker.UNIQUE_WORK_NAME)
            .observe(owner) { infos ->
                val info = infos.firstOrNull() ?: return@observe
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED -> {
                        downloadInProgress = true
                        activeDownloadRelease = release
                        val percent = info.progress.getInt(AppUpdateDownloadWorker.KEY_PERCENT, 0)
                        latestDownloadPercent = percent
                        latestDownloadDetail = info.progress.getString(AppUpdateDownloadWorker.KEY_DETAIL)
                            ?: "Preparing download…"
                        onDownloadProgressChanged?.invoke(true, percent)
                        downloadProgressLabel?.text = "Downloading update…\n$latestDownloadDetail"
                        downloadProgressBar?.isIndeterminate = percent == 0
                        downloadProgressBar?.progress = percent
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        downloadInProgress = false
                        activeDownloadRelease = null
                        prefs.edit().remove(KEY_ACTIVE_DOWNLOAD_BUILD).apply()
                        onDownloadProgressChanged?.invoke(false, 0)
                        downloadProgressDialog?.dismiss()
                        downloadProgressDialog = null
                        onStatusChanged?.invoke("Update downloaded and verified. Tap Install in the notification or continue here.")
                        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            launchPendingInstallIfReady(activity)
                        }
                    }
                    WorkInfo.State.FAILED -> {
                        downloadInProgress = false
                        activeDownloadRelease = null
                        prefs.edit().remove(KEY_ACTIVE_DOWNLOAD_BUILD).remove(KEY_ACTIVE_DOWNLOAD_URL).remove(KEY_ACTIVE_DOWNLOAD_SHA256).remove(KEY_UPDATE_ACCEPTED).apply()
                        onDownloadProgressChanged?.invoke(false, 0)
                        val message = info.outputData.getString(AppUpdateDownloadWorker.KEY_ERROR)
                            ?: "APK download failed. Please try again."
                        onStatusChanged?.invoke(message)
                        downloadProgressLabel?.text = message
                        downloadProgressBar?.visibility = android.view.View.GONE
                        showInfo(activity, "Update Download Failed", message)
                    }
                    WorkInfo.State.CANCELLED -> {
                        downloadInProgress = false
                        activeDownloadRelease = null
                        prefs.edit().remove(KEY_ACTIVE_DOWNLOAD_BUILD).remove(KEY_UPDATE_ACCEPTED).apply()
                        onDownloadProgressChanged?.invoke(false, 0)
                        downloadProgressDialog?.dismiss()
                        downloadProgressDialog = null
                        onStatusChanged?.invoke("Update download cancelled.")
                    }
                }
            }
    }

    private fun cancelAutomaticDownload() {
        WorkManager.getInstance(appContext)
            .cancelUniqueWork(AppUpdateDownloadWorker.UNIQUE_WORK_NAME)
        val build = prefs.getInt(KEY_ACTIVE_DOWNLOAD_BUILD, 0)
        if (build > 0) {
            File(appContext.filesDir, "app-updates/update-$build.part").delete()
        }
        prefs.edit()
            .remove(KEY_ACTIVE_DOWNLOAD_BUILD)
            .remove(KEY_ACTIVE_DOWNLOAD_URL)
            .remove(KEY_ACTIVE_DOWNLOAD_SHA256)
            .remove(KEY_UPDATE_ACCEPTED)
            .apply()
        downloadInProgress = false
        activeDownloadRelease = null
        onDownloadProgressChanged?.invoke(false, 0)
        ContextCompat.getSystemService(appContext, android.app.NotificationManager::class.java)
            ?.cancel(UPDATE_NOTIFICATION_ID)
        onStatusChanged?.invoke("Update download cancelled.")
    }

    private fun showDownloadProgressDialog(activity: Activity, release: ApkRelease) {
        val dialog = Dialog(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(activity, 24), dp(activity, 24), dp(activity, 24), dp(activity, 24))
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 22).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface))
            }
        }
        val title = TextView(activity).apply {
            text = "Downloading RSS Money Manager"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
        }
        val label = TextView(activity).apply {
            text = "Downloading update…\n$latestDownloadDetail"
            textSize = 14f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 12), 0, dp(activity, 16))
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = latestDownloadPercent == 0
            progress = latestDownloadPercent
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 8))
        }
        val note = TextView(activity).apply {
            text = "Download continues in the background, even if you close the app. You can cancel it any time."
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 12), 0, 0)
        }
        content.addView(title)
        content.addView(label)
        content.addView(progress)
        content.addView(note)
        val backgroundButton = TextView(activity).apply {
            text = "Download in Background"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
            setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 4))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                // Dismiss only the screen. The transfer and system notification continue.
                dialog.dismiss()
                if (downloadProgressDialog === dialog) downloadProgressDialog = null
            }
        }
        content.addView(backgroundButton)
        val cancelButton = TextView(activity).apply {
            text = "Cancel Download"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#C62828"))
            gravity = Gravity.CENTER
            setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                cancelAutomaticDownload()
                dialog.dismiss()
                if (downloadProgressDialog === dialog) downloadProgressDialog = null
            }
        }
        content.addView(cancelButton)
        dialog.setContentView(content)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(dp(activity, 320), ViewGroup.LayoutParams.WRAP_CONTENT)
        downloadProgressDialog = dialog
        downloadProgressLabel = label
        downloadProgressBar = progress
        if (latestDownloadPercent > 0) {
            progress.isIndeterminate = false
            progress.progress = latestDownloadPercent
        }
        label.text = if (downloadInProgress) {
            "Downloading update…\n$latestDownloadDetail"
        } else {
            "Preparing Build ${release.buildNumber}…"
        }
    }

    private fun launchPendingInstallIfReady(activity: Activity, force: Boolean = false) {
        // Never launch a previously downloaded APK unless the user explicitly chose Update Now.
        if (!prefs.getBoolean(KEY_UPDATE_ACCEPTED, false)) return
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
            .remove(KEY_UPDATE_ACCEPTED)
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
                .filterNot { it.startsWith("Merge pull request", ignoreCase = true) }
                .filterNot { it.startsWith("Merge branch", ignoreCase = true) }
                .filterNot { it.startsWith("Merge remote-tracking branch", ignoreCase = true) }
                .filterNot { it.startsWith("by ", ignoreCase = true) }
                .filterNot { it.contains("refs/heads/", ignoreCase = true) }
                .filterNot { it.contains("pull request #", ignoreCase = true) }
                .joinToString("\n").trim()
            return notes.ifBlank { defaultWhatsNewNotes() }
        }
        val cleaned = body.lineSequence()
            .filterNot { it.startsWith("Version:", ignoreCase = true) }
            .filterNot { it.startsWith("Build:", ignoreCase = true) }
            .filterNot { it.startsWith("Commit:", ignoreCase = true) }
            .filterNot { it.startsWith("Automatic APK release", ignoreCase = true) }
            .filterNot { it.contains("Download this APK directly", ignoreCase = true) }
            .filterNot { it.startsWith("Merge pull request", ignoreCase = true) }
            .filterNot { it.startsWith("Merge branch", ignoreCase = true) }
            .filterNot { it.startsWith("Merge remote-tracking branch", ignoreCase = true) }
            .filterNot { it.startsWith("by ", ignoreCase = true) }
            .filterNot { it.contains("refs/heads/", ignoreCase = true) }
            .filterNot { it.contains("pull request #", ignoreCase = true) }
            .joinToString("\n").trim()
        return cleaned.ifBlank { defaultWhatsNewNotes() }
    }

    private fun defaultWhatsNewNotes(): String =
        "Release notes were not published for this build. Please check the release page for details."

    private fun shouldShowWhatsNew(release: ApkRelease): Boolean =
        release.buildNumber == BuildConfig.VERSION_CODE &&
            prefs.getInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, 0) < release.buildNumber

    private fun versionComparisonText(release: ApkRelease): String =
        "Installed version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})\n" +
            "Latest version: ${release.versionName} (Build ${release.buildNumber})\n\nWhat's New\n${release.notes}"

    private fun showWhatsNewDialog(activity: Activity, release: ApkRelease) {
        showReleaseDetailsScreen(activity, release, updateAvailable = false)
    }

    /**
     * Full-screen release presentation shared by the update-available screen and
     * the first-launch What's New screen after an update has been installed.
     */
    private fun showReleaseDetailsScreen(
        activity: Activity,
        release: ApkRelease,
        updateAvailable: Boolean
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        releaseDetailsDialog?.dismiss()
        val dialog = Dialog(activity)
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 18))
        }

        val hero = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 18), dp(activity, 22), dp(activity, 18), dp(activity, 22))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#123B73"), Color.parseColor("#1677B8"), Color.parseColor("#18A58C"))
            ).apply { cornerRadius = dp(activity, 24).toFloat() }
        }
        val featureArtwork = TextView(activity).apply {
            text = "💰     📊     🔐\n☁️     💳     ✨"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(activity, 10))
        }
        val appIcon = ImageView(activity).apply {
            setImageResource(R.drawable.rss_money_manager_icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(activity, 76), dp(activity, 76)).apply {
                gravity = Gravity.CENTER
                bottomMargin = dp(activity, 8)
            }
        }
        val heroTitle = TextView(activity).apply {
            text = if (updateAvailable) "A New Update Is Ready" else "What's New"
            textSize = 23f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val heroSubtitle = TextView(activity).apply {
            text = "RSS Money Manager  •  Version ${release.versionName}  •  Build ${release.buildNumber}"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 6), 0, 0)
        }
        hero.addView(featureArtwork)
        hero.addView(appIcon)
        hero.addView(heroTitle)
        hero.addView(heroSubtitle)
        page.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 14) })

        val intro = TextView(activity).apply {
            text = if (updateAvailable) {
                "A new version is available. Review the improvements below. Nothing will download or install unless you tap Update Now."
            } else {
                "Your app has been updated. Here are the improvements included in this version."
            }
            textSize = 14f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(dp(activity, 2), dp(activity, 4), dp(activity, 2), dp(activity, 12))
        }
        page.addView(intro)

        val scroll = ScrollView(activity).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
        }
        val featureList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val notes = release.notes.lineSequence()
            .map { it.trim().removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .toList()
        // Never display a generic feature list: every update must show its own
        // published release notes, or clearly state that the publisher omitted them.
        val details = notes
            .filterNot { it.contains("Release notes were not published", ignoreCase = true) }
            .ifEmpty { listOf("Release notes were not published for this build. Please check the release page for details.") }
        details.forEachIndexed { index, detail ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(activity, 14).toFloat()
                    setColor(ContextCompat.getColor(activity, R.color.rss_surface))
                    setStroke(dp(activity, 1), ContextCompat.getColor(activity, R.color.rss_card_border))
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 8) }
            }
            val icon = TextView(activity).apply {
                text = listOf("📈", "💳", "🎨", "🔐", "☁️", "⚡")[index % 6]
                textSize = 23f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44))
            }
            val text = TextView(activity).apply {
                this.text = detail
                textSize = 13f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setPadding(dp(activity, 10), 0, 0, 0)
            }
            row.addView(icon)
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            featureList.addView(row)
        }
        scroll.addView(featureList)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val status = TextView(activity).apply {
            text = if (updateAvailable) "Update not started — waiting for your confirmation." else "Installed successfully"
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(0, dp(activity, 10), 0, dp(activity, 8))
        }
        releaseStatusView = status
        page.addView(status)

        if (updateAvailable) {
            val actions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val later = TextView(activity).apply {
                text = "Later"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                background = GradientDrawable().apply {
                    cornerRadius = dp(activity, 16).toFloat()
                    setColor(ContextCompat.getColor(activity, R.color.rss_surface))
                    setStroke(dp(activity, 1), ContextCompat.getColor(activity, R.color.rss_card_border))
                }
                setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    prefs.edit()
                        .putInt(KEY_LATER_BUILD, release.buildNumber)
                        .putLong(KEY_LATER_UNTIL, System.currentTimeMillis() + UPDATE_LATER_SNOOZE_MS)
                        .apply()
                    dialog.dismiss()
                }
            }
            val updateNow = TextView(activity).apply {
                text = "Update Now"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(activity, 16).toFloat()
                    setColor(Color.parseColor("#1677B8"))
                }
                setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(activity, android.Manifest.permission.POST_NOTIFICATIONS) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        @Suppress("DEPRECATION")
                        activity.requestPermissions(
                            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                            UPDATE_NOTIFICATION_PERMISSION_REQUEST_CODE
                        )
                    }
                    prefs.edit().putBoolean(KEY_UPDATE_ACCEPTED, true).apply()
                    dialog.dismiss()
                    startAutomaticDownload(activity, release)
                }
            }
            actions.addView(later, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginEnd = dp(activity, 8)
            })
            actions.addView(updateNow, LinearLayout.LayoutParams(0, -2, 1f))
            page.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(activity, 4) })
        } else {
            val action = TextView(activity).apply {
                text = "Let's Explore"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(activity, 16).toFloat()
                    setColor(Color.parseColor("#1677B8"))
                }
                setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    prefs.edit().putInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, release.buildNumber).apply()
                    dialog.dismiss()
                }
            }
            page.addView(action, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(activity, 4) })
        }

        dialog.setContentView(page)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener {
            if (!updateAvailable) {
                prefs.edit().putInt(KEY_LAST_SEEN_WHATS_NEW_BUILD, release.buildNumber).apply()
            }
            if (releaseDetailsDialog === dialog) releaseDetailsDialog = null
            if (releaseStatusView === status) releaseStatusView = null
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        releaseDetailsDialog = dialog
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun showInfo(activity: Activity, title: String, message: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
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
        private const val KEY_LAST_AUTO_CHECK_AT = "last_auto_update_check_at"
        private const val KEY_LATER_BUILD = "update_later_build"
        private const val KEY_LATER_UNTIL = "update_later_until"
        private const val AUTO_CHECK_INTERVAL_MS = 30L * 60L * 1000L
        private const val UPDATE_LATER_SNOOZE_MS = 24L * 60L * 60L * 1000L
        private const val KEY_LAST_SEEN_WHATS_NEW_BUILD = "last_seen_whats_new_build"
        private const val KEY_PENDING_APK_PATH = "pending_apk_path"
        private const val KEY_PENDING_BUILD = "pending_build"
        private const val KEY_INSTALLER_LAUNCHED = "installer_launched"
        private const val KEY_UPDATE_ACCEPTED = "update_accepted"
        private const val KEY_ACTIVE_DOWNLOAD_BUILD = "active_download_build"
        private const val KEY_ACTIVE_DOWNLOAD_URL = "active_download_url"
        private const val KEY_ACTIVE_DOWNLOAD_SHA256 = "active_download_sha256"
        private const val UPDATE_NOTIFICATION_ID = 7402
        private const val KEY_UNKNOWN_SOURCE_SETTINGS_OPENED = "unknown_source_settings_opened"
        private const val RELEASES_API = "https://api.github.com/repos/riyazamra1/RSS-Money-Manager/releases?per_page=20"
        private const val RELEASE_DOWNLOAD_PREFIX = "https://github.com/riyazamra1/RSS-Money-Manager/releases/"
        private const val APK_ASSET_NAME = "app-debug.apk"
        private const val PLAY_STORE_PACKAGE = "com.android.vending"
        private const val PLAY_UPDATE_REQUEST_CODE = 7401
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val UPDATE_NOTIFICATION_PERMISSION_REQUEST_CODE = 7403
        private const val MAX_APK_BYTES = 250L * 1024L * 1024L
    }
}
