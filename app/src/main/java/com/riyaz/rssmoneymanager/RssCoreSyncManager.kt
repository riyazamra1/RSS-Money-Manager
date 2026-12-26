package com.riyaz.rssmoneymanager

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Always-on automatic multi-device cloud synchronization manager backed exclusively by RSS Core (`https://rsscore.cv`).
 *
 * Guarantees automatic data sync across devices through four layers:
 * 1. Instant debounced auto-push on every transaction, wallet, category, budget, goal, debt,
 *    recurring schedule, template, or account change.
 * 2. Live foreground auto-sync while the app is open so changes made on Device 1 appear
 *    automatically on Device 2 within seconds.
 * 3. Guaranteed WorkManager delivery (one-time retry on edit + 15-minute periodic sync)
 *    so offline changes automatically upload even after closing the app.
 * 4. Network reconnect listener (`ConnectivityManager.NetworkCallback`) that immediately syncs
 *    when internet connectivity is restored.
 *
 * Keeps Room `AppDatabase` as the offline-first local source of truth and encrypts all payloads
 * end-to-end with AES-256-GCM (`.rmm` format) bound to the signed-in user's email & fingerprint.
 */
object RssCoreSyncManager {
    private const val PREFS_NAME = "rss_core_cloud_sync"
    private const val PROJECT_KEY = "rss-money-manager"
    private const val PAYLOAD_FORMAT = "rmm_encrypted_v2"

    private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
    private const val KEY_SYNC_INTERVAL_MINUTES = "rss_sync_interval_minutes"
    private const val KEY_LAST_SYNC_AT = "last_sync_at_millis"
    private const val KEY_LAST_LOCAL_CHANGE = "last_local_change_millis"
    private const val KEY_LAST_SYNCED_REVISION = "last_synced_revision"
    private const val KEY_LAST_SYNCED_CHECKSUM = "last_synced_checksum"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
    private const val KEY_LAST_SYNC_EMAIL = "last_sync_email"
    private const val KEY_LOCAL_RESET_PENDING = "local_reset_pending"
    private const val KEY_LOCAL_RESET_EMAIL = "local_reset_email"
    private const val KEY_LOCAL_RESET_HAS_NEW_DATA = "local_reset_has_new_data"

    private const val PATH_PUSH = "/api/v1/sync/push"
    private const val PATH_PULL = "/api/v1/sync/pull"
    private const val AUTO_PUSH_DEBOUNCE_MS = 1_200L
    private const val RESUME_SYNC_MIN_GAP_MS = 5_000L
    const val FOREGROUND_POLL_INTERVAL_MS = 15_000L

    private const val PERIODIC_WORK_NAME = "rss_core_periodic_auto_sync"
    private const val IMMEDIATE_WORK_NAME = "rss_core_immediate_auto_sync"
    private const val DELAYED_WORK_NAME = "rss_core_delayed_auto_sync"

    @Volatile
    var baseUrlOverrideForTests: String? = null

    @Volatile
    var autoPushDebounceMsForTests: Long = AUTO_PUSH_DEBOUNCE_MS

    @Volatile
    private var lastResumeSyncAttemptMillis: Long = 0L

    private val syncMutex = Mutex()
    private val networkCallbackRegistered = AtomicBoolean(false)
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingAutoPushJob: Job? = null

    private val _syncEvents = MutableSharedFlow<SyncResult>(extraBufferCapacity = 8)
    val syncEvents: SharedFlow<SyncResult> = _syncEvents.asSharedFlow()

    enum class SyncAction {
        PULLED,
        PUSHED,
        MERGED_AND_PUSHED,
        UP_TO_DATE,
        NOT_SIGNED_IN,
        OFFLINE_OR_ERROR
    }

    data class SyncResult(
        val ok: Boolean,
        val action: SyncAction,
        val message: String,
        val dataChangedLocally: Boolean = false,
        val accountCount: Int = 1,
        val transactionCount: Int = 0,
        val revision: Long = 0L
    )

    private data class RemotePullResponse(
        val httpOk: Boolean,
        val networkReachable: Boolean,
        val hasData: Boolean,
        val encryptedPayload: String = "",
        val updatedAtMillis: Long = 0L,
        val revision: Long = 0L,
        val checksum: String = "",
        val errorMessage: String = ""
    )

    private data class RemotePushResponse(
        val ok: Boolean,
        val networkReachable: Boolean,
        val revision: Long = 0L,
        val updatedAtMillis: Long = 0L,
        val message: String = ""
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun isOfflineRobolectricTest(): Boolean =
        baseUrlOverrideForTests == null && Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    fun isAutoSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SYNC_ENABLED, true)

