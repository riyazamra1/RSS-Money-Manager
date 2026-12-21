package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Application
import android.database.sqlite.SQLiteDatabaseLockedException
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.work.Configuration
import kotlinx.coroutines.Dispatchers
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
        ThemeManager.applySavedAppearance(this)

        // Track true foreground/background state for security lock and always-on RSS Core auto-sync
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var activityReferences = 0
            private var isActivityChangingConfigurations = false
            private val backgroundHandler = Handler(Looper.getMainLooper())
            private val markBackgroundIfStillAway = Runnable {
                if (activityReferences == 0 && !isActivityChangingConfigurations && !externalDocumentPickerActive) {
                    SecurityManager.getInstance(applicationContext).markMinimized()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                backgroundHandler.removeCallbacks(markBackgroundIfStillAway)
                isActivityChangingConfigurations = false
                val enteringForeground = activityReferences == 0
                activityReferences++
                if (enteringForeground) {
                    RssCoreSyncManager.triggerForegroundSyncAsync(applicationContext)
                }
            }
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                isActivityChangingConfigurations = activity.isChangingConfigurations
                activityReferences = (activityReferences - 1).coerceAtLeast(0)
                if (activityReferences == 0 && !isActivityChangingConfigurations) {
                    // Allow an in-app destination to start before declaring the app backgrounded.
                    backgroundHandler.removeCallbacks(markBackgroundIfStillAway)
                    backgroundHandler.postDelayed(markBackgroundIfStillAway, 400L)
                    RssCoreSyncManager.flushPendingSyncAsync(applicationContext)
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        CategoryIconHelper.init(this)
        RssCoreSyncManager.scheduleOrCancelPeriodicAutoSync(this)
        RssCoreSyncManager.registerNetworkAutoSyncCallback(this)

        val prefs = getSharedPreferences("money_manager", MODE_PRIVATE)
        val dao = database.appStateDao()

        executeDatabaseTask {
            try {
                runCatching {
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
                        seedRoomTransactionsIfEmpty(roomState.transactionsJson)
                    } else {
                        migratePreferencesToRoom(prefs, dao, seedTransactionsIfEmpty = true)
                    }
                }
            } finally {
                initialDatabaseSetup.countDown()
            }
        }

        prefs.registerOnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (!restoring.get() && key in PERSISTED_KEYS) {
                executeDatabaseTask {
                    runCatching {
                        migratePreferencesToRoom(sharedPreferences, dao, seedTransactionsIfEmpty = false)
                    }
                }
            }
        }
    }

    internal fun awaitInitialDatabaseSetup(timeoutMillis: Long = 15_000L): Boolean =
        initialDatabaseSetup.await(timeoutMillis, TimeUnit.MILLISECONDS)

    /**
     * Runs after all queued preference-to-Room migrations and waits for completion.
     * Destructive local resets use this barrier so an older queued migration cannot
     * write stale transaction JSON back into app_state after the reset.
     */
    internal fun executeDatabaseTaskAndWait(task: () -> Unit) {
        val completed = CountDownLatch(1)
        var failure: Throwable? = null
        executeDatabaseTask {
            try {
                task()
            } catch (error: Throwable) {
                failure = error
            } finally {
                completed.countDown()
            }
        }
        check(completed.await(30, TimeUnit.SECONDS)) {
            "Timed out waiting for the local database queue."
        }
        failure?.let { throw IllegalStateException("Local database task failed.", it) }
    }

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
                        count = obj.optLong("count", 1L),
                        unitMinor = obj.optLong("unitMinor", totalMinor),
                        wallet = obj.optString("wallet", "Cash"),
                        memo = obj.optString("memo", ""),
                        recurring = obj.optBoolean("recurring", false),
                        itemsJson = obj.optJSONArray("items")?.toString() ?: "[]"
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

    override fun onTerminate() {
        synchronized(executorLock) { executor.shutdown() }
        super.onTerminate()
    }

    companion object {
        @Volatile var externalDocumentPickerActive: Boolean = false
        @Volatile var sessionUnlocked: Boolean = false
        private val PERSISTED_KEYS = setOf("balanceMinor", "incomeMinor", "expenseMinor", "transactions")
    }
}
