package com.riyaz.rssmoneymanager

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReportExportManagerTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun tx(
        id: Long,
        date: Long,
        wallet: String,
        amount: Long,
        category: String = "Food",
        splits: String = ""
    ) = Transaction(
        id = id,
        amount = amount,
        description = "Test, transaction " + id,
        category = category,
        date = date,
        type = "Expense",
        wallet = wallet,
        walletSplitsJson = splits,
        currencyCode = "LKR",
        lkrAmountMinor = amount
    )

    @Test
    fun csvExportFiltersByDateAndWalletAndEscapesValues() {
        val rows = listOf(
            tx(1, 1_000L, "Cash", 12_500L),
            tx(2, 2_000L, "Bank", 20_000L),
            tx(3, 9_000L, "Cash", 30_000L)
        )
        val payload = ReportExportManager.create(
            context,
            rows,
            ReportExportScreen.Selection("Record", "Cash", 0L, 5_000L, ".csv")
        )
        val csv = payload.bytes.toString(Charsets.UTF_8)

        assertTrue(payload.fileName.matches(Regex("""RSS_Money_Manager_Export_\d{8}_\d{4}_transactions\.csv""")))
        assertTrue(csv.contains("\"Test, transaction 1\""))
        assertTrue(csv.contains("Cash"))
        assertTrue(!csv.contains("Test, transaction 2"))
        assertTrue(!csv.contains("Test, transaction 3"))
    }

    @Test
    fun xlsExportProducesExcelSpreadsheetXml() {
        val payload = ReportExportManager.create(
            context,
            listOf(tx(1, 1_000L, "Cash", 12_500L)),
            ReportExportScreen.Selection("Report", "All Wallets", 0L, 5_000L, ".xls")
        )
        val xls = payload.bytes.toString(Charsets.UTF_8)

        assertEquals("application/vnd.ms-excel", payload.mimeType)
        assertTrue(payload.fileName.matches(Regex("""RSS_Money_Manager_Export_\d{8}_\d{4}_reports\.xls""")))
        assertTrue(BackupRestoreManager.defaultRmmFileName().matches(Regex("""RSS_Money_Manager_Export_\d{8}_\d{4}_backup\.rmm""")))
        assertTrue(xls.contains("mso-application progid=\"Excel.Sheet\""))
        assertTrue(xls.contains("RSS Money Manager"))
    }

    @Test
    fun walletSplitIsIncludedWhenFilteringIndividualWallet() {
        val splitJson = """[{"wallet":"Cash","amountMinor":4000},{"wallet":"Bank","amountMinor":6000}]"""
        val payload = ReportExportManager.create(
            context,
            listOf(tx(1, 1_000L, "Cash + Bank", 10_000L, splits = splitJson)),
            ReportExportScreen.Selection("Record", "Bank", 0L, 5_000L, ".csv")
        )
        val csv = payload.bytes.toString(Charsets.UTF_8)

        assertTrue(csv.contains("Cash + Bank"))
    }
}
