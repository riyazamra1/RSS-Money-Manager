package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Single authoritative coordinator for Goal, Debt, and Recurring wallet integration.
 *
 * Guarantees:
 * - Positive integer minor units are stored on Transaction.amount; sign comes exclusively
 *   from [walletMovementSign] / [WalletSplitHelper].
 * - Dedicated debt transaction types move wallet balances without inflating ordinary
 *   Income/Expense analytics or reports.
 * - Only real persisted wallets are ever selected; never silently substitutes a fake wallet.
 * - Internal memo markers prevent duplicate transactions across retries, restarts, sync,
 *   and edits/reversals.
 */
object WalletIntegrationHelper {

    // Canonical transaction types
    const val TYPE_EXPENSE = "Expense"
    const val TYPE_INCOME = "Income"
    const val TYPE_TRANSFER = "Transfer"
    const val TYPE_DEBT_RECEIVED = "Debt Received"     // Borrowed created  (+)
    const val TYPE_DEBT_REPAYMENT = "Debt Repayment"   // Borrowed repaid   (-)
    const val TYPE_LOAN_GIVEN = "Loan Given"           // Lent created      (-)
    const val TYPE_LOAN_RECEIVED = "Loan Received"     // Lent repaid       (+)

    // Internal idempotency memo markers (stripped from user-facing display)
    private const val PREFIX_GOAL_DEP = "RSS_GOAL_DEP"
    private const val PREFIX_GOAL_WD = "RSS_GOAL_WD"
    private const val PREFIX_DEBT_NEW = "RSS_DEBT_NEW"
    private const val PREFIX_DEBT_REP = "RSS_DEBT_REP"
    private const val PREFIX_REC_OCC = "RSS_RECURRING_OCC"

    private val internalMarkerRegex = Regex(
        """\s*\[\[(?:RSS_PAYABLE_REF|RSS_GOAL_DEP|RSS_GOAL_WD|RSS_DEBT_NEW|RSS_DEBT_REP|RSS_RECURRING_OCC):[^]]+]]"""
    )

    private const val MAX_OVERDUE_CATCHUP_PER_SCHEDULE = 64

    fun isDebtTransactionType(type: String): Boolean {
        val normalized = type.trim()
        return normalized.equals(TYPE_DEBT_RECEIVED, ignoreCase = true) ||
            normalized.equals(TYPE_DEBT_REPAYMENT, ignoreCase = true) ||
            normalized.equals(TYPE_LOAN_GIVEN, ignoreCase = true) ||
            normalized.equals(TYPE_LOAN_RECEIVED, ignoreCase = true)
    }

    fun isOrdinaryIncomeOrExpense(type: String): Boolean {
        val normalized = type.trim()
        return normalized.equals(TYPE_INCOME, ignoreCase = true) ||
            normalized.equals(TYPE_EXPENSE, ignoreCase = true)
    }

    /**
     * Authoritative wallet movement sign for a transaction type:
     * +1L = credits wallet (increases balance)
     * -1L = debits wallet  (decreases balance)
     *  0L = handled separately (e.g., Transfer) or unrecognized
     */
    fun walletMovementSign(type: String): Long = when (type.trim().lowercase(Locale.ROOT)) {
        "income", "debt received", "loan received" -> 1L
        "expense", "debt repayment", "loan given" -> -1L
        else -> 0L
    }

    fun displaySign(type: String): String = when (walletMovementSign(type)) {
        1L -> "+"
        -1L -> "-"
        else -> ""
    }

    fun debtCreationType(debtType: String): String =
        if (debtType.trim().equals("Borrowed", ignoreCase = true)) TYPE_DEBT_RECEIVED else TYPE_LOAN_GIVEN

    fun debtRepaymentType(debtType: String): String =
        if (debtType.trim().equals("Borrowed", ignoreCase = true)) TYPE_DEBT_REPAYMENT else TYPE_LOAN_RECEIVED