    fun setAutoSyncEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        prefs(appCtx).edit().putBoolean(KEY_AUTO_SYNC_ENABLED, enabled).apply()
        scheduleOrCancelPeriodicAutoSync(appCtx)
        if (enabled) {
            triggerForegroundSyncAsync(appCtx)
        } else {
            pendingAutoPushJob?.cancel()
            runCatching { WorkManager.getInstance(appCtx).cancelUniqueWork(IMMEDIATE_WORK_NAME) }
            runCatching { WorkManager.getInstance(appCtx).cancelUniqueWork(DELAYED_WORK_NAME) }
        }
    }

    fun getSyncIntervalMinutes(context: Context): Long =
        prefs(context).getLong(KEY_SYNC_INTERVAL_MINUTES, 0L).coerceAtLeast(0L)

    fun setSyncIntervalMinutes(context: Context, minutes: Long) {
        val appCtx = context.applicationContext
        val valid = minutes.coerceAtLeast(0L)
        prefs(appCtx).edit().putLong(KEY_SYNC_INTERVAL_MINUTES, valid).apply()
        pendingAutoPushJob?.cancel()
        runCatching { WorkManager.getInstance(appCtx).cancelUniqueWork(DELAYED_WORK_NAME) }
        scheduleOrCancelPeriodicAutoSync(appCtx)
        if (isAutoSyncEnabled(appCtx) && hasPendingLocalChanges(appCtx)) {
            triggerAutoPushAsync(appCtx)
        }
    }

    fun getForegroundPollIntervalMs(context: Context): Long {
        val min = getSyncIntervalMinutes(context)
        return when {
            min == 0L -> FOREGROUND_POLL_INTERVAL_MS
            min <= 15L -> min * 60_000L
            else -> 15L * 60_000L
        }
    }

    fun getLastSyncAtMillis(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SYNC_AT, 0L)

    fun hasPendingLocalChanges(context: Context): Boolean {
        val p = prefs(context)
        val lastChange = p.getLong(KEY_LAST_LOCAL_CHANGE, 0L)
        val lastSync = p.getLong(KEY_LAST_SYNC_AT, 0L)
        return lastChange > lastSync
    }

    fun getLastSyncSummary(context: Context): String {
        val p = prefs(context)
        val autoOn = isAutoSyncEnabled(context)
        val status = p.getString(KEY_LAST_SYNC_STATUS, null)
        val lastAt = p.getLong(KEY_LAST_SYNC_AT, 0L)
        val autoTag = if (autoOn) "Auto-Sync ON" else "Auto-Sync OFF"
        if (lastAt <= 0L) {
            return if (!status.isNullOrBlank()) "$autoTag • $status" else "$autoTag • Ready to sync"
        }
        val formatted = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(lastAt))
        return if (!status.isNullOrBlank()) "$status • $formatted" else "$autoTag • $formatted"
    }

    /**
     * Schedules a 15-minute periodic WorkManager sync job (with NetworkType.CONNECTED) whenever
     * RSS Core Auto-Sync is enabled, or cancels it if disabled.
     */
    fun scheduleOrCancelPeriodicAutoSync(context: Context) {
        if (isOfflineRobolectricTest()) return
        val appCtx = context.applicationContext
        runCatching {
            val workManager = WorkManager.getInstance(appCtx)
            if (!isAutoSyncEnabled(appCtx)) {
                workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
                return
            }
            val periodMinutes = getSyncIntervalMinutes(appCtx).coerceAtLeast(15L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<RssCoreAutoSyncWorker>(periodMinutes, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodic
            )
        }
    }

    /**
     * Enqueues a delayed WorkManager sync task for user-selected intervals (e.g., 5m, 10m, 15m, 1h).
     */
    fun enqueueDelayedSyncWork(context: Context, delayMinutes: Long) {
        if (isOfflineRobolectricTest()) return
        val appCtx = context.applicationContext
        if (!isAutoSyncEnabled(appCtx)) return
        if (BackupRestoreManager.resolveCurrentUserEmail(appCtx).isBlank()) return
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val work = OneTimeWorkRequestBuilder<RssCoreAutoSyncWorker>()
                .setInitialDelay(delayMinutes.coerceAtLeast(1L), TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(appCtx).enqueueUniqueWork(
                DELAYED_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                work
            )
        }
    }

    /**
     * Enqueues a guaranteed one-time WorkManager sync task requiring internet connectivity.
     * Ensures offline edits or edits made right before closing the app still reach RSS Core.
     */
    fun enqueueImmediateSyncWork(context: Context) {
        if (isOfflineRobolectricTest()) return
        val appCtx = context.applicationContext
        if (!isAutoSyncEnabled(appCtx)) return
        if (BackupRestoreManager.resolveCurrentUserEmail(appCtx).isBlank()) return
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val work = OneTimeWorkRequestBuilder<RssCoreAutoSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(appCtx).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                work
            )
        }
    }

    /**
     * Registers a system network callback so the moment internet connectivity becomes available,
     * pending local edits automatically push and remote changes automatically pull from RSS Core.
     */
    fun registerNetworkAutoSyncCallback(context: Context) {
        if (isOfflineRobolectricTest()) return
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        runCatching {
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!isAutoSyncEnabled(appCtx)) return
                    if (BackupRestoreManager.resolveCurrentUserEmail(appCtx).isBlank()) return
                    backgroundScope.launch {
                        runCatching {
                            syncWithRssCore(appCtx, preferRemoteOnEmpty = true)
                        }
                    }
                }
            })
        }
    }

    /**
     * Marks local financial data as modified and triggers instant debounced auto-sync
     * plus a guaranteed WorkManager fallback if the app is closed or currently offline.
     */
    /** Persists an intentional in-app workspace reset before records are cleared. */
    fun beginLocalWorkspaceReset(context: Context) {
        val appCtx = context.applicationContext
        val email = BackupRestoreManager.resolveCurrentUserEmail(appCtx).trim().lowercase(Locale.US)
        prefs(appCtx).edit()
            .putBoolean(KEY_LOCAL_RESET_PENDING, true)
            .putString(KEY_LOCAL_RESET_EMAIL, email)
            .putBoolean(KEY_LOCAL_RESET_HAS_NEW_DATA, false)
            .putLong(KEY_LAST_LOCAL_CHANGE, System.currentTimeMillis())
            .apply()
    }

    fun isAwaitingPostResetData(context: Context): Boolean {
        val p = prefs(context)
        if (!p.getBoolean(KEY_LOCAL_RESET_PENDING, false)) return false
        val resetEmail = p.getString(KEY_LOCAL_RESET_EMAIL, "").orEmpty().trim().lowercase(Locale.US)
        val activeEmail = BackupRestoreManager.resolveCurrentUserEmail(context).trim().lowercase(Locale.US)
        return resetEmail.isNotBlank() && resetEmail == activeEmail
    }

    /** Called only after a successfully validated explicit restore. */
    fun clearLocalWorkspaceReset(context: Context) {
        prefs(context).edit()
            .remove(KEY_LOCAL_RESET_PENDING)
            .remove(KEY_LOCAL_RESET_EMAIL)
            .remove(KEY_LOCAL_RESET_HAS_NEW_DATA)
            .apply()
    }

    fun markLocalDataChanged(
        context: Context,
        triggerPush: Boolean = true,
        countsAsPostResetData: Boolean = true
    ) {
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        val syncPrefs = prefs(appCtx)
        val editor = syncPrefs.edit().putLong(KEY_LAST_LOCAL_CHANGE, now)
        val resetEmail = syncPrefs.getString(KEY_LOCAL_RESET_EMAIL, "").orEmpty().trim().lowercase(Locale.US)
        val activeEmail = BackupRestoreManager.resolveCurrentUserEmail(appCtx).trim().lowercase(Locale.US)
        if (countsAsPostResetData &&
            syncPrefs.getBoolean(KEY_LOCAL_RESET_PENDING, false) &&
            resetEmail == activeEmail
        ) {
            editor.putBoolean(KEY_LOCAL_RESET_HAS_NEW_DATA, true)
        }
        editor.apply()
        if (triggerPush) triggerAutoPushAsync(appCtx)
    }

    /**
     * Schedules a debounced background sync push to RSS Core.
     * Safe to call from UI or IO threads; coalesces rapid edits and never throws or blocks UI.
     */
    fun triggerAutoPushAsync(context: Context) {
        val appCtx = context.applicationContext
        GoogleDriveSyncManager.triggerAutoBackupForChangeAsync(appCtx)
        if (!isAutoSyncEnabled(appCtx)) return
        val email = BackupRestoreManager.resolveCurrentUserEmail(appCtx)
        if (email.isBlank()) return
        if (isOfflineRobolectricTest()) return

        val intervalMinutes = getSyncIntervalMinutes(appCtx)
        if (intervalMinutes == 0L) {
            pendingAutoPushJob?.cancel()
            pendingAutoPushJob = backgroundScope.launch {
                val waitMs = autoPushDebounceMsForTests.coerceAtLeast(0L)
                if (waitMs > 0L) delay(waitMs)
                val result = runCatching {
                    syncWithRssCore(appCtx, preferRemoteOnEmpty = true)
                }.getOrNull()
                if (result == null || !result.ok) {
                    enqueueImmediateSyncWork(appCtx)
                }
            }
        } else {
            enqueueDelayedSyncWork(appCtx, intervalMinutes)
            if (pendingAutoPushJob?.isActive != true) {
                pendingAutoPushJob = backgroundScope.launch {
                    delay(intervalMinutes * 60_000L)
                    if (!isAutoSyncEnabled(appCtx) || !hasPendingLocalChanges(appCtx)) return@launch
                    val result = runCatching {
                        syncWithRssCore(appCtx, preferRemoteOnEmpty = true)
                    }.getOrNull()
                    if (result == null || !result.ok) {
                        enqueueImmediateSyncWork(appCtx)
                    }
                }
            }
        }
    }

    /**
     * Triggers an immediate background sync when returning to the foreground.
     */
    fun triggerForegroundSyncAsync(context: Context) {
        val appCtx = context.applicationContext
        if (!isAutoSyncEnabled(appCtx)) return
        if (BackupRestoreManager.resolveCurrentUserEmail(appCtx).isBlank()) return
        if (isOfflineRobolectricTest()) return
        backgroundScope.launch {
            runCatching {
                syncWithRssCore(appCtx, preferRemoteOnEmpty = true)
            }
        }
    }

    /**
     * Immediately flushes any pending local changes when the app moves to background or signs out.
     */
    fun flushPendingSyncAsync(context: Context) {
        val appCtx = context.applicationContext
        if (!isAutoSyncEnabled(appCtx)) return
        if (BackupRestoreManager.resolveCurrentUserEmail(appCtx).isBlank()) return
        if (isOfflineRobolectricTest()) return
        if (!hasPendingLocalChanges(appCtx)) return

        pendingAutoPushJob?.cancel()
        backgroundScope.launch {
            val result = runCatching {
                syncWithRssCore(appCtx, preferRemoteOnEmpty = true)
            }.getOrNull()
            if (result == null || !result.ok) {
                enqueueImmediateSyncWork(appCtx)
            }
        }
    }

    /**
     * Throttled resume sync guard for `MainActivity.onResume()`.
     */
    fun shouldTriggerResumeSync(context: Context): Boolean {
        if (!isAutoSyncEnabled(context)) return false
        if (BackupRestoreManager.resolveCurrentUserEmail(context).isBlank()) return false
        if (isOfflineRobolectricTest()) return false
        val now = System.currentTimeMillis()
        if (now - lastResumeSyncAttemptMillis < RESUME_SYNC_MIN_GAP_MS) return false
        lastResumeSyncAttemptMillis = now
        return true
    }

    fun clearSyncMetadata(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /**
     * Performs a serialized, single-flight two-way sync with RSS Core for the currently signed-in user:
     * 1. Pulls the latest encrypted `.rmm` snapshot from RSS Core.
     * 2. If this device is newly signed in / empty and cloud data exists -> restores all accounts &
     *    transactions (exact dates, wallets, categories, budgets, goals, debts, recurring) cleanly.
     * 3. If both devices made offline edits since last sync -> merges accounts & transactions safely
     *    so neither device loses entries, then pushes the merged snapshot back to RSS Core.
     * 4. If only one side is newer -> pulls or pushes accordingly.
     * 5. Emits a `syncEvents` update whenever local data changed so open UI screens refresh live.
     */
    /**
     * Serializes a local restore with RSS Core sync. The restore completes before any pending
     * pull/push can inspect or replace the workspace.
     */
    suspend fun <T> withExclusiveLocalRestore(block: suspend () -> T): T {
        syncMutex.lock()
        try {
            return block()
        } finally {
            syncMutex.unlock()
        }
    }

    suspend fun syncWithRssCore(
        context: Context,
        preferRemoteOnEmpty: Boolean = true,
        baseUrl: String = baseUrlOverrideForTests ?: RssKitAccountClient.BASE_URL
    ): SyncResult = syncMutex.withLock {
        val result = syncWithRssCoreLocked(context, preferRemoteOnEmpty, baseUrl)
        if (result.ok && result.dataChangedLocally) {
            _syncEvents.tryEmit(result)
        }
        result
    }

    private suspend fun syncWithRssCoreLocked(
        context: Context,
        preferRemoteOnEmpty: Boolean,
        baseUrl: String
    ): SyncResult = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val activeEmail = BackupRestoreManager.resolveCurrentUserEmail(appCtx)
        if (activeEmail.isBlank()) {
            return@withContext SyncResult(
                ok = false,
                action = SyncAction.NOT_SIGNED_IN,
                message = "Sign in to your RSS account to sync across devices."
            )
        }

        val syncPrefs = prefs(appCtx)
        val resetEmail = syncPrefs.getString(KEY_LOCAL_RESET_EMAIL, "").orEmpty().trim().lowercase(Locale.US)
        if (syncPrefs.getBoolean(KEY_LOCAL_RESET_PENDING, false) && resetEmail != activeEmail) {
            syncPrefs.edit()
                .remove(KEY_LOCAL_RESET_PENDING)
                .remove(KEY_LOCAL_RESET_EMAIL)
                .remove(KEY_LOCAL_RESET_HAS_NEW_DATA)
                .apply()
        }
        val resetPendingForUser =
            syncPrefs.getBoolean(KEY_LOCAL_RESET_PENDING, false) && resetEmail == activeEmail
        val resetHasNewData = syncPrefs.getBoolean(KEY_LOCAL_RESET_HAS_NEW_DATA, false)
        val previousEmail = syncPrefs.getString(KEY_LAST_SYNC_EMAIL, "").orEmpty().trim().lowercase(Locale.US)
        val userSwitchedOnDevice = previousEmail.isNotBlank() && previousEmail != activeEmail
        if (userSwitchedOnDevice) {
            syncPrefs.edit()
                .putLong(KEY_LAST_SYNC_AT, 0L)
                .putLong(KEY_LAST_SYNCED_REVISION, 0L)
                .remove(KEY_LAST_SYNCED_CHECKSUM)
                .apply()
        }

        val kitClient = RssKitAccountClient(appCtx, baseUrl)
        val appKey = kitClient.appKey()
        val customerId = kitClient.customerId()
        val deviceId = resolveDeviceId(appCtx)

        // Ensure active account snapshot is fresh before checking local state
        AccountBookManager.saveActiveAccountSnapshot(appCtx)
        val localEmpty = AccountBookManager.isLocalWorkspaceEmpty(appCtx)
        val lastSyncAt = syncPrefs.getLong(KEY_LAST_SYNC_AT, 0L)
        val lastLocalChange = syncPrefs.getLong(KEY_LAST_LOCAL_CHANGE, 0L)
        val lastSyncedRevision = syncPrefs.getLong(KEY_LAST_SYNCED_REVISION, 0L)
        val lastSyncedChecksum = syncPrefs.getString(KEY_LAST_SYNCED_CHECKSUM, "").orEmpty()
        // An empty workspace on a device that has synced before can represent an intentional
        // delete-all operation. Fresh installs have no previous sync watermark and still pull.
        val localChangedSinceSync = if (localEmpty) {
            lastSyncAt > 0L && lastLocalChange > lastSyncAt
        } else {
            lastSyncAt == 0L || lastLocalChange > lastSyncAt
        }

        // Step 1: Pull from RSS Core
        val pull = pullFromServer(baseUrl, activeEmail, appKey, customerId, deviceId)
        if (!pull.httpOk) {
            val statusMsg = if (!pull.networkReachable) {
                "Offline — will auto-sync when online"
            } else {
                pull.errorMessage.ifBlank { "RSS Core sync service unavailable" }
            }
            recordStatus(appCtx, statusMsg, updateTimestamp = false)
            return@withContext SyncResult(
                ok = false,
                action = SyncAction.OFFLINE_OR_ERROR,
                message = statusMsg
            )
        }

        // An intentional in-app clear is not a first-install empty workspace.
        // Never pull, merge, or upload an empty snapshot while waiting for replacement data.
        if (resetPendingForUser) {
            if (!resetHasNewData) {
                val accounts = AccountBookManager.getAllAccounts(appCtx)
                val totalTx = accounts.sumOf { it.transactionCount }
                recordStatus(appCtx, "Local data cleared — waiting for new entries before replacing the cloud backup", updateTimestamp = false)
                return@withContext SyncResult(
                    ok = true,
                    action = SyncAction.UP_TO_DATE,
                    message = "Local data is cleared. Add new records to replace the old cloud backup; automatic restore is paused.",
                    accountCount = accounts.size,
                    transactionCount = totalTx,
                    revision = pull.revision
                )
            }
            val pushRes = pushCurrentWorkspace(
                context = appCtx, baseUrl = baseUrl, email = activeEmail,
                appKey = appKey, customerId = customerId, deviceId = deviceId,
                nextRevision = maxOf(lastSyncedRevision, pull.revision) + 1L
            )
            val accounts = AccountBookManager.getAllAccounts(appCtx)
            val totalTx = accounts.sumOf { it.transactionCount }
            return@withContext if (pushRes.first.ok) {
                saveSyncWatermark(
                    context = appCtx, email = activeEmail,
                    syncedAt = maxOf(System.currentTimeMillis(), pushRes.first.updatedAtMillis),
                    revision = pushRes.first.revision, checksum = pushRes.second,
                    status = "New local data replaced the previous RSS Core backup",
                    resetLocalChangeToSyncedAt = true, clearLocalResetMarker = true
                )
                SyncResult(
                    ok = true, action = SyncAction.PUSHED,
                    message = "New local data uploaded. The previous cloud backup has been replaced.",
                    accountCount = accounts.size, transactionCount = totalTx,
                    revision = pushRes.first.revision
                )
            } else {
                recordStatus(appCtx, "New local data upload pending (${pushRes.first.message})", updateTimestamp = false)
                SyncResult(
                    ok = false, action = SyncAction.OFFLINE_OR_ERROR,
                    message = "New local data is safe on this device, but replacing the cloud backup failed: ${pushRes.first.message}",
                    accountCount = accounts.size, transactionCount = totalTx
                )
            }
        }

        // Step 2: Handle when RSS Core has an existing encrypted snapshot for this user
        if (pull.hasData && pull.encryptedPayload.isNotBlank()) {
            val validation = BackupRestoreManager.validateRmmOrJson(
                rawBytes = pull.encryptedPayload.toByteArray(StandardCharsets.UTF_8),
                context = appCtx,
                expectedUserEmail = activeEmail
            )
            if (!validation.isValid || validation.parsedJson == null) {
                val err = "RSS Core cloud snapshot verification failed: ${validation.message}"
                recordStatus(appCtx, err, updateTimestamp = false)
                return@withContext SyncResult(
                    ok = false,
                    action = SyncAction.OFFLINE_OR_ERROR,
                    message = err
                )
            }

            val remoteData = validation.parsedJson
            val remoteChecksum = pull.checksum.ifBlank { sha256(pull.encryptedPayload) }

            // If a previously synced device is now empty because the user deleted data,
            // publish that deletion instead of pulling or merging the stale cloud snapshot.
            if (localEmpty && localChangedSinceSync && !userSwitchedOnDevice) {
                val pushRes = pushCurrentWorkspace(
                    context = appCtx,
                    baseUrl = baseUrl,
                    email = activeEmail,
                    appKey = appKey,
                    customerId = customerId,
                    deviceId = deviceId,
                    nextRevision = maxOf(lastSyncedRevision, pull.revision) + 1L
                )
                val accounts = AccountBookManager.getAllAccounts(appCtx)
                val totalTx = accounts.sumOf { it.transactionCount }
                return@withContext if (pushRes.first.ok) {
                    saveSyncWatermark(
                        context = appCtx,
                        email = activeEmail,
                        syncedAt = maxOf(System.currentTimeMillis(), pushRes.first.updatedAtMillis),
                        revision = pushRes.first.revision,
                        checksum = pushRes.second,
                        status = "Deleted data synced to RSS Core",
                        resetLocalChangeToSyncedAt = true
                    )
                    SyncResult(
                        ok = true,
                        action = SyncAction.PUSHED,
                        message = "Deleted local data synced to RSS Core. Other devices will receive the empty workspace.",
                        dataChangedLocally = false,
                        accountCount = accounts.size,
                        transactionCount = totalTx,
                        revision = pushRes.first.revision
                    )
                } else {
                    recordStatus(appCtx, "Deleted data sync pending (${pushRes.first.message})", updateTimestamp = false)
                    SyncResult(
                        ok = false,
                        action = SyncAction.OFFLINE_OR_ERROR,
                        message = "Local data was deleted, but RSS Core could not be updated: ${pushRes.first.message}",
                        accountCount = accounts.size,
                        transactionCount = totalTx
                    )
                }
            }

            // Subcase 2A: Fresh Device 2 / empty local workspace (or switched user) -> pull cloud data immediately!
            if ((localEmpty && preferRemoteOnEmpty) || userSwitchedOnDevice) {
                BackupRestoreManager.restoreBackup(appCtx, remoteData)
                CurrencyManager.setFirstTimeWorkspaceSetupCompleted(appCtx, true)
                val now = System.currentTimeMillis()
                val syncedAt = maxOf(now, pull.updatedAtMillis)
                val accounts = AccountBookManager.getAllAccounts(appCtx)
                val totalTx = accounts.sumOf { it.transactionCount }
                saveSyncWatermark(
                    context = appCtx,
                    email = activeEmail,
                    syncedAt = syncedAt,
                    revision = pull.revision,
                    checksum = remoteChecksum,
                    status = "Synced from RSS Core (${accounts.size} account${if (accounts.size == 1) "" else "s"}, $totalTx tx)",
                    resetLocalChangeToSyncedAt = true
                )
                return@withContext SyncResult(
                    ok = true,
                    action = SyncAction.PULLED,
                    message = "Synced ${accounts.size} account${if (accounts.size == 1) "" else "s"} ($totalTx transactions) from RSS Core.",
                    dataChangedLocally = true,
                    accountCount = accounts.size,
                    transactionCount = totalTx,
                    revision = pull.revision
                )
            }

            // Subcase 2B: Both local and remote already match last synced checksum and no local edits
            if (!localChangedSinceSync && lastSyncedChecksum.isNotBlank() && remoteChecksum == lastSyncedChecksum) {
                val accounts = AccountBookManager.getAllAccounts(appCtx)
                val totalTx = accounts.sumOf { it.transactionCount }
                recordStatus(appCtx, "Auto-Synced with RSS Core", updateTimestamp = true)
                return@withContext SyncResult(
                    ok = true,
                    action = SyncAction.UP_TO_DATE,
                    message = "All ${accounts.size} account${if (accounts.size == 1) "" else "s"} are up to date with RSS Core.",
                    dataChangedLocally = false,
                    accountCount = accounts.size,
                    transactionCount = totalTx,
                    revision = pull.revision
                )
            }

            val remoteIsNewerThanLastSync =
                (pull.revision > 0L && pull.revision > lastSyncedRevision) ||
                (pull.updatedAtMillis > lastSyncAt) ||
                (lastSyncedChecksum.isNotBlank() && remoteChecksum != lastSyncedChecksum)

            // Subcase 2C: Both devices edited offline -> safe union merge, then push merged snapshot!
            if (localChangedSinceSync && remoteIsNewerThanLastSync) {
                AccountBookManager.mergeWithRemoteBundle(appCtx, remoteData)
                CurrencyManager.setFirstTimeWorkspaceSetupCompleted(appCtx, true)
                val pushRes = pushCurrentWorkspace(
                    context = appCtx,
                    baseUrl = baseUrl,
                    email = activeEmail,
                    appKey = appKey,
                    customerId = customerId,
                    deviceId = deviceId,
                    nextRevision = maxOf(lastSyncedRevision, pull.revision) + 1L
                )
                val accounts = AccountBookManager.getAllAccounts(appCtx)
                val totalTx = accounts.sumOf { it.transactionCount }
                return@withContext if (pushRes.first.ok) {
                    saveSyncWatermark(
                        context = appCtx,
                        email = activeEmail,
                        syncedAt = maxOf(System.currentTimeMillis(), pushRes.first.updatedAtMillis),
                        revision = pushRes.first.revision,
                        checksum = pushRes.second,
                        status = "Merged & synced with RSS Core (${accounts.size} account${if (accounts.size == 1) "" else "s"}, $totalTx tx)",
                        resetLocalChangeToSyncedAt = true
                    )
                    SyncResult(
                        ok = true,
                        action = SyncAction.MERGED_AND_PUSHED,
                        message = "Merged changes from both devices (${accounts.size} accounts, $totalTx transactions) to RSS Core.",
                        dataChangedLocally = true,
                        accountCount = accounts.size,
                        transactionCount = totalTx,
                        revision = pushRes.first.revision
                    )
                } else {
                    recordStatus(appCtx, "Merged locally; auto-push pending (${pushRes.first.message})", updateTimestamp = false)
                    SyncResult(
                        ok = false,
                        action = SyncAction.OFFLINE_OR_ERROR,
                        message = "Merged cloud changes locally, but upload failed: ${pushRes.first.message}",
                        dataChangedLocally = true,
                        accountCount = accounts.size,
                        transactionCount = totalTx
                    )
                }
            }

            // Subcase 2D: Remote is strictly newer and local has no unpushed changes -> pull & restore!
            if (remoteIsNewerThanLastSync && !localChangedSinceSync) {
                BackupRestoreManager.restoreBackup(appCtx, remoteData)
                CurrencyManager.setFirstTimeWorkspaceSetupCompleted(appCtx, true)
                val syncedAt = maxOf(System.currentTimeMillis(), pull.updatedAtMillis)
                val accounts = AccountBookManager.getAllAccounts(appCtx)
                val totalTx = accounts.sumOf { it.transactionCount }
                saveSyncWatermark(
                    context = appCtx,
                    email = activeEmail,
                    syncedAt = syncedAt,
                    revision = pull.revision,
                    checksum = remoteChecksum,
                    status = "Auto-updated from RSS Core (${accounts.size} account${if (accounts.size == 1) "" else "s"}, $totalTx tx)",
                    resetLocalChangeToSyncedAt = true
                )
                return@withContext SyncResult(
                    ok = true,
                    action = SyncAction.PULLED,
                    message = "Updated ${accounts.size} account${if (accounts.size == 1) "" else "s"} ($totalTx transactions) from RSS Core.",
                    dataChangedLocally = true,
                    accountCount = accounts.size,
                    transactionCount = totalTx,
                    revision = pull.revision
                )
            }

            // Subcase 2E: Local has newer edits -> push to RSS Core!
            val pushRes = pushCurrentWorkspace(
                context = appCtx,
                baseUrl = baseUrl,
                email = activeEmail,
                appKey = appKey,
                customerId = customerId,
                deviceId = deviceId,
                nextRevision = maxOf(lastSyncedRevision, pull.revision) + 1L
            )
            val accounts = AccountBookManager.getAllAccounts(appCtx)
            val totalTx = accounts.sumOf { it.transactionCount }
            return@withContext if (pushRes.first.ok) {
                saveSyncWatermark(
                    context = appCtx,
                    email = activeEmail,
                    syncedAt = maxOf(System.currentTimeMillis(), pushRes.first.updatedAtMillis),
                    revision = pushRes.first.revision,
                    checksum = pushRes.second,
                    status = "Auto-synced to RSS Core (${accounts.size} account${if (accounts.size == 1) "" else "s"}, $totalTx tx)",
                    resetLocalChangeToSyncedAt = true
                )
                SyncResult(
                    ok = true,
                    action = SyncAction.PUSHED,
                    message = "Synced ${accounts.size} account${if (accounts.size == 1) "" else "s"} ($totalTx transactions) to RSS Core.",
                    dataChangedLocally = false,
                    accountCount = accounts.size,
                    transactionCount = totalTx,
                    revision = pushRes.first.revision
                )
            } else {
                recordStatus(appCtx, "Auto-sync pending (${pushRes.first.message})", updateTimestamp = false)
                SyncResult(
                    ok = false,
                    action = SyncAction.OFFLINE_OR_ERROR,
                    message = pushRes.first.message.ifBlank { "Unable to push data to RSS Core." }
                )
            }
        }

        // Step 3: Cloud has no snapshot yet for this user
        if (localEmpty && preferRemoteOnEmpty) {
            recordStatus(appCtx, "Connected to RSS Core (Auto-Sync ON)", updateTimestamp = true)
            syncPrefs.edit().putString(KEY_LAST_SYNC_EMAIL, activeEmail).apply()
            return@withContext SyncResult(
                ok = true,
                action = SyncAction.UP_TO_DATE,
                message = "Connected to RSS Core. Data will auto-sync across devices.",
                dataChangedLocally = false,
                accountCount = AccountBookManager.getAllAccounts(appCtx).size,
                transactionCount = 0
            )
        }

        val pushRes = pushCurrentWorkspace(
            context = appCtx,
            baseUrl = baseUrl,
            email = activeEmail,
            appKey = appKey,
            customerId = customerId,
            deviceId = deviceId,
            nextRevision = lastSyncedRevision + 1L
        )
        val accounts = AccountBookManager.getAllAccounts(appCtx)
        val totalTx = accounts.sumOf { it.transactionCount }
        return@withContext if (pushRes.first.ok) {
            saveSyncWatermark(
                context = appCtx,
                email = activeEmail,
                syncedAt = maxOf(System.currentTimeMillis(), pushRes.first.updatedAtMillis),
                revision = pushRes.first.revision,
                checksum = pushRes.second,
                status = "Auto-synced to RSS Core (${accounts.size} account${if (accounts.size == 1) "" else "s"}, $totalTx tx)",
                resetLocalChangeToSyncedAt = true
            )
            SyncResult(
                ok = true,
                action = SyncAction.PUSHED,
                message = "Synced ${accounts.size} account${if (accounts.size == 1) "" else "s"} ($totalTx transactions) to RSS Core.",
                dataChangedLocally = false,
                accountCount = accounts.size,
                transactionCount = totalTx,
                revision = pushRes.first.revision
            )
        } else {
            recordStatus(appCtx, "Auto-sync pending (${pushRes.first.message})", updateTimestamp = false)
            SyncResult(
                ok = false,
                action = SyncAction.OFFLINE_OR_ERROR,
                message = pushRes.first.message.ifBlank { "Unable to push data to RSS Core." }
            )
        }
    }

    private fun pushCurrentWorkspace(
        context: Context,
        baseUrl: String,
        email: String,
        appKey: String,
        customerId: String,
        deviceId: String,
        nextRevision: Long
    ): Pair<RemotePushResponse, String> {
        val encryptedPayload = BackupRestoreManager.createEncryptedRmmString(context)
        val checksum = sha256(encryptedPayload)
        val now = System.currentTimeMillis()

        val body = JSONObject().apply {
            put("project_key", PROJECT_KEY)
            put("email", email)
            put("app_key", appKey)
            put("customer_id", customerId)
            put("device_id", deviceId)
            put("device_name", resolveDeviceLabel())
            put("updated_at", now)
            put("revision", nextRevision)
            put("checksum", checksum)
            put("payload_format", PAYLOAD_FORMAT)
            put("encrypted_payload", encryptedPayload)
        }

        val response = runCatching {
            val conn = openConnection(baseUrl, PATH_PUSH, "POST", email, appKey)
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.outputStream.use { out ->
                out.write(body.toString().toByteArray(StandardCharsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
            conn.disconnect()

            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            val ok = code in 200..299 && json.optBoolean("ok", true)
            RemotePushResponse(
                ok = ok,
                networkReachable = true,
                revision = json.optLong("revision", nextRevision).coerceAtLeast(1L),
                updatedAtMillis = json.optLong("updated_at", now).coerceAtLeast(now),
                message = json.optString("message", json.optString("error", if (ok) "Synced" else "HTTP $code"))
            )
        }.getOrElse { err ->
            RemotePushResponse(
                ok = false,
                networkReachable = false,
                message = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core unreachable"
            )
        }
        return response to checksum
    }

    private fun pullFromServer(
        baseUrl: String,
        email: String,
        appKey: String,
        customerId: String,
        deviceId: String
    ): RemotePullResponse = runCatching {
        val qEmail = URLEncoder.encode(email, "UTF-8")
        val qAppKey = URLEncoder.encode(appKey, "UTF-8")
        val qCustomerId = URLEncoder.encode(customerId, "UTF-8")
        val qDevice = URLEncoder.encode(deviceId, "UTF-8")
        val path = "$PATH_PULL?email=$qEmail&project_key=$PROJECT_KEY&app_key=$qAppKey&customer_id=$qCustomerId&device_id=$qDevice"
        val conn = openConnection(baseUrl, path, "GET", email, appKey)
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
        conn.disconnect()

        if (code == 404) {
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json != null && (json.has("has_data") || json.has("found") || json.optBoolean("ok", false))) {
                return@runCatching RemotePullResponse(httpOk = true, networkReachable = true, hasData = false)
            }
            return@runCatching RemotePullResponse(
                httpOk = false,
                networkReachable = true,
                hasData = false,
                errorMessage = "RSS Core cloud sync endpoint unavailable (HTTP 404)"
            )
        }

        if (code !in 200..299) {
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            return@runCatching RemotePullResponse(
                httpOk = false,
                networkReachable = true,
                hasData = false,
                errorMessage = json.optString("error", "RSS Core sync failed (HTTP $code)")
            )
        }

        val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        val nestedSnapshot = json.optJSONObject("snapshot") ?: json.optJSONObject("data")
        val payload = json.optString("encrypted_payload", "")
            .ifBlank { json.optString("payload", "") }
            .ifBlank { nestedSnapshot?.optString("encrypted_payload", "").orEmpty() }
            .ifBlank { nestedSnapshot?.optString("payload", "").orEmpty() }
            .trim()
        val hasData = payload.isNotBlank() && json.optBoolean("has_data", true)
        val updatedAt = json.optLong("updated_at", nestedSnapshot?.optLong("updated_at", 0L) ?: 0L)
        val revision = json.optLong("revision", nestedSnapshot?.optLong("revision", 0L) ?: 0L)
        val checksum = json.optString("checksum", nestedSnapshot?.optString("checksum", "").orEmpty()).trim()

        RemotePullResponse(
            httpOk = true,
            networkReachable = true,
            hasData = hasData,
            encryptedPayload = payload,
            updatedAtMillis = updatedAt,
            revision = revision,
            checksum = checksum
        )
    }.getOrElse { err ->
        RemotePullResponse(
            httpOk = false,
            networkReachable = false,
            hasData = false,
            errorMessage = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "RSS Core unreachable"
        )
    }

    private fun openConnection(
        baseUrl: String,
        path: String,
        method: String,
        email: String,
        appKey: String
    ): HttpURLConnection {
        val url = URL(baseUrl.trimEnd('/') + path)
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 18_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-RSS-App-Id", PROJECT_KEY)
            if (email.isNotBlank()) setRequestProperty("X-RSS-User-Email", email)
            if (appKey.isNotBlank()) setRequestProperty("X-RSS-App-Key", appKey)
        }
    }

    private fun saveSyncWatermark(
        context: Context,
        email: String,
        syncedAt: Long,
        revision: Long,
        checksum: String,
        status: String,
        resetLocalChangeToSyncedAt: Boolean,
        clearLocalResetMarker: Boolean = false
    ) {
        val editor = prefs(context).edit()
            .putString(KEY_LAST_SYNC_EMAIL, email)
            .putLong(KEY_LAST_SYNC_AT, syncedAt)
            .putLong(KEY_LAST_SYNCED_REVISION, revision)
            .putString(KEY_LAST_SYNCED_CHECKSUM, checksum)
            .putString(KEY_LAST_SYNC_STATUS, status)
        if (resetLocalChangeToSyncedAt) editor.putLong(KEY_LAST_LOCAL_CHANGE, syncedAt)
        if (clearLocalResetMarker) {
            editor.remove(KEY_LOCAL_RESET_PENDING)
                .remove(KEY_LOCAL_RESET_EMAIL)
                .remove(KEY_LOCAL_RESET_HAS_NEW_DATA)
        }
        editor.apply()
    }

    private fun recordStatus(context: Context, status: String, updateTimestamp: Boolean) {
        val editor = prefs(context).edit().putString(KEY_LAST_SYNC_STATUS, status)
        if (updateTimestamp) {
            editor.putLong(KEY_LAST_SYNC_AT, System.currentTimeMillis())
        }
        editor.apply()
    }

    private fun resolveDeviceId(context: Context): String = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() }
    }.getOrNull() ?: ("android-" + Build.FINGERPRINT.hashCode())

    private fun resolveDeviceLabel(): String {
        val m = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            m.isBlank() && model.isBlank() -> "Android Device"
            model.startsWith(m, ignoreCase = true) -> model
            else -> "$m $model".trim()
        }
    }

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(StandardCharsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    class RssCoreAutoSyncWorker(
        appContext: Context,
        params: WorkerParameters
    ) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result {
            if (!isAutoSyncEnabled(applicationContext)) return Result.success()
            if (BackupRestoreManager.resolveCurrentUserEmail(applicationContext).isBlank()) {
                return Result.success()
            }
            val res = runCatching {
                syncWithRssCore(applicationContext, preferRemoteOnEmpty = true)
            }.getOrNull()
            return if (res != null && res.ok) Result.success() else Result.retry()
        }
    }
}
