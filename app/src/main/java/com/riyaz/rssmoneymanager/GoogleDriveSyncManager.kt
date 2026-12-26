package com.riyaz.rssmoneymanager

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Google Drive encrypted `.rmm` backup, restore, and automatic periodic background sync manager.
 * Uses Google Sign-In OAuth (`drive.file`) and Google Drive REST v3 API with folder management:
 * "RSS Money Manager" (auto-created if missing, containing a warning text file:
 * "Don't delete - it is backup for RSS Money Manager").
 */
object GoogleDriveSyncManager {
    private const val PREFS_NAME = "rss_drive_sync"
    private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
    private const val KEY_SYNC_INTERVAL_MINUTES = "sync_interval_minutes"
    private const val KEY_LAST_SYNC_MILLIS = "last_sync_millis"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
    private const val KEY_CONNECTED_EMAIL = "connected_google_email"
    private const val KEY_MANUALLY_SIGNED_OUT = "drive_manually_signed_out"

    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    private const val OAUTH_SCOPE_STRING = "oauth2:$SCOPE_DRIVE_FILE"
    private const val FOLDER_NAME = "RSS Money Manager"
    private const val BACKUP_FILENAME = "rss_money_manager_backup.rmm"
    private const val WARNING_FILENAME = "README_DONT_DELETE.txt"
    private const val WARNING_CONTENT = "Don't delete - it is backup for RSS Money Manager"
    private const val WORK_NAME = "rss_money_manager_auto_sync_work"

    data class SyncIntervalOption(val minutes: Long, val label: String)

    val INTERVAL_OPTIONS = listOf(
        SyncIntervalOption(0L, "Instant (Every transaction)"),
        SyncIntervalOption(5L, "Every 5 minutes"),
        SyncIntervalOption(10L, "Every 10 minutes"),
        SyncIntervalOption(15L, "Every 15 minutes"),
        SyncIntervalOption(30L, "Every 30 minutes"),
        SyncIntervalOption(60L, "Every 1 hour"),
        SyncIntervalOption(180L, "Every 3 hours"),
        SyncIntervalOption(360L, "Every 6 hours"),
        SyncIntervalOption(720L, "Every 12 hours"),
        SyncIntervalOption(1440L, "Daily (24 hours)")
    )

