package com.riyaz.rssmoneymanager

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransactionDatabaseTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: TransactionDao
    private lateinit var repository: TransactionRepository

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.transactionDao()
        repository = TransactionRepository(dao)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun insertFetchExpensesAndDeleteTransactions() = runBlocking {
        val expense1Id = repository.insert(
            Transaction(
                amount = 1500L,
                description = "Groceries",
                category = "Food",
                date = 1_700_000_000_000L,
                type = "Expense"
            )
        )
        val expense2Id = repository.insert(
            Transaction(
                amount = 2500L,
                description = "Bus Pass",
                category = "Transport",
                date = 1_700_000_100_000L,
                type = "Expense"
            )
        )
        val incomeId = repository.insert(
            Transaction(
                amount = 50000L,
                description = "Salary",
                category = "Salary",
                date = 1_700_000_200_000L,
                type = "Income"
            )
        )

        val expenses = repository.allExpenses.first()
        assertEquals(2, expenses.size)
        assertEquals("Bus Pass", expenses[0].description)
        assertEquals("Groceries", expenses[1].description)
        assertTrue(expenses.all { it.type == "Expense" })

        val all = repository.allTransactions.first()
        assertEquals(3, all.size)

        val fetched = repository.getById(expense1Id)
        assertNotNull(fetched)
        repository.delete(fetched!!)

        val remainingExpenses = repository.allExpenses.first()
        assertEquals(1, remainingExpenses.size)
        assertEquals(expense2Id, remainingExpenses[0].id)
        assertNull(repository.getById(expense1Id))

        repository.deleteById(incomeId)
        assertEquals(1, repository.allTransactions.first().size)
    }

    @Test
    fun mainActivityLaunchesCleanlyForPreview() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)

        // Verify all 4 redesigned bottom navigation tabs switch cleanly
        activity.findViewById<android.view.View>(R.id.nav_reports).performClick()
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.reports_screen).visibility)

        activity.findViewById<android.view.View>(R.id.nav_accounts).performClick()
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.accounts_screen).visibility)

        activity.findViewById<android.view.View>(R.id.nav_more).performClick()
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.more_screen).visibility)

        // Verify Smart Budgets overlay opens cleanly
        activity.findViewById<android.view.View>(R.id.budgets_button).performClick()

        // Verify Home tab and single central Add Transaction FAB open cleanly
        activity.findViewById<android.view.View>(R.id.nav_home).performClick()
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.home_screen).visibility)

        val fab = activity.findViewById<android.view.View>(R.id.add_transaction_fab)
        assertNotNull(fab)
        fab.performClick()

        controller.pause().stop().destroy()
    }

    @Test
    fun mainScreenRecyclerViewDisplaysTransactionsFromAppDatabase(): Unit = runBlocking {
        // MainActivity and Application share the process-wide Room singleton.
        // Wait for Application's asynchronous legacy-state migration to finish
        // before this test writes to the same database, avoiding a startup race.
        val context = RuntimeEnvironment.getApplication() as RssMoneyManagerApplication
        assertTrue("Application database initialization did not finish", context.awaitInitialDatabaseSetup())
        val appDb = AppDatabase.getInstance(context)
        val appDao = appDb.transactionDao()
        appDao.deleteAllTransactions()

        appDao.insertTransaction(
            Transaction(
                amount = 12500L,
                description = "Morning Coffee",
                category = "Dining",
                date = 1_700_000_000_000L,
                type = "Expense",
                count = 5L,
                unitMinor = 2500L,
                wallet = "Cash",
                memo = "Team coffee run"
            )
        )
        appDao.insertTransaction(
            Transaction(
                amount = 85000L,
                description = "Freelance Payout",
                category = "Salary",
                date = 1_700_000_500_000L,
                type = "Income",
                count = 1L,
                unitMinor = 85000L,
                wallet = "Bank card"
            )
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val recyclerView = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.transactions_recycler_view)
        assertNotNull(recyclerView)
        assertTrue(recyclerView.adapter is TransactionAdapter)

        // Wait briefly for Room Flow emission on background dispatcher and drain main looper
        val deadline = System.currentTimeMillis() + 3000L
        while ((recyclerView.adapter?.itemCount ?: 0) < 2 && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(25L)
        }
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(2, recyclerView.adapter?.itemCount)

        // Force measure/layout so ViewHolders are created and bound
        recyclerView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.AT_MOST)
        )
        recyclerView.layout(0, 0, 1080, 1920)

        val firstHolder = recyclerView.findViewHolderForAdapterPosition(0)
        val secondHolder = recyclerView.findViewHolderForAdapterPosition(1)
        assertNotNull(firstHolder)
        assertNotNull(secondHolder)

        val firstDesc = firstHolder!!.itemView.findViewById<android.widget.TextView>(R.id.transaction_description).text.toString()
        val firstSub = firstHolder.itemView.findViewById<android.widget.TextView>(R.id.transaction_subtitle).text.toString()
        val secondDesc = secondHolder!!.itemView.findViewById<android.widget.TextView>(R.id.transaction_description).text.toString()
        val secondSub = secondHolder.itemView.findViewById<android.widget.TextView>(R.id.transaction_subtitle).text.toString()

        // Ordered by date DESC -> Freelance Payout first, Morning Coffee second
        assertEquals("Freelance Payout", firstDesc)
        assertTrue(firstSub.contains("Salary") && firstSub.contains("Bank card"))
        assertEquals("Morning Coffee", secondDesc)
        assertTrue(secondSub.contains("Dining") && secondSub.contains("Cash") && secondSub.contains("5×"))

        // The redesigned history screen no longer has inline filter chips.
        // Confirm its remaining controls are present and both transaction types stay visible.
        assertNotNull(activity.findViewById<android.view.View>(R.id.transaction_count))
        assertNotNull(activity.findViewById<android.view.View>(R.id.history_sort_filter))
        assertEquals(0, activity.resources.getIdentifier("history_view_toggle", "id", activity.packageName))
        // Each transaction is now an inset card, not a full-bleed RecyclerView row.
        assertTrue(firstHolder.itemView.width > 0)
        assertTrue(firstHolder.itemView.width < recyclerView.width)
        assertEquals(2, recyclerView.adapter?.itemCount)

        appDao.deleteAllTransactions()
        controller.pause().stop().destroy()
        Unit
    }

    @Test
    fun swipeToDeleteRequiresConfirmationBeforeDeletingFromDatabase(): Unit = runBlocking {
        // Application.onCreate() migrates legacy preferences and seeds Room asynchronously.
        // Do not touch the process-wide database until that startup transaction has completed.
        val context = RuntimeEnvironment.getApplication() as RssMoneyManagerApplication
        assertTrue(
            "Application database initialization did not finish before swipe-delete test",
            context.awaitInitialDatabaseSetup()
        )
        val appDb = AppDatabase.getInstance(context)
        val appDao = appDb.transactionDao()
        appDao.deleteAllTransactions()

        appDao.insertTransaction(
            Transaction(
                amount = 4500L,
                description = "Taxi Fare",
                category = "Transport",
                date = 1_700_001_000_000L,
                type = "Expense",
                count = 1L,
                unitMinor = 4500L,
                wallet = "Cash"
            )
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val recyclerView = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.transactions_recycler_view)

        val deadline = System.currentTimeMillis() + 3000L
        while ((recyclerView.adapter?.itemCount ?: 0) < 1 && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(25L)
        }
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        recyclerView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.AT_MOST)
        )
        recyclerView.layout(0, 0, 1080, 1920)
        val holder = recyclerView.findViewHolderForAdapterPosition(0)
        assertNotNull(holder)

        // 1. Swipe RIGHT -> delete confirmation appears; LEFT is reserved for edit.
        activity.swipeToDeleteCallback.onSwiped(holder!!, androidx.recyclerview.widget.ItemTouchHelper.RIGHT)
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val cancelDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(cancelDialog)
        assertTrue(cancelDialog!!.isShowing)
        assertEquals(1, appDao.getTransactionCount())

        // The app intentionally uses its custom branded Dialog, not AlertDialog.
        fun findDialogAction(dialog: android.app.Dialog, label: String): android.widget.TextView? {
            fun search(view: android.view.View): android.widget.TextView? {
                if (view is android.widget.TextView && view.text.toString() == label) return view
                if (view is android.view.ViewGroup) {
                    for (index in 0 until view.childCount) {
                        search(view.getChildAt(index))?.let { return it }
                    }
                }
                return null
            }
            return dialog.window?.decorView?.let(::search)
        }

        // Cancel deletion -> item remains in database.
        val cancelButton = findDialogAction(cancelDialog, "Cancel")
        assertNotNull(cancelButton)
        cancelButton!!.performClick()
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, appDao.getTransactionCount())

        // 2. Swipe RIGHT -> confirm Delete -> item is deleted from AppDatabase.
        activity.swipeToDeleteCallback.onSwiped(holder, androidx.recyclerview.widget.ItemTouchHelper.RIGHT)
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val confirmDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(confirmDialog)
        assertTrue(confirmDialog!!.isShowing)
        val deleteButton = findDialogAction(confirmDialog, "Delete")
        assertNotNull(deleteButton)
        deleteButton!!.performClick()

        val deleteDeadline = System.currentTimeMillis() + 3000L
        while (appDao.getTransactionCount() > 0 && System.currentTimeMillis() < deleteDeadline) {
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(25L)
        }
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(0, appDao.getTransactionCount())
        assertEquals(0, recyclerView.adapter?.itemCount)

        controller.pause().stop().destroy()
        Unit
    }

    @Test
    fun receiptPhotoPathPersistsWithTransaction() = runBlocking {
        val id = dao.insertTransaction(
            Transaction(
                amount = 2500L,
                description = "Receipt-backed purchase",
                category = "Shopping",
                photoPath = "/private/receipt_photos/receipt_test.img"
            )
        )

        val saved = dao.getTransactionById(id)
        assertNotNull(saved)
        assertEquals("/private/receipt_photos/receipt_test.img", saved!!.photoPath)
    }


    @Test
    fun editingTransferFeeDoesNotPolluteMemoAndFeeAppearsAfterParent() = runBlocking {
        dao.deleteAllTransactions()
        val transferDate = 1_800_000_000_000L
        val transferId = repository.insert(
            Transaction(
                amount = 480_000L,
                description = "Transfer",
                category = "Transfer",
                date = transferDate,
                type = "Transfer",
                wallet = "HNB → BOC",
                memo = "User memo"
            )
        )

        repository.syncLinkedTransferFee(
            transferId = transferId,
            amountMinor = 2_500L,
            date = transferDate,
            sourceWallet = "HNB",
            targetWallet = "BOC",
            description = "Bank transfer commission"
        )
        repository.syncLinkedTransferFee(
            transferId = transferId,
            amountMinor = 2_000L,
            date = transferDate,
            sourceWallet = "HNB",
            targetWallet = "BOC",
            description = "Bank transfer commission"
        )

        val rows = repository.getAllSnapshot()
        assertEquals(2, rows.size)
        assertEquals("Transfer", rows[0].type)
        assertEquals(transferId, rows[0].id)
        assertEquals("User memo", rows[0].memo)
        assertEquals("Expense", rows[1].type)
        assertEquals("Bank Commission", rows[1].category)
        assertEquals(2_000L, rows[1].amount)
        assertTrue(rows[1].memo.contains("[[RSS_TRANSFER_FEE_FOR:$transferId]]"))
        assertTrue(!rows[0].memo.contains("Fee:"))
    }
}
