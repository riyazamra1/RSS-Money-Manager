package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class ReportAggregationTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun dailyTrendKeepsDistinctMonthsChronologicalAndUsesAllActiveDaysForAverage() {
        fun at(year: Int, month: Int, day: Int): Long =
            java.util.Calendar.getInstance(utc, Locale.US).apply {
                clear()
                set(year, month, day, 12, 0, 0)
            }.timeInMillis

        val result = ReportAggregation.dailyTrend(
            transactions = listOf(
                ReportTransaction("Expense", 100L, at(2026, 0, 1), "Food", "Cash"),
                ReportTransaction("Expense", 200L, at(2026, 1, 1), "Food", "Cash"),
                ReportTransaction("Expense", 300L, at(2026, 1, 2), "Travel", "Bank"),
                ReportTransaction("Expense", 400L, at(2026, 1, 3), "Travel", "Bank")
            ),
            maxPoints = 2,
            timeZone = utc,
            locale = Locale.US
        )

        assertEquals(1000L, result.totalMinor)
        assertEquals(250L, result.averageDailyMinor)
        assertEquals(4, result.activeDays)
        assertEquals(listOf("2 Feb", "3 Feb"), result.points.map { it.first })
        assertEquals(listOf(300L, 400L), result.points.map { it.second })
    }

    @Test
    fun dailyTrendReturnsEmptyZeroSummaryAndRejectsInvalidPointLimit() {
        val empty = ReportAggregation.dailyTrend(emptyList(), timeZone = utc, locale = Locale.US)
        assertTrue(empty.points.isEmpty())
        assertEquals(0L, empty.totalMinor)
        assertEquals(0L, empty.averageDailyMinor)
        assertEquals(0, empty.activeDays)

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ReportAggregation.dailyTrend(emptyList(), maxPoints = 0, timeZone = utc)
        }
    }

    @Test
    fun walletBreakdownAllocatesSplitAmountsAndExcludesTransfers() {
        val result = ReportAggregation.byWallet(
            transactions = listOf(
                ReportTransaction(
                    type = "Expense",
                    amountMinor = 10000L,
                    timestampMillis = 1L,
                    category = "Rent",
                    wallet = "Cash + Bank",
                    walletSplitsJson = WalletSplitHelper.encodeSplits(
                        listOf(WalletSplit("Cash", 4000L), WalletSplit("Bank", 6000L))
                    )
                ),
                ReportTransaction("Expense", 2500L, 2L, "Food", "Cash"),
                ReportTransaction("Income", 50000L, 3L, "Salary", "Bank"),
                ReportTransaction("Transfer", 9000L, 4L, "Transfer", "Bank → Cash")
            ),
            walletNames = listOf("Cash", "Bank", "Unused")
        )

        assertEquals(listOf("Bank", "Cash"), result.map { it.label })
        assertEquals(listOf(56000L, 6500L), result.map { it.amountMinor })
        assertEquals(listOf(2, 2), result.map { it.transactionCount })
    }
}
