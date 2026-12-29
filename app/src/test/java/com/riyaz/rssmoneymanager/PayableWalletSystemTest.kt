package com.riyaz.rssmoneymanager

import android.content.Context
import android.widget.EditText
import androidx.appcompat.widget.SwitchCompat
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import java.util.Calendar
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PayableWalletSystemTest {

    private lateinit var appContext: Context
    private lateinit var payableManager: PayableManager

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        assertTrue(
            "Application Room setup must finish before test starts",
            (appContext.applicationContext as RssMoneyManagerApplication).awaitInitialDatabaseSetup()
        )
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("money_manager_payables", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("rss_category_styles", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("rss_account_books", Context.MODE_PRIVATE).edit().clear().commit()
        CategoryIconHelper.reloadFromPrefs(appContext)
        payableManager = PayableManager.getInstance(appContext).also { it.clearAll() }
        runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().deleteAllTransactions()
        }
    }

    private fun seedWallets(
        cashOpeningMinor: Long = 1_000_000L, // Rs. 10,000.00
        bankOpeningMinor: Long = 800_000L,   // Rs. 8,000.00
        includeSupplierPayable: Boolean = true,
        includeSecondPayable: Boolean = false
    ) {
        val arr = JSONArray().apply {
            put(JSONObject().apply {
                put("name", "Cash")
                put("type", "Cash")
                put("openingMinor", cashOpeningMinor)
                put("payLaterEnabled", false)
            })
            put(JSONObject().apply {
                put("name", "Bank")
                put("type", "Bank")
                put("openingMinor", bankOpeningMinor)
                put("payLaterEnabled", false)
            })
            if (includeSupplierPayable) {
                put(JSONObject().apply {
                    put("name", "Supplier Payable")
                    put("type", "Liability")
                    put("openingMinor", 0L)
                    put("payLaterEnabled", true)
                })
            }
            if (includeSecondPayable) {
                put(JSONObject().apply {
                    put("name", "Utility Credit")
                    put("type", "Liability")
                    put("openingMinor", 0L)
                    put("payLaterEnabled", true)
                })
            }
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putString("wallets", arr.toString())
            .putString("wallets_json", arr.toString())
            .commit()
    }

    private fun dateMillis(year: Int, monthZeroBased: Int, day: Int): Long =
        Calendar.getInstance().apply {
            set(year, monthZeroBased, day, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun insertPayableExpense(
        description: String,
        amountMinor: Long,
        dateMillis: Long,
        payableWallet: String = "Supplier Payable",
        category: String = "Supplies",
        memo: String = ""
    ): Transaction {
        val ref = UUID.randomUUID().toString()
        val storedMemo = WalletSplitHelper.attachPayableRef(memo, ref)
        val entity = Transaction(
            amount = amountMinor,
            description = description,
            category = category,
            date = dateMillis,
            type = "Expense",
            count = 1L,
            unitMinor = amountMinor,
            wallet = payableWallet,
            memo = storedMemo,
            currencyCode = "LKR",
            lkrAmountMinor = amountMinor,
            exchangeRateToLkrScaled = HistoricalCurrencyConversion.RATE_SCALE
        )
        runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().insertTransaction(entity)
        }
        val persisted = runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().getAllTransactionsSnapshot()
        }.first { it.memo.contains(ref) }
        return persisted
    }

    private fun currentAllTx(): List<Transaction> = runBlocking {
        AppDatabase.getInstance(appContext).transactionDao().getAllTransactionsSnapshot()
    }

    private fun availableBalances(): Map<String, Long> =
        PayableManager.computeAvailableNormalWalletBalances(appContext, currentAllTx())

    // 1. Create normal wallet (Pay Later OFF) -> normal behavior unchanged
    @Test
    fun createNormalWalletWithPayLaterOffPreservesNormalBehavior() {
        val controller = Robolectric.buildActivity(AddWalletActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<EditText>(R.id.wallet_name_input).setText("Reserve Cash")
        activity.findViewById<EditText>(R.id.wallet_opening_input).setText("2500.00")
        val payLaterSwitch = activity.findViewById<SwitchCompat>(R.id.wallet_pay_later_switch)
        assertFalse("Pay Later switch must default to OFF", payLaterSwitch.isChecked)

        activity.findViewById<android.view.View>(R.id.wallet_bottom_save_button).performClick()
        ShadowLooper.idleMainLooper()

        val raw = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .getString("wallets", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val saved = (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { it.optString("name") == "Reserve Cash" }
        assertNotNull("Normal wallet should be saved", saved)
        assertFalse(saved!!.optBoolean("payLaterEnabled", false))
        assertEquals(250_000L, saved.optLong("openingMinor"))
        assertFalse(WalletPolicy.isPayableWallet(appContext, "Reserve Cash"))

        controller.pause().stop().destroy()
    }

    // 2. Create Payable Wallet (Pay Later ON) -> liability account, zero cash balance
    @Test
    fun createPayableWalletWithPayLaterOnHasZeroOpeningCashAndIsExcludedFromSpendable() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 0L, includeSupplierPayable = false)
        val controller = Robolectric.buildActivity(AddWalletActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<EditText>(R.id.wallet_name_input).setText("Supplier Payable")
        val openingInput = activity.findViewById<EditText>(R.id.wallet_opening_input)
        openingInput.setText("999.00")
        val payLaterSwitch = activity.findViewById<SwitchCompat>(R.id.wallet_pay_later_switch)
        payLaterSwitch.isChecked = true
        ShadowLooper.idleMainLooper()

        assertFalse("Payable wallet opening balance input must be disabled", openingInput.isEnabled)

        activity.findViewById<android.view.View>(R.id.wallet_bottom_save_button).performClick()
        ShadowLooper.idleMainLooper()

        val raw = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .getString("wallets_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val saved = (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { it.optString("name") == "Supplier Payable" }
        assertNotNull(saved)
        assertTrue(saved!!.optBoolean("payLaterEnabled", false))
        assertEquals("Payable wallet opening cash must be forced to 0", 0L, saved.optLong("openingMinor"))
        assertTrue(WalletPolicy.isPayableWallet(appContext, "Supplier Payable"))
        assertEquals(listOf("Cash", "Bank"), WalletPolicy.filterNormalWalletNames(appContext, listOf("Cash", "Bank", "Supplier Payable")))

        val snap = runBlocking { WidgetDataHelper.computeLiveSnapshot(appContext) }
        val supplierSnap = snap.wallets.first { it.name == "Supplier Payable" }
        assertTrue(supplierSnap.payLaterEnabled)
        assertEquals(0L, supplierSnap.balanceMinor)
        assertEquals(1_000_000L, snap.netBalanceMinor)

        controller.pause().stop().destroy()
    }

    // 3. Record expense in Payable Wallet -> Cash & Bank remain untouched; original date preserved
    @Test
    fun recordExpenseOnPayableWalletLeavesCashAndBankUnchangedAndPreservesOriginalDate() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 800_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dec1, "Supplier Payable")

        val balances = availableBalances()
        assertEquals("Cash must NOT be deducted when recording Payable Expense", 1_000_000L, balances["Cash"])
        assertEquals("Bank must NOT be deducted when recording Payable Expense", 800_000L, balances["Bank"])

        val state = payableManager.stateForTransaction(tx)
        assertEquals(dec1, state.tx.date)
        assertEquals(500_000L, state.originalMinor)
        assertEquals(0L, state.paidMinor)
        assertEquals(500_000L, state.outstandingMinor)
        assertEquals(PayableStatus.UNPAID, state.status)
    }

    // 4. Multiple unpaid payable transactions are individually listed and searchable
    @Test
    fun multipleUnpaidPayableTransactionsAreIndividuallyRetrievableAndSearchable() {
        seedWallets()
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec5 = dateMillis(2026, Calendar.DECEMBER, 5)
        val dec12 = dateMillis(2026, Calendar.DECEMBER, 12)
        insertPayableExpense("ABC Supplier", 500_000L, dec1)
        insertPayableExpense("Lanka Hardware", 275_000L, dec5)
        insertPayableExpense("City Packaging", 120_000L, dec12)

        val states = payableManager.statesForPayableWallet("Supplier Payable", currentAllTx())
        assertEquals(3, states.size)

        // Search by description
        val byDesc = PayableUiHelper.filterPayableStates(states, PayableUiHelper.PayableTab.UNPAID, query = "hardware")
        assertEquals(1, byDesc.size)
        assertEquals("Lanka Hardware", byDesc.first().tx.description)

        // Search by amount
        val byAmt = PayableUiHelper.filterPayableStates(states, PayableUiHelper.PayableTab.UNPAID, query = "5000")
        assertEquals(1, byAmt.size)
        assertEquals("ABC Supplier", byAmt.first().tx.description)

        // Filter by original date
        val byDate = PayableUiHelper.filterPayableStates(states, PayableUiHelper.PayableTab.ALL, selectedOriginalDayMillis = dec12)
        assertEquals(1, byDate.size)
        assertEquals("City Packaging", byDate.first().tx.description)
    }

    // 5. Recall unpaid transaction -> single wallet partial payment
    @Test
    fun singleWalletPartialPaymentDeductsCashUpdatesStatusAndPreservesOriginalDate() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 800_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec28 = dateMillis(2026, Calendar.DECEMBER, 28)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dec1)

        val result = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dec28,
            allocations = listOf(WalletSplit("Cash", 200_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(result is PayablePaymentResult.Success)
        val success = result as PayablePaymentResult.Success

        assertEquals(800_000L, availableBalances()["Cash"])
        assertEquals(800_000L, availableBalances()["Bank"])
        assertEquals(200_000L, success.stateAfter.paidMinor)
        assertEquals(300_000L, success.stateAfter.outstandingMinor)
        assertEquals(PayableStatus.PARTIALLY_PAID, success.stateAfter.status)
        assertEquals("Original transaction date must remain Dec 1", dec1, success.stateAfter.tx.date)
        assertEquals("Payment event date must be Dec 28", dec28, success.payment.paymentDateMillis)
    }

    // 6. Pay remaining partial payment -> Fully Paid
    @Test
    fun remainingSingleWalletPaymentSettlesToFullyPaid() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 800_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec28 = dateMillis(2026, Calendar.DECEMBER, 28)
        val dec30 = dateMillis(2026, Calendar.DECEMBER, 30)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dec1)

        payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dec28,
            allocations = listOf(WalletSplit("Cash", 200_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )

        val second = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 300_000L,
            paymentDateMillis = dec30,
            allocations = listOf(WalletSplit("Bank", 300_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(second is PayablePaymentResult.Success)
        val stateAfter = (second as PayablePaymentResult.Success).stateAfter
        assertEquals(500_000L, stateAfter.paidMinor)
        assertEquals(0L, stateAfter.outstandingMinor)
        assertEquals(PayableStatus.FULLY_PAID, stateAfter.status)
        assertEquals(800_000L, availableBalances()["Cash"])
        assertEquals(500_000L, availableBalances()["Bank"])
    }

    // 7. Full payment with Split Wallet (Cash 2,000 + Bank 3,000 = 5,000)
    @Test
    fun fullSplitWalletPaymentDeductsAllAllocatedWalletsInSingleEvent() {
        seedWallets(cashOpeningMinor = 500_000L, bankOpeningMinor = 500_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec28 = dateMillis(2026, Calendar.DECEMBER, 28)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dec1)

        val result = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 500_000L,
            paymentDateMillis = dec28,
            allocations = listOf(
                WalletSplit("Cash", 200_000L),
                WalletSplit("Bank", 300_000L)
            ),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(result is PayablePaymentResult.Success)
        val success = result as PayablePaymentResult.Success
        assertEquals(1, success.stateAfter.payments.size)
        assertEquals(2, success.payment.allocations.size)
        assertEquals(300_000L, availableBalances()["Cash"])
        assertEquals(200_000L, availableBalances()["Bank"])
        assertEquals(0L, success.stateAfter.outstandingMinor)
        assertEquals(PayableStatus.FULLY_PAID, success.stateAfter.status)
    }

    // 8. Partial payment with Split Wallet (Cash 1,200 + Bank 800 = 2,000)
    @Test
    fun partialSplitWalletPaymentUpdatesOutstandingAndDeductsEachWallet() {
        seedWallets(cashOpeningMinor = 500_000L, bankOpeningMinor = 500_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec28 = dateMillis(2026, Calendar.DECEMBER, 28)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dec1)

        val result = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dec28,
            allocations = listOf(
                WalletSplit("Cash", 120_000L),
                WalletSplit("Bank", 80_000L)
            ),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(result is PayablePaymentResult.Success)
        val success = result as PayablePaymentResult.Success
        assertEquals(380_000L, availableBalances()["Cash"])
        assertEquals(420_000L, availableBalances()["Bank"])
        assertEquals(200_000L, success.stateAfter.paidMinor)
        assertEquals(300_000L, success.stateAfter.outstandingMinor)
        assertEquals(PayableStatus.PARTIALLY_PAID, success.stateAfter.status)
    }

    // 9. Subsequent partial/final payments using Split Wallet preserve payment history
    @Test
    fun subsequentPartialAndFinalSplitPaymentsPreserveHistory() {
        seedWallets(cashOpeningMinor = 500_000L, bankOpeningMinor = 500_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec20 = dateMillis(2026, Calendar.DECEMBER, 20)
        val dec28 = dateMillis(2026, Calendar.DECEMBER, 28)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dec1)

        val first = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dec20,
            allocations = listOf(WalletSplit("Cash", 120_000L), WalletSplit("Bank", 80_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable"),
            note = "First split installment"
        )
        assertTrue(first is PayablePaymentResult.Success)

        val second = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 300_000L,
            paymentDateMillis = dec28,
            allocations = listOf(WalletSplit("Cash", 150_000L), WalletSplit("Bank", 150_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable"),
            note = "Final split installment"
        )
        assertTrue(second is PayablePaymentResult.Success)
        val finalState = payableManager.stateForTransaction(tx)
        assertEquals(2, finalState.payments.size)
        assertEquals(500_000L, finalState.paidMinor)
        assertEquals(0L, finalState.outstandingMinor)
        assertEquals(PayableStatus.FULLY_PAID, finalState.status)
        assertEquals(230_000L, availableBalances()["Cash"])
        assertEquals(270_000L, availableBalances()["Bank"])
    }

    // 10. Split validation failure: allocation <= 0
    @Test
    fun splitValidationRejectsZeroOrNegativeAllocation() {
        seedWallets(cashOpeningMinor = 500_000L, bankOpeningMinor = 500_000L)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))

        val zeroRes = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 200_000L), WalletSplit("Bank", 0L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(zeroRes is PayablePaymentResult.ValidationError)

        val negRes = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 250_000L), WalletSplit("Bank", -50_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(negRes is PayablePaymentResult.ValidationError)
        assertEquals(500_000L, availableBalances()["Cash"])
        assertEquals(500_000L, availableBalances()["Bank"])
    }

    // 11. Split validation failure: allocation sum != entered payment amount
    @Test
    fun splitValidationRejectsAllocationSumMismatch() {
        seedWallets(cashOpeningMinor = 500_000L, bankOpeningMinor = 500_000L)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))

        val res = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 300_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 100_000L), WalletSplit("Bank", 150_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(res is PayablePaymentResult.ValidationError)
        assertEquals(500_000L, availableBalances()["Cash"])
        assertEquals(500_000L, availableBalances()["Bank"])
    }

    // 12. Split/single validation failure: overpayment > outstanding
    @Test
    fun validationRejectsOverpaymentBeyondOutstanding() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 1_000_000L)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))

        payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 20),
            allocations = listOf(WalletSplit("Cash", 200_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )

        val overRes = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 350_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 200_000L), WalletSplit("Bank", 150_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(overRes is PayablePaymentResult.ValidationError)
        assertEquals(300_000L, payableManager.stateForTransaction(tx).outstandingMinor)
    }

    // 13. Validation failure: insufficient balance in a selected wallet
    @Test
    fun validationRejectsInsufficientBalanceInSingleAndSplitWallets() {
        seedWallets(cashOpeningMinor = 100_000L, bankOpeningMinor = 200_000L)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))

        val singleInsufficient = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 250_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 250_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(singleInsufficient is PayablePaymentResult.ValidationError)

        val splitInsufficient = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 300_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 150_000L), WalletSplit("Bank", 150_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        assertTrue(splitInsufficient is PayablePaymentResult.ValidationError)
        assertEquals(100_000L, availableBalances()["Cash"])
        assertEquals(200_000L, availableBalances()["Bank"])
    }

    // 14. Payable Wallet blocked from being used as a payment source
    @Test
    fun validationRejectsPayableWalletAsPaymentSource() {
        seedWallets(cashOpeningMinor = 500_000L, bankOpeningMinor = 500_000L, includeSecondPayable = true)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))

        val selfSource = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 100_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Supplier Payable", 100_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable", "utility credit")
        )
        assertTrue(selfSource is PayablePaymentResult.ValidationError)

        val secondPayableSplit = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 100_000L), WalletSplit("Utility Credit", 100_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable", "utility credit")
        )
        assertTrue(secondPayableSplit is PayablePaymentResult.ValidationError)
        assertEquals(0L, payableManager.stateForTransaction(tx).paidMinor)
    }

    // 15. Idempotency guard blocks duplicate settlement submission (double-tap / retry)
    @Test
    fun idempotencyGuardPreventsDuplicateSettlementOnRetryOrDoubleTap() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 800_000L)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))
        val idemKey = "pay-session-001"

        val first = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 200_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable"),
            idempotencyKey = idemKey
        )
        assertTrue(first is PayablePaymentResult.Success)

        val retry = payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 200_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable"),
            idempotencyKey = idemKey
        )
        assertTrue(retry is PayablePaymentResult.DuplicateGuard)
        assertEquals(800_000L, availableBalances()["Cash"])
        assertEquals(1, payableManager.getPaymentsForTransaction(tx).size)
    }

    // 16. Accounting integrity: no double counting across Widgets and AccountBookManager
    @Test
    fun accountingIntegrityPreventsDoubleCountingAndMaintainsExactNetWorth() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 500_000L)
        val tx = insertPayableExpense("ABC Supplier", 500_000L, dateMillis(2026, Calendar.DECEMBER, 1))

        val beforePayWidget = runBlocking { WidgetDataHelper.computeLiveSnapshot(appContext) }
        assertEquals("Payable Expense counts once in Expense total", 500_000L, beforePayWidget.totalExpenseMinor)
        assertEquals("Net Worth = 15,000 Assets - 5,000 Liability = 10,000", 1_000_000L, beforePayWidget.netBalanceMinor)
        assertEquals(1_000_000L, beforePayWidget.wallets.first { it.name == "Cash" }.balanceMinor)
        assertEquals(500_000L, beforePayWidget.wallets.first { it.name == "Supplier Payable" }.balanceMinor)

        // Settle Rs. 2,000 from Cash
        payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 28),
            allocations = listOf(WalletSplit("Cash", 200_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )

        val afterPayWidget = runBlocking { WidgetDataHelper.computeLiveSnapshot(appContext) }
        assertEquals("Settling payable must NOT create a second expense", 500_000L, afterPayWidget.totalExpenseMinor)
        assertEquals(800_000L, afterPayWidget.wallets.first { it.name == "Cash" }.balanceMinor)
        assertEquals(300_000L, afterPayWidget.wallets.first { it.name == "Supplier Payable" }.balanceMinor)
        assertEquals("Net Worth stays 13,000 Assets - 3,000 Liability = 10,000", 1_000_000L, afterPayWidget.netBalanceMinor)

        val wsJson = AccountBookManager.exportActiveWorkspaceJson(appContext)
        assertEquals(1_000_000L, wsJson.optLong("balanceMinor"))
        assertEquals(500_000L, wsJson.optLong("expenseMinor"))
    }

    // 17. Filters: Unpaid, Partially Paid, Fully Paid, All
    @Test
    fun tabAndFilterQueriesSeparateUnpaidPartiallyPaidFullyPaidAndAll() {
        seedWallets(cashOpeningMinor = 2_000_000L, bankOpeningMinor = 2_000_000L)
        val unpaidTx = insertPayableExpense("Unpaid Bill", 300_000L, dateMillis(2026, Calendar.DECEMBER, 1))
        val partialTx = insertPayableExpense("Partial Bill", 400_000L, dateMillis(2026, Calendar.DECEMBER, 2))
        val paidTx = insertPayableExpense("Settled Bill", 250_000L, dateMillis(2026, Calendar.DECEMBER, 3))

        payableManager.recordPayment(
            targetTx = partialTx,
            paymentAmountMinor = 150_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 10),
            allocations = listOf(WalletSplit("Cash", 150_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )
        payableManager.recordPayment(
            targetTx = paidTx,
            paymentAmountMinor = 250_000L,
            paymentDateMillis = dateMillis(2026, Calendar.DECEMBER, 11),
            allocations = listOf(WalletSplit("Bank", 250_000L)),
            isSplitMode = false,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable")
        )

        val allStates = payableManager.statesForPayableWallet("Supplier Payable", currentAllTx())
        val unpaid = PayableUiHelper.filterPayableStates(allStates, PayableUiHelper.PayableTab.UNPAID)
        val partial = PayableUiHelper.filterPayableStates(allStates, PayableUiHelper.PayableTab.PARTIALLY_PAID)
        val fullyPaid = PayableUiHelper.filterPayableStates(allStates, PayableUiHelper.PayableTab.FULLY_PAID)
        val all = PayableUiHelper.filterPayableStates(allStates, PayableUiHelper.PayableTab.ALL)

        assertEquals(listOf(unpaidTx.description), unpaid.map { it.tx.description })
        assertEquals(listOf(partialTx.description), partial.map { it.tx.description })
        assertEquals(listOf(paidTx.description), fullyPaid.map { it.tx.description })
        assertEquals(3, all.size)
    }

    // 18. Backup / Restore / Sync round-trip and CSV export sanitization
    @Test
    fun backupRestoreMergeAndCsvExportPreservePayableStateAndHideInternalTokens() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 500_000L)
        val dec1 = dateMillis(2026, Calendar.DECEMBER, 1)
        val dec28 = dateMillis(2026, Calendar.DECEMBER, 28)
        val tx = insertPayableExpense(
            description = "ABC Supplier",
            amountMinor = 500_000L,
            dateMillis = dec1,
            memo = "December stock invoice"
        )

        payableManager.recordPayment(
            targetTx = tx,
            paymentAmountMinor = 200_000L,
            paymentDateMillis = dec28,
            allocations = listOf(WalletSplit("Cash", 120_000L), WalletSplit("Bank", 80_000L)),
            isSplitMode = true,
            normalWalletBalances = availableBalances(),
            payableWalletNamesLower = setOf("supplier payable"),
            idempotencyKey = "sync-idem-1"
        )

        // Verify CSV & Report export strip internal [[RSS_PAYABLE_REF:...]] token while preserving user memo
        val csv = BackupRestoreManager.exportTransactionsToCsv(appContext)
        assertFalse("CSV must not leak internal payable ref token", csv.contains("RSS_PAYABLE_REF"))
        assertTrue("CSV must preserve user memo", csv.contains("December stock invoice"))

        val exportPayload = ReportExportManager.create(
            context = appContext,
            allTransactions = currentAllTx(),
            selection = ReportExportScreen.Selection(
                type = "Record",
                format = "csv",
                wallet = "All Wallets",
                startDateMillis = dec1 - 1000L,
                endDateMillis = dec28 + 1000L
            )
        )
        val reportCsv = String(exportPayload.bytes, Charsets.UTF_8)
        assertFalse(reportCsv.contains("RSS_PAYABLE_REF"))
        assertTrue(reportCsv.contains("December stock invoice"))

        // Export full workspace & restore cleanly after wiping local store
        val backupJson = JSONObject(BackupRestoreManager.createBackupJson(appContext))
        val dataBlock = backupJson.getJSONObject("data")
        assertTrue((dataBlock.optJSONArray("payablePayments")?.length() ?: 0) == 1)

        // Wipe everything
        AccountBookManager.resetAllAccounts(appContext)
        payableManager.reloadFromPrefs()
        assertTrue(payableManager.getAllPayments().isEmpty())

        // Restore from backup
        BackupRestoreManager.restoreBackup(appContext, dataBlock)
        payableManager.reloadFromPrefs()

        assertTrue(WalletPolicy.isPayableWallet(appContext, "Supplier Payable"))
        val restoredTxs = currentAllTx()
        assertEquals(1, restoredTxs.size)
        val restoredState = payableManager.stateForTransaction(restoredTxs.first())
        assertEquals(200_000L, restoredState.paidMinor)
        assertEquals(300_000L, restoredState.outstandingMinor)
        assertEquals(PayableStatus.PARTIALLY_PAID, restoredState.status)
        assertEquals(880_000L, availableBalances()["Cash"])
        assertEquals(420_000L, availableBalances()["Bank"])
    }
    @Test
    fun canonicalNetBalanceMatchesAllWalletsAfterIncomeExpenseSplitAndTransfer() {
        seedWallets(cashOpeningMinor = 1_000_000L, bankOpeningMinor = 800_000L)
        val definitions = WalletBalanceHelper.loadWalletDefinitions(appContext).map {
            it.copy(currencyCode = "LKR")
        }
        val transactions = listOf(
            Transaction(
                id = 101L, amount = 200_000L, description = "Salary", category = "Income",
                type = "Income", wallet = "Cash", currencyCode = "LKR",
                lkrAmountMinor = 200_000L
            ),
            Transaction(
                id = 102L, amount = 50_000L, description = "Supplies", category = "Expense",
                type = "Expense", wallet = "Cash + Bank",
                walletSplitsJson = WalletSplitHelper.encodeSplits(
                    listOf(WalletSplit("Cash", 20_000L), WalletSplit("Bank", 30_000L))
                ),
                currencyCode = "LKR", lkrAmountMinor = 50_000L
            ),
            Transaction(
                id = 103L, amount = 100_000L, description = "Cash to Bank", category = "Transfer",
                type = "Transfer", wallet = "Cash → Bank", currencyCode = "LKR",
                lkrAmountMinor = 100_000L
            ),
            Transaction(
                id = 104L, amount = 300_000L, description = "Supplier invoice", category = "Supplies",
                type = "Expense", wallet = "Supplier Payable", currencyCode = "LKR",
                lkrAmountMinor = 300_000L
            )
        )

        val snapshot = WalletBalanceHelper.computeWalletBalancesSnapshot(
            context = appContext,
            transactions = transactions,
            definitions = definitions,
            ignoreFuture = false
        )
        assertEquals(1_080_000L, snapshot.balanceFor("Cash"))
        assertEquals(870_000L, snapshot.balanceFor("Bank"))
        assertEquals(300_000L, snapshot.balanceFor("Supplier Payable"))

        val net = WalletBalanceHelper.computeNetBalanceLkr(
            context = appContext,
            snapshot = snapshot,
            definitions = definitions,
            transactions = transactions
        )
        assertEquals("Net balance must equal Cash + Bank - Payable liability", 1_650_000L, net)
    }

}