    fun goalDepositMarker(opId: String): String = "[[$PREFIX_GOAL_DEP:${sanitizeMarkerId(opId)}]]"
    fun goalWithdrawMarker(opId: String): String = "[[$PREFIX_GOAL_WD:${sanitizeMarkerId(opId)}]]"
    fun debtCreateMarker(debtId: String): String = "[[$PREFIX_DEBT_NEW:${sanitizeMarkerId(debtId)}]]"
    fun debtRepayMarker(repaymentId: String): String = "[[$PREFIX_DEBT_REP:${sanitizeMarkerId(repaymentId)}]]"
    fun recurringOccurrenceKey(scheduleId: String, dueDateMillis: Long): String =
        "${sanitizeMarkerId(scheduleId)}:$dueDateMillis"
    fun recurringOccurrenceMarker(occurrenceKey: String): String =
        "[[$PREFIX_REC_OCC:${sanitizeMarkerId(occurrenceKey)}]]"

    private fun sanitizeMarkerId(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9_.:-]"), "_")

    fun stripInternalMarkers(memo: String): String =
        internalMarkerRegex.replace(memo, "").trim()

    fun attachMarker(userMemo: String, marker: String): String {
        val cleanMarker = marker.trim()
        val cleanMemo = stripInternalMarkers(userMemo)
        if (cleanMarker.isEmpty()) return cleanMemo
        if (userMemo.contains(cleanMarker)) return userMemo.trim()
        return if (cleanMemo.isEmpty()) cleanMarker else "$cleanMemo $cleanMarker"
    }

    fun hasMarker(memo: String, marker: String): Boolean =
        marker.isNotBlank() && memo.contains(marker)

    // =========================================================================
    // Real Wallet Resolution & Selection Validation
    // =========================================================================

    fun configuredWalletNames(context: Context): List<String> =
        WalletSplitHelper.realWalletNames(
            WalletBalanceHelper.loadWalletDefinitions(context, fallbackDefaults = false).map { it.name }
        )

    fun resolveRealWallet(context: Context, assignedWallet: String?): String? {
        val candidate = assignedWallet?.trim().orEmpty()
        if (candidate.isEmpty()) return null
        val real = configuredWalletNames(context)
        return real.firstOrNull { it.equals(candidate, ignoreCase = true) }
    }

