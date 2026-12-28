package com.riyaz.rssmoneymanager

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.Calendar

/**
 * Computes real, live financial totals directly from Room + Wallets SharedPreferences
 * so Home Screen Widgets ALWAYS display real balances and never stale 0 balances.
 */
object WidgetDataHelper {
    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class WalletLiveBalance(
        val name: String,
        val type: String,
        val balanceMinor: Long,
        val icon: String = "",
        val payLaterEnabled: Boolean = false
    )

    data class WidgetSnapshot(
        val netBalanceMinor: Long,
        val totalIncomeMinor: Long,
        val totalExpenseMinor: Long,
        val todayExpenseMinor: Long,
        val todayIncomeMinor: Long,
        val monthIncomeMinor: Long,
        val monthExpenseMinor: Long,
        val monthNetMinor: Long,
        val topCategoryName: String?,
        val topCategoryMinor: Long,
        val wallets: List<WalletLiveBalance>
    )

    /**
     * Synchronously computes live stats from Room DB + Wallets prefs. Must be called off Main thread.
     */
    suspend fun computeLiveSnapshot(context: Context): WidgetSnapshot {
        val appContext = context.applicationContext
        CategoryIconHelper.init(appContext)
        val payableManager = PayableManager.getInstance(appContext).also { it.reloadFromPrefs() }

        val prefs = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val transactions = runCatching {
            AppDatabase.getInstance(appContext).transactionDao().getAllTransactionsSnapshot()
        }.getOrDefault(emptyList())

        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        val nowMs = System.currentTimeMillis()
        val eligibleTransactions = if (ignoreFuture) transactions.filter { it.date <= nowMs } else transactions

        val walletDefs = WalletBalanceHelper.loadWalletDefinitions(appContext, fallbackDefaults = true)
        val balanceSnapshot = WalletBalanceHelper.computeWalletBalancesSnapshot(
            context = appContext,
            transactions = eligibleTransactions,
            definitions = walletDefs,
            ignoreFuture = false,
            nowMs = nowMs
        )
        val walletBalances = walletDefs.map { w ->
            val bal = balanceSnapshot.balanceFor(w.name) ?: if (w.payLaterEnabled) 0L else w.openingMinor
            WalletLiveBalance(w.name, w.type, bal, w.icon, payLaterEnabled = w.payLaterEnabled)
        }

        val includedLower = walletDefs.asSequence()
            .filter { !it.excluded }
            .map { it.name.trim().lowercase(java.util.Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()

        var totalIncome = 0L
        var totalExpense = 0L
        for (tx in eligibleTransactions) {
            if (tx.type != "Income" && tx.type != "Expense") continue
            val txLkr = if (tx.currencyCode.equals("LKR", true)) tx.lkrAmountMinor else {
                runCatching {
                    HistoricalCurrencyConversion.convertMinorToLkr(tx.amount, tx.currencyCode, tx.exchangeRateToLkrScaled)
                }.getOrDefault(tx.lkrAmountMinor)
            }
            val eligibleAmt = if (includedLower.isEmpty()) txLkr else {
                val splits = WalletSplitHelper.parseSplits(tx.walletSplitsJson, tx.wallet, tx.amount)
                if (splits.isEmpty()) txLkr else {
                    val matchedMinor = splits.filter { it.wallet.trim().lowercase(java.util.Locale.ROOT) in includedLower }.sumOf { it.amountMinor }
                    if (matchedMinor <= 0L) 0L
                    else if (matchedMinor == tx.amount) txLkr
                    else runCatching {
                        HistoricalCurrencyConversion.convertMinorToLkr(matchedMinor, tx.currencyCode, tx.exchangeRateToLkrScaled)
                    }.getOrDefault(matchedMinor)
                }
            }
            if (tx.type == "Income") totalIncome += eligibleAmt
            else totalExpense += eligibleAmt
        }

        val selectedCode = CurrencyManager.getSelectedCurrency(appContext).code
        val distinctIncludedCurrencies = walletDefs.asSequence()
            .filter { !it.excluded }
            .map { it.currencyCode.ifBlank { selectedCode }.uppercase(java.util.Locale.ROOT) }
            .toSet()
        val hasMixedCurrencies = distinctIncludedCurrencies.size > 1 ||
            (distinctIncludedCurrencies.size == 1 && !distinctIncludedCurrencies.first().equals("LKR", true) &&
                WalletBalanceHelper.resolveRateToLkrScaled(appContext, distinctIncludedCurrencies.first(), eligibleTransactions) > 0L)

        // Net balance = non-excluded normal wallet balances minus non-excluded Payable liabilities
        val netBalance = walletDefs.indices
            .filter { !walletDefs[it].excluded }
            .sumOf { idx ->
                val wDef = walletDefs[idx]
                val bal = walletBalances[idx].balanceMinor
                val signed = if (wDef.payLaterEnabled) -bal else bal
                if (hasMixedCurrencies) {
                    val code = wDef.currencyCode.ifBlank { selectedCode }
                    WalletBalanceHelper.convertSignedMinorToLkr(appContext, signed, code, eligibleTransactions)
                } else {
                    signed
                }
            }

        val now = Calendar.getInstance()
        val nowYear = now.get(Calendar.YEAR)
        val nowMonth = now.get(Calendar.MONTH)
        val nowDay = now.get(Calendar.DAY_OF_YEAR)

        var todayExpense = 0L
        var todayIncome = 0L
        var monthIncome = 0L
        var monthExpense = 0L
        val monthExpenseByCat = mutableMapOf<String, Long>()

        val txCal = Calendar.getInstance()
        transactions.forEach { tx ->
            txCal.timeInMillis = tx.date
            val sameYear = txCal.get(Calendar.YEAR) == nowYear
            val sameMonth = sameYear && txCal.get(Calendar.MONTH) == nowMonth
            val sameDay = sameYear && txCal.get(Calendar.DAY_OF_YEAR) == nowDay

            if (sameMonth) {
                if (tx.type == "Income") monthIncome += tx.lkrAmountMinor
                else if (tx.type == "Expense") {
                    monthExpense += tx.lkrAmountMinor
                    val cat = tx.category.ifBlank { "Other" }
                    monthExpenseByCat[cat] = (monthExpenseByCat[cat] ?: 0L) + tx.lkrAmountMinor
                }
            }
            if (sameDay) {
                if (tx.type == "Income") todayIncome += tx.lkrAmountMinor
                else if (tx.type == "Expense") todayExpense += tx.lkrAmountMinor
            }
        }

        val topCat = monthExpenseByCat.maxByOrNull { it.value }

        // Keep SharedPreferences in sync for instant fallback reads
        prefs.edit()
            .putLong("balanceMinor", netBalance)
            .putLong("incomeMinor", totalIncome)
            .putLong("expenseMinor", totalExpense)
            .apply()

        return WidgetSnapshot(
            netBalanceMinor = netBalance,
            totalIncomeMinor = totalIncome,
            totalExpenseMinor = totalExpense,
            todayExpenseMinor = todayExpense,
            todayIncomeMinor = todayIncome,
            monthIncomeMinor = monthIncome,
            monthExpenseMinor = monthExpense,
            monthNetMinor = monthIncome - monthExpense,
            topCategoryName = topCat?.key,
            topCategoryMinor = topCat?.value ?: 0L,
            wallets = walletBalances
        )
    }

    /**
     * Recomputes real totals from Room on a background thread and updates all 4 Home Screen Widgets.
     */
    fun refreshAllWidgetsAsync(context: Context) {
        val appContext = context.applicationContext
        widgetScope.launch {
            runCatching {
                val snapshot = computeLiveSnapshot(appContext)
                RssMoneyWidgetProvider.updateWithSnapshot(appContext, snapshot)
                QuickAddWidgetProvider.updateWithSnapshot(appContext, snapshot)
                MonthlySummaryWidgetProvider.updateWithSnapshot(appContext, snapshot)
                WalletsWidgetProvider.updateWithSnapshot(appContext, snapshot)
                BudgetSummaryWidgetProvider.updateWithSnapshot(appContext, snapshot)
            }
        }
    }
}
