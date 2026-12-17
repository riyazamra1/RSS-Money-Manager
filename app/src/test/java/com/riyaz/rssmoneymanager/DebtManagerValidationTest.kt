package com.riyaz.rssmoneymanager

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DebtManagerValidationTest {
    private lateinit var context: Context
    private lateinit var manager: DebtManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
            .edit().clear().commit()
        manager = DebtManager(context)
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun rejectsInvalidDebtRecordsAndDuplicateIds() {
        assertThrows(IllegalArgumentException::class.java) {
            manager.addDebt(Debt(personName = " ", type = "Lent", initialMinor = 1000L, remainingMinor = 1000L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.addDebt(Debt(personName = "Sam", type = "Unknown", initialMinor = 1000L, remainingMinor = 1000L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.addDebt(Debt(personName = "Sam", type = "Lent", initialMinor = 0L, remainingMinor = 0L, isSettled = true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.addDebt(Debt(personName = "Sam", type = "Lent", initialMinor = 1000L, remainingMinor = 1200L))
        }

        val debt = Debt(id = "debt-1", personName = "Sam", type = "Lent", initialMinor = 1000L, remainingMinor = 1000L)
        manager.addDebt(debt)
        assertThrows(IllegalArgumentException::class.java) { manager.addDebt(debt) }
        assertEquals(1, manager.getAllDebts().size)
    }

    @Test
    fun repaymentsRejectZeroNegativeAndOverpaymentWithoutChangingBalance() {
        val debt = Debt(id = "debt-2", personName = "Sam", type = "Borrowed", initialMinor = 10000L, remainingMinor = 10000L)
        manager.addDebt(debt)

        assertFalse(manager.recordRepayment(debt.id, 0L))
        assertFalse(manager.recordRepayment(debt.id, -1L))
        assertFalse(manager.recordRepayment(debt.id, 10001L))
        assertFalse(manager.recordRepayment("missing", 100L))
        assertEquals(10000L, manager.getAllDebts().single().remainingMinor)
        assertFalse(manager.getAllDebts().single().isSettled)
    }

    @Test
    fun partialAndFinalRepaymentsSettleExactlyAndPersist() {
        val debt = Debt(id = "debt-3", personName = "Bank", type = "Borrowed", initialMinor = 12500L, remainingMinor = 12500L)
        manager.addDebt(debt)

        assertTrue(manager.recordRepayment(debt.id, 2500L))
        assertEquals(10000L, manager.getAllDebts().single().remainingMinor)
        assertFalse(manager.getAllDebts().single().isSettled)

        assertTrue(manager.recordRepayment(debt.id, 10000L))
        val settled = manager.getAllDebts().single()
        assertEquals(0L, settled.remainingMinor)
        assertTrue(settled.isSettled)
        assertFalse(manager.recordRepayment(debt.id, 1L))

        val reloaded = DebtManager(context).getAllDebts().single()
        assertEquals(12500L, reloaded.initialMinor)
        assertEquals(0L, reloaded.remainingMinor)
        assertTrue(reloaded.isSettled)
        assertEquals(0L, DebtManager(context).getTotalBorrowedMinor())
    }
    @Test
    fun repaymentsKeepDatedNotesAndSurviveReload() {
        val debt = Debt(id = "debt-history", personName = "Sam", type = "Lent", initialMinor = 10000L, remainingMinor = 10000L)
        manager.addDebt(debt)
        assertTrue(manager.recordRepayment(debt.id, 2500L, "First payment"))
        assertTrue(manager.recordRepayment(debt.id, 1500L, "Cash received"))
        val saved = manager.getAllDebts().single()
        assertEquals(6000L, saved.remainingMinor)
        assertEquals(2, saved.repayments.size)
        assertEquals(4000L, saved.repayments.sumOf { it.amountMinor })
        val history = DebtManager(context).getRepaymentHistory(debt.id)
        assertEquals(2, history.size)
        assertEquals("Cash received", history.first().note)
        assertEquals(1500L, history.first().amountMinor)
    }

    @Test
    fun editingDebtCannotRewriteRecordedRepaymentTotal() {
        val debt = Debt(id = "debt-edit-history", personName = "Sam", type = "Borrowed", initialMinor = 10000L, remainingMinor = 10000L)
        manager.addDebt(debt)
        assertTrue(manager.recordRepayment(debt.id, 3000L))
        val edited = manager.getAllDebts().single().copy(initialMinor = 12000L, remainingMinor = 8000L)
        assertThrows(IllegalArgumentException::class.java) { manager.updateDebt(edited) }
        assertEquals(7000L, manager.getAllDebts().single().remainingMinor)
        assertEquals(1, manager.getAllDebts().single().repayments.size)
    }

    @Test
    fun debtEditsPreserveHistoryWhenPaidTotalStillMatches() {
        val debt = Debt(id = "debt-edit-preserve", personName = "Sam", type = "Lent", initialMinor = 10000L, remainingMinor = 10000L)
        manager.addDebt(debt)
        assertTrue(manager.recordRepayment(debt.id, 3000L, "Part payment"))
        val edited = manager.getAllDebts().single().copy(personName = "Samuel", initialMinor = 12000L, remainingMinor = 9000L)
        manager.updateDebt(edited)
        val updated = manager.getAllDebts().single()
        assertEquals("Samuel", updated.personName)
        assertEquals(1, updated.repayments.size)
        assertEquals(3000L, updated.repayments.single().amountMinor)
    }

    @Test
    fun loadsLegacyDebtRecordsWithoutRepaymentArray() {
        context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
            .edit()
            .putString("debts_list", """[{"id":"legacy-debt","personName":"Old record","type":"Lent","initialMinor":5000,"remainingMinor":3000,"isSettled":false}]""")
            .commit()
        val legacy = DebtManager(context).getAllDebts().single()
        assertEquals("legacy-debt", legacy.id)
        assertEquals(3000L, legacy.remainingMinor)
        assertTrue(legacy.repayments.isEmpty())
    }

    @Test
    fun debtSummaryUsesOverflowCheckedAddition() {
        manager.addDebt(Debt(id = "large-1", personName = "A", type = "Lent", initialMinor = Long.MAX_VALUE, remainingMinor = Long.MAX_VALUE))
        manager.addDebt(Debt(id = "large-2", personName = "B", type = "Lent", initialMinor = 1L, remainingMinor = 1L))
        assertThrows(ArithmeticException::class.java) { manager.getTotalLentMinor() }
    }

}
