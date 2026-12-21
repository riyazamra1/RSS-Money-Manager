package com.riyaz.rssmoneymanager

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Clears device-local financial records without touching authentication, app-lock,
 * appearance preferences, RSS Core settings, or the Google Drive connection.
 */
object LocalDataManager {
    private val financialKeys = listOf(
        "transactions", "wallets", "wallets_json", "categories", "categories_json",
        "budgets", "savingsGoals", "balanceMinor", "incomeMinor", "expenseMinor",
        "transaction_templates_json"
    )

    private val financialPreferenceFiles = listOf(
        "money_manager_budgets",
        "money_manager_debts",
        "money_manager_recurring",
        "money_manager_smart_memory",
        "rss_category_styles",
        "rss_account_books"
    )

    fun clearFinancialData(context: Context) {
        val appContext = context.applicationContext
        val application = appContext as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "The local database is still initializing. Please try again."
        }

        val database = AppDatabase.getInstance(appContext)
        runBlocking(Dispatchers.IO) {
            database.withTransaction {
                database.transactionDao().deleteAllTransactions()
                database.appStateDao().upsertState(
                    AppStateEntity(
                        balanceMinor = 0L,
                        incomeMinor = 0L,
                        expenseMinor = 0L,
                        transactionsJson = "[]"
                    )
                )
                check(database.transactionDao().getTransactionCount() == 0) {
                    "Transaction history could not be cleared completely."
                }
            }
        }

        val mainPrefs = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        check(mainPrefs.edit().apply {
            financialKeys.forEach { remove(it) }
        }.commit()) {
            "Wallet and finance preferences could not be cleared."
        }

        financialPreferenceFiles.forEach { name ->
            check(appContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()) {
                "Could not clear local records in $name."
            }
        }

        File(appContext.filesDir, "rss_account_books").deleteRecursively()
        File(appContext.filesDir, "receipt_photos").deleteRecursively()
    }
}
