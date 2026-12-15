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
