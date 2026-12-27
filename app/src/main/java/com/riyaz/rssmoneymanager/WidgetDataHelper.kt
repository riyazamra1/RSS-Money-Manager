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

        // Parse wallets (name, type, openingMinor, excluded, icon, payLaterEnabled)
        data class WalletDef(
            val name: String,
            val type: String,
            val openingMinor: Long,
            val excluded: Boolean = false,
            val icon: String = "",
            val payLaterEnabled: Boolean = false
        )
        val walletDefs = mutableListOf<WalletDef>()
        val rawWallets = listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
            .firstOrNull { candidate ->
                !candidate.isNullOrBlank() && runCatching { JSONArray(candidate).length() > 0 }.getOrDefault(false)
            }
        if (!rawWallets.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(rawWallets)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val wName = obj.optString("name").trim()
                    if (wName.isNotEmpty()) {
                        val payLater = obj.optBoolean("payLaterEnabled", false)
                        walletDefs.add(
                            WalletDef(
                                name = wName,
                                type = obj.optString("type", "Cash"),
                                openingMinor = if (payLater) 0L else obj.optLong("openingMinor", 0L),
                                excluded = obj.optBoolean("excluded", false),
                                icon = obj.optString("icon", "").trim(),
                                payLaterEnabled = payLater
                            )
                        )
                    }
                }
            }
        }
        if (walletDefs.isEmpty()) {
            walletDefs.addAll(
                listOf(
                    WalletDef("Cash", "Cash", 0L, false),
                    WalletDef("Bank card", "Bank", 0L, false),
                    WalletDef("Savings", "Savings", 0L, false),
                    WalletDef("Credit card", "Card", 0L, false)
                )
            )
        }

        val paidByNormal = payableManager.paidByNormalWallet()
        // Calculate exact individual wallet balances (supporting split-wallet transactions & Pay Later liabilities)
        val walletBalances = walletDefs.map { w ->
            if (w.payLaterEnabled) {
                val due = payableManager.totalOutstandingForWallet(w.name, eligibleTransactions)
                WalletLiveBalance(w.name, w.type, due, w.icon, payLaterEnabled = true)
            } else {
                var bal = w.openingMinor
                eligibleTransactions.forEach { tx ->
                    bal += WalletSplitHelper.signedDeltaForWallet(
                        type = tx.type,
                        targetWallet = w.name,
                        totalMinor = tx.amount,
                        walletField = tx.wallet,
                        walletSplitsJson = tx.walletSplitsJson
                    )
                }
                bal -= (paidByNormal[w.name.trim().lowercase(java.util.Locale.ROOT)] ?: 0L)
                WalletLiveBalance(w.name, w.type, bal, w.icon, payLaterEnabled = false)
            }
        }

        val totalIncome = eligibleTransactions.filter { it.type == "Income" }.sumOf { it.amount }
        val totalExpense = eligibleTransactions.filter { it.type == "Expense" }.sumOf { it.amount }
        // Net balance = non-excluded normal wallet cash balances minus non-excluded Payable liabilities
        val netBalance = walletBalances.filterIndexed { index, _ -> !walletDefs[index].excluded }
            .sumOf { w -> if (w.payLaterEnabled) -w.balanceMinor else w.balanceMinor }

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
                if (tx.type == "Income") monthIncome += tx.amount
                else if (tx.type == "Expense") {
                    monthExpense += tx.amount
                    val cat = tx.category.ifBlank { "Other" }
                    monthExpenseByCat[cat] = (monthExpenseByCat[cat] ?: 0L) + tx.amount
                }
            }
            if (sameDay) {
                if (tx.type == "Income") todayIncome += tx.amount
                else if (tx.type == "Expense") todayExpense += tx.amount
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
