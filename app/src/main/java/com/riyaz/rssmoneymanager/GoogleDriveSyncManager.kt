package com.riyaz.rssmoneymanager

import android.accounts.Account
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Google Drive encrypted `.rmm` backup, restore, and automatic periodic background sync manager.
 * Uses Google Sign-In OAuth (`drive.appdata` & `drive.file`) and Google Drive REST v3 API.
 */
object GoogleDriveSyncManager {
    private const val PREFS_NAME = "rss_drive_sync"
    private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
    private const val KEY_SYNC_INTERVAL_MINUTES = "sync_interval_minutes"
    private const val KEY_LAST_SYNC_MILLIS = "last_sync_millis"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
    private const val KEY_CONNECTED_EMAIL = "connected_google_email"

    const val SCOPE_DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    private const val OAUTH_SCOPE_STRING = "oauth2:$SCOPE_DRIVE_APPDATA $SCOPE_DRIVE_FILE"
    private const val BACKUP_FILENAME = "rss_money_manager_backup.rmm"
    private const val WORK_NAME = "rss_money_manager_auto_sync_work"

    data class SyncIntervalOption(val minutes: Long, val label: String)

    val INTERVAL_OPTIONS = listOf(
        SyncIntervalOption(15L, "Every 15 minutes"),
        SyncIntervalOption(30L, "Every 30 minutes"),
        SyncIntervalOption(60L, "Every 1 hour"),
        SyncIntervalOption(360L, "Every 6 hours"),
        SyncIntervalOption(720L, "Every 12 hours"),
        SyncIntervalOption(1440L, "Daily (24 hours)")
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SYNC_ENABLED, false)

