package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalCsvImporterTest {

    @Test
    fun categoryColumnBecomesAppCategoryAndDescriptionColumnBecomesAppDescription() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Description,Category,Wallet
"12/14/2026, 8:14 PM",Expense,12.50,"Chocolate 🍫",Food,Cash"""
        )

        assertTrue(preview.message, preview.isValid)
        assertEquals(1, preview.transactions.size)
        val transaction = preview.transactions.single()
        assertEquals("Chocolate 🍫", transaction.description) // app Description
        assertEquals("", transaction.memo) // app Note stays empty when CSV Memo is absent
        assertEquals("Food", transaction.category) // app Category
    }

    @Test
    fun explicitMemoColumnTakesPrecedenceOverDescriptionColumn() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Description,Memo,Category,Wallet
"12/14/2026, 8:14 PM",Expense,12.50,"Shop title","Card payment note",Food,Cash"""
        )

        assertTrue(preview.message, preview.isValid)
        val transaction = preview.transactions.single()
        assertEquals("Shop title", transaction.description) // app Description
        assertEquals("Card payment note", transaction.memo) // CSV Memo -> app Note
    }


    @Test
    fun memoOnlyBackupMapsMemoToRmmDescriptionAndLeavesRmmMemoEmpty() {
        val preview = ExternalCsvImporter.parseCsvContent(
            \"\"\"Date,Type,Category,Amount,Currency,Memo,Wallet
"12/23/2026, 8:52 PM",Expense,"House Expenses",-425.00,LKR,"Eggs 🥚 and Coconut 🥥",Cash
"12/23/2026, 8:51 PM",Expense,Food,-193.00,LKR,,Cash\"\"\"
        )
        assertTrue(preview.message, preview.isValid)
        assertEquals(2, preview.transactions.size)
        val withMemo = preview.transactions[0]
        assertEquals("Eggs 🥚 and Coconut 🥥", withMemo.description)
        assertEquals("", withMemo.memo)
        assertEquals("House Expenses", withMemo.category)
        assertEquals("Cash", withMemo.wallet)
        assertEquals("Expense", withMemo.type)
        assertEquals(42_500L, withMemo.totalMinor)
        val withoutMemo = preview.transactions[1]
        assertEquals("Food", withoutMemo.description)
        assertEquals("", withoutMemo.memo)
    }

    @Test
    fun invalidDateRowsAreSkippedInsteadOfBeingAssignedToday() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Description,Category,Wallet
"12/14/2026, 8:14 PM",Expense,12.50,"Valid row",Food,Cash
not-a-date,Expense,8.00,"Invalid row",Food,Cash"""
        )

        assertTrue(preview.message, preview.isValid)
        assertEquals(1, preview.transactions.size)
        assertEquals(1, preview.skippedRows)
        assertEquals("Valid row", preview.transactions.single().description) // app Description
    }

    @Test
    fun transferSourceAndDestinationWalletsArePreserved() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Wallet,Category
"12/14/2026, 8:14 PM",Transfer,25.00,"Cash -> Savings",Transfer"""
        )

        assertTrue(preview.message, preview.isValid)
        val transaction = preview.transactions.single()
        assertEquals("Transfer", transaction.type)
        assertEquals("Cash", transaction.wallet)
        assertEquals("Savings", transaction.toWallet)
    }
}
