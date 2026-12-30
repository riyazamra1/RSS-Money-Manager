package com.riyaz.rssmoneymanager

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ReportTransaction(
    val type: String,
    val amountMinor: Long,
    val timestampMillis: Long,
    val category: String,
    val wallet: String,
    val walletSplitsJson: String = "",
    /** Immutable LKR equivalent captured when the transaction was saved. */
    val lkrAmountMinor: Long = amountMinor,
    /** Original wallet currency; report totals must not add unlike currencies. */
    val currencyCode: String = "LKR"
)

data class DailyTrendSummary(
    val points: List<Pair<String, Long>>,
    val totalMinor: Long,
    val averageDailyMinor: Long,
    val activeDays: Int
)

data class ReportBreakdown(
    val label: String,
    val amountMinor: Long,
    val transactionCount: Int
)

/**
 * Shared report aggregation rules. Uses local calendar days, minor currency units,
 * and explicit wallet splits so report totals reconcile with the ledger.
 *
 * Native amounts remain available for per-wallet views. Cross-wallet/global reports
 * must use the immutable LKR snapshot rather than adding amounts from unlike currencies.
 */
object ReportAggregation {
    fun dailyTrend(
        transactions: List<ReportTransaction>,
        maxPoints: Int = 10,
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): DailyTrendSummary = dailyTrendAmounts(
        transactions.map { it.amountMinor }, transactions, maxPoints, timeZone, locale
    )

    /** Daily trend in LKR using each transaction's saved historical conversion. */
    fun dailyTrendLkr(
        transactions: List<ReportTransaction>,
        transactionType: String? = null,
        maxPoints: Int = 10,
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): DailyTrendSummary {
        val selected = if (transactionType.isNullOrBlank()) transactions else
            transactions.filter { it.type.equals(transactionType, ignoreCase = true) }
        return dailyTrendAmounts(
            selected.map { it.lkrAmountMinor }, selected, maxPoints, timeZone, locale
        )
    }

    private fun dailyTrendAmounts(
        amounts: List<Long>,
        transactions: List<ReportTransaction>,
        maxPoints: Int,
        timeZone: TimeZone,
        locale: Locale
    ): DailyTrendSummary {
        require(maxPoints > 0) { "Maximum chart points must be positive." }
        val dayBuckets = linkedMapOf<Long, Long>()
        transactions.forEachIndexed { index, tx ->
            val amount = amounts[index]
            if (amount <= 0L) return@forEachIndexed
            val calendar = Calendar.getInstance(timeZone, locale).apply {
                timeInMillis = tx.timestampMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dayStart = calendar.timeInMillis
            dayBuckets[dayStart] = Math.addExact(dayBuckets[dayStart] ?: 0L, amount)
        }
        val ordered = dayBuckets.toSortedMap()
        val labelFormat = SimpleDateFormat("d MMM", locale).apply { this.timeZone = timeZone }
        val points = ordered.entries
            .toList()
            .takeLast(maxPoints)
            .map { (dayStart, amount) -> labelFormat.format(Date(dayStart)) to amount }
        val total = ordered.values.fold(0L, Math::addExact)
        val activeDays = ordered.size
        return DailyTrendSummary(
            points = points,
            totalMinor = total,
            averageDailyMinor = if (activeDays == 0) 0L else total / activeDays,
            activeDays = activeDays
        )
    }

    fun byWallet(
        transactions: List<ReportTransaction>,
        walletNames: List<String>
    ): List<ReportBreakdown> = byWalletAmounts(transactions, walletNames, useLkr = false)

    /** Wallet allocation report in LKR; split shares are converted proportionally from the saved total. */
    fun byWalletLkr(
        transactions: List<ReportTransaction>,
        walletNames: List<String>
    ): List<ReportBreakdown> = byWalletAmounts(transactions, walletNames, useLkr = true)

    private fun byWalletAmounts(
        transactions: List<ReportTransaction>,
        walletNames: List<String>,
        useLkr: Boolean
    ): List<ReportBreakdown> {
        val names = (walletNames + transactions.flatMap {
            WalletSplitHelper.parseExplicitSplits(it.walletSplitsJson).map(WalletSplit::wallet)
        }).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase(Locale.ROOT) }

        return names.mapNotNull { wallet ->
            var total = 0L
            var count = 0
            transactions.forEach { tx ->
                if (!WalletIntegrationHelper.isOrdinaryIncomeOrExpense(tx.type)) return@forEach
                val nativeShare = WalletSplitHelper.amountShareForWallet(
                    type = tx.type,
                    targetWallet = wallet,
                    totalMinor = tx.amountMinor,
                    walletField = tx.wallet,
                    walletSplitsJson = tx.walletSplitsJson
                )
                if (nativeShare > 0L) {
                    val share = if (useLkr) {
                        // Allocate the immutable LKR snapshot using the same wallet share ratio.
                        if (tx.amountMinor <= 0L) 0L else
                            java.math.BigDecimal.valueOf(tx.lkrAmountMinor)
                                .multiply(java.math.BigDecimal.valueOf(nativeShare))
                                .divide(java.math.BigDecimal.valueOf(tx.amountMinor), 0, java.math.RoundingMode.HALF_UP)
                                .longValueExact()
                    } else nativeShare
                    if (share > 0L) {
                        total = Math.addExact(total, share)
                        count++
                    }
                }
            }
            if (total > 0L) ReportBreakdown(wallet, total, count) else null
        }.sortedByDescending { it.amountMinor }
    }

    fun byCategory(
        transactions: List<ReportTransaction>,
        transactionType: String? = null,
        useLkr: Boolean = false
    ): List<ReportBreakdown> {
        val selected = transactions.filter { tx ->
            WalletIntegrationHelper.isOrdinaryIncomeOrExpense(tx.type) &&
                (transactionType.isNullOrBlank() || tx.type.equals(transactionType, ignoreCase = true)) &&
                tx.category.isNotBlank()
        }
        return selected.groupBy { it.category.trim() }.map { (category, rows) ->
            val total = rows.fold(0L) { acc, tx ->
                Math.addExact(acc, if (useLkr) tx.lkrAmountMinor else tx.amountMinor)
            }
            ReportBreakdown(category, total, rows.size)
        }.filter { it.amountMinor > 0L }.sortedByDescending { it.amountMinor }
    }
}
