package com.riyaz.rssmoneymanager

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoalDebtRecurringWalletIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var dao: TransactionDao
    private lateinit var debtManager: DebtManager
    private lateinit var recManager: RecurringTransactionManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.transactionDao()
        debtManager = DebtManager(context)
        recManager = RecurringTransactionManager(context)
    }

    @After
    fun tearDown() {
        db.close()
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun seedWallets(vararg specs: Triple<String, Long, String>) {
        val arr = JSONArray()
        for ((name, openingMinor, currencyCode) in specs) {
            arr.put(JSONObject().apply {
                put("name", name)
                put("type", if (name.contains("Bank", true)) "Bank" else "Cash")
                put("openingMinor", openingMinor)
                put("currencyCode", currencyCode)
                put("excluded", false)
                put("payLaterEnabled", false)
            })
        }
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putString("wallets_json", arr.toString())
            .putString("wallets", arr.toString())
            .commit()
    }

    private fun walletBalance(name: String): Long {
        val txs = runBlocking { dao.getAllTransactionsSnapshot() }
        val snap = WalletBalanceHelper.computeWalletBalancesSnapshot(context, txs)
        return snap.balanceFor(name) ?: error("Wallet $name not found")
    }

    private fun dateMillis(year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, minute, 0)
        }.timeInMillis

    @Test
    fun goalDepositOnCreatesExpenseAndDebitsWalletWithExactSign() = runBlocking {
        seedWallets(Triple("Cash", 100_000L, "LKR"))
        val originalBalance = walletBalance("Cash")
        assertEquals(100_000L, originalBalance)

        val (savedTx, inserted) = WalletIntegrationHelper.recordGoalDepositTransaction(
            context = context,
            dao = dao,
            goalName = "Emergency Fund",
            depositId = "dep-1",
            amountMinor = 25_000L,
            goalCurrencyCode = "LKR",
            walletName = "Cash",
            note = "Monthly save"
        )
        assertTrue(inserted)
        assertEquals("Expense", savedTx.type)
        assertEquals(25_000L, savedTx.amount) // positive minor units stored
        assertEquals("Emergency Fund", savedTx.description)
        assertEquals("Cash", savedTx.wallet)
        assertEquals("", WalletSplitHelper.displayableMemo(savedTx.memo).substringAfter("Monthly save"))

        // Expected signed movement: -25,000 => actual balance = 75,000
        assertEquals(originalBalance - 25_000L, walletBalance("Cash"))

        // Idempotent retry creates zero duplicates
        val (_, secondInserted) = WalletIntegrationHelper.recordGoalDepositTransaction(
            context = context,
            dao = dao,
            goalName = "Emergency Fund",
            depositId = "dep-1",
            amountMinor = 25_000L,
            goalCurrencyCode = "LKR",
            walletName = "Cash",
            note = "Monthly save"
        )
        assertFalse(secondInserted)
        assertEquals(1, dao.getTransactionCount())
        assertEquals(75_000L, walletBalance("Cash"))
    }

    @Test
    fun goalWithdrawalOnCreatesIncomeAndCreditsWallet() = runBlocking {
        seedWallets(Triple("Savings Bank", 50_000L, "LKR"))
        val originalBalance = walletBalance("Savings Bank")

        val (savedTx, inserted) = WalletIntegrationHelper.recordGoalWithdrawalTransaction(
            context = context,
            dao = dao,
            goalName = "Vacation",
            withdrawalId = "wd-1",
            amountMinor = 15_000L,
            goalCurrencyCode = "LKR",
            walletName = "Savings Bank",
            note = "Flight booking"
        )
        assertTrue(inserted)
        assertEquals("Income", savedTx.type)
        assertEquals(15_000L, savedTx.amount)
        assertEquals("Vacation", savedTx.description)
        assertEquals(originalBalance + 15_000L, walletBalance("Savings Bank"))
    }

    @Test
    fun goalDepositEditAndDeleteUpdateOrReverseWalletWithoutDoubleCounting() = runBlocking {
        seedWallets(Triple("Cash", 100_000L, "LKR"))

        WalletIntegrationHelper.recordGoalDepositTransaction(
            context = context,
            dao = dao,
            goalName = "Laptop",
            depositId = "dep-edit-1",
            amountMinor = 20_000L,
            goalCurrencyCode = "LKR",
            walletName = "Cash",
            note = "Initial"
        )
        assertEquals(80_000L, walletBalance("Cash"))

        // Edit deposit from 20,000 -> 35,000 in place (no duplicate row)
        WalletIntegrationHelper.recordGoalDepositTransaction(
            context = context,
            dao = dao,
            goalName = "Laptop",
            depositId = "dep-edit-1",
            amountMinor = 35_000L,
            goalCurrencyCode = "LKR",
            walletName = "Cash",
            note = "Adjusted",
            updateIfExists = true
        )
        assertEquals(1, dao.getTransactionCount())
        assertEquals(65_000L, walletBalance("Cash"))

        // Delete deposit reverses balance cleanly back to original 100,000
        assertTrue(WalletIntegrationHelper.deleteTransactionByMarker(dao, WalletIntegrationHelper.goalDepositMarker("dep-edit-1")))
        assertEquals(0, dao.getTransactionCount())
        assertEquals(100_000L, walletBalance("Cash"))
    }

    @Test
    fun borrowedDebtCreateAndRepaymentMoveWalletAndExcludeFromOrdinaryAnalytics() = runBlocking {
        seedWallets(Triple("Cash", 50_000L, "LKR"))
        val debt = Debt(
            id = "debt-borrowed-1",
            personName = "Nimal",
            type = "Borrowed",
            initialMinor = 40_000L,
            remainingMinor = 40_000L,
            walletName = "Cash",
            dontUseWallet = false,
            currencyCode = "LKR"
        )

        val (createTx, _) = WalletIntegrationHelper.recordDebtCreationTransaction(context, dao, debt, "Cash")
        assertEquals(WalletIntegrationHelper.TYPE_DEBT_RECEIVED, createTx.type)
        assertEquals(40_000L, createTx.amount)
        assertEquals(90_000L, walletBalance("Cash")) // 50,000 + 40,000

        debtManager.addDebt(debt)
        val rep = debtManager.recordRepaymentEntry(
            debtId = debt.id,
            repaymentMinor = 15_000L,
            note = "Part payment",
            walletName = "Cash",
            linkedTxMarker = WalletIntegrationHelper.debtRepayMarker("rep-b-1")
        )
        assertNotNull(rep)
        val (repayTx, _) = WalletIntegrationHelper.recordDebtRepaymentTransaction(context, dao, debt, rep!!, "Cash")
        assertEquals(WalletIntegrationHelper.TYPE_DEBT_REPAYMENT, repayTx.type)
        assertEquals(15_000L, repayTx.amount)
        assertEquals(75_000L, walletBalance("Cash")) // 90,000 - 15,000
        assertEquals(25_000L, debtManager.getAllDebts().single().remainingMinor)

        // Overpayment rejected
        assertNull(debtManager.recordRepaymentEntry(debt.id, 30_000L))

        // Verify ordinary Income/Expense reports EXCLUDE debt movements
        val reportRows = dao.getAllTransactionsSnapshot().map {
            ReportTransaction(
                type = it.type,
                amountMinor = it.amount,
                timestampMillis = it.date,
                category = it.category,
                wallet = it.wallet,
                lkrAmountMinor = it.lkrAmountMinor,
                currencyCode = it.currencyCode
            )
        }
        assertTrue(ReportAggregation.byCategory(reportRows).isEmpty())
        assertTrue(ReportAggregation.byWallet(reportRows, listOf("Cash")).isEmpty())
    }

    @Test
    fun lentDebtCreateAndRepaymentReceivedMoveWalletWithExactSigns() = runBlocking {
        seedWallets(Triple("Bank", 100_000L, "LKR"))
        val debt = Debt(
            id = "debt-lent-1",
            personName = "Kamal",
            type = "Lent",
            initialMinor = 30_000L,
            remainingMinor = 30_000L,
            walletName = "Bank",
            dontUseWallet = false,
            currencyCode = "LKR"
        )

        val (createTx, _) = WalletIntegrationHelper.recordDebtCreationTransaction(context, dao, debt, "Bank")
        assertEquals(WalletIntegrationHelper.TYPE_LOAN_GIVEN, createTx.type)
        assertEquals(70_000L, walletBalance("Bank")) // 100,000 - 30,000

        debtManager.addDebt(debt)
        val rep = debtManager.recordRepaymentEntry(
            debtId = debt.id,
            repaymentMinor = 30_000L,
            note = "Paid in full",
            walletName = "Bank"
        )!!
        val (repayTx, _) = WalletIntegrationHelper.recordDebtRepaymentTransaction(context, dao, debt, rep, "Bank")
        assertEquals(WalletIntegrationHelper.TYPE_LOAN_RECEIVED, repayTx.type)
        assertEquals(100_000L, walletBalance("Bank")) // 70,000 + 30,000
        assertTrue(debtManager.getAllDebts().single().isSettled)

        // Delete debt linked transactions reverses cleanly (0 tx, back to opening balance)
        WalletIntegrationHelper.deleteDebtLinkedTransactions(dao, debtManager.getAllDebts().single())
        assertEquals(0, dao.getTransactionCount())
        assertEquals(100_000L, walletBalance("Bank"))
    }

    @Test
    fun recurringAutoUpdateProcessesOverdueOnceAndNeverDuplicates() = runBlocking {
        seedWallets(Triple("Cash", 50_000L, "LKR"))
        val due1 = dateMillis(2026, Calendar.JANUARY, 1)
        val due2 = dateMillis(2026, Calendar.JANUARY, 2)
        val now = dateMillis(2026, Calendar.JANUARY, 2, 12, 0)

        val schedule = RecurringSchedule(
            id = "rec-daily-1",
            description = "Bus Fare",
            type = "Expense",
            count = 1L,
            unitMinor = 500L,
            totalMinor = 500L,
            category = "Transport",
            wallet = "Cash",
            frequency = "Daily",
            nextDueDateMillis = due1,
            isActive = true,
            interval = 1,
            endType = RecurringSpec.END_FOR_TIMES,
            timesCount = 2,
            autoUpdateWallet = true,
            currencyCode = "LKR"
        )
        recManager.add(schedule)

        val firstRun = WalletIntegrationHelper.processOverdueRecurringSchedules(
            context = context,
            nowMillis = now,
            dao = dao,
            recManager = recManager
        )
        assertEquals(2, firstRun.createdCount)
        assertTrue(firstRun.schedulesNeedingWallet.isEmpty())
        assertEquals(2, dao.getTransactionCount())
        assertEquals(49_000L, walletBalance("Cash"))

        val updated = recManager.getById("rec-daily-1")!!
        assertFalse(updated.isActive) // END_FOR_TIMES = 2 reached
        assertEquals(2, updated.executedCount)
        assertTrue(updated.hasExecutedOccurrence(WalletIntegrationHelper.recurringOccurrenceKey("rec-daily-1", due1)))
        assertTrue(updated.hasExecutedOccurrence(WalletIntegrationHelper.recurringOccurrenceKey("rec-daily-1", due2)))

        // Re-running does NOT create duplicate transactions
        val secondRun = WalletIntegrationHelper.processOverdueRecurringSchedules(
            context = context,
            nowMillis = now,
            dao = dao,
            recManager = recManager
        )
        assertEquals(0, secondRun.createdCount)
        assertEquals(2, dao.getTransactionCount())
        assertEquals(49_000L, walletBalance("Cash"))
    }

    @Test
    fun recurringOffPausedAndMissingWalletDoNotCreateTransactions() = runBlocking {
        seedWallets(Triple("Cash", 20_000L, "LKR"))
        val pastDue = dateMillis(2026, Calendar.JANUARY, 1)
        val now = dateMillis(2026, Calendar.JANUARY, 5)

        recManager.add(
            RecurringSchedule(
                id = "rec-off",
                description = "Manual Only",
                type = "Expense",
                unitMinor = 1_000L,
                totalMinor = 1_000L,
                category = "Bills",
                wallet = "Cash",
                frequency = "Monthly",
                nextDueDateMillis = pastDue,
                isActive = true,
                autoUpdateWallet = false
            )
        )
        recManager.add(
            RecurringSchedule(
                id = "rec-paused",
                description = "Paused Bill",
                type = "Expense",
                unitMinor = 1_000L,
                totalMinor = 1_000L,
                category = "Bills",
                wallet = "Cash",
                frequency = "Monthly",
                nextDueDateMillis = pastDue,
                isActive = false,
                autoUpdateWallet = true
            )
        )
        recManager.add(
            RecurringSchedule(
                id = "rec-missing-wallet",
                description = "Deleted Wallet Bill",
                type = "Expense",
                unitMinor = 1_000L,
                totalMinor = 1_000L,
                category = "Bills",
                wallet = "NonExistentWallet",
                frequency = "Monthly",
                nextDueDateMillis = pastDue,
                isActive = true,
                autoUpdateWallet = true
            )
        )

        val res = WalletIntegrationHelper.processOverdueRecurringSchedules(
            context = context,
            nowMillis = now,
            dao = dao,
            recManager = recManager
        )
        assertEquals(0, res.createdCount)
        assertEquals(1, res.schedulesNeedingWallet.size)
        assertEquals("rec-missing-wallet", res.schedulesNeedingWallet.single().id)
        assertEquals(0, dao.getTransactionCount())
        assertEquals(20_000L, walletBalance("Cash"))
    }

    @Test
    fun legacyRecordsDefaultWalletIntegrationFlagsToOff() {
        val legacyGoal = SavingsGoalRecord.fromJson(
            JSONObject("""{"name":"Old Goal","targetMinor":50000,"currentMinor":10000}""")
        )
        assertFalse(legacyGoal.updateWalletAndTransactions)
        assertEquals("", legacyGoal.walletName)

        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
            .edit()
            .putString("debts_list", """[{"id":"old-d","personName":"A","type":"Lent","initialMinor":5000,"remainingMinor":5000,"isSettled":false}]""")
            .commit()
        val legacyDebt = DebtManager(context).getAllDebts().single()
        assertTrue(legacyDebt.dontUseWallet)
        assertFalse(legacyDebt.updateWalletAndTransactions)

        context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
            .edit()
            .putString("recurring_schedules", """[{"id":"old-r","description":"Rent","type":"Expense","unitMinor":1000,"totalMinor":1000,"category":"House","wallet":"Cash","frequency":"Monthly","nextDueDateMillis":1000}]""")
            .commit()
        val legacyRec = RecurringTransactionManager(context).getAll().single()
        assertFalse(legacyRec.autoUpdateWallet)
        assertTrue(legacyRec.executedOccurrenceKeys.isEmpty())
    }

    @Test
    fun foreignCurrencyConversionPreservesCurrencyRateAndLkrSnapshot() = runBlocking {
        seedWallets(
            Triple("USD Wallet", 10_000L, "USD"),
            Triple("LKR Wallet", 500_000L, "LKR")
        )
        // 1 USD = 300.00 LKR (scaled by 1e8)
        val usdRate = 300L * HistoricalCurrencyConversion.RATE_SCALE
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putLong("fx_online_lkr_rate_USD", usdRate)
            .putLong("fx_online_lkr_updated_USD", System.currentTimeMillis())
            .commit()

        val sameCurrency = WalletIntegrationHelper.convertAmountForWallet(
            context = context,
            amountMinor = 1_000L, // $10.00
            sourceCurrencyCode = "USD",
            targetWalletName = "USD Wallet"
        )
        assertEquals("USD", sameCurrency.currencyCode)
        assertEquals(1_000L, sameCurrency.walletAmountMinor)
        assertEquals(300_000L, sameCurrency.lkrAmountMinor) // Rs. 3,000.00
        assertEquals(usdRate, sameCurrency.exchangeRateToLkrScaled)

        val crossCurrency = WalletIntegrationHelper.convertAmountForWallet(
            context = context,
            amountMinor = 1_000L, // $10.00 USD goal deposit into LKR wallet
            sourceCurrencyCode = "USD",
            targetWalletName = "LKR Wallet"
        )
        assertEquals("LKR", crossCurrency.currencyCode)
        assertEquals(300_000L, crossCurrency.walletAmountMinor) // Rs. 3,000.00
        assertEquals(300_000L, crossCurrency.lkrAmountMinor)
    }

    @Test
    fun walletSplitHelperHandlesSplitAndDebtSignsAuthoritatively() {
        val entries = listOf(
            WalletBalanceEntry("Income", 10_000L, "Cash", ""),
            WalletBalanceEntry(
                "Expense",
                5_000L,
                "Cash + Bank",
                """[{"wallet":"Cash","amountMinor":2000},{"wallet":"Bank","amountMinor":3000}]"""
            ),
            WalletBalanceEntry("Debt Received", 4_000L, "Cash", ""),
            WalletBalanceEntry("Debt Repayment", 1_500L, "Cash", ""),
            WalletBalanceEntry("Loan Given", 2_500L, "Bank", ""),
            WalletBalanceEntry("Loan Received", 1_000L, "Bank", "")
        )
        val balances = WalletSplitHelper.computeWalletBalances(
            wallets = listOf("Cash" to 0L, "Bank" to 10_000L),
            entries = entries
        )
        // Cash: +10000 -2000 +4000 -1500 = 10500
        assertEquals(10_500L, balances["Cash"])
        // Bank: 10000 -3000 -2500 +1000 = 5500
        assertEquals(5_500L, balances["Bank"])

        // signedDeltaForWallet agrees with computeWalletBalances
        assertEquals(4_000L, WalletSplitHelper.signedDeltaForWallet("Debt Received", "Cash", 4_000L, "Cash", ""))
        assertEquals(-1_500L, WalletSplitHelper.signedDeltaForWallet("Debt Repayment", "Cash", 1_500L, "Cash", ""))
        assertEquals(-2_500L, WalletSplitHelper.signedDeltaForWallet("Loan Given", "Bank", 2_500L, "Bank", ""))
        assertEquals(1_000L, WalletSplitHelper.signedDeltaForWallet("Loan Received", "Bank", 1_000L, "Bank", ""))
    }

    @Test
    fun recurringFormatRepeatSentenceMatchesDetailView() {
        val start = dateMillis(2026, Calendar.AUGUST, 17, 10, 0)
        val until = dateMillis(2027, Calendar.JANUARY, 17, 10, 0)
        val monthlyUntil = RecurringSchedule(
            id = "rec-fmt-monthly",
            description = "Moose Pant - Koko Payment",
            type = "Expense",
            count = 1L,
            unitMinor = 34_133L,
            totalMinor = 34_133L,
            category = "Clothing",
            wallet = "Commercial Bank",
            frequency = "Monthly",
            nextDueDateMillis = start,
            isActive = true,
            interval = 1,
            monthlyMode = RecurringSpec.MONTHLY_SAME_DAY,
            endType = RecurringSpec.END_UNTIL,
            untilMillis = until,
            autoUpdateWallet = true
        )
        assertEquals("Every month on the day 17. Until Jan 17, 2027.", monthlyUntil.formatRepeatSentence())

        val monthlyLastDay = monthlyUntil.copy(
            interval = 2,
            monthlyMode = RecurringSpec.MONTHLY_END_OF_MONTH,
            endType = RecurringSpec.END_FOR_TIMES,
            timesCount = 6
        )
        assertEquals("Every 2 months on the last day. For 6 time(s).", monthlyLastDay.formatRepeatSentence())

        val daily = monthlyUntil.copy(frequency = "Daily", interval = 1, endType = RecurringSpec.END_FOREVER)
        assertEquals("Every day.", daily.formatRepeatSentence())

        val weekly = monthlyUntil.copy(
            frequency = "Weekly",
            interval = 1,
            weeklyDaysCsv = "${Calendar.MONDAY},${Calendar.FRIDAY}",
            endType = RecurringSpec.END_FOREVER
        )
        assertEquals("Every week on Mon, Fri.", weekly.formatRepeatSentence())

        val yearly = monthlyUntil.copy(frequency = "Yearly", interval = 1, endType = RecurringSpec.END_FOREVER)
        assertEquals("Every year on Aug 17.", yearly.formatRepeatSentence())
    }
}