    private const val DELAYED_WORK_NAME = "rss_money_manager_delayed_drive_sync"
    private val autoBackupScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )
    private var pendingDrivePushJob: kotlinx.coroutines.Job? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SYNC_ENABLED, false)

    fun setAutoSyncEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SYNC_ENABLED, enabled).apply()
        scheduleOrCancelAutoSync(context)
        if (!enabled) {
            pendingDrivePushJob?.cancel()
            runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(DELAYED_WORK_NAME) }
        }
    }

    fun getSyncIntervalMinutes(context: Context): Long =
        prefs(context).getLong(KEY_SYNC_INTERVAL_MINUTES, 0L).coerceAtLeast(0L)

    fun setSyncIntervalMinutes(context: Context, minutes: Long) {
        val valid = minutes.coerceAtLeast(0L)
        prefs(context).edit().putLong(KEY_SYNC_INTERVAL_MINUTES, valid).apply()
        if (isAutoSyncEnabled(context)) {
            scheduleOrCancelAutoSync(context)
            if (valid == 0L) {
                triggerAutoBackupForChangeAsync(context)
            }
        }
    }

    fun getSyncIntervalLabel(context: Context): String {
        val min = getSyncIntervalMinutes(context)
        return INTERVAL_OPTIONS.firstOrNull { it.minutes == min }?.label
            ?: if (min == 0L) "Instant (Every transaction)" else "Every $min minutes"
    }

    fun triggerAutoBackupForChangeAsync(context: Context) {
        val appCtx = context.applicationContext
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
        if (!isAutoSyncEnabled(appCtx) || isManuallySignedOut(appCtx)) return
        val account = GoogleSignIn.getLastSignedInAccount(appCtx) ?: return
        if (!GoogleSignIn.hasPermissions(account, Scope(SCOPE_DRIVE_FILE))) return

        val intervalMin = getSyncIntervalMinutes(appCtx)
        if (intervalMin == 0L) {
            pendingDrivePushJob?.cancel()
            pendingDrivePushJob = autoBackupScope.launch {
                kotlinx.coroutines.delay(1_500L)
                val res = uploadEncryptedBackupToDrive(appCtx)
                if (res.isFailure) {
                    enqueueDelayedDriveBackup(appCtx, 1L)
                }
            }
        } else {
            enqueueDelayedDriveBackup(appCtx, intervalMin)
        }
    }

    private fun enqueueDelayedDriveBackup(context: Context, delayMinutes: Long) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val work = androidx.work.OneTimeWorkRequestBuilder<AutoSyncWorker>()
                .setInitialDelay(delayMinutes.coerceAtLeast(1L), TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                DELAYED_WORK_NAME,
                androidx.work.ExistingWorkPolicy.KEEP,
                work
            )
        }
    }

    fun getLastSyncSummary(context: Context): String {
        val lastMillis = prefs(context).getLong(KEY_LAST_SYNC_MILLIS, 0L)
        val status = prefs(context).getString(KEY_LAST_SYNC_STATUS, null)
        if (lastMillis <= 0L) return status ?: "Never synced"
        val formatted = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(lastMillis))
        return if (!status.isNullOrBlank()) "$status ($formatted)" else "Last synced: $formatted"
    }

    /**
     * SHA-1 fingerprint of the certificate signing the APK currently installed on this device.
     * This is the exact fingerprint that must be registered on the Android OAuth client.
     */
    fun getInstalledSigningCertificateSha1(context: Context): String = runCatching {
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures
        }
        val certificate = signatures?.firstOrNull()?.toByteArray()
            ?: error("Installed APK signing certificate is unavailable.")
        MessageDigest.getInstance("SHA-1").digest(certificate)
            .joinToString(":") { byte -> "%02X".format(byte) }
    }.getOrDefault("Unavailable")

    fun isManuallySignedOut(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MANUALLY_SIGNED_OUT, false)

    fun getConnectedAccountEmail(context: Context): String {
        if (isManuallySignedOut(context)) {
            return ""
        }
        val account = GoogleSignIn.getLastSignedInAccount(context)
        val hasDrivePermission = account != null &&
            GoogleSignIn.hasPermissions(account, Scope(SCOPE_DRIVE_FILE))
        val email = if (hasDrivePermission) account?.email.orEmpty() else ""
        if (email.isBlank()) {
            // A Google account without the Drive scope is not a connected Drive account.
            prefs(context).edit().remove(KEY_CONNECTED_EMAIL).apply()
        }
        return email
    }

    fun recordConnectedAccount(context: Context, account: GoogleSignInAccount?) {
        val email = account?.email.orEmpty()
        prefs(context).edit()
            .putString(KEY_CONNECTED_EMAIL, email)
            .putBoolean(KEY_MANUALLY_SIGNED_OUT, false)
            .apply()
    }

    fun clearConnectedAccount(context: Context) {
        prefs(context).edit()
            .remove(KEY_CONNECTED_EMAIL)
            .putBoolean(KEY_MANUALLY_SIGNED_OUT, true)
            .apply()
    }

    /**
     * Signs this app out of the selected Google account so the next LOGIN opens
     * account selection again. Does not delete Drive files, local backups, or Auto Sync settings.
     */
    fun signOut(context: Context, onComplete: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        signOut(appContext, { buildGoogleSignInClient(appContext).signOut() }, onComplete)
    }

    /**
     * Task-provider overload keeps the Google Sign-In completion path deterministic in tests.
     * Production still uses the real GoogleSignInClient task through the public overload.
     */
    internal fun signOut(
        context: Context,
        requestSignOut: () -> Task<Void>,
        onComplete: (Boolean) -> Unit
    ) {
        val appContext = context.applicationContext
        clearConnectedAccount(appContext)
        runCatching {
            requestSignOut().addOnCompleteListener {
                clearConnectedAccount(appContext)
                onComplete(true)
            }
        }.onFailure {
            clearConnectedAccount(appContext)
            onComplete(true)
        }
    }

    internal fun backupFileNameForUser(email: String): String {
        val normalized = email.trim().lowercase(Locale.US)
        require(normalized.isNotBlank()) { "A signed-in RSS Money Manager account is required." }
        val fingerprint = BackupRestoreManager.computeUserFingerprint(normalized).take(16)
        return "rss_money_manager_backup_$fingerprint.rmm"
    }

    private fun localMirrorFileForCurrentUser(context: Context): java.io.File {
        val currentEmail = BackupRestoreManager.resolveCurrentUserEmail(context)
        return java.io.File(context.filesDir, backupFileNameForUser(currentEmail))
    }

    fun buildGoogleSignInClient(context: Context): GoogleSignInClient {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_DRIVE_FILE))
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
     * Resolves or creates the Google Drive folder "RSS Money Manager" and ensures the warning file exists.
     */
    private fun getOrCreateRssFolderId(accessToken: String): String {
        val query = URLEncoder.encode("name = '$FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)")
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
        if (code !in 200..299) error("Google Drive folder search failed (HTTP $code): $body")

        val files = JSONObject(body).optJSONArray("files")
        val folderId = if (files != null && files.length() > 0) {
            files.getJSONObject(0).optString("id")
        } else {
            // Create folder
            createFolder(accessToken, FOLDER_NAME)
        }

        // Ensure warning file exists inside folder
        ensureWarningFileExists(accessToken, folderId)
        return folderId
    }

    private fun createFolder(accessToken: String, folderName: String): String {
        val url = URL("https://www.googleapis.com/drive/v3/files")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        val payload = JSONObject().apply {
            put("name", folderName)
            put("mimeType", "application/vnd.google-apps.folder")
        }.toString()
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }
            .orEmpty()
        conn.disconnect()
        if (code !in 200..299) error("Google Drive folder creation failed (HTTP $code): $body")
        return JSONObject(body).optString("id")
    }

    private fun ensureWarningFileExists(accessToken: String, folderId: String) {
        val query = URLEncoder.encode("name = '$WARNING_FILENAME' and '$folderId' in parents and trashed = false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id)")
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
        if (code in 200..299) {
            val files = JSONObject(body).optJSONArray("files")
            if (files == null || files.length() == 0) {
                // Create warning file
                createDriveTextFile(accessToken, folderId, WARNING_FILENAME, WARNING_CONTENT)
            }
        }
    }

    private fun createDriveTextFile(accessToken: String, folderId: String, fileName: String, content: String) {
        val boundary = "===rss_warning_boundary_${System.currentTimeMillis()}==="
        val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        }
        val metadataJson = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray().put(folderId))
            put("mimeType", "text/plain")
        }.toString()

        conn.outputStream.use { out ->
            val header = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadataJson\r\n" +
                "--$boundary\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n"
            out.write(header.toByteArray(Charsets.UTF_8))
            out.write(content.toByteArray(Charsets.UTF_8))
            out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        }
        conn.responseCode
        conn.disconnect()
    }

    /**
     * Uploads an encrypted `.rmm` backup to Google Drive inside folder "RSS Money Manager".
     */
    suspend fun uploadEncryptedBackupToDrive(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            check(!RssCoreSyncManager.isAwaitingPostResetData(context)) {
                "Cloud backup is paused until new local data has replaced the previous RSS Core snapshot."
            }
            val activeUserEmail = BackupRestoreManager.resolveCurrentUserEmail(context)
            require(activeUserEmail.isNotBlank()) {
                "Sign in to your RSS Money Manager account before creating a cloud backup."
            }
            val encryptedBytes = BackupRestoreManager.createEncryptedRmmBytes(context)
            val localMirror = localMirrorFileForCurrentUser(context)
            localMirror.writeBytes(encryptedBytes)

            if (isManuallySignedOut(context)) {
                error("Google Drive is signed out. Tap LOGIN and authorize Google Drive. Your local encrypted backup was saved on this device.")
            }
            val signedInAccount = GoogleSignIn.getLastSignedInAccount(context)
                ?: error("Google Drive is not connected. Tap LOGIN and authorize Google Drive. A local encrypted backup was saved on this device, but it was not uploaded.")
            if (!GoogleSignIn.hasPermissions(signedInAccount, Scope(SCOPE_DRIVE_FILE))) {
                error("Google account is signed in, but Google Drive file access was not granted. Tap LOGIN again and approve the Drive access request.")
            }
            val account = signedInAccount.account
                ?: error("Google Sign-In did not return an Android account. Remove the Google account from this app and sign in again.")

            val token = try {
                GoogleAuthUtil.getToken(context, account, OAUTH_SCOPE_STRING)
            } catch (authError: Exception) {
                throw IllegalStateException(
                    "Google Drive authorization failed (" + authError.javaClass.simpleName + "): " +
                        (authError.localizedMessage ?: "No additional details") +
                        ". The local encrypted backup was saved, but cloud upload did not complete.",
                    authError
                )
            }

            val folderId = getOrCreateRssFolderId(token)
            val backupFileName = backupFileNameForUser(activeUserEmail)
            val existingFileId = findExistingBackupFileIdInFolder(token, folderId, backupFileName)
            if (existingFileId != null) {
                updateDriveFileContent(token, existingFileId, encryptedBytes)
            } else {
                createDriveFileInFolder(token, folderId, backupFileName, encryptedBytes)
            }
            recordSyncStatus(context, "Synced encrypted .rmm to Google Drive ($activeUserEmail)")
            "Encrypted .rmm backup uploaded to Google Drive folder \"$FOLDER_NAME\" (${account.name}) for $activeUserEmail."
        }.onFailure { err ->
            recordSyncStatus(context, "Sync failed (${err.localizedMessage ?: "Offline"})")
        }
    }

    /**
     * Downloads and decrypts the latest `.rmm` backup from Google Drive folder "RSS Money Manager".
     */
    suspend fun downloadAndRestoreFromDrive(context: Context): Result<BackupRestoreManager.ValidationResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val activeUserEmail = BackupRestoreManager.resolveCurrentUserEmail(context)
                require(activeUserEmail.isNotBlank()) {
                    "Sign in to your RSS Money Manager account before restoring a backup."
                }
                if (isManuallySignedOut(context)) {
                    error("Google Drive is signed out. Tap LOGIN to authorize Google Drive. For a local restore, use Local Backup/Restore.")
                }
                val signedInAccount = GoogleSignIn.getLastSignedInAccount(context)
                    ?: error("Google Drive is not connected. Tap LOGIN to authorize Google Drive. For a local restore, use Local Backup/Restore.")
                if (!GoogleSignIn.hasPermissions(signedInAccount, Scope(SCOPE_DRIVE_FILE))) {
                    error("Google account is signed in, but Google Drive file access was not granted. Tap LOGIN again and approve the Drive access request.")
                }
                val account = signedInAccount.account
                    ?: error("Google Sign-In did not return an Android account. Remove the Google account from this app and sign in again.")

                val rawBytes: ByteArray = run {
                    val token = try {
                        GoogleAuthUtil.getToken(context, account, OAUTH_SCOPE_STRING)
                    } catch (authError: Exception) {
                        throw IllegalStateException(
                            "Google Drive authorization failed (" + authError.javaClass.simpleName + "): " +
                                (authError.localizedMessage ?: "No additional details"),
                            authError
                        )
                    }
                    val folderQuery = URLEncoder.encode("name = '$FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", "UTF-8")
                    val folderUrl = URL("https://www.googleapis.com/drive/v3/files?q=$folderQuery&fields=files(id)")
                    val fConn = (folderUrl.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                    val fCode = fConn.responseCode
                    val fBody = if (fCode in 200..299) fConn.inputStream.bufferedReader().use { it.readText() } else ""
                    fConn.disconnect()
                    val folders = JSONObject(fBody).optJSONArray("files")
                    val folderId = if (folders != null && folders.length() > 0) folders.getJSONObject(0).optString("id") else null

                    val scopedBackupName = backupFileNameForUser(activeUserEmail)
                    val fileId = if (folderId != null) {
                        findExistingBackupFileIdInFolder(token, folderId, scopedBackupName)
                            ?: findExistingBackupFileIdInFolder(token, folderId, BACKUP_FILENAME)
                    } else null
                    val resolvedFileId = fileId
                        ?: findExistingBackupFileIdGlobal(token, scopedBackupName)
                        ?: findExistingBackupFileIdGlobal(token, BACKUP_FILENAME)
                        ?: error("No encrypted .rmm backup found for this account in Google Drive folder \"$FOLDER_NAME\".")
                    downloadDriveFileBytes(token, resolvedFileId)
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

    private fun findExistingBackupFileIdInFolder(accessToken: String, folderId: String, fileName: String): String? {
        val query = URLEncoder.encode("name = '$fileName' and '$folderId' in parents and trashed = false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)")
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
        if (code !in 200..299) return null
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() } else null
    }

    private fun findExistingBackupFileIdGlobal(accessToken: String, fileName: String): String? {
        val query = URLEncoder.encode("name = '$fileName' and trashed = false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)")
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
        if (code !in 200..299) return null
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() } else null
    }

    private fun createDriveFileInFolder(accessToken: String, folderId: String, fileName: String, content: ByteArray) {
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
            put("name", fileName)
            put("parents", JSONArray().put(folderId))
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
            // Never mirror an empty reset workspace or stale local state to Drive.
            if (RssCoreSyncManager.isAwaitingPostResetData(applicationContext)) return Result.success()
            if (rssCoreResult == null || !rssCoreResult.ok) return Result.retry()
            return uploadEncryptedBackupToDrive(applicationContext).fold(
                onSuccess = { Result.success() },
                onFailure = { if (rssCoreResult?.ok == true) Result.success() else Result.retry() }
            )
        }
    }
}
