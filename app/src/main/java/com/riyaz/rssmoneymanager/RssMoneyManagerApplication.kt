package com.riyaz.rssmoneymanager

import android.app.Application
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.concurrent.Executors

class RssMoneyManagerApplication : Application() {
    private val executor = Executors.newSingleThreadExecutor()
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var restoring = false

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val transactionRepository: TransactionRepository by lazy {
        TransactionRepository(database.transactionDao())
    }

    override fun onCreate() {
        super.onCreate()
        ThemeManager.applySavedAppearance(this)

        val prefs = getSharedPreferences("money_manager", MODE_PRIVATE)
        val dao = database.appStateDao()

        try {
            executor.submit {
                val roomState = dao.getState()
                if (roomState != null) {
                    restoring = true
                    prefs.edit()
                        .putLong("balanceMinor", roomState.balanceMinor)
                        .putLong("incomeMinor", roomState.incomeMinor)
                        .putLong("expenseMinor", roomState.expenseMinor)
                        .putString("transactions", roomState.transactionsJson)
                        .commit()
                    restoring = false
                    seedRoomTransactionsIfEmpty(roomState.transactionsJson)
                } else {
                    migratePreferencesToRoom(prefs, dao, seedTransactionsIfEmpty = true)
                }
            }.get()
        } catch (_: Exception) {
            // Keep the existing SharedPreferences state if Room cannot initialize.
        }

        prefs.registerOnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (!restoring && key in PERSISTED_KEYS) {
                executor.execute { migratePreferencesToRoom(sharedPreferences, dao, seedTransactionsIfEmpty = false) }
            }
        }
    }

    private fun migratePreferencesToRoom(
        prefs: SharedPreferences,
        dao: AppStateDao,
        seedTransactionsIfEmpty: Boolean
    ) {
        val transactions = prefs.getString("transactions", "[]") ?: "[]"
        dao.upsertState(
            AppStateEntity(
                balanceMinor = prefs.getLong("balanceMinor", 0L),
                incomeMinor = prefs.getLong("incomeMinor", 0L),
                expenseMinor = prefs.getLong("expenseMinor", 0L),
                transactionsJson = transactions
            )
        )
        if (seedTransactionsIfEmpty) {
            seedRoomTransactionsIfEmpty(transactions)
        }
    }

    private fun seedRoomTransactionsIfEmpty(transactionsJson: String) {
        applicationScope.launch {
            runCatching {
                if (transactionRepository.getCount() > 0) return@launch
                val array = JSONArray(transactionsJson)
                if (array.length() == 0) return@launch
                val entities = buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val totalMinor = obj.optLong("totalMinor", 0L)
                        add(
                            Transaction(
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
                            )
                        )
                    }
                }
                transactionRepository.insertAll(entities)
            }
        }
    }

    override fun onTerminate() {
        executor.shutdown()
        super.onTerminate()
    }

    companion object {
        private val PERSISTED_KEYS = setOf("balanceMinor", "incomeMinor", "expenseMinor", "transactions")
    }
}
