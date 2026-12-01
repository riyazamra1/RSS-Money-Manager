package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Google Play Policy-compliant In-App Auto-Update controller.
 * - Background check on app startup (no manual reinstall required; preserves all local data).
 * - Auto-Update ON: automatically downloads and installs available updates via Play Core.
 * - Auto-Update OFF: checks in background and prompts the user ("Install" or "Not Now").
 */
class AppUpdateController(
    context: Context,
    private val appUpdateManager: AppUpdateManager = AppUpdateManagerFactory.create(context.applicationContext)
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var lastPromptedVersionCode: Int = -1
    private var activeUpdateType: Int? = null

    private var onStatusChanged: ((String) -> Unit)? = null

    private val installStateListener = InstallStateUpdatedListener { state ->
        when (state.installStatus()) {
            InstallStatus.DOWNLOADING -> {
                val total = state.totalBytesToDownload().coerceAtLeast(1L)
                val progress = ((state.bytesDownloaded() * 100L) / total).toInt().coerceIn(0, 100)
                onStatusChanged?.invoke("Downloading update ($progress%)...")
            }
            InstallStatus.DOWNLOADED -> {
                onStatusChanged?.invoke("Update downloaded. Installing automatically...")
                appUpdateManager.completeUpdate()
            }
            InstallStatus.INSTALLING -> {
                onStatusChanged?.invoke("Installing update...")
            }
            InstallStatus.INSTALLED -> {
                onStatusChanged?.invoke("App is up to date (v${BuildConfig.VERSION_NAME})")
            }
            InstallStatus.FAILED -> {
                onStatusChanged?.invoke("Update failed. Try again from Settings.")
            }
            else -> Unit
        }
    }

    fun isAutoUpdateEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_UPDATE_ENABLED, true)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE_ENABLED, enabled).apply()
    }

    fun startListening(statusCallback: ((String) -> Unit)? = null) {
        onStatusChanged = statusCallback
        appUpdateManager.registerListener(installStateListener)
    }

    fun stopListening() {
        appUpdateManager.unregisterListener(installStateListener)
        onStatusChanged = null
    }

    /**
     * Checks for app updates in the background.
     * - Auto-Update ON: automatically launches Play In-App Update and installs upon download.
     * - Auto-Update OFF: prompts the user with an Install / Not Now confirmation dialog.
     */
    fun checkForUpdates(activity: Activity, manualCheck: Boolean = false) {
        if (manualCheck) {
            onStatusChanged?.invoke("Checking for updates...")
        }
        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
                handleUpdateInfo(activity, info, manualCheck)
            }
            .addOnFailureListener {
                if (activity.isFinishing || activity.isDestroyed) return@addOnFailureListener
                if (manualCheck) {
                    val msg = "No Play Store update channel found on this build (v${BuildConfig.VERSION_NAME})."
                    onStatusChanged?.invoke(msg)
                    showStoreFallbackDialog(activity)
                } else {
                    onStatusChanged?.invoke("Up to date (v${BuildConfig.VERSION_NAME})")
                }
            }
    }

    /**
     * Called in Activity.onResume() to seamlessly complete any downloaded update
     * or resume an interrupted immediate update.
     */
    fun resumePendingUpdateIfAny(activity: Activity) {
        appUpdateManager.appUpdateInfo.addOnSuccessListener { info ->
            if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                if (isAutoUpdateEnabled()) {
                    appUpdateManager.completeUpdate()
                } else {
                    promptCompleteDownloadedUpdate(activity)
                }
            } else if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                launchUpdateFlow(activity, info, AppUpdateType.IMMEDIATE)
            }
        }
    }

    private fun handleUpdateInfo(activity: Activity, info: AppUpdateInfo, manualCheck: Boolean) {
        if (info.installStatus() == InstallStatus.DOWNLOADED) {
            if (isAutoUpdateEnabled()) {
                onStatusChanged?.invoke("Installing downloaded update...")
                appUpdateManager.completeUpdate()
            } else {
                promptCompleteDownloadedUpdate(activity)
            }
            return
        }

        if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
            val availableVersion = info.availableVersionCode()
            onStatusChanged?.invoke("Update available (Build $availableVersion)")

            if (isAutoUpdateEnabled()) {
                val preferredType = when {
                    info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                    info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                    else -> null
                }
                if (preferredType != null) {
                    launchUpdateFlow(activity, info, preferredType)
                }
            } else if (manualCheck || lastPromptedVersionCode != availableVersion) {
                lastPromptedVersionCode = availableVersion
                promptUserToInstallUpdate(activity, info)
            }
        } else if (manualCheck) {
            onStatusChanged?.invoke("You're on the latest version (v${BuildConfig.VERSION_NAME})")
            MaterialAlertDialogBuilder(activity)
                .setTitle("Up to Date")
                .setMessage("RSS Money Manager v${BuildConfig.VERSION_NAME} is already the latest version.")
                .setPositiveButton("OK", null)
                .show()
        } else {
            onStatusChanged?.invoke("Up to date (v${BuildConfig.VERSION_NAME})")
        }
    }

    private fun promptUserToInstallUpdate(activity: Activity, info: AppUpdateInfo) {
        val versionCode = info.availableVersionCode()
        MaterialAlertDialogBuilder(activity)
            .setTitle("Update Available")
            .setMessage(
                "A newer version of RSS Money Manager (Build $versionCode) is ready.\n\n" +
                    "Install now without losing any of your local financial data?"
            )
            .setNegativeButton("Not Now") { _, _ ->
                onStatusChanged?.invoke("Update postponed (Build $versionCode)")
            }
            .setPositiveButton("Install") { _, _ ->
                val type = when {
                    info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                    info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                    else -> null
                }
                if (type != null) {
                    launchUpdateFlow(activity, info, type)
                } else {
                    openPlayStoreListing(activity)
                }
            }
            .show()
    }

    private fun promptCompleteDownloadedUpdate(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Update Ready to Install")
            .setMessage("The latest RSS Money Manager update has been downloaded. Restart and install now?")
            .setNegativeButton("Later", null)
            .setPositiveButton("Install Now") { _, _ ->
                appUpdateManager.completeUpdate()
            }
            .show()
    }

    private fun launchUpdateFlow(activity: Activity, info: AppUpdateInfo, updateType: Int) {
        activeUpdateType = updateType
        runCatching {
            val options = AppUpdateOptions.newBuilder(updateType).build()
            appUpdateManager.startUpdateFlowForResult(info, activity, options, UPDATE_REQUEST_CODE)
        }.onFailure {
            onStatusChanged?.invoke("Unable to launch Play update flow right now.")
        }
    }

    private fun showStoreFallbackDialog(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("App Updates & GitHub Releases")
            .setMessage(
                "Current version: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}).\n\n" +
                    "Automatic in-app updates are active via Google Play and GitHub Releases. " +
                    "Check our GitHub repository for the latest APK releases and source code."
            )
            .setNegativeButton("Close", null)
            .setNeutralButton("GitHub Releases") { _, _ ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/riyaz/rssmoneymanager/releases"))
                runCatching { activity.startActivity(intent) }
            }
            .setPositiveButton("Google Play") { _, _ ->
                openPlayStoreListing(activity)
            }
            .show()
    }

    private fun openPlayStoreListing(activity: Activity) {
        val pkg = activity.packageName
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
        runCatching { activity.startActivity(marketIntent) }
            .onFailure { runCatching { activity.startActivity(webIntent) } }
    }

    companion object {
        private const val PREFS_NAME = "rss_app_updates"
        private const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
        const val UPDATE_REQUEST_CODE = 9401
    }
}