    fun setAutoSyncEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SYNC_ENABLED, enabled).apply()
        scheduleOrCancelAutoSync(context)
    }

    fun getSyncIntervalMinutes(context: Context): Long =
        prefs(context).getLong(KEY_SYNC_INTERVAL_MINUTES, 60L).coerceAtLeast(15L)

    fun setSyncIntervalMinutes(context: Context, minutes: Long) {
        val valid = minutes.coerceAtLeast(15L)
        prefs(context).edit().putLong(KEY_SYNC_INTERVAL_MINUTES, valid).apply()
        if (isAutoSyncEnabled(context)) {
            scheduleOrCancelAutoSync(context)
        }
    }

    fun getSyncIntervalLabel(context: Context): String {
        val min = getSyncIntervalMinutes(context)
        return INTERVAL_OPTIONS.firstOrNull { it.minutes == min }?.label ?: "Every $min minutes"
    }

    fun getLastSyncSummary(context: Context): String {
        val lastMillis = prefs(context).getLong(KEY_LAST_SYNC_MILLIS, 0L)
        val status = prefs(context).getString(KEY_LAST_SYNC_STATUS, null)
        if (lastMillis <= 0L) return status ?: "Never synced"
        val formatted = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(lastMillis))
        return if (!status.isNullOrBlank()) "$status ($formatted)" else "Last synced: $formatted"
    }

    fun getConnectedAccountEmail(context: Context): String {
        val signedIn = GoogleSignIn.getLastSignedInAccount(context)
        val email = signedIn?.email ?: prefs(context).getString(KEY_CONNECTED_EMAIL, "").orEmpty()
        return email
    }

    fun recordConnectedAccount(context: Context, account: GoogleSignInAccount?) {
        val email = account?.email.orEmpty()
        prefs(context).edit().putString(KEY_CONNECTED_EMAIL, email).apply()
    }

    fun clearConnectedAccount(context: Context) {
        prefs(context).edit().remove(KEY_CONNECTED_EMAIL).apply()
    }

    private fun localMirrorFileForCurrentUser(context: Context): java.io.File {
        val currentEmail = BackupRestoreManager.resolveCurrentUserEmail(context)
        val fp = BackupRestoreManager.computeUserFingerprint(currentEmail).take(16)
        val name = if (fp.isNotBlank()) "rss_money_manager_backup_$fp.rmm" else BACKUP_FILENAME
        return java.io.File(context.filesDir, name)
    }

    fun buildGoogleSignInClient(context: Context): GoogleSignInClient {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_DRIVE_APPDATA), Scope(SCOPE_DRIVE_FILE))
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    fun getSignInIntent(context: Context): Intent =
        buildGoogleSignInClient(context).signInIntent

    fun scheduleOrCancelAutoSync(context: Context) {
        runCatching {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (!isAutoSyncEnabled(context)) {
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }
            val intervalMinutes = getSyncIntervalMinutes(context).coerceAtLeast(15L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<AutoSyncWorker>(intervalMinutes, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    /**
     * Uploads an encrypted `.rmm` backup to Google Drive (`appDataFolder` + local fallback snapshot).
     */
    suspend fun uploadEncryptedBackupToDrive(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val activeUserEmail = BackupRestoreManager.resolveCurrentUserEmail(context)
            require(activeUserEmail.isNotBlank()) {
                "Sign in to your RSS Money Manager account before creating a cloud backup."
            }
            val encryptedBytes = BackupRestoreManager.createEncryptedRmmBytes(context)
            // Keep an encrypted local auto-sync mirror strictly scoped to this user
            val localMirror = localMirrorFileForCurrentUser(context)
            localMirror.writeBytes(encryptedBytes)

            val account = GoogleSignIn.getLastSignedInAccount(context)?.account
                ?: getConnectedAccountEmail(context).takeIf { it.isNotBlank() }?.let { Account(it, "com.google") }

            if (account == null) {
                recordSyncStatus(context, "Local encrypted .rmm synced for $activeUserEmail (Connect Google account for cloud Drive upload)")
                return@runCatching "Saved encrypted .rmm locally for $activeUserEmail. Sign in with Google to upload to Google Drive."
            }

            val token = runCatching {
                GoogleAuthUtil.getToken(context, account, OAUTH_SCOPE_STRING)
            }.getOrElse {
                recordSyncStatus(context, "Saved locally for $activeUserEmail (Google Drive sign-in unavailable or cancelled)")
                return@runCatching "Saved encrypted .rmm locally for $activeUserEmail. Google Drive sign-in was cancelled or unavailable."
            }
            val existingFileId = findExistingBackupFileId(token)
            if (existingFileId != null) {
                updateDriveFileContent(token, existingFileId, encryptedBytes)
            } else {
                createDriveFile(token, encryptedBytes)
            }
            recordSyncStatus(context, "Synced encrypted .rmm to Google Drive ($activeUserEmail)")
            "Encrypted .rmm backup uploaded to Google Drive (${account.name}) for $activeUserEmail."
        }.onFailure { err ->
            recordSyncStatus(context, "Sync failed (${err.localizedMessage ?: "Offline"})")
        }
    }

    /**
     * Downloads and decrypts the latest `.rmm` backup from Google Drive (or this user's local encrypted mirror if offline),
     * strictly verifying that the backup belongs to the currently signed-in user.
     */
    suspend fun downloadAndRestoreFromDrive(context: Context): Result<BackupRestoreManager.ValidationResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val activeUserEmail = BackupRestoreManager.resolveCurrentUserEmail(context)
                require(activeUserEmail.isNotBlank()) {
                    "Sign in to your RSS Money Manager account before restoring a backup."
                }
                val account = GoogleSignIn.getLastSignedInAccount(context)?.account
                    ?: getConnectedAccountEmail(context).takeIf { it.isNotBlank() }?.let { Account(it, "com.google") }

                val rawBytes: ByteArray = if (account != null) {
                    val token = GoogleAuthUtil.getToken(context, account, OAUTH_SCOPE_STRING)
                    val fileId = findExistingBackupFileId(token)
                        ?: error("No encrypted .rmm backup found on your Google Drive.")
                    downloadDriveFileBytes(token, fileId)
                } else {
                    val localMirror = localMirrorFileForCurrentUser(context)
                    if (!localMirror.exists()) {
                        error("No backup found for $activeUserEmail. Connect Google Drive or import your own encrypted .rmm backup.")
                    }
                    localMirror.readBytes()
                }

                val validation = BackupRestoreManager.validateRmmOrJson(rawBytes, context, activeUserEmail)
                require(validation.isValid && validation.parsedJson != null) {
                    validation.message
                }
                BackupRestoreManager.restoreBackup(context, validation.parsedJson)
                recordSyncStatus(context, "Restored encrypted .rmm backup ($activeUserEmail)")
                validation
            }
        }

    private fun recordSyncStatus(context: Context, status: String) {
        prefs(context).edit()
            .putLong(KEY_LAST_SYNC_MILLIS, System.currentTimeMillis())
            .putString(KEY_LAST_SYNC_STATUS, status)
            .apply()
    }

    private fun findExistingBackupFileId(accessToken: String): String? {
        val query = URLEncoder.encode("name = '$BACKUP_FILENAME' and trashed = false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$query&fields=files(id,name)")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }
            .orEmpty()
        conn.disconnect()
        if (code !in 200..299) error("Google Drive list failed (HTTP $code): $body")
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() } else null
    }

    private fun createDriveFile(accessToken: String, content: ByteArray) {
        val boundary = "===rss_rmm_boundary_${System.currentTimeMillis()}==="
        val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        }
        val metadataJson = JSONObject().apply {
            put("name", BACKUP_FILENAME)
            put("parents", org.json.JSONArray().put("appDataFolder"))
            put("mimeType", "application/octet-stream")
        }.toString()

        conn.outputStream.use { out ->
            val header = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadataJson\r\n" +
                "--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
            out.write(header.toByteArray(Charsets.UTF_8))
            out.write(content)
            out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        }
        val code = conn.responseCode
        conn.disconnect()
        if (code !in 200..299) error("Google Drive upload failed (HTTP $code)")
    }

    private fun updateDriveFileContent(accessToken: String, fileId: String, content: ByteArray) {
        val url = URL("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "PATCH"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        conn.outputStream.use { it.write(content) }
        val code = conn.responseCode
        conn.disconnect()
        if (code !in 200..299) error("Google Drive update failed (HTTP $code)")
    }

    private fun downloadDriveFileBytes(accessToken: String, fileId: String): ByteArray {
        val url = URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            error("Google Drive download failed (HTTP $code)")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        return bytes
    }

    class AutoSyncWorker(
        appContext: Context,
        params: WorkerParameters
    ) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result {
            val rssCoreResult = runCatching {
                RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = true)
            }.getOrNull()
            if (!isAutoSyncEnabled(applicationContext)) {
                return if (rssCoreResult == null || rssCoreResult.ok) Result.success() else Result.retry()
            }
            return uploadEncryptedBackupToDrive(applicationContext).fold(
                onSuccess = { Result.success() },
                onFailure = { if (rssCoreResult?.ok == true) Result.success() else Result.retry() }
            )
        }
    }
}