    /**
     * Uses the assigned wallet automatically if it matches a real configured wallet;
     * otherwise prompts the user with a list of configured wallets. If no wallets exist,
     * shows a clear message and invokes [onCanceled]. Never silently uses a fake wallet.
     */
    fun promptWalletSelection(
        context: Context,
        root: ViewGroup?,
        activeOverlays: MutableList<View>?,
        assignedWallet: String?,
        title: String,
        onSelected: (String) -> Unit,
        onCanceled: () -> Unit = {}
    ) {
        val matched = resolveRealWallet(context, assignedWallet)
        if (matched != null) {
            onSelected(matched)
            return
        }
        val definitions = WalletBalanceHelper.loadWalletDefinitions(context, fallbackDefaults = false)
        val realWallets = WalletSplitHelper.realWalletNames(definitions.map { it.name })
        val hostActivity = unwrapActivity(context)
        val overlayRoot = root ?: hostActivity?.findViewById<ViewGroup>(android.R.id.content)
        if (realWallets.isEmpty()) {
            IconColorPickerHelper.showActionInfo(
                hostActivity ?: context,
                "👛",
                "No Wallet Available",
                "Please create a wallet in Accounts first before updating wallet balances and transactions."
            )
            onCanceled()
            return
        }
        val labels = realWallets.map { name ->
            val code = WalletBalanceHelper.walletCurrencyCode(context, name, definitions)
            "$name ($code)"
        }
        if (overlayRoot != null) {
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = hostActivity ?: context,
                root = overlayRoot,
                activeOverlays = activeOverlays,
                title = title,
                items = labels,
                selectedIndex = -1,
                onSelected = { which ->
                    if (which in realWallets.indices) onSelected(realWallets[which]) else onCanceled()
                },
                onCanceled = onCanceled
            )
            return
        }

        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        var resolved = false
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
        }
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            setPadding(dp(12), dp(12), dp(16), dp(12))
            addView(TextView(context).apply {
                text = "‹"
                textSize = 28f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener {
                    dialog.dismiss()
                    if (!resolved) onCanceled()
                }
            })
            addView(TextView(context).apply {
                text = title
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                setPadding(dp(6), 0, 0, 0)
            })
        }
        outer.addView(toolbar)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
        }
        labels.forEachIndexed { idx, label ->
            list.addView(TextView(context).apply {
                text = label
                textSize = 16f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                setPadding(dp(20), dp(16), dp(20), dp(16))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    resolved = true
                    dialog.dismiss()
                    onSelected(realWallets[idx])
                }
            })
        }
        outer.addView(ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            addView(list)
        })
        dialog.setContentView(outer)
        dialog.setOnCancelListener { if (!resolved) onCanceled() }
        dialog.show()
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.FILL)
            FullScreenHelper.applyToWindow(this, outer)
        }
    }

    private tailrec fun unwrapActivity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> unwrapActivity(context.baseContext)
        else -> null
    }

    // =========================================================================
    // Currency Conversion Preservation
    // =========================================================================

    data class ConvertedTxAmounts(
        val walletAmountMinor: Long,
        val currencyCode: String,
        val lkrAmountMinor: Long,
        val exchangeRateToLkrScaled: Long
    )

    fun convertAmountForWallet(
        context: Context,
        amountMinor: Long,
        sourceCurrencyCode: String,
        targetWalletName: String,
        existingTransactions: List<Transaction> = emptyList(),
        explicitRateToLkrScaled: Long = 0L
    ): ConvertedTxAmounts {
        require(amountMinor >= 0L) { "Amount cannot be negative." }
        val defs = WalletBalanceHelper.loadWalletDefinitions(context, fallbackDefaults = false)
        val targetCode = WalletBalanceHelper.walletCurrencyCode(context, targetWalletName, defs)
            .ifBlank { "LKR" }
            .uppercase(Locale.ROOT)
        val sourceCode = sourceCurrencyCode.trim()
            .ifBlank { targetCode }
            .uppercase(Locale.ROOT)

        val targetRate = when {
            targetCode == "LKR" -> HistoricalCurrencyConversion.RATE_SCALE
            sourceCode == targetCode && explicitRateToLkrScaled > 0L -> explicitRateToLkrScaled
            else -> WalletBalanceHelper.resolveRateToLkrScaled(context, targetCode, existingTransactions)
                .takeIf { it > 0L } ?: HistoricalCurrencyConversion.RATE_SCALE
        }
        val sourceRate = when {
            sourceCode == "LKR" -> HistoricalCurrencyConversion.RATE_SCALE
            explicitRateToLkrScaled > 0L -> explicitRateToLkrScaled
            else -> WalletBalanceHelper.resolveRateToLkrScaled(context, sourceCode, existingTransactions)
                .takeIf { it > 0L } ?: HistoricalCurrencyConversion.RATE_SCALE
        }

        val walletMinor = if (sourceCode == targetCode) {
            amountMinor
        } else {
            runCatching {
                HistoricalCurrencyConversion.convertMinorBetweenCurrencies(
                    sourceAmountMinor = amountMinor,
                    sourceCurrency = sourceCode,
                    sourceRateToLkrScaled = sourceRate,
                    targetCurrency = targetCode,
                    targetRateToLkrScaled = targetRate
                )
            }.getOrDefault(amountMinor)
        }

        val lkrMinor = if (targetCode == "LKR") {
            walletMinor
        } else {
            runCatching {
                HistoricalCurrencyConversion.convertMinorToLkr(walletMinor, targetCode, targetRate)
            }.getOrDefault(walletMinor)
        }

        return ConvertedTxAmounts(
            walletAmountMinor = walletMinor,
            currencyCode = targetCode,
            lkrAmountMinor = lkrMinor,
            exchangeRateToLkrScaled = targetRate
        )
    }

    // =========================================================================
    // Idempotent Room Persistence Helpers
    // =========================================================================

    /**
     * Inserts a new transaction only if no transaction with [marker] already exists.
     * When [updateIfExists] is true, updates the existing row in place instead.
     * Returns pair of (persistedTransaction, wasNewlyInserted).
     */
    suspend fun upsertIdempotentTransaction(
        dao: TransactionDao,
        marker: String,
        transaction: Transaction,
        updateIfExists: Boolean = false
    ): Pair<Transaction, Boolean> {
        val markedMemo = attachMarker(transaction.memo, marker)
        val existing = dao.getTransactionWithMemoMarker(marker)
        if (existing != null) {
            if (!updateIfExists) return existing to false
            val updated = transaction.copy(id = existing.id, memo = markedMemo)
            dao.updateTransaction(updated)
            return updated to false
        }
        val toInsert = transaction.copy(id = 0L, memo = markedMemo)
        val insertedId = dao.insertTransaction(toInsert)
        return toInsert.copy(id = insertedId) to true
    }

    suspend fun deleteTransactionByMarker(dao: TransactionDao, marker: String): Boolean {
        val existing = dao.getTransactionWithMemoMarker(marker) ?: return false
        dao.deleteTransactionById(existing.id)
        return true
    }

    suspend fun recordGoalDepositTransaction(
        context: Context,
        dao: TransactionDao,
        goalName: String,
        depositId: String,
        amountMinor: Long,
        goalCurrencyCode: String,
        walletName: String,
        note: String,
        timestampMillis: Long = System.currentTimeMillis(),
        updateIfExists: Boolean = false
    ): Pair<Transaction, Boolean> {
        val marker = goalDepositMarker(depositId)
        val converted = convertAmountForWallet(
            context = context,
            amountMinor = amountMinor,
            sourceCurrencyCode = goalCurrencyCode,
            targetWalletName = walletName
        )
        val tx = Transaction(
            amount = converted.walletAmountMinor,
            description = goalName.trim().ifBlank { "Savings Goal" },
            category = "Savings Goal",
            date = timestampMillis,
            type = TYPE_EXPENSE,
            count = 1L,
            unitMinor = converted.walletAmountMinor,
            wallet = walletName.trim(),
            memo = attachMarker(note.trim().ifBlank { "Goal deposit: $goalName" }, marker),
            recurring = false,
            itemsJson = "[]",
            walletSplitsJson = "",
            currencyCode = converted.currencyCode,
            lkrAmountMinor = converted.lkrAmountMinor,
            exchangeRateToLkrScaled = converted.exchangeRateToLkrScaled
        )
        return upsertIdempotentTransaction(dao, marker, tx, updateIfExists = updateIfExists)
    }

    suspend fun recordGoalWithdrawalTransaction(
        context: Context,
        dao: TransactionDao,
        goalName: String,
        withdrawalId: String,
        amountMinor: Long,
        goalCurrencyCode: String,
        walletName: String,
        note: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): Pair<Transaction, Boolean> {
        val marker = goalWithdrawMarker(withdrawalId)
        val converted = convertAmountForWallet(
            context = context,
            amountMinor = amountMinor,
            sourceCurrencyCode = goalCurrencyCode,
            targetWalletName = walletName
        )
        val tx = Transaction(
            amount = converted.walletAmountMinor,
            description = goalName.trim().ifBlank { "Savings Goal" },
            category = "Savings Goal",
            date = timestampMillis,
            type = TYPE_INCOME,
            count = 1L,
            unitMinor = converted.walletAmountMinor,
            wallet = walletName.trim(),
            memo = attachMarker(note.trim().ifBlank { "Goal withdrawal: $goalName" }, marker),
            recurring = false,
            itemsJson = "[]",
            walletSplitsJson = "",
            currencyCode = converted.currencyCode,
            lkrAmountMinor = converted.lkrAmountMinor,
            exchangeRateToLkrScaled = converted.exchangeRateToLkrScaled
        )
        return upsertIdempotentTransaction(dao, marker, tx, updateIfExists = false)
    }

    suspend fun recordDebtCreationTransaction(
        context: Context,
        dao: TransactionDao,
        debt: Debt,
        walletName: String,
        updateIfExists: Boolean = false
    ): Pair<Transaction, Boolean> {
        val marker = debtCreateMarker(debt.id)
        val txType = debtCreationType(debt.type)
        val sourceCurrency = debt.currencyCode.ifBlank { CurrencyManager.getSelectedCurrency(context).code }
        val converted = convertAmountForWallet(
            context = context,
            amountMinor = debt.initialMinor,
            sourceCurrencyCode = sourceCurrency,
            targetWalletName = walletName,
            explicitRateToLkrScaled = debt.exchangeRateToLkrScaled
        )
        val descPrefix = if (debt.type.equals("Borrowed", ignoreCase = true)) "Borrowed from" else "Lent to"
        val tx = Transaction(
            amount = converted.walletAmountMinor,
            description = "$descPrefix ${debt.personName}".trim(),
            category = "Debt",
            date = debt.timestampMillis,
            type = txType,
            count = 1L,
            unitMinor = converted.walletAmountMinor,
            wallet = walletName.trim(),
            memo = attachMarker(debt.notes.trim(), marker),
            recurring = false,
            itemsJson = "[]",
            walletSplitsJson = "",
            currencyCode = converted.currencyCode,
            lkrAmountMinor = converted.lkrAmountMinor,
            exchangeRateToLkrScaled = converted.exchangeRateToLkrScaled
        )
        return upsertIdempotentTransaction(dao, marker, tx, updateIfExists = updateIfExists)
    }

    suspend fun recordDebtRepaymentTransaction(
        context: Context,
        dao: TransactionDao,
        debt: Debt,
        repayment: DebtRepayment,
        walletName: String
    ): Pair<Transaction, Boolean> {
        val marker = debtRepayMarker(repayment.id)
        val txType = debtRepaymentType(debt.type)
        val sourceCurrency = repayment.currencyCode.ifBlank {
            debt.currencyCode.ifBlank { CurrencyManager.getSelectedCurrency(context).code }
        }
        val converted = convertAmountForWallet(
            context = context,
            amountMinor = repayment.amountMinor,
            sourceCurrencyCode = sourceCurrency,
            targetWalletName = walletName,
            explicitRateToLkrScaled = repayment.exchangeRateToLkrScaled.takeIf { it > 0L }
                ?: debt.exchangeRateToLkrScaled
        )
        val descPrefix = if (debt.type.equals("Borrowed", ignoreCase = true)) "Debt repaid to" else "Repayment from"
        val tx = Transaction(
            amount = converted.walletAmountMinor,
            description = "$descPrefix ${debt.personName}".trim(),
            category = "Debt",
            date = repayment.timestampMillis,
            type = txType,
            count = 1L,
            unitMinor = converted.walletAmountMinor,
            wallet = walletName.trim(),
            memo = attachMarker(repayment.note.trim(), marker),
            recurring = false,
            itemsJson = "[]",
            walletSplitsJson = "",
            currencyCode = converted.currencyCode,
            lkrAmountMinor = converted.lkrAmountMinor,
            exchangeRateToLkrScaled = converted.exchangeRateToLkrScaled
        )
        return upsertIdempotentTransaction(dao, marker, tx, updateIfExists = false)
    }

    suspend fun deleteDebtLinkedTransactions(dao: TransactionDao, debt: Debt) {
        deleteTransactionByMarker(dao, debt.linkedTxMarker.ifBlank { debtCreateMarker(debt.id) })
        for (rep in debt.repayments) {
            deleteTransactionByMarker(dao, rep.linkedTxMarker.ifBlank { debtRepayMarker(rep.id) })
        }
    }

    // =========================================================================
    // Recurring Schedule Idempotent Execution & Overdue Catch-Up
    // =========================================================================

    enum class RecurringExecStatus {
        CREATED,
        ALREADY_EXECUTED,
        MISSING_WALLET,
        INACTIVE_OR_ENDED
    }

    data class RecurringExecResult(
        val status: RecurringExecStatus,
        val transaction: Transaction? = null,
        val occurrenceKey: String = "",
        val nextDueDateMillis: Long = 0L,
        val scheduleEnded: Boolean = false
    )

    data class RecurringProcessResult(
        val createdCount: Int,
        val schedulesNeedingWallet: List<RecurringSchedule>
    )

    private fun isScheduleEnded(schedule: RecurringSchedule, candidateDueMillis: Long, nextExecutedCount: Int): Boolean {
        if (schedule.endType == RecurringSpec.END_UNTIL && schedule.untilMillis > 0L && candidateDueMillis > schedule.untilMillis) {
            return true
        }
        if (schedule.endType == RecurringSpec.END_FOR_TIMES && schedule.timesCount > 0 && nextExecutedCount >= schedule.timesCount) {
            return true
        }
        return false
    }

    /**
     * Executes a single occurrence of [schedule] against [walletName] idempotently.
     * Transaction is persisted to Room BEFORE the schedule's executedOccurrenceKeys and
     * nextDueDateMillis are updated.
     */
    suspend fun executeRecurringOccurrence(
        context: Context,
        dao: TransactionDao,
        recManager: RecurringTransactionManager,
        schedule: RecurringSchedule,
        walletOverride: String? = null,
        occurrenceDueMillis: Long = schedule.nextDueDateMillis,
        transactionDateMillis: Long = occurrenceDueMillis,
        ignoreActiveCheck: Boolean = false
    ): RecurringExecResult {
        if (!ignoreActiveCheck && !schedule.isActive) {
            return RecurringExecResult(RecurringExecStatus.INACTIVE_OR_ENDED)
        }
        if (schedule.endType == RecurringSpec.END_UNTIL && schedule.untilMillis > 0L && occurrenceDueMillis > schedule.untilMillis) {
            return RecurringExecResult(RecurringExecStatus.INACTIVE_OR_ENDED, scheduleEnded = true)
        }
        if (schedule.endType == RecurringSpec.END_FOR_TIMES && schedule.timesCount > 0 && schedule.executedCount >= schedule.timesCount) {
            return RecurringExecResult(RecurringExecStatus.INACTIVE_OR_ENDED, scheduleEnded = true)
        }

        val resolvedWallet = resolveRealWallet(context, walletOverride ?: schedule.wallet)
            ?: return RecurringExecResult(RecurringExecStatus.MISSING_WALLET)

        val occKey = recurringOccurrenceKey(schedule.id, occurrenceDueMillis)
        val marker = recurringOccurrenceMarker(occKey)

        // Check persistent occurrence log first
        if (schedule.hasExecutedOccurrence(occKey)) {
            val advancedDue = RecurringSchedulePreview.nextDate(schedule, occurrenceDueMillis)
            val ended = isScheduleEnded(schedule, advancedDue, schedule.executedCount)
            if (occurrenceDueMillis >= schedule.nextDueDateMillis) {
                recManager.markOccurrenceExecuted(schedule.id, occKey, advancedDue, deactivateIfEnded = ended)
            }
            return RecurringExecResult(
                status = RecurringExecStatus.ALREADY_EXECUTED,
                occurrenceKey = occKey,
                nextDueDateMillis = advancedDue,
                scheduleEnded = ended
            )
        }

        val sourceCurrency = schedule.currencyCode.ifBlank { CurrencyManager.getSelectedCurrency(context).code }
        val converted = convertAmountForWallet(
            context = context,
            amountMinor = schedule.totalMinor,
            sourceCurrencyCode = sourceCurrency,
            targetWalletName = resolvedWallet
        )
        val normalizedType = if (schedule.type.trim().equals("Income", ignoreCase = true)) {
            TYPE_INCOME
        } else {
            TYPE_EXPENSE
        }
        val tx = Transaction(
            amount = converted.walletAmountMinor,
            description = schedule.description.trim().ifBlank { schedule.category.ifBlank { "Recurring" } },
            category = schedule.category.trim().ifBlank { "General" },
            date = transactionDateMillis,
            type = normalizedType,
            count = schedule.count.coerceAtLeast(1L),
            unitMinor = if (converted.walletAmountMinor != schedule.totalMinor) converted.walletAmountMinor else schedule.unitMinor.coerceAtLeast(0L),
            wallet = resolvedWallet,
            memo = attachMarker(schedule.memo.trim().ifBlank { "Recurring transaction" }, marker),
            recurring = true,
            itemsJson = "[]",
            walletSplitsJson = "",
            currencyCode = converted.currencyCode,
            lkrAmountMinor = converted.lkrAmountMinor,
            exchangeRateToLkrScaled = converted.exchangeRateToLkrScaled
        )

        val (savedTx, inserted) = upsertIdempotentTransaction(dao, marker, tx, updateIfExists = false)
        val nextCount = if (inserted) schedule.executedCount + 1 else schedule.executedCount
        val nextDue = RecurringSchedulePreview.nextDate(schedule, occurrenceDueMillis)
        val ended = isScheduleEnded(schedule, nextDue, nextCount)
        recManager.markOccurrenceExecuted(
            scheduleId = schedule.id,
            occurrenceKey = occKey,
            nextDueDateMillis = nextDue,
            incrementExecutedCount = inserted,
            deactivateIfEnded = ended
        )
        return RecurringExecResult(
            status = if (inserted) RecurringExecStatus.CREATED else RecurringExecStatus.ALREADY_EXECUTED,
            transaction = savedTx,
            occurrenceKey = occKey,
            nextDueDateMillis = nextDue,
            scheduleEnded = ended
        )
    }

    /**
     * Safely processes all due and overdue recurring schedules with autoUpdateWallet == true.
     * Respects Daily/Weekly/Monthly/Yearly, intervals, end dates, occurrence limits, and paused state.
     * Never silently creates transactions onto a fake/missing wallet.
     */
    suspend fun processOverdueRecurringSchedules(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        dao: TransactionDao = AppDatabase.getInstance(context).transactionDao(),
        recManager: RecurringTransactionManager = RecurringTransactionManager.getInstance(context)
    ): RecurringProcessResult = withContext(Dispatchers.IO) {
        val snapshot = recManager.getAll()
        var createdCount = 0
        val missingWallet = mutableListOf<RecurringSchedule>()

        for (initialSchedule in snapshot) {
            if (!initialSchedule.isActive || !initialSchedule.autoUpdateWallet) continue
            if (initialSchedule.totalMinor <= 0L) continue
            if (initialSchedule.nextDueDateMillis > nowMillis) continue

            if (resolveRealWallet(context, initialSchedule.wallet) == null) {
                missingWallet.add(initialSchedule)
                continue
            }

            var current = recManager.getById(initialSchedule.id) ?: continue
            var safety = 0
            while (current.isActive &&
                current.autoUpdateWallet &&
                current.nextDueDateMillis <= nowMillis &&
                safety < MAX_OVERDUE_CATCHUP_PER_SCHEDULE
            ) {
                val due = current.nextDueDateMillis
                val result = executeRecurringOccurrence(
                    context = context,
                    dao = dao,
                    recManager = recManager,
                    schedule = current,
                    occurrenceDueMillis = due,
                    transactionDateMillis = due
                )
                if (result.status == RecurringExecStatus.CREATED) {
                    createdCount++
                }
                if (result.status == RecurringExecStatus.MISSING_WALLET) {
                    missingWallet.add(current)
                    break
                }
                if (result.status == RecurringExecStatus.INACTIVE_OR_ENDED || result.scheduleEnded) {
                    break
                }
                if (result.nextDueDateMillis <= due) {
                    // Guard against non-advancing custom dates
                    break
                }
                current = recManager.getById(initialSchedule.id) ?: break
                safety++
            }
        }
        RecurringProcessResult(createdCount = createdCount, schedulesNeedingWallet = missingWallet)
    }
}
