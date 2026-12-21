package com.riyaz.rssmoneymanager

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalDataManagerTest {
    @Test
    fun clearFinancialDataRemovesRoomHistoryAndFinancePreferencesButKeepsPin() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val app = context as RssMoneyManagerApplication
        assertTrue(app.awaitInitialDatabaseSetup())

        val mainPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        mainPrefs.edit()
            .putString("transactions", """[{"description":"Old transaction"}]""")
            .putString("wallets", """[{"name":"Cash"}]""")
            .putString("wallets_json", """[{"name":"Cash"}]""")
            .putString("categories", """["Dining"]""")
            .putString("budgets", """[{"name":"Monthly"}]""")
            .putString("savingsGoals", """[{"name":"Holiday"}]""")
            .putLong("balanceMinor", 1000L)
            .commit()

        val database = AppDatabase.getInstance(context)
        database.transactionDao().deleteAllTransactions()
        database.transactionDao().insertTransaction(
            Transaction(
                amount = 1000L,
                description = "Old transaction",
                category = "Dining",
                date = 1_700_000_000_000L,
                type = "Expense"
            )
        )
        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
            .edit().putString("debts_list", """[{"personName":"Old debt"}]""").commit()
        context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
            .edit().putString("recurring_schedules", """[{"description":"Old schedule"}]""").commit()
        context.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE)
            .edit().putString("learned_mappings", """[{"description":"Old mapping"}]""").commit()

        val security = SecurityManager(context)
        assertTrue(security.setPin("2468"))
        val booksDir = File(context.filesDir, "rss_account_books").apply { mkdirs() }
        File(booksDir, "book_default.json").writeText("{}")
        val photosDir = File(context.filesDir, "receipt_photos").apply { mkdirs() }
        File(photosDir, "receipt_old.img").writeBytes(byteArrayOf(1, 2, 3))

        LocalDataManager.clearFinancialData(context)
        app.executeDatabaseTaskAndWait { }

        assertEquals(0, database.transactionDao().getTransactionCount())
        val state = database.appStateDao().getState()
        assertEquals(0L, state?.balanceMinor)
        assertEquals(0L, state?.incomeMinor)
        assertEquals(0L, state?.expenseMinor)
        assertEquals("[]", state?.transactionsJson)
        assertNull(mainPrefs.getString("wallets", null))
        assertNull(mainPrefs.getString("categories", null))
        assertNull(mainPrefs.getString("budgets", null))
        assertEquals(0L, mainPrefs.getLong("balanceMinor", 0L))
        assertEquals("[]", context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).getString("debts_list", "[]"))
        assertEquals("[]", context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).getString("recurring_schedules", "[]"))
        assertEquals("[]", context.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE).getString("learned_mappings", "[]"))
        assertTrue(security.verifyPin("2468"))
        assertFalse(booksDir.exists())
        assertFalse(photosDir.exists())
    }
}
