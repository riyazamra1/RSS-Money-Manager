package com.riyaz.rssmoneymanager

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

object ReportExportManager {
    data class ExportPayload(
        val bytes: ByteArray,
        val fileName: String,
        val mimeType: String,
        val extension: String,
        val description: String,
        val owner: Any? = null
    )

    fun create(
        context: Context,
        allTransactions: List<Transaction>,
        selection: ReportExportScreen.Selection
    ): ExportPayload {
        require(selection.startDateMillis <= selection.endDateMillis) { "Invalid date range." }
        val selected = allTransactions.filter { tx ->
            tx.date in selection.startDateMillis..selection.endDateMillis &&
                (selection.wallet == "All Wallets" || belongsToWallet(tx, selection.wallet))
        }.sortedByDescending { it.date }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val ext = selection.format.removePrefix(".").lowercase(Locale.US)
        val typeSlug = when (selection.type) {
            "Record" -> "transactions"
            "Report" -> "reports"
            "By Category" -> "categories"
            "By Wallet" -> "wallets"
            else -> selection.type.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "export" }
        }
        val fileName = "RSS_Money_Manager_Export_${stamp}_${typeSlug}.${ext}"
        val description = selected.size.toString() + " matching transaction(s)"

        val bytes = when (ext) {
            "rmm" -> {
                require(BackupRestoreManager.resolveCurrentUserEmail(context).isNotBlank()) {
                    "Sign in to your RSS Money Manager account before exporting an encrypted .rmm file."
                }
                BackupRestoreManager.createFilteredEncryptedRmmBytes(context, selected)
            }
            "csv" -> csvBytes(selected, selection.type)
            "xls" -> xlsBytes(selected, selection.type)
            else -> error("Unsupported export format.")
        }
        val mime = when (ext) {
            "rmm" -> BackupRestoreManager.RMM_MIME_TYPE
            "csv" -> "text/csv"
            else -> "application/vnd.ms-excel"
        }
        return ExportPayload(bytes, fileName, mime, ext, description)
    }

    private fun belongsToWallet(tx: Transaction, wallet: String): Boolean {
        if (tx.wallet.equals(wallet, true)) return true
        return WalletSplitHelper.parseExplicitSplits(tx.walletSplitsJson)
            .any { it.wallet.equals(wallet, true) && it.amountMinor > 0L }
    }

    private fun rows(transactions: List<Transaction>, type: String): List<List<String>> {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        if (type == "Record") {
            return listOf(listOf("Date", "Type", "Description", "Category", "Wallet", "Count", "Amount", "Currency", "Memo")) +
                transactions.map { tx ->
                    listOf(fmt.format(Date(tx.date)), tx.type, tx.description, tx.category, tx.wallet,
                        tx.count.toString(), formatMinor(tx.amount), tx.currencyCode.ifBlank { "LKR" },
                        WalletSplitHelper.displayableMemo(tx.memo))
                }
        }
        if (type == "By Category") {
            val grouped = transactions.filter { it.category.isNotBlank() && !it.type.equals("Transfer", true) }
                .groupBy { it.category }
                .map { (name, items) -> name to items }
                .sortedByDescending { (_, items) -> items.sumOf { it.lkrAmountMinor } }
            return listOf(listOf("Category", "Total (LKR)", "Transactions")) +
                grouped.map { (name, items) ->
                    listOf(name, formatMinor(items.sumOf { it.lkrAmountMinor }), items.size.toString())
                }
        }
        if (type == "By Wallet") {
            val reportRows = transactions.map { tx ->
                ReportTransaction(tx.type, tx.amount, tx.date, tx.category, tx.wallet, tx.walletSplitsJson,
                    tx.lkrAmountMinor, tx.currencyCode)
            }
            val names = transactions.flatMap { tx ->
                listOf(tx.wallet) + WalletSplitHelper.parseExplicitSplits(tx.walletSplitsJson).map { it.wallet }
            }.distinct()
            return listOf(listOf("Wallet", "Total (LKR)", "Transactions")) +
                ReportAggregation.byWalletLkr(reportRows, names).map {
                    listOf(it.label, formatMinor(it.amountMinor), it.transactionCount.toString())
                }
        }
        return listOf(listOf("Summary", "Total (LKR)", "Transactions")) +
            transactions.filter { !it.type.equals("Transfer", true) }
                .groupBy { it.type }.map { (name, items) ->
                    listOf(name, formatMinor(items.sumOf { it.lkrAmountMinor }), items.size.toString())
                }
    }

    private fun csvBytes(transactions: List<Transaction>, type: String): ByteArray {
        val content = rows(transactions, type).joinToString("\r\n") { row ->
            row.joinToString(",") { value ->
                val safe = value.replace("\"", "\"\"")
                if (safe.contains(',') || safe.contains('"') || safe.contains('\n') || safe.contains('\r')) "\"" + safe + "\"" else safe
            }
        }
        return ("\uFEFF" + content).toByteArray(Charsets.UTF_8)
    }

    private fun xlsBytes(transactions: List<Transaction>, type: String): ByteArray {
        fun xml(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
        val table = rows(transactions, type).joinToString("") { row ->
            "<Row>" + row.joinToString("") { "<Cell><Data ss:Type=\"String\">" + xml(it) + "</Data></Cell>" } + "</Row>"
        }
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
            "<?mso-application progid=\"Excel.Sheet\"?>" +
            "<Workbook xmlns=\"urn:schemas-microsoft-com:office:spreadsheet\" " +
            "xmlns:ss=\"urn:schemas-microsoft-com:office:spreadsheet\">" +
            "<Worksheet ss:Name=\"RSS Money Manager\"><Table>" + table + "</Table></Worksheet></Workbook>"
        return document.toByteArray(Charsets.UTF_8)
    }

    private fun formatMinor(value: Long): String =
        java.math.BigDecimal.valueOf(value, 2).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
}
