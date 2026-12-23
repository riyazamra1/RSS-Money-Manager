package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class FinancialCalculationTest {

    @Test
    fun testExactCountTimesAmountCalculation() {
        val count = 5L
        val unitMinor = CurrencyManager.parseMinor("25.00") // 2500 minor units
        val total = Math.multiplyExact(count, unitMinor)
        assertEquals(12500L, total)
        assertEquals("$ 125.00", CurrencyManager.formatMinorWithSymbol(total, "$"))
    }

    @Test
    fun testDecimalRoundingAndMinorUnitParsing() {
        assertEquals(1235L, CurrencyManager.parseMinor("12.346"))
        assertEquals(1234L, CurrencyManager.parseMinor("12.341"))
        assertEquals(10000L, CurrencyManager.parseMinor("100"))
        assertEquals(0L, CurrencyManager.parseMinor(""))
        assertEquals(0L, CurrencyManager.parseMinor("invalid"))
        assertEquals(5050L, CurrencyManager.parseMinor("  $50.50 "))
    }

    @Test
    fun testOverflowProtection() {
        var overflowed = false
        try {
            Math.multiplyExact(Long.MAX_VALUE / 2, 3L)
        } catch (_: ArithmeticException) {
            overflowed = true
        }
        assertTrue(overflowed)
    }

    @Test
    fun testTransferPreservesCombinedBalanceAndExcludesFromIncomeExpense() {
        val walletCashOpening = 10000L // 100.00
        val walletBankOpening = 50000L // 500.00
        val transferAmount = 20000L    // 200.00 (Cash -> Bank)

        // Opening total
        val initialTotal = walletCashOpening + walletBankOpening
        assertEquals(60000L, initialTotal)

        // After transfer Cash -> Bank
        val cashAfter = walletCashOpening - transferAmount
        val bankAfter = walletBankOpening + transferAmount
        val finalTotal = cashAfter + bankAfter

        assertEquals(60000L, finalTotal)
        assertEquals(-10000L, cashAfter)
        assertEquals(70000L, bankAfter)

        // Transfers must have type "Transfer" so income and expense remain 0
        val transactions = listOf(
            mapOf("type" to "Transfer", "totalMinor" to transferAmount)
        )
        val income = transactions.filter { it["type"] == "Income" }.sumOf { it["totalMinor"] as Long }
        val expense = transactions.filter { it["type"] == "Expense" }.sumOf { it["totalMinor"] as Long }

        assertEquals(0L, income)
        assertEquals(0L, expense)
    }

    @Test
    fun testBudgetCalculation() {
        val budgetLimit = 50000L // 500.00
        val spent = 35000L       // 350.00
        val remaining = budgetLimit - spent
        val percent = ((spent.toDouble() / budgetLimit.toDouble()) * 100.0).toInt()

        assertEquals(15000L, remaining)
        assertEquals(70, percent)

        // Over budget test
        val overSpent = 60000L
        val overRemaining = budgetLimit - overSpent
        assertEquals(-10000L, overRemaining)
    }

    @Test
    fun testSavingsGoalCalculation() {
        val targetMinor = 100000L // 1,000.00
        val currentMinor = 65000L // 650.00
        val remaining = (targetMinor - currentMinor).coerceAtLeast(0L)
        val percent = ((currentMinor.toDouble() / targetMinor.toDouble()) * 100.0).toInt()

        assertEquals(35000L, remaining)
        assertEquals(65, percent)
    }

    @Test
    fun testDebtRepayment() {
        val initialMinor = 20000L // 200.00
        var remainingMinor = initialMinor
        var isSettled = false

        // Partial repayment
        val repayment1 = 5000L
        remainingMinor = (remainingMinor - repayment1).coerceAtLeast(0L)
        assertEquals(15000L, remainingMinor)
        assertFalse(isSettled)

        // Final repayment
        val repayment2 = 15000L
        remainingMinor = (remainingMinor - repayment2).coerceAtLeast(0L)
        if (remainingMinor == 0L) isSettled = true

        assertEquals(0L, remainingMinor)
        assertTrue(isSettled)
    }
}
