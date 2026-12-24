package com.riyaz.rssmoneymanager

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class UiAndBackupFeaturesTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        // Application performs a one-time asynchronous migration against the process-wide
        // Room database. Wait for it before clearing preferences or opening the database
        // so this test class cannot race that startup transaction.
        val application = appContext as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "Application database initialization did not finish before test setup"
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_budgets", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().apply()
        kotlinx.coroutines.runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().deleteAllTransactions()
        }
    }

    @After
    fun tearDown() {
        AppDatabase.closeForTests()
    }

    @Test
    fun externalDbImporterParsesAndRestoresSqliteBackupSafely() {
        assertFalse(ExternalDbImporter.isSqliteDatabaseBytes("NOT_A_DB_FILE_CONTENT".toByteArray(StandardCharsets.UTF_8)))
        assertTrue(ExternalDbImporter.isSqliteDatabaseBytes("SQLite format 3\u0000EXTRA".toByteArray(StandardCharsets.US_ASCII)))

        val dbFile = File(appContext.cacheDir, "other_app_backup_test.db")
        if (dbFile.exists()) dbFile.delete()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.use { db ->
            db.execSQL("CREATE TABLE wallets (id INTEGER PRIMARY KEY, name TEXT, type TEXT, initial_amount REAL, exclude INTEGER, currency_code TEXT, color TEXT)")
            db.execSQL("INSERT INTO wallets (id, name, type, initial_amount, exclude, currency_code, color) VALUES (1, 'Vault Cash', 'Cash', 500.00, 1, 'USD', '#16A34A')")
            db.execSQL("INSERT INTO wallets (id, name, type, initial_amount, exclude, currency_code, color) VALUES (2, 'Main Bank', 'Bank', 1200.50, 0, 'LKR', '#0D8BFF')")

            db.execSQL("CREATE TABLE categories (id INTEGER PRIMARY KEY, name TEXT, parent_id INTEGER, type INTEGER, color TEXT)")
            db.execSQL("INSERT INTO categories (id, name, parent_id, type, color) VALUES (10, 'Food', 0, 0, '#EF4444')")
            db.execSQL("INSERT INTO categories (id, name, parent_id, type, color) VALUES (11, 'Coffee', 10, 0, '#F59E0B')")
            db.execSQL("INSERT INTO categories (id, name, parent_id, type, color) VALUES (12, 'Salary', 0, 1, '#129A5A')")

            db.execSQL("CREATE TABLE transactions (id INTEGER PRIMARY KEY, type INTEGER, amount REAL, description TEXT, category_id INTEGER, wallet_id INTEGER, to_wallet_id INTEGER, memo TEXT, date TEXT, recurring INTEGER)")
            db.execSQL("INSERT INTO transactions VALUES (100, 0, 15.25, 'Morning Latte', 11, 2, 0, 'Office café', '2026-11-28 08:30:00', 0)")
            db.execSQL("INSERT INTO transactions VALUES (101, 1, 2500.00, 'Monthly Pay', 12, 2, 0, 'Payroll', '2026-11-25 09:00:00', 1)")
            db.execSQL("INSERT INTO transactions VALUES (102, 2, 100.00, 'Top up vault', 0, 2, 1, 'Move cash', '2026-11-26 14:00:00', 0)")

            db.execSQL("CREATE TABLE goals (id INTEGER PRIMARY KEY, name TEXT, target_amount REAL, saved_amount REAL, target_date TEXT, color TEXT)")
            db.execSQL("INSERT INTO goals VALUES (1, 'Emergency Fund', 1000.00, 350.00, '2027-06-01', '#0D8BFF')")

            db.execSQL("CREATE TABLE budgets (id INTEGER PRIMARY KEY, name TEXT, amount REAL, category_id INTEGER, color TEXT)")
            db.execSQL("INSERT INTO budgets VALUES (1, 'Food Budget', 400.00, 10, '#EF4444')")
        }

        val preview = ExternalDbImporter.inspectDatabaseFile(dbFile)
        assertTrue(preview.message, preview.isValid)
        assertEquals(2, preview.wallets.size)
        assertEquals(3, preview.categories.size)
        assertEquals(3, preview.transactions.size)
        assertEquals(1, preview.goals.size)
        assertEquals(1, preview.budgets.size)
        assertEquals("Food", preview.parentCategoryLinks["Coffee"])
        assertTrue(preview.wallets.first { it.name == "Vault Cash" }.excluded)

        val summary = ExternalDbImporter.applyDbImport(appContext, preview, replaceExisting = true)
        assertEquals(3, summary.importedTransactions)
        assertEquals(2, summary.addedWallets)
        assertEquals(1, summary.addedGoals)
        assertEquals(1, summary.addedBudgets)

        val emergencyExists = appContext.filesDir.listFiles()?.any {
            it.name.startsWith("emergency_pre_db_restore_") && it.name.endsWith(".rmm")
        } == true
        assertTrue("Emergency pre-restore .rmm backup must be saved", emergencyExists)

        assertEquals("Food", CategoryIconHelper.getParentCategory(appContext, "Coffee"))
        val roomTx = kotlinx.coroutines.runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().getAllTransactionsSnapshot()
        }
        assertEquals(3, roomTx.size)
        assertTrue(roomTx.any { it.type == "Transfer" && it.wallet.contains("Main Bank") && it.wallet.contains("Vault Cash") })

        ShadowLooper.idleMainLooper()
        val prefs = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        // Net balance sums non-excluded wallets only: Main Bank (1200.50) + Salary (2500.00) - Latte (15.25) - Transfer out to excluded Vault Cash (100.00) = 3585.25 (358525 minor)
        assertEquals(358525L, prefs.getLong("balanceMinor", 0L))

        dbFile.delete()
    }

    @Test
    fun externalCsvImporterParsesCvsAndAppliesImport() {
        val sampleCsv = """
            Date,Type,Category,Subcategory,Amount,Wallet,To Wallet,Description,Memo,Recurring
            2026-11-20 10:15,Expense,Food,Lunch,12.50,Cash,,Noodle bowl,Quick lunch,No
            2026-11-21 12:00,Income,Salary,,1000.00,Bank card,,Bonus,Year end,No
            2026-11-22 15:30,Transfer,,,50.00,Bank card,Cash,ATM Withdraw,,No
        """.trimIndent()

        val preview = ExternalCsvImporter.parseCsvContent(sampleCsv)
        assertTrue(preview.isValid)
        assertEquals(3, preview.transactions.size)
        assertTrue(preview.detectedWallets.containsAll(listOf("Cash", "Bank card")))
        assertTrue(preview.detectedCategories.containsAll(listOf("Food", "Lunch", "Salary")))

        val summary = ExternalCsvImporter.applyCsvImport(appContext, preview, replaceExisting = true)
        assertEquals(3, summary.importedTransactions)
        assertEquals("Food", CategoryIconHelper.getParentCategory(appContext, "Lunch", "Expense"))
    }

    @Test
    fun categoryOrderPersistsIndependentlyForIncomeAndExpensePickers() {
        val expenseOrder = listOf("Transport", "Dining", "Groceries", "Other")
        val incomeOrder = listOf("Salary", "Bonus", "Interest")

        CategoryIconHelper.saveOrderedCategories(appContext, expenseOrder, "Expense")
        CategoryIconHelper.saveOrderedCategories(appContext, incomeOrder, "Income")

        assertEquals(expenseOrder, CategoryIconHelper.loadOrderedCategories(appContext, "Expense"))
        assertEquals(incomeOrder, CategoryIconHelper.loadOrderedCategories(appContext, "Income"))
    }

    @Test
    fun recurringSchedulesPersistAndCanBePausedResumedUpdatedAndDeleted() {
        val manager = RecurringTransactionManager(appContext)
        val schedule = RecurringSchedule(
            description = "Monthly rent",
            type = "Expense",
            unitMinor = 8500000L,
            totalMinor = 8500000L,
            category = "House Expenses",
            wallet = "Cash",
            frequency = "Monthly",
            nextDueDateMillis = 1_800_000_000_000L
        )

        manager.add(schedule)
        assertEquals(schedule.id, RecurringTransactionManager(appContext).getAll().single().id)

        manager.toggleActive(schedule.id)
        assertFalse(RecurringTransactionManager(appContext).getAll().single().isActive)

        val updated = schedule.copy(description = "Updated monthly rent", memo = "Paid to landlord")
        manager.update(updated)
        val reloaded = RecurringTransactionManager(appContext).getAll().single()
        assertEquals("Updated monthly rent", reloaded.description)
        assertEquals("Paid to landlord", reloaded.memo)

        manager.delete(schedule.id)
        assertTrue(RecurringTransactionManager(appContext).getAll().isEmpty())
    }

    @Test
    fun recurringSpecAndPeriodFilterAndExtendedModelsRoundTrip() {
        val spec = RecurringSpec(
            frequency = "Weekly",
            interval = 2,
            weeklyDays = setOf(Calendar.MONDAY, Calendar.WEDNESDAY, Calendar.FRIDAY),
            endType = RecurringSpec.END_FOR_TIMES,
            timesCount = 8,
            futureRecurring = true
        )
        val roundTrippedSpec = RecurringSpec.fromJson(spec.toJson())
        assertEquals("Weekly", roundTrippedSpec.frequency)
        assertEquals(2, roundTrippedSpec.interval)
        assertEquals(3, roundTrippedSpec.weeklyDays.size)
        assertEquals(RecurringSpec.END_FOR_TIMES, roundTrippedSpec.endType)
        assertEquals(8, roundTrippedSpec.timesCount)
        assertTrue(roundTrippedSpec.summaryLabel().contains("Every 2 weeks"))
        assertTrue(roundTrippedSpec.summaryLabel().contains("8 times"))

        val monthlyEndSpec = RecurringSpec(frequency = "Monthly", monthlyMode = RecurringSpec.MONTHLY_END_OF_MONTH)
        assertTrue(monthlyEndSpec.summaryLabel().contains("End of month"))

        val now = System.currentTimeMillis()
        assertTrue(PeriodFilterState(PeriodMode.DAILY, 0).matches(now))
        assertTrue(PeriodFilterState(PeriodMode.WEEKLY, 0).matches(now))
        assertTrue(PeriodFilterState(PeriodMode.MONTHLY, 0).matches(now))
        assertTrue(PeriodFilterState(PeriodMode.QUARTERLY, 0).matches(now))
        assertTrue(PeriodFilterState(PeriodMode.YEARLY, 0).matches(now))
        assertTrue(PeriodFilterState(PeriodMode.ALL, 0).matches(now - 999_999_999L))
        assertFalse(PeriodFilterState(PeriodMode.DAILY, -5).matches(now))

        val budget = BudgetRecord("Groceries", "Food", 50000L, "🛒", 0xFF16A34A.toInt(), period = "Weekly", dayOfMonth = 5)
        val budgetsLoaded = BudgetRecord.fromJsonArray(BudgetRecord.toJsonArray(listOf(budget)).toString())
        assertEquals(1, budgetsLoaded.size)
        assertEquals("Weekly", budgetsLoaded[0].period)
        assertEquals(5, budgetsLoaded[0].dayOfMonth)

        val goal = SavingsGoalRecord(
            name = "Japan Trip",
            targetMinor = 300000L,
            currentMinor = 150000L,
            targetDate = "2027-04-01",
            currencyCode = "USD",
            deposits = mutableListOf(GoalDepositRecord(amountMinor = 150000L, note = "Initial save"))
        )
        val goalsLoaded = SavingsGoalRecord.fromJsonArray(SavingsGoalRecord.toJsonArray(listOf(goal)).toString())
        assertEquals(1, goalsLoaded.size)
        assertEquals("USD", goalsLoaded[0].currencyCode)
        assertEquals(1, goalsLoaded[0].deposits.size)
        assertEquals("Initial save", goalsLoaded[0].deposits[0].note)

        val usd = CurrencyManager.findByCode("USD")
        assertNotNull(usd)
        assertTrue(CurrencyManager.formatMinorWithCurrency(appContext, 12550L, usd!!).contains("$"))
    }

    @Test
    fun searchOverlayBackupSettingsAndWalletExcludeUiWorkProperly() {
        // 1. AddWalletActivity Currency & Exclude persistence
        val addWalletController = Robolectric.buildActivity(AddWalletActivity::class.java).setup()
        val addWalletActivity = addWalletController.get()
        addWalletActivity.findViewById<EditText>(R.id.wallet_name_input).setText("Secret Stash")
        addWalletActivity.findViewById<EditText>(R.id.wallet_opening_input).setText("750.00")
        addWalletActivity.findViewById<SwitchCompat>(R.id.wallet_exclude_switch).isChecked = true
        addWalletActivity.findViewById<View>(R.id.wallet_bottom_save_button).performClick()
        ShadowLooper.idleMainLooper()
        addWalletController.pause().stop().destroy()

        val rawWallets = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).getString("wallets", "[]")!!
        val walletsArr = JSONArray(rawWallets)
        var secretObj: JSONObject? = null
        for (i in 0 until walletsArr.length()) {
            val o = walletsArr.getJSONObject(i)
            if (o.optString("name") == "Secret Stash") secretObj = o
        }
        assertNotNull(secretObj)
        assertTrue(secretObj!!.optBoolean("excluded", false))

        // 2. MainActivity Search Full-Screen Overlay empty state ("No result found")
        val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val mainActivity = mainController.get()
        val mainRoot = mainActivity.findViewById<ViewGroup>(android.R.id.content)
        ShadowLooper.idleMainLooper()

        mainActivity.findViewById<View>(R.id.home_search_button).performClick()
        ShadowLooper.idleMainLooper()
        val searchOverlay = mainRoot.findViewWithTag<View>("search_fullscreen")
        assertNotNull("Search button must open search_fullscreen", searchOverlay)
        assertNotNull(findTextViewByText(searchOverlay, "DATE ▾"))
        assertNotNull(findTextViewByText(searchOverlay, "CATEGORY ▾"))
        assertNotNull(findTextViewByText(searchOverlay, "WALLET ▾"))
        assertNotNull(findTextViewByText(searchOverlay, "No result found"))
        mainController.pause().stop().destroy()

        // 3. RssKitMenuActivity groups Auto Sync with backup settings.
        // Google Drive connection is intentionally not exercised by this UI test.
        val settingsController = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val settingsActivity = settingsController.get()
        val settingsRoot = settingsActivity.findViewById<ViewGroup>(android.R.id.content)
        ShadowLooper.idleMainLooper()

        val autoSyncRow = settingsActivity.findViewById<View>(R.id.cfg_auto_sync_row)
        val sdCardRow = settingsActivity.findViewById<View>(R.id.cfg_sd_card_row)
        assertNotNull(autoSyncRow)
        assertNotNull(sdCardRow)
        assertNotNull(settingsActivity.findViewById<View>(R.id.cfg_exports_row))

        autoSyncRow.performClick()
        ShadowLooper.idleMainLooper()
        assertNotNull(findTextViewByText(settingsRoot, "Auto Sync"))
        assertNotNull(findTextViewByText(settingsRoot, "Enable Auto Sync"))
        assertNotNull(findTextViewByText(settingsRoot, "SYNC INTERVAL  •  " + GoogleDriveSyncManager.getSyncIntervalLabel(settingsActivity)))

        // Close Auto Sync and verify the local SD Card backup page remains available.
        findTextViewByText(settingsRoot, "←")?.performClick()
        ShadowLooper.idleMainLooper()
        sdCardRow.performClick()
        ShadowLooper.idleMainLooper()
        val sdScreen = settingsRoot.findViewWithTag<View>("sd_card_backup_fullscreen")
        assertNotNull(sdScreen)
        assertNotNull(sdScreen.findViewWithTag<View>("sd_backup_import_file_btn"))
        assertNotNull(sdScreen.findViewWithTag<View>("sd_create_backup_btn"))
        settingsController.pause().stop().destroy()
    }

    @Test
    fun otpNotificationOneLineCopyAndEmailTimezoneDeviceMetadata() {
        // 1. Device local region timezone time formatting
        val colomboFormatted = AuthEmailService.formatLocalDateTimeWithTimeZone(
            nowMillis = 1764423000000L,
            timeZone = TimeZone.getTimeZone("Asia/Colombo"),
            locale = Locale("en", "LK")
        )
        assertTrue(colomboFormatted.contains("UTC+05:30"))
        assertTrue(colomboFormatted.contains("Asia/Colombo"))

        // 2. Email HTML contains single-line OTP, user-select:all, Device Model, OS System, and Local Time
        val otpHtml = AuthEmailService.buildOtpEmailHtml("Riyaz", "riyaz@example.com", "482910", "Sign In")
        assertTrue(otpHtml.contains("white-space:nowrap"))
        assertTrue(otpHtml.contains("user-select:all"))
        assertTrue(otpHtml.contains(">482910<"))
        assertFalse(otpHtml.contains("4 8 2 9 1 0"))
        assertTrue(otpHtml.contains("Device Model:"))
        assertTrue(otpHtml.contains("OS System:"))
        assertTrue(otpHtml.contains("Local Time:"))

        val loginHtml = AuthEmailService.buildLoginAlertHtml("Riyaz", "riyaz@example.com")
        assertTrue(loginHtml.contains("Device Model:"))
        assertTrue(loginHtml.contains("OS System:"))
        assertTrue(loginHtml.contains("Local Time:"))

        // 3. Notification bar displays OTP with one-click Copy OTP action & BroadcastReceiver copies to clipboard
        shadowOf(appContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val posted = OtpNotificationHelper.showOtpNotification(appContext, "739204", "riyaz@example.com", "Sign In")
        assertTrue(posted)

        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val postedNotification = shadowOf(nm).getNotification(OtpNotificationHelper.NOTIFICATION_ID)
        assertNotNull(postedNotification)
        assertTrue(postedNotification!!.extras.getString(android.app.Notification.EXTRA_TITLE).orEmpty().contains("739204"))
        assertEquals(1, postedNotification.actions.size)
        assertTrue(postedNotification.actions[0].title.toString().contains("Copy OTP (739204)"))

        OtpCopyReceiver().onReceive(
            appContext,
            Intent(OtpNotificationHelper.ACTION_COPY_OTP).putExtra(OtpNotificationHelper.EXTRA_OTP_CODE, "739204")
        )
        assertEquals("739204", OtpNotificationHelper.readSixDigitOtpFromClipboard(appContext))

        // 4. AuthActivity OTP input is single-line and Paste OTP fills copied code in one click
        val authController = Robolectric.buildActivity(AuthActivity::class.java).setup()
        val authActivity = authController.get()
        val otpInput = authActivity.findViewById<EditText>(R.id.otp_code_input)
        assertEquals(1, otpInput.maxLines)
        val pasteBtn = authActivity.findViewById<TextView>(R.id.otp_paste_button)
        val copyBtn = authActivity.findViewById<TextView>(R.id.otp_copy_button)
        assertNotNull(copyBtn)
        assertNotNull(pasteBtn)

        pasteBtn.performClick()
        assertEquals("739204", otpInput.text.toString())

        // Also confirm OtpNotificationHelper copies a 6-digit OTP directly to clipboard
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("clear", ""))
        assertTrue(OtpNotificationHelper.copyOtpToClipboard(appContext, "654321"))
        assertEquals("654321", OtpNotificationHelper.readSixDigitOtpFromClipboard(appContext))
        authController.pause().stop().destroy()
    }

    private fun findTextViewByText(root: View, target: String): TextView? {
        if (root is TextView && root.text?.toString() == target) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findTextViewByText(root.getChildAt(i), target)
                if (found != null) return found
            }
        }
        return null
    }
}
