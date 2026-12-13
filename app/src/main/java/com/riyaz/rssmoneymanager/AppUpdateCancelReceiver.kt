package com.riyaz.rssmoneymanager

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import java.io.File

/** Handles the Cancel action shown in the persistent APK download notification. */
class AppUpdateCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_CANCEL_DOWNLOAD) return
        WorkManager.getInstance(context).cancelUniqueWork(AppUpdateDownloadWorker.UNIQUE_WORK_NAME)
        val build = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ACTIVE_DOWNLOAD_BUILD, 0)
        if (build > 0) {
            File(context.filesDir, "app-updates/update-$build.part").delete()
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_UPDATE_ACCEPTED)
            .remove(KEY_ACTIVE_DOWNLOAD_BUILD)
            .apply()
    }

    companion object {
        const val ACTION_CANCEL_DOWNLOAD = "com.riyaz.rssmoneymanager.CANCEL_APK_DOWNLOAD"
        private const val PREFS_NAME = "rss_app_updates"
        private const val KEY_ACTIVE_DOWNLOAD_BUILD = "active_download_build"
        private const val KEY_ACTIVE_DOWNLOAD_URL = "active_download_url"
        private const val KEY_ACTIVE_DOWNLOAD_SHA256 = "active_download_sha256"
        private const val KEY_UPDATE_ACCEPTED = "update_accepted"
    }
}
