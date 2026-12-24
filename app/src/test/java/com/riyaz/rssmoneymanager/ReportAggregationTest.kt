package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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
                    walletSplitsJson = """[{"wallet":"Cash","amountMinor":4000},{"wallet":"Bank","amountMinor":6000}]"""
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

    @Test
    fun mixedCurrencyReportsUseSavedLkrSnapshotsInsteadOfAddingNativeAmounts() {
        fun at(day: Int): Long =
            java.util.Calendar.getInstance(utc, Locale.US).apply {
                clear()
                set(2026, 0, day, 12, 0, 0)
            }.timeInMillis

        val rows = listOf(
            ReportTransaction(
                type = "Expense", amountMinor = 1_000L, timestampMillis = at(1),
                category = "Food", wallet = "Cash", lkrAmountMinor = 30_000L, currencyCode = "USD"
            ),
            ReportTransaction(
                type = "Expense", amountMinor = 2_000L, timestampMillis = at(1),
                category = "Food", wallet = "Bank", lkrAmountMinor = 60_000L, currencyCode = "EUR"
            ),
            ReportTransaction(
                type = "Income", amountMinor = 5_000L, timestampMillis = at(2),
                category = "Salary", wallet = "Bank", lkrAmountMinor = 150_000L, currencyCode = "LKR"
            )
        )

        val expense = ReportAggregation.dailyTrendLkr(
            rows, transactionType = "Expense", timeZone = utc, locale = Locale.US
        )
        assertEquals(90_000L, expense.totalMinor)
        assertEquals(90_000L, expense.points.single().second)

        val categories = ReportAggregation.byCategory(rows, transactionType = "Expense", useLkr = true)
        assertEquals("Food", categories.single().label)
        assertEquals(90_000L, categories.single().amountMinor)
        assertEquals(2, categories.single().transactionCount)

        val nativeCategories = ReportAggregation.byCategory(rows, transactionType = "Expense")
        assertEquals(3_000L, nativeCategories.single().amountMinor)
    }

    @Test
    fun lkrWalletBreakdownAllocatesSavedEquivalentAcrossExplicitSplits() {
        val rows = listOf(
            ReportTransaction(
                type = "Expense", amountMinor = 10_000L, timestampMillis = 1L,
                category = "Rent", wallet = "Cash + Bank",
                walletSplitsJson = """[{"wallet":"Cash","amountMinor":4000},{"wallet":"Bank","amountMinor":6000}]""",
                lkrAmountMinor = 300_000L, currencyCode = "USD"
            )
        )

        val result = ReportAggregation.byWalletLkr(rows, listOf("Cash", "Bank"))
        assertEquals(listOf("Bank", "Cash"), result.map { it.label })
        assertEquals(listOf(180_000L, 120_000L), result.map { it.amountMinor })
        assertEquals(300_000L, result.sumOf { it.amountMinor })
    }
}
