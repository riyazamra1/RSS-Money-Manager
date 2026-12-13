package com.riyaz.rssmoneymanager

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Persistent foreground APK download. WorkManager owns the transfer, so it survives
 * Activity destruction and ordinary app dismissal. Android still controls installation.
 */
class AppUpdateDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val build = inputData.getInt(KEY_BUILD, 0)
        val url = inputData.getString(KEY_URL).orEmpty()
        val expectedSha256 = inputData.getString(KEY_SHA256)
        if (build <= 0 || !url.startsWith("https://")) {
            return@withContext Result.failure(workDataOf(KEY_ERROR to "Invalid update download details."))
        }

        val folder = File(applicationContext.filesDir, "app-updates").apply { mkdirs() }
        val target = File(folder, "rss-money-manager-$build.apk")
        val temporary = File(folder, "update-$build.part")
        var connection: HttpURLConnection? = null

        try {
            setForeground(createForegroundInfo(0, "Preparing download…", true))
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 10000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RSS-Money-Manager-Android")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("APK server returned HTTP $status")

            val digest = MessageDigest.getInstance("SHA-256")
            val total = connection.contentLengthLong
            var downloaded = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        if (downloaded > MAX_APK_BYTES) {
                            throw IllegalStateException("APK exceeds the permitted size")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val percent = if (total > 0L) {
                            ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        } else 0
                        if (total <= 0L || percent != lastPercent) {
                            val detail = if (total > 0L) {
                                "$percent% • ${formatBytes(downloaded)} / ${formatBytes(total)}"
                            } else "${formatBytes(downloaded)} downloaded"
                            setProgress(workDataOf(KEY_PERCENT to percent, KEY_DETAIL to detail))
                            setForeground(createForegroundInfo(percent, detail, true))
                            lastPercent = percent
                        }
                    }
                }
            }

            if (temporary.length() <= 0L) throw IllegalStateException("Downloaded APK is empty")
            if (!expectedSha256.isNullOrBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    throw SecurityException("Downloaded APK SHA-256 verification failed")
                }
            }
            if (target.exists() && !target.delete()) {
                throw IllegalStateException("Could not replace the previous APK file")
            }
            if (!temporary.renameTo(target)) {
                throw IllegalStateException("Could not save the downloaded APK")
            }

            applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_PENDING_APK_PATH, target.absolutePath)
                .putInt(KEY_PENDING_BUILD, build)
                .putBoolean(KEY_INSTALLER_LAUNCHED, false)
                .putBoolean(KEY_UPDATE_ACCEPTED, true)
                .apply()

            showCompletedNotification(build)
            Result.success(workDataOf(KEY_FILE_PATH to target.absolutePath, KEY_BUILD to build))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            temporary.delete()
            target.takeIf { it.exists() }?.delete()
            throw cancelled
        } catch (error: Exception) {
            temporary.delete()
            Result.failure(workDataOf(KEY_ERROR to (error.localizedMessage ?: "APK download failed.")))
        } finally {
            connection?.disconnect()
        }
    }

    override fun onStopped() {
        val build = inputData.getInt(KEY_BUILD, 0)
        if (build > 0) {
            File(applicationContext.filesDir, "app-updates/update-$build.part").delete()
        }
        super.onStopped()
    }

    private suspend fun createForegroundInfo(percent: Int, detail: String, ongoing: Boolean): ForegroundInfo {
        ensureNotificationChannel()
        val cancelIntent = Intent(applicationContext, AppUpdateCancelReceiver::class.java)
            .setAction(AppUpdateCancelReceiver.ACTION_CANCEL_DOWNLOAD)
        val cancelPendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            CANCEL_REQUEST_CODE,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_mine)
            .setContentTitle("RSS Money Manager update")
            .setContentText(detail)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent.coerceIn(0, 100), percent == 0)
            .addAction(R.drawable.ic_nav_mine, "Cancel", cancelPendingIntent)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                UPDATE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(UPDATE_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = ContextCompat.getSystemService(applicationContext, NotificationManager::class.java)
                ?: return
            manager.createNotificationChannel(
                NotificationChannel(UPDATE_CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "RSS Money Manager APK download progress"
                }
            )
        }
    }

    private fun showCompletedNotification(build: Int) {
        ensureNotificationChannel()
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_INSTALL_PROMPT, true)
        }
        val openPendingIntent = PendingIntent.getActivity(
            applicationContext,
            INSTALL_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_mine)
            .setContentTitle("RSS Money Manager update downloaded")
            .setContentText("Build $build is ready. Tap to install.")
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPendingIntent)
            .addAction(R.drawable.ic_nav_mine, "Install", openPendingIntent)
            .build()
        val manager = ContextCompat.getSystemService(applicationContext, NotificationManager::class.java)
        manager?.notify(INSTALL_NOTIFICATION_ID, notification)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(java.util.Locale.getDefault(), "%.1f KB", kb)
        return String.format(java.util.Locale.getDefault(), "%.1f MB", kb / 1024.0)
    }

    companion object {
        const val UNIQUE_WORK_NAME = "rss_money_manager_apk_download"
        const val KEY_URL = "apk_url"
        const val KEY_BUILD = "apk_build"
        const val KEY_SHA256 = "apk_sha256"
        const val KEY_PERCENT = "download_percent"
        const val KEY_DETAIL = "download_detail"
        const val KEY_ERROR = "download_error"
        const val KEY_FILE_PATH = "download_file_path"
        const val EXTRA_OPEN_INSTALL_PROMPT = "open_update_install_prompt"

        private const val PREFS_NAME = "rss_app_updates"
        private const val KEY_PENDING_APK_PATH = "pending_apk_path"
        private const val KEY_PENDING_BUILD = "pending_build"
        private const val KEY_INSTALLER_LAUNCHED = "installer_launched"
        private const val KEY_UPDATE_ACCEPTED = "update_accepted"
        private const val UPDATE_CHANNEL_ID = "rss_app_updates"
        private const val UPDATE_NOTIFICATION_ID = 7402
        private const val INSTALL_NOTIFICATION_ID = 7404
        private const val CANCEL_REQUEST_CODE = 7405
        private const val INSTALL_REQUEST_CODE = 7406
        private const val MAX_APK_BYTES = 250L * 1024L * 1024L
    }
}
