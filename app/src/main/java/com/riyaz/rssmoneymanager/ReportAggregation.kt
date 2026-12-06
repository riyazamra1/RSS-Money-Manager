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
    val walletSplitsJson: String = ""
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
 */
object ReportAggregation {
    fun dailyTrend(
        transactions: List<ReportTransaction>,
        maxPoints: Int = 10,
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): DailyTrendSummary {
        require(maxPoints > 0) { "Maximum chart points must be positive." }
        val dayBuckets = linkedMapOf<Long, Long>()
        transactions.forEach { tx ->
            if (tx.amountMinor <= 0L) return@forEach
            val calendar = Calendar.getInstance(timeZone, locale).apply {
                timeInMillis = tx.timestampMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dayStart = calendar.timeInMillis
            dayBuckets[dayStart] = Math.addExact(dayBuckets[dayStart] ?: 0L, tx.amountMinor)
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
    ): List<ReportBreakdown> {
        val names = (walletNames + transactions.flatMap {
            WalletSplitHelper.parseExplicitSplits(it.walletSplitsJson).map(WalletSplit::wallet)
        }).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase(Locale.ROOT) }

        return names.mapNotNull { wallet ->
            var total = 0L
            var count = 0
            transactions.forEach { tx ->
                if (tx.type == "Transfer") return@forEach
                val share = WalletSplitHelper.amountShareForWallet(
                    type = tx.type,
                    targetWallet = wallet,
                    totalMinor = tx.amountMinor,
                    walletField = tx.wallet,
                    walletSplitsJson = tx.walletSplitsJson
                )
                if (share > 0L) {
                    total = Math.addExact(total, share)
                    count++
                }
            }
            if (total > 0L) ReportBreakdown(wallet, total, count) else null
        }.sortedByDescending { it.amountMinor }
    }
}
