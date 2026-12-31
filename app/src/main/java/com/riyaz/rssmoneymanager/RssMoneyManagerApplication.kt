package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteDatabaseLockedException
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.work.Configuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class RssMoneyManagerApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.DEBUG else Log.INFO)
            .build()

    private val executorLock = Any()
    @Volatile private var executor = Executors.newSingleThreadExecutor()
    private val initialDatabaseSetup = CountDownLatch(1)
    private val restoring = AtomicBoolean(false)

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val transactionRepository: TransactionRepository by lazy {
        TransactionRepository(database.transactionDao())
    }

    override fun onCreate() {
        super.onCreate()
        SecurityManager.resetProcessSessionForColdStart(this)
        ThemeManager.applySavedAppearance(this)

        runCatching {
            val screenOffReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_SCREEN_OFF &&
                        !externalDocumentPickerActive &&
                        !SecurityManager.isBiometricPromptShowing
                    ) {
                        SecurityManager.getInstance(applicationContext).markMinimized()
                    }
                }
            }
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }

        // Track true foreground/background state for security lock and always-on RSS Core auto-sync
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var activityReferences = 0
            private var isActivityChangingConfigurations = false

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                FullScreenHelper.apply(activity)
            }
            override fun onActivityStarted(activity: Activity) {
                val enteringForeground = activityReferences == 0 && !isActivityChangingConfigurations
                activityReferences++
                SecurityManager.clearInternalRecreate()
                FullScreenHelper.apply(activity)
                if (enteringForeground && activity !is SplashActivity) {
                    RssCoreSyncManager.triggerForegroundSyncAsync(applicationContext)
                }
                if (activity is AppCompatActivity) {
                    GlobalAppLockHelper.enforceIfNeeded(activity)
                }
            }
            override fun onActivityResumed(activity: Activity) {
                FullScreenHelper.apply(activity)
                if (activity is AppCompatActivity) {
                    GlobalAppLockHelper.enforceIfNeeded(activity)
                    RssNumberKeypad.install(activity)
                }
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                isActivityChangingConfigurations = activity.isChangingConfigurations
                activityReferences = (activityReferences - 1).coerceAtLeast(0)
                if (activityReferences == 0 && !isActivityChangingConfigurations) {
                    // App genuinely moved to background (minimized / recent apps / home screen)
                    if (!SecurityManager.isInternalRecreatePending() &&
                        !externalDocumentPickerActive &&
                        !SecurityManager.isBiometricPromptShowing
                    ) {
                        SecurityManager.getInstance(activity).markMinimized()
                    }
                    RssCoreSyncManager.flushPendingSyncAsync(applicationContext)
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        CategoryIconHelper.init(this)
        applicationScope.launch(Dispatchers.IO) {
            // Defer WorkManager & network callback setup so cold start renders frame 1 with zero contention.
            kotlinx.coroutines.delay(1800L)
            runCatching { RssCoreSyncManager.scheduleOrCancelPeriodicAutoSync(applicationContext) }
            runCatching { RssCoreSyncManager.registerNetworkAutoSyncCallback(applicationContext) }
        }

        val prefs = getSharedPreferences("money_manager", MODE_PRIVATE)

        if (prefs.getBoolean(KEY_ROOM_BOOTSTRAP_DONE, false) && prefs.contains("balanceMinor")) {
            initialDatabaseSetup.countDown()
        } else {
            executeDatabaseTask {
                try {
                    runCatching {
                        val hasRoomRows = runBlocking(Dispatchers.IO) { transactionRepository.getCount() > 0 }
                        if (hasRoomRows && prefs.contains("balanceMinor")) {
                            // Returning user with Room already populated: skip rewriting multi-MB JSON into SharedPreferences.
                            prefs.edit().putBoolean(KEY_ROOM_BOOTSTRAP_DONE, true).apply()
                            return@runCatching
                        }
                        val dao = database.appStateDao()
                        val roomState = retryDatabaseLocked { dao.getState() }
                        if (roomState != null) {
                            restoring.set(true)
                            try {
                                prefs.edit()
                                    .putLong("balanceMinor", roomState.balanceMinor)
                                    .putLong("incomeMinor", roomState.incomeMinor)
                                    .putLong("expenseMinor", roomState.expenseMinor)
                                    .putString("transactions", roomState.transactionsJson)
                                    .apply()
                            } finally {
                                restoring.set(false)
                            }
                            if (!hasRoomRows) {
                                seedRoomTransactionsIfEmpty(roomState.transactionsJson)
                            }
                        } else {
                            migratePreferencesToRoom(prefs, dao, seedTransactionsIfEmpty = true)
                        }
                        prefs.edit().putBoolean(KEY_ROOM_BOOTSTRAP_DONE, true).apply()
                    }
                } finally {
                    initialDatabaseSetup.countDown()
                }
            }
        }

        prefs.registerOnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (!restoring.get() && key in PERSISTED_KEYS) {
                executeDatabaseTask {
                    runCatching {
                        migratePreferencesToRoom(sharedPreferences, database.appStateDao(), seedTransactionsIfEmpty = false)
                    }
                }
            }
        }
    }

    internal fun awaitInitialDatabaseSetup(timeoutMillis: Long = 15_000L): Boolean =
        initialDatabaseSetup.await(timeoutMillis, TimeUnit.MILLISECONDS)

    private fun migratePreferencesToRoom(
        prefs: SharedPreferences,
        dao: AppStateDao,
        seedTransactionsIfEmpty: Boolean
    ) {
        val transactions = prefs.getString("transactions", "[]") ?: "[]"
        retryDatabaseLocked {
            dao.upsertState(
                AppStateEntity(
                    balanceMinor = prefs.getLong("balanceMinor", 0L),
                    incomeMinor = prefs.getLong("incomeMinor", 0L),
                    expenseMinor = prefs.getLong("expenseMinor", 0L),
                    transactionsJson = transactions
                )
            )
        }
        if (seedTransactionsIfEmpty) {
            seedRoomTransactionsIfEmpty(transactions)
        }
    }

    /**
     * Room may briefly report SQLITE_BUSY while transaction writes and the legacy
     * SharedPreferences bridge overlap. Retry only the lock condition; never mask
     * schema, validation, or other database failures.
     */
    private fun <T> retryDatabaseLocked(operation: () -> T): T {
        for (attempt in 0 until 5) {
            try {
                return operation()
            } catch (error: SQLiteDatabaseLockedException) {
                if (attempt == 4) throw error
                try {
                    Thread.sleep(50L * (1L shl attempt))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw error
                }
            }
        }
        error("Room retry loop exited unexpectedly.")
    }

    private fun seedRoomTransactionsIfEmpty(transactionsJson: String) {
        // Complete legacy transaction seeding before initialDatabaseSetup is released.
        // This prevents restore/import operations from racing a background seed transaction.
        runBlocking(Dispatchers.IO) {
            if (transactionRepository.getCount() > 0) return@runBlocking
            val array = JSONArray(transactionsJson)
            if (array.length() == 0) return@runBlocking
            val entities = buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val totalMinor = obj.optLong("totalMinor", 0L)
                    add(Transaction(
                        amount = totalMinor,
                        description = obj.optString("description", ""),
                        category = obj.optString("category", "Other"),
                        date = obj.optLong("timestampMillis", System.currentTimeMillis()),
                        type = obj.optString("type", "Expense"),
                        count = obj.optLong("count", 1L).coerceAtLeast(1L),
                        unitMinor = obj.optLong("unitMinor", totalMinor),
                        wallet = obj.optString("wallet", "Cash"),
                        memo = obj.optString("memo", ""),
                        recurring = obj.optBoolean("recurring", false),
                        itemsJson = obj.optJSONArray("items")?.toString() ?: "[]",
                        walletSplitsJson = obj.optString("walletSplitsJson", ""),
                        currencyCode = obj.optString("currencyCode", "LKR").ifBlank { "LKR" },
                        lkrAmountMinor = obj.optLong("lkrAmountMinor", totalMinor),
                        exchangeRateToLkrScaled = obj.optLong("exchangeRateToLkrScaled", HistoricalCurrencyConversion.RATE_SCALE)
                    ))
                }
            }
            transactionRepository.insertAll(entities)
        }
    }

    private fun executeDatabaseTask(task: () -> Unit) {
        synchronized(executorLock) {
            if (executor.isShutdown || executor.isTerminated) {
                executor = Executors.newSingleThreadExecutor()
            }
            executor.execute(task)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN &&
            !SecurityManager.isInternalRecreatePending() &&
            !externalDocumentPickerActive &&
            !SecurityManager.isBiometricPromptShowing
        ) {
            SecurityManager.getInstance(applicationContext).markMinimized()
        }
    }

    override fun onTerminate() {
        synchronized(executorLock) { executor.shutdown() }
        super.onTerminate()
    }

    companion object {
        val applicationScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        @Volatile var externalDocumentPickerActive: Boolean = false
        private const val KEY_ROOM_BOOTSTRAP_DONE = "room_bootstrap_done"
        private val PERSISTED_KEYS = setOf("balanceMinor", "incomeMinor", "expenseMinor", "transactions")
    }
}
