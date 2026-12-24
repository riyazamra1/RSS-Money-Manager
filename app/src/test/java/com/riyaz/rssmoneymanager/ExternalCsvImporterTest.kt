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
            """Date,Type,Category,Amount,Currency,Memo,Wallet
"12/23/2026, 8:52 PM",Expense,"House Expenses",-425.00,LKR,"Eggs 🥚 and Coconut 🥥",Cash
"12/23/2026, 8:51 PM",Expense,Food,-193.00,LKR,,Cash"""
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
        assertEquals("", withoutMemo.description)
        assertEquals("", withoutMemo.memo)
    }

    @Test
    fun invalidDateRowsBlockRestoreInsteadOfSilentlyImportingPartialBackup() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Description,Category,Wallet
"12/14/2026, 8:14 PM",Expense,12.50,"Valid row",Food,Cash
not-a-date,Expense,8.00,"Invalid row",Food,Cash"""
        )

        assertTrue(preview.message.contains("Nothing was restored"))
        assertEquals(false, preview.isValid)
        assertEquals(1, preview.transactions.size)
        assertEquals(1, preview.skippedRows)
    }

    @Test
    fun rssMoneyManagerExportCsvFormatPreservesDateDescriptionAndAmounts() {
        val preview = ExternalCsvImporter.parseCsvContent(
            "\uFEFFDate,Type,Description,Category,Wallet,Count,Amount,Currency,Memo\r\n" +
                "2026-12-23 20:53,Expense,Groceries,Food,Cash,1,15.00,LKR,\r\n" +
                "2024-08-25 11:53,Income,Salary,Work,Bank,1,25000.00,LKR,"
        )

        assertTrue(preview.message, preview.isValid)
        assertEquals(2, preview.transactions.size)
        val first = preview.transactions[0]
        assertEquals("Groceries", first.description)
        assertEquals("Food", first.category)
        assertEquals("Cash", first.wallet)
        assertEquals(1L, first.count)
        assertEquals(1500L, first.totalMinor)
        assertEquals("", first.memo)
        assertTrue(first.timestampMillis > preview.transactions[1].timestampMillis)
        assertEquals(2, preview.transactions.size)
        assertEquals(0, preview.skippedRows)
    }

    @Test
    fun quotedCommasQuotesAndMultilineMemoArePreservedWithoutColumnShift() {
        val csv = listOf(
            "Date,Type,Amount,Description,Category,Wallet,Memo,Currency",
            "\"12/23/2026, 8:52 PM\",Expense,425.00,\"Shop, \"\"Main\"\"\",\"House Expenses\",Cash,\"line one",
            "line two\",LKR"
        ).joinToString("\n")
        val preview = ExternalCsvImporter.parseCsvContent(csv)

        assertTrue(preview.message, preview.isValid)
        val transaction = preview.transactions.single()
        assertEquals("Shop, \"Main\"", transaction.description)
        assertEquals("line one\nline two", transaction.memo)
        assertEquals("LKR", transaction.currencyCode)
    }

    @Test
    fun malformedQuotedFieldIsRejectedBeforeRestore() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Description,Category,Wallet
"12/23/2026, 8:52 PM",Expense,425.00,"unfinished,House Expenses,Cash"""
        )

        assertEquals(false, preview.isValid)
        assertTrue(preview.message.contains("CSV format error"))
        assertTrue(preview.message.contains("Nothing was restored"))
    }

    @Test
    fun inconsistentColumnCountIsRejectedInsteadOfSilentlyShiftingValues() {
        val preview = ExternalCsvImporter.parseCsvContent(
            """Date,Type,Amount,Description,Category,Wallet
"12/23/2026, 8:52 PM",Expense,425.00,Eggs,House Expenses,Cash,unexpected"""
        )

        assertEquals(false, preview.isValid)
        assertTrue(preview.message.contains("CSV row 2"))
        assertTrue(preview.message.contains("Nothing was restored"))
    }

    @Test
    fun combinedLegacyExportsRestoreZeroActivityCategoriesAndTransferOnlyWallets() {
        val transactions = listOf(
            "Date,Type,Category,Amount,Currency,Memo,Wallet",
            "\"12/23/2026, 8:52 PM\",Expense,Food,-425.00,LKR,Groceries,Cash",
            "\"12/23/2026, 8:51 PM\",Income,Salary,2500.00,LKR,Pay,Bank",
            "\"12/23/2026, 8:50 PM\",Transfer,Transfer,500.00,LKR,,\"Cash -> Transfer Wallet\""
        ).joinToString("\n")
        val categories = """Category,Total,Type
Food,-425.00,Expense
Bills,0.00,Expense
Salary,2500.00,Income
Adjustment,0.00,Income
Adjustment,0.00,Expense"""
        val wallets = """Wallet,Currency,Income,Expense,Total
Cash,LKR,0.00,-425.00,-425.00
Bank,LKR,2500.00,0.00,2500.00"""

        val combined = ExternalCsvImporter.combineRecoveryCsvFiles(transactions, categories, wallets)

        assertTrue(combined.message, combined.isValid)
        assertEquals(3, combined.transactions.size)
        assertEquals(setOf("Food", "Bills", "Salary", "Adjustment"), combined.detectedCategories)
        assertEquals(5, combined.categoryDefinitions.size)
        assertTrue(combined.categoryDefinitions.any { it.name == "Bills" && it.type == "Expense" })
        assertTrue(combined.categoryDefinitions.any { it.name == "Adjustment" && it.type == "Income" })
        assertTrue(combined.categoryDefinitions.any { it.name == "Adjustment" && it.type == "Expense" })
        assertEquals(setOf("Cash", "Bank", "Transfer Wallet"), combined.detectedWallets)
        assertEquals("LKR", combined.walletDefinitions.first { it.name == "Bank" }.currencyCode)
        assertEquals("Transfer Wallet", combined.transactions.last().toWallet)
    }

    @Test
    fun combinedLegacyExportsRejectMissingTransactionCategoryDefinition() {
        val transactions = """Date,Type,Category,Amount,Currency,Memo,Wallet
"12/23/2026, 8:52 PM",Expense,Unlisted,-425.00,LKR,Groceries,Cash"""
        val categories = """Category,Total,Type
Food,-425.00,Expense"""
        val wallets = """Wallet,Currency,Income,Expense,Total
Cash,LKR,0.00,-425.00,-425.00"""

        val combined = ExternalCsvImporter.combineRecoveryCsvFiles(transactions, categories, wallets)

        assertEquals(false, combined.isValid)
        assertTrue(combined.message.contains("missing transaction categories"))
        assertTrue(combined.message.contains("Nothing was restored"))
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
