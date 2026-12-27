package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Universal `.csv` / `.cvs` backup importer that parses CSV exports from other money-manager apps
 * (as well as RSS Money Manager CSV exports), validates & previews entries, auto-registers
 * missing wallets, categories, and parent-child category links, and performs safe Merge or Replace
 * with an automatic encrypted `.rmm` pre-restore emergency backup.
 */
object ExternalCsvImporter {

    data class ParsedCsvTransaction(
        val type: String, // "Expense", "Income", "Transfer"
        val totalMinor: Long,
        val unitMinor: Long,
        val count: Long,
        val description: String,
        val category: String,
        val parentCategory: String,
        val wallet: String,
        val toWallet: String,
        val memo: String,
        val recurring: Boolean,
        val timestampMillis: Long,
        val currencyCode: String = "LKR"
    )

    data class CsvPreviewResult(
        val isValid: Boolean,
        val message: String,
        val transactions: List<ParsedCsvTransaction> = emptyList(),
        val detectedWallets: Set<String> = emptySet(),
        val detectedCategories: Set<String> = emptySet(),
        val skippedRows: Int = 0,
        val delimiter: Char = ',',
        val categoryDefinitions: List<ParsedCsvCategory> = emptyList(),
        val walletDefinitions: List<ParsedCsvWallet> = emptyList()
    )

    data class ParsedCsvCategory(val name: String, val type: String)
    data class ParsedCsvWallet(val name: String, val currencyCode: String)

    data class ImportSummary(
        val importedTransactions: Int,
        val addedWallets: Int,
        val addedCategories: Int,
        val mode: String
    )

    fun isSupportedCsvExtension(fileNameOrUri: String): Boolean {
        val lower = fileNameOrUri.lowercase(Locale.US)
        return lower.endsWith(".csv") || lower.endsWith(".cvs") || lower.endsWith(".txt")
    }

    fun readTextFromUri(context: Context, uri: Uri): Result<String> = runCatching {
        val bytes = BackupRestoreManager.readBytesFromUri(context, uri).getOrThrow()
        String(bytes, StandardCharsets.UTF_8)
    }

    /**
     * Classifies a CSV file as "transactions", "categories", "wallets", or "unknown"
     * using normalized header aliases across RSS Money Manager and external expense apps.
     */
    fun classifyCsvKind(rawContent: String): String {
        val cleaned = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
        if (cleaned.isBlank()) return "unknown"

        val delimiter = detectDelimiter(cleaned)
        val headerRow = try {
            val parsedRows = parseCsvRows(cleaned, delimiter).filter { row -> row.any { it.isNotBlank() } }
            val effectiveRows = stripLeadingBannerRows(parsedRows)
            effectiveRows.firstOrNull().orEmpty()
        } catch (_: Exception) {
            cleaned.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                .replace("\"", "")
                .split(',', ';', '\t', '|')
        }
        val normalized = headerRow
            .map { it.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotBlank() }
            .toSet()

        val hasDate = normalized.any {
            it in setOf(
                "date", "datetime", "timestamp", "createdat", "created",
                "transactiondate", "txdate", "entrydate", "recorddate",
                "createddate", "bookingdate", "valuedate", "day"
            )
        }
        val hasType = normalized.any {
            it in setOf("type", "transactiontype", "txtype", "incomeexpense", "kind", "mode", "categorytype")
        }
        val hasAmount = normalized.any {
            it in setOf(
                "amount", "total", "totalamount", "totalminor", "unitamount",
                "unitprice", "value", "price", "sum", "money", "cost", "debit", "credit"
            )
        }
        val hasCategory = normalized.any { it in setOf("category", "categoryname", "cat", "group") }
        val hasWallet = normalized.any { it in setOf("wallet", "walletname", "account", "accountname") }
        val hasCurrency = normalized.any { it in setOf("currency", "currencycode") }
        val hasBalance = normalized.any {
            it in setOf("balance", "openingbalance", "initialbalance", "total", "income", "expense")
        }

        return when {
            hasDate && (hasAmount || (hasType && hasCategory)) -> "transactions"
            !hasDate && hasCategory && (hasType || hasBalance) -> "categories"
            !hasDate && hasWallet && (hasCurrency || hasBalance) -> "wallets"
            else -> "unknown"
        }
    }

    private fun stripLeadingBannerRows(rows: List<List<String>>): List<List<String>> {
        var start = 0
        // Safely skip single-column report title banner rows (e.g. "All Transactions Report")
        // while keeping normal 2-row CSVs untouched so malformed rows are still caught.
        while (rows.size - start >= 3 && rows[start].count { it.isNotBlank() } == 1 && rows[start + 1].size >= 3) {
            start++
        }
        return if (start > 0) rows.subList(start, rows.size) else rows
    }

    fun parseCsvContent(rawContent: String): CsvPreviewResult {
        val cleanedText = rawContent
            .removePrefix("\uFEFF") // Strip UTF-8 BOM
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()

        if (cleanedText.isBlank()) {
            return CsvPreviewResult(false, "Selected file is empty.")
        }

        val delimiter = detectDelimiter(cleanedText)
        val rawRows = try {
            parseCsvRows(cleanedText, delimiter).filter { row -> row.any { it.isNotBlank() } }
        } catch (error: IllegalArgumentException) {
            return CsvPreviewResult(false, "CSV format error: ${error.message ?: "invalid quoting"}. Nothing was restored.")
        }
        val rows = stripLeadingBannerRows(rawRows)
        if (rows.size < 2) {
            return CsvPreviewResult(false, "CSV/CVS file must contain a header row and at least one transaction row.")
        }

        val headerRow = rows.first()
        val expectedColumns = headerRow.size
        val malformedRow = rows.drop(1).indexOfFirst { it.size != expectedColumns }
        if (malformedRow >= 0) {
            return CsvPreviewResult(
                false,
                "CSV row ${malformedRow + 2} has ${rows[malformedRow + 1].size} columns; the header has $expectedColumns. Nothing was restored. Check the CSV separators and quoted text."
            )
        }
        val headerMap = mapHeaders(headerRow)
        if (headerMap.dateIdx < 0) {
            return when (classifyCsvKind(cleanedText)) {
                "categories" -> CsvPreviewResult(
                    false,
                    "This file is a Categories CSV (it has no Date column). Use category restore or select it with any other CSV files. No data was restored."
                )
                "wallets" -> CsvPreviewResult(
                    false,
                    "This file is a Wallets CSV (it has no Date column). Use wallet restore or select it with any other CSV files. No data was restored."
                )
                else -> CsvPreviewResult(false, "CSV backup must contain a Date column. No data was restored.")
            }
        }
        if (!headerMap.hasAnyAmountColumn() && !headerMap.hasAnyDescriptionOrCategory()) {
            return CsvPreviewResult(
                false,
                "Could not find recognizable Date, Amount, or Category columns in header: ${headerRow.joinToString(", ")}"
            )
        }

        val parsed = mutableListOf<ParsedCsvTransaction>()
        val wallets = linkedSetOf<String>()
        val categories = linkedSetOf<String>()
        var skipped = 0
        var firstInvalidRow = -1

        for (i in 1 until rows.size) {
            val row = rows[i]
            val tx = parseRow(row, headerMap)
            if (tx == null) {
                skipped++
                if (firstInvalidRow < 0) firstInvalidRow = i + 1
                continue
            }
            parsed.add(tx)
            if (tx.type == "Transfer") {
                if (tx.wallet.isNotBlank()) wallets.add(tx.wallet)
                if (tx.toWallet.isNotBlank()) wallets.add(tx.toWallet)
            } else {
                if (tx.wallet.isNotBlank()) wallets.add(tx.wallet)
                if (tx.category.isNotBlank()) categories.add(tx.category)
                if (tx.parentCategory.isNotBlank()) categories.add(tx.parentCategory)
            }
        }

        if (parsed.isEmpty()) {
            return CsvPreviewResult(false, "No valid transactions found in the selected .csv/.cvs file ($skipped skipped rows).")
        }
        if (skipped > 0) {
            return CsvPreviewResult(
                isValid = false,
                message = "$skipped transaction rows could not be read (first invalid row: $firstInvalidRow; check its date and amount). Nothing was restored. Correct the CSV and try again to avoid a partial restore.",
                transactions = parsed,
                detectedWallets = wallets,
                detectedCategories = categories,
                skippedRows = skipped,
                delimiter = delimiter
            )
        }

        val expCount = parsed.count { it.type == "Expense" }
        val incCount = parsed.count { it.type == "Income" }
        val trCount = parsed.count { it.type == "Transfer" }

        return CsvPreviewResult(
            isValid = true,
            message = "Ready to restore ${parsed.size} transactions ($expCount expense, $incCount income, $trCount transfer) across ${wallets.size} wallets and ${categories.size} categories.",
            transactions = parsed,
            detectedWallets = wallets,
            detectedCategories = categories,
            skippedRows = skipped,
            delimiter = delimiter
        )
    }

    /**
     * Combines the legacy transaction export with the companion category and wallet exports.
     * The category file is a master list (including zero-activity categories); the wallet file
     * supplies wallet currency metadata. Transaction-only wallets are retained for transfers.
     */
    fun combineRecoveryCsvFiles(
        transactionCsv: String,
        categoryCsv: String,
        walletCsv: String
    ): CsvPreviewResult {
        val transactionPreview = parseCsvContent(transactionCsv)
        if (!transactionPreview.isValid) return transactionPreview

        fun readRows(raw: String, label: String): List<List<String>> {
            val clean = raw.removePrefix("\uFEFF")
                .replace("\r\n", "\n").replace("\r", "\n").trim()
            require(clean.isNotBlank()) { "$label CSV is empty." }
            val delimiter = detectDelimiter(clean)
            val rows = parseCsvRows(clean, delimiter).filter { row -> row.any { it.isNotBlank() } }
            require(rows.size >= 2) { "$label CSV must contain a header and at least one data row." }
            val width = rows.first().size
            val bad = rows.drop(1).indexOfFirst { it.size != width }
            require(bad < 0) { "$label CSV row ${bad + 2} has an inconsistent number of columns." }
            return rows
        }

        fun index(headers: List<String>, vararg aliases: String): Int {
            val normalized = headers.map { it.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "") }
            return aliases.firstNotNullOfOrNull { alias ->
                normalized.indexOf(alias.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")).takeIf { it >= 0 }
            } ?: -1
        }

        return try {
            val categoryRows = readRows(categoryCsv, "Category")
            val ch = categoryRows.first()
            val categoryNameIdx = index(ch, "Category", "Category Name", "Name")
            val categoryTypeIdx = index(ch, "Type", "Category Type")
            require(categoryNameIdx >= 0 && categoryTypeIdx >= 0) {
                "Category CSV must contain Category and Type columns."
            }
            val categoryDefinitions = linkedMapOf<String, ParsedCsvCategory>()
            categoryRows.drop(1).forEachIndexed { rowIndex, row ->
                val name = row[categoryNameIdx].trim()
                val rawType = row[categoryTypeIdx].trim().lowercase(Locale.US)
                if (name.isBlank()) throw IllegalArgumentException("Category CSV row ${rowIndex + 2} has an empty category name.")
                val type = when (rawType) {
                    "income", "inc" -> "Income"
                    "expense", "exp" -> "Expense"
                    else -> throw IllegalArgumentException("Category CSV row ${rowIndex + 2} has unsupported type '${row[categoryTypeIdx]}'.")
                }
                categoryDefinitions["${type.lowercase(Locale.US)}::${name.lowercase(Locale.US)}"] =
                    ParsedCsvCategory(name, type)
            }

            val walletRows = readRows(walletCsv, "Wallet")
            val wh = walletRows.first()
            val walletNameIdx = index(wh, "Wallet", "Wallet Name", "Account", "Account Name", "Name")
            val currencyIdx = index(wh, "Currency", "Currency Code")
            require(walletNameIdx >= 0 && currencyIdx >= 0) {
                "Wallet CSV must contain Wallet and Currency columns."
            }
            val walletDefinitions = linkedMapOf<String, ParsedCsvWallet>()
            walletRows.drop(1).forEachIndexed { rowIndex, row ->
                val name = row[walletNameIdx].trim()
                val currency = row[currencyIdx].trim().uppercase(Locale.US)
                if (name.isBlank()) throw IllegalArgumentException("Wallet CSV row ${rowIndex + 2} has an empty wallet name.")
                if (currency.isBlank()) throw IllegalArgumentException("Wallet CSV row ${rowIndex + 2} has no currency code.")
                val key = name.lowercase(Locale.US)
                val previous = walletDefinitions[key]
                if (previous != null && previous.currencyCode != currency) {
                    throw IllegalArgumentException("Wallet '$name' has conflicting currencies in the Wallet CSV.")
                }
                walletDefinitions[key] = ParsedCsvWallet(name, currency)
            }

            val categoryList = categoryDefinitions.values.toList()
            val walletList = walletDefinitions.values.toList()
            val txCategoryKeys = transactionPreview.transactions
                .filter { it.type != "Transfer" }
                .map { "${it.type.lowercase(Locale.US)}::${it.category.trim().lowercase(Locale.US)}" }
                .toSet()
            val missingCategories = txCategoryKeys.filter { it !in categoryDefinitions.keys }
            require(missingCategories.isEmpty()) {
                "The category export is missing transaction categories: ${missingCategories.take(5).joinToString()}."
            }

            val allWalletNames = linkedSetOf<String>().apply {
                addAll(walletList.map { it.name })
                addAll(transactionPreview.detectedWallets)
            }
            val allCategoryNames = linkedSetOf<String>().apply {
                addAll(categoryList.map { it.name })
                addAll(transactionPreview.detectedCategories)
            }
            val message = "Validated ${transactionPreview.transactions.size} transactions, ${categoryList.size} typed category entries (${allCategoryNames.size} unique names), and ${allWalletNames.size} wallets (${walletList.size} from wallet export plus transaction-only wallets)."
            transactionPreview.copy(
                message = message,
                detectedWallets = allWalletNames,
                detectedCategories = allCategoryNames,
                categoryDefinitions = categoryList,
                walletDefinitions = walletList
            )
        } catch (error: Exception) {
            CsvPreviewResult(
                isValid = false,
                message = "Could not combine the three CSV files. Nothing was restored. ${error.localizedMessage ?: error.javaClass.simpleName}",
                transactions = transactionPreview.transactions,
                detectedWallets = transactionPreview.detectedWallets,
                detectedCategories = transactionPreview.detectedCategories
            )
        }
    }

    /**
     * Flexible multi-file CSV combiner with no file count limit.
     * Supports 1 file or unlimited files of any combination of transactions, categories, and wallets.
     */
    fun combineCsvFiles(
        transactionCsvs: List<String>,
        categoryCsvs: List<String>,
        walletCsvs: List<String>
    ): CsvPreviewResult {
        if (transactionCsvs.isEmpty() && categoryCsvs.isEmpty() && walletCsvs.isEmpty()) {
            return CsvPreviewResult(false, "Select at least one valid CSV file to restore.")
        }

        fun readRowsFlexible(raw: String, label: String): List<List<String>> {
            val clean = raw.removePrefix("\uFEFF")
                .replace("\r\n", "\n").replace("\r", "\n").trim()
            require(clean.isNotBlank()) { "$label CSV is empty." }
            val delimiter = detectDelimiter(clean)
            val parsed = parseCsvRows(clean, delimiter).filter { row -> row.any { it.isNotBlank() } }
            val rows = stripLeadingBannerRows(parsed)
            require(rows.size >= 2) { "$label CSV must contain a header and at least one data row." }
            val width = rows.first().size
            val bad = rows.drop(1).indexOfFirst { it.size != width }
            require(bad < 0) { "$label CSV row ${bad + 2} has an inconsistent number of columns." }
            return rows
        }

        fun findHeaderIdx(headers: List<String>, vararg aliases: String): Int {
            val normalized = headers.map { it.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "") }
            return aliases.firstNotNullOfOrNull { alias ->
                normalized.indexOf(alias.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")).takeIf { it >= 0 }
            } ?: -1
        }

        val allTransactions = mutableListOf<ParsedCsvTransaction>()
        val allWalletNames = linkedSetOf<String>()
        val allCategoryNames = linkedSetOf<String>()
        val categoryDefinitions = linkedMapOf<String, ParsedCsvCategory>()
        val walletDefinitions = linkedMapOf<String, ParsedCsvWallet>()
        var lastDelimiter = ','

        for ((idx, txCsv) in transactionCsvs.withIndex()) {
            val preview = parseCsvContent(txCsv)
            if (!preview.isValid) {
                val prefix = if (transactionCsvs.size > 1) "Transactions CSV #${idx + 1}: " else ""
                return preview.copy(message = "$prefix${preview.message}")
            }
            allTransactions.addAll(preview.transactions)
            allWalletNames.addAll(preview.detectedWallets)
            allCategoryNames.addAll(preview.detectedCategories)
            lastDelimiter = preview.delimiter
        }

        try {
            for ((idx, catCsv) in categoryCsvs.withIndex()) {
                val label = if (categoryCsvs.size > 1) "Category CSV #${idx + 1}" else "Category"
                val categoryRows = readRowsFlexible(catCsv, label)
                val ch = categoryRows.first()
                val categoryNameIdx = findHeaderIdx(ch, "Category", "Category Name", "Name", "Cat", "Group")
                val categoryTypeIdx = findHeaderIdx(ch, "Type", "Category Type")
                require(categoryNameIdx >= 0) {
                    "$label CSV must contain a Category column."
                }
                categoryRows.drop(1).forEachIndexed { rowIndex, row ->
                    val name = row[categoryNameIdx].trim()
                    if (name.isBlank()) return@forEachIndexed
                    val rawType = if (categoryTypeIdx >= 0) row[categoryTypeIdx].trim().lowercase(Locale.US) else "expense"
                    val type = when (rawType) {
                        "income", "inc" -> "Income"
                        "expense", "exp", "" -> "Expense"
                        else -> throw IllegalArgumentException("$label CSV row ${rowIndex + 2} has unsupported type '${row[categoryTypeIdx]}'.")
                    }
                    categoryDefinitions["${type.lowercase(Locale.US)}::${name.lowercase(Locale.US)}"] =
                        ParsedCsvCategory(name, type)
                    allCategoryNames.add(name)
                }
            }

            for ((idx, walletCsv) in walletCsvs.withIndex()) {
                val label = if (walletCsvs.size > 1) "Wallet CSV #${idx + 1}" else "Wallet"
                val walletRows = readRowsFlexible(walletCsv, label)
                val wh = walletRows.first()
                val walletNameIdx = findHeaderIdx(wh, "Wallet", "Wallet Name", "Account", "Account Name", "Name")
                val currencyIdx = findHeaderIdx(wh, "Currency", "Currency Code")
                require(walletNameIdx >= 0) {
                    "$label CSV must contain a Wallet or Account column."
                }
                walletRows.drop(1).forEach { row ->
                    val name = row[walletNameIdx].trim()
                    if (name.isBlank()) return@forEach
                    val currency = if (currencyIdx >= 0) {
                        row[currencyIdx].trim().uppercase(Locale.US).ifBlank { "LKR" }
                    } else {
                        "LKR"
                    }
                    val key = name.lowercase(Locale.US)
                    val previous = walletDefinitions[key]
                    if (previous != null && currencyIdx >= 0 && previous.currencyCode != currency) {
                        throw IllegalArgumentException("Wallet '$name' has conflicting currencies in the selected Wallet CSV files.")
                    }
                    walletDefinitions[key] = ParsedCsvWallet(name, currency)
                    allWalletNames.add(name)
                }
            }
        } catch (error: Exception) {
            return CsvPreviewResult(
                isValid = false,
                message = "Could not parse selected CSV files. Nothing was restored. ${error.localizedMessage ?: error.javaClass.simpleName}"
            )
        }

        val categoryList = categoryDefinitions.values.toList()
        val walletList = walletDefinitions.values.toList()
        if (allTransactions.isEmpty() && categoryList.isEmpty() && walletList.isEmpty()) {
            return CsvPreviewResult(false, "No valid transactions, categories, or wallets found in the selected CSV file(s).")
        }

        val parts = mutableListOf<String>()
        if (allTransactions.isNotEmpty()) {
            val expCount = allTransactions.count { it.type == "Expense" }
            val incCount = allTransactions.count { it.type == "Income" }
            val trCount = allTransactions.count { it.type == "Transfer" }
            parts.add("${allTransactions.size} transactions ($expCount expense, $incCount income, $trCount transfer)")
        }
        if (categoryList.isNotEmpty()) {
            parts.add("${categoryList.size} category entries")
        }
        if (walletList.isNotEmpty()) {
            parts.add("${walletList.size} wallets")
        } else if (allWalletNames.isNotEmpty()) {
            parts.add("${allWalletNames.size} detected wallets")
        }

        return CsvPreviewResult(
            isValid = true,
            message = "Ready to restore ${parts.joinToString(", ")}.",
            transactions = allTransactions,
            detectedWallets = allWalletNames,
            detectedCategories = allCategoryNames,
            skippedRows = 0,
            delimiter = lastDelimiter,
            categoryDefinitions = categoryList,
            walletDefinitions = walletList
        )
    }

    fun applyCsvImport(
        context: Context,
        preview: CsvPreviewResult,
        replaceExisting: Boolean
    ): ImportSummary = runBlocking {
        RssCoreSyncManager.withExclusiveLocalRestore {
            applyCsvImportLocked(context, preview, replaceExisting)
        }
    }

    private suspend fun applyCsvImportLocked(
        context: Context,
        preview: CsvPreviewResult,
        replaceExisting: Boolean
    ): ImportSummary {
        require(
            preview.isValid && (
                preview.transactions.isNotEmpty() ||
                    preview.categoryDefinitions.isNotEmpty() ||
                    preview.walletDefinitions.isNotEmpty()
                )
        ) {
            "No valid CSV/CVS data to import."
        }

        // Save automatic emergency backup before modifying user data
        runCatching {
            val email = BackupRestoreManager.resolveCurrentUserEmail(context)
            val suffix = if (email.isNotBlank()) {
                MessageDigest.getInstance("SHA-256")
                    .digest(email.toByteArray(StandardCharsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                    .take(12)
            } else "guest"
            val emergencyFile = java.io.File(context.filesDir, "emergency_pre_csv_restore_$suffix.rmm")
            emergencyFile.writeBytes(BackupRestoreManager.createEncryptedRmmBytes(context))
        }.getOrElse { error ->
            throw IllegalStateException("Could not create the emergency backup. No data was changed. ${error.localizedMessage.orEmpty()}", error)
        }

        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val database = AppDatabase.getInstance(context.applicationContext)
        val dao = database.transactionDao()

        val replaceTransactions = replaceExisting && preview.transactions.isNotEmpty()
        val replaceWallets = replaceExisting && (preview.walletDefinitions.isNotEmpty() || preview.transactions.isNotEmpty())
        val replaceCategories = replaceExisting && (preview.categoryDefinitions.isNotEmpty() || preview.transactions.isNotEmpty())

        // 1. Merge / Ensure Wallets exist
        val existingWallets = if (replaceWallets) mutableListOf() else loadWalletsMap(prefs)
        var addedWallets = 0
        val importedWalletCurrencies = preview.walletDefinitions.associate {
            it.name.lowercase(Locale.US) to it.currencyCode
        }
        preview.detectedWallets.forEach { wName ->
            val clean = wName.trim()
            if (clean.isBlank()) return@forEach
            val existing = existingWallets.firstOrNull { it.optString("name").equals(clean, ignoreCase = true) }
            if (existing == null) {
                val badge = CategoryIconHelper.badgeForWallet(clean)
                existingWallets.add(JSONObject().apply {
                    put("name", clean)
                    put("type", inferWalletType(clean))
                    put("openingMinor", 0L)
                    put("icon", badge.emoji)
                    put("color", badge.accentColor)
                    put("currencyCode", importedWalletCurrencies[clean.lowercase(Locale.US)] ?: "LKR")
                })
                addedWallets++
            } else {
                importedWalletCurrencies[clean.lowercase(Locale.US)]?.let { currency ->
                    existing.put("currencyCode", currency)
                }
            }
        }
        val walletsArr = JSONArray().apply { existingWallets.forEach { put(it) } }

        // 2. Restore categories into both the legacy list and the separate Income /
        // Expense lists. The category screen reads the typed lists when present; updating
        // only "categories" leaves stale typed lists in place after a Replace restore.
        val existingCats = linkedSetOf<String>()
        val incomeCats = linkedSetOf<String>()
        val expenseCats = linkedSetOf<String>()
        if (!replaceCategories) {
            runCatching {
                val arr = JSONArray(prefs.getString("categories", "[]") ?: "[]")
                for (i in 0 until arr.length()) {
                    val c = arr.optString(i).trim()
                    if (c.isNotBlank()) existingCats.add(c)
                }
            }
            incomeCats.addAll(CategoryIconHelper.loadOrderedCategories(context, "Income"))
            expenseCats.addAll(CategoryIconHelper.loadOrderedCategories(context, "Expense"))
        }
        val initialCatSize = existingCats.size
        val importedCategoryTypes = linkedSetOf<Pair<String, String>>()
        preview.categoryDefinitions.forEach { definition ->
            existingCats.add(definition.name)
            importedCategoryTypes.add(definition.name to definition.type)
            if (definition.type == "Income") incomeCats.add(definition.name) else expenseCats.add(definition.name)
        }
        preview.transactions.forEach { tx ->
            if (tx.type != "Transfer") {
                val type = if (tx.type == "Income") "Income" else "Expense"
                val category = tx.category.trim()
                val parent = tx.parentCategory.trim()
                if (category.isNotBlank()) {
                    existingCats.add(category)
                    importedCategoryTypes.add(category to type)
                    if (type == "Income") incomeCats.add(category) else expenseCats.add(category)
                }
                if (parent.isNotBlank()) {
                    existingCats.add(parent)
                    importedCategoryTypes.add(parent to type)
                    if (type == "Income") incomeCats.add(parent) else expenseCats.add(parent)
                }
            }
        }
        val addedCategories = (existingCats.size - initialCatSize).coerceAtLeast(0)
        val catsArr = JSONArray().apply { existingCats.forEach { put(it) } }
        val incomeCatsArr = JSONArray().apply { incomeCats.forEach { put(it) } }
        val expenseCatsArr = JSONArray().apply { expenseCats.forEach { put(it) } }

        // 3. Prepare the complete restore before touching either Room or preferences.
        val previousEntities = dao.getAllTransactionsSnapshot()
        val existingTransactionCount = previousEntities.size
        val previousPreferenceValues = prefs.all.filterKeys { it in setOf(
            "wallets", "wallets_json", "categories", "categories_json",
            "categories_income_json", "categories_expense_json", "transactions",
            "incomeMinor", "expenseMinor", "balanceMinor"
        ) }

        val importedEntities = preview.transactions.map { p ->
            val storedWallet = if (p.type == "Transfer" && p.toWallet.isNotBlank()) {
                "${p.wallet} → ${p.toWallet}"
            } else {
                p.wallet.ifBlank { "Cash" }
            }
            Transaction(
                id = 0L,
                amount = p.totalMinor,
                description = p.description,
                category = if (p.type == "Transfer") "Transfer" else p.category.ifBlank { "Other" },
                date = p.timestampMillis,
                type = p.type,
                count = p.count.coerceAtLeast(1L),
                unitMinor = p.unitMinor,
                wallet = storedWallet,
                memo = p.memo,
                recurring = p.recurring,
                itemsJson = "[]",
                currencyCode = p.currencyCode
            )
        }

        // Keep mutation and verification inside one Room transaction. Any failure
        // before commit automatically restores the complete pre-import history.
        val expectedTransactionCount = if (replaceTransactions) {
            importedEntities.size
        } else {
            existingTransactionCount + importedEntities.size
        }
        var finalAll: List<Transaction> = previousEntities
        if (replaceTransactions || importedEntities.isNotEmpty()) {
            database.withTransaction {
                if (replaceTransactions) dao.deleteAllTransactions()
                importedEntities.chunked(500).forEach { batch -> dao.insertTransactions(batch) }
                val actualCount = dao.getTransactionCount()
                check(actualCount == expectedTransactionCount) {
                    "CSV restore verification failed: expected $expectedTransactionCount transactions, but Room contains $actualCount."
                }
                finalAll = dao.getAllTransactionsSnapshot()
                check(finalAll.size == expectedTransactionCount) {
                    "CSV restore snapshot verification failed: expected $expectedTransactionCount transactions, but read ${finalAll.size}."
                }
            }
        }
        val txJsonArr = JSONArray()
        var incMinor = 0L
        var expMinor = 0L
        finalAll.forEach { t ->
            if (t.type == "Income") incMinor += t.amount
            else if (t.type == "Expense") expMinor += t.amount
            txJsonArr.put(JSONObject().apply {
                put("id", t.id)
                put("type", t.type)
                put("count", t.count)
                put("unitMinor", t.unitMinor)
                put("totalMinor", t.amount)
                put("description", t.description)
                put("category", t.category)
                put("wallet", t.wallet)
                put("memo", t.memo)
                put("recurring", t.recurring)
                put("timestampMillis", t.date)
                put("items", JSONArray())
            })
        }

        // Recalculate wallet balances with the same canonical split/transfer/Pay-Later rules
        // used by the live dashboard. This handles source and destination wallets
        // consistently instead of maintaining a separate simplified calculation.
        val payableManager = PayableManager.getInstance(context.applicationContext).also { it.reloadFromPrefs() }
        val paidByNormal = payableManager.paidByNormalWallet()
        val walletBalances = linkedMapOf<String, Long>()
        val walletNamesByKey = linkedMapOf<String, String>()
        val includedPayableNames = mutableListOf<String>()
        existingWallets.filter { !it.optBoolean("excluded", false) }.forEach { wallet ->
            val name = wallet.optString("name").trim()
            val key = name.lowercase(Locale.ROOT)
            if (name.isNotBlank()) {
                if (wallet.optBoolean("payLaterEnabled", false)) {
                    includedPayableNames.add(name)
                } else {
                    walletNamesByKey[key] = name
                    walletBalances[key] = wallet.optLong("openingMinor", 0L) - (paidByNormal[key] ?: 0L)
                }
            }
        }
        finalAll.forEach { transaction ->
            walletBalances.keys.toList().forEach walletLoop@ { key ->
                val walletName = walletNamesByKey[key] ?: return@walletLoop
                val delta = WalletSplitHelper.signedDeltaForWallet(
                    type = transaction.type,
                    targetWallet = walletName,
                    totalMinor = transaction.amount,
                    walletField = transaction.wallet,
                    walletSplitsJson = transaction.walletSplitsJson
                )
                if (delta != 0L) walletBalances[key] = walletBalances.getValue(key) + delta
            }
        }
        val outstandingPayables = includedPayableNames.sumOf { pName ->
            payableManager.totalOutstandingForWallet(pName, finalAll)
        }
        val netBalance = walletBalances.values.sum() - outstandingPayables

        val preferencesSaved = prefs.edit()
            .putString("wallets", walletsArr.toString())
            .putString("wallets_json", walletsArr.toString())
            .putString("categories", catsArr.toString())
            .putString("categories_json", catsArr.toString())
            .putString("categories_income_json", incomeCatsArr.toString())
            .putString("categories_expense_json", expenseCatsArr.toString())
            .putString("transactions", txJsonArr.toString())
            .putLong("incomeMinor", incMinor)
            .putLong("expenseMinor", expMinor)
            .putLong("balanceMinor", netBalance)
            .commit()
        if (!preferencesSaved) {
            // Preferences and Room are separate stores. If the preference commit fails,
            // restore the exact previous Room rows and the previous preference values.
            database.withTransaction {
                dao.deleteAllTransactions()
                previousEntities.chunked(500).forEach { batch -> dao.insertTransactions(batch) }
                check(dao.getTransactionCount() == previousEntities.size) {
                    "Rollback verification failed after CSV restore preferences could not be saved."
                }
            }
            val rollback = prefs.edit()
            val changedKeys = setOf(
                "wallets", "wallets_json", "categories", "categories_json",
                "categories_income_json", "categories_expense_json", "transactions",
                "incomeMinor", "expenseMinor", "balanceMinor"
            )
            changedKeys.forEach { key ->
                val oldValue = previousPreferenceValues[key]
                when (oldValue) {
                    null -> rollback.remove(key)
                    is String -> rollback.putString(key, oldValue)
                    is Int -> rollback.putInt(key, oldValue)
                    is Long -> rollback.putLong(key, oldValue)
                    is Float -> rollback.putFloat(key, oldValue)
                    is Boolean -> rollback.putBoolean(key, oldValue)
                    is Set<*> -> rollback.putStringSet(key, oldValue.filterIsInstance<String>().toMutableSet())
                }
            }
            rollback.commit()
            throw IllegalStateException("Could not save restored CSV data. Your previous transactions have been restored; no CSV import was kept.")
        }

        // Category metadata is written only after both the database and app-state
        // preferences have committed successfully. A Replace restore has no hierarchy
        // information in the source export, so clear stale parent links for imported
        // category/type pairs rather than accidentally reusing old relationships.
        if (replaceCategories) {
            preview.categoryDefinitions.forEach { definition ->
                CategoryIconHelper.setParentCategory(context, definition.name, "", definition.type)
            }
        }
        preview.transactions.forEach { tx ->
            if (tx.type != "Transfer") {
                val type = if (tx.type == "Income") "Income" else "Expense"
                val category = tx.category.trim()
                val parent = tx.parentCategory.trim()
                if (parent.isNotBlank() && category.isNotBlank() && !parent.equals(category, ignoreCase = true)) {
                    CategoryIconHelper.setParentCategory(context, category, parent, type)
                }
            }
        }
        importedCategoryTypes.forEach { (category, type) ->
            CategoryIconHelper.setCategoryType(context, category, type, scopeType = type)
        }

        // These are post-commit side effects. They must not turn a completed local
        // restore into a reported failure after the user's data has already been saved.
        runCatching { AccountBookManager.saveActiveAccountSnapshot(context) }
        runCatching { RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true) }

        runCatching { WidgetDataHelper.refreshAllWidgetsAsync(context) }
        runCatching { RssMoneyWidgetProvider.updateAllWidgets(context) }

        return ImportSummary(
            importedTransactions = importedEntities.size,
            addedWallets = addedWallets,
            addedCategories = addedCategories,
            mode = when {
                replaceTransactions -> "Replace ($existingTransactionCount replaced)"
                replaceExisting -> "Replace"
                else -> "Merge"
            }
        )
    }

    private fun inferWalletType(name: String): String {
        val lower = name.lowercase(Locale.US)
        return when {
            lower.contains("cash") -> "Cash"
            lower.contains("credit") -> "Credit card"
            lower.contains("saving") -> "Savings"
            lower.contains("bank") || lower.contains("boc") || lower.contains("hnb") || lower.contains("sampath") || lower.contains("commercial") -> "Bank"
            lower.contains("card") -> "Card"
            else -> "General"
        }
    }

    private fun loadWalletsMap(prefs: android.content.SharedPreferences): MutableList<JSONObject> {
        val out = mutableListOf<JSONObject>()
        val raw = prefs.getString("wallets", prefs.getString("wallets_json", "[]")).orEmpty()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { out.add(it) }
            }
        }
        return out
    }

    private data class HeaderIndices(
        val dateIdx: Int = -1,
        val timeIdx: Int = -1,
        val typeIdx: Int = -1,
        val amountIdx: Int = -1,
        val totalAmountIdx: Int = -1,
        val unitAmountIdx: Int = -1,
        val countIdx: Int = -1,
        val descIdx: Int = -1,
        val categoryIdx: Int = -1,
        val subCategoryIdx: Int = -1,
        val walletIdx: Int = -1,
        val toWalletIdx: Int = -1,
        val memoIdx: Int = -1,
        val recurringIdx: Int = -1,
        val currencyIdx: Int = -1
    ) {
        fun hasAnyAmountColumn(): Boolean = amountIdx >= 0 || totalAmountIdx >= 0 || unitAmountIdx >= 0
        fun hasAnyDescriptionOrCategory(): Boolean = descIdx >= 0 || categoryIdx >= 0
    }

    private fun mapHeaders(headerRow: List<String>): HeaderIndices {
        var dateIdx = -1
        var timeIdx = -1
        var typeIdx = -1
        var amountIdx = -1
        var totalAmountIdx = -1
        var unitAmountIdx = -1
        var countIdx = -1
        var descIdx = -1
        var categoryIdx = -1
        var subCategoryIdx = -1
        var walletIdx = -1
        var toWalletIdx = -1
        var memoIdx = -1
        var recurringIdx = -1
        var currencyIdx = -1

        headerRow.forEachIndexed { idx, raw ->
            val h = raw.trim().lowercase(Locale.US).replace("_", " ").replace("-", " ").replace("/", " ").replace(Regex("\\s+"), " ")
            when {
                h in listOf("date", "date time", "datetime", "timestamp", "time stamp", "created at", "created", "transaction date", "tx date", "entry date", "record date", "created date", "booking date", "value date", "day") && dateIdx < 0 -> dateIdx = idx
                h == "time" && timeIdx < 0 -> timeIdx = idx
                h in listOf("type", "transaction type", "tx type", "income expense", "kind", "mode") && typeIdx < 0 -> typeIdx = idx
                h in listOf("total amount", "total", "total minor") && totalAmountIdx < 0 -> totalAmountIdx = idx
                h in listOf("unit amount", "unit price", "unit") && unitAmountIdx < 0 -> unitAmountIdx = idx
                h in listOf("amount", "value", "price", "sum", "money", "cost") && amountIdx < 0 -> amountIdx = idx
                h in listOf("count", "qty", "quantity") && countIdx < 0 -> countIdx = idx
                h in listOf("description", "title", "payee", "merchant", "name", "particulars", "item", "details") && descIdx < 0 -> descIdx = idx
                h in listOf("subcategory", "sub category", "child category") && subCategoryIdx < 0 -> subCategoryIdx = idx
                h in listOf("category", "category name", "cat", "group", "tag") && categoryIdx < 0 -> categoryIdx = idx
                h in listOf("to wallet", "to account", "target wallet", "target account", "destination") && toWalletIdx < 0 -> toWalletIdx = idx
                h in listOf("wallet", "wallet name", "account", "account name", "from wallet", "from account", "payment method", "source") && walletIdx < 0 -> walletIdx = idx
                h in listOf("memo", "note", "notes", "remark", "remarks", "comment", "comments") && memoIdx < 0 -> memoIdx = idx
                h in listOf("recurring", "repeat") && recurringIdx < 0 -> recurringIdx = idx
                h in listOf("currency", "currency code", "currencycode") && currencyIdx < 0 -> currencyIdx = idx
            }
        }
        return HeaderIndices(
            dateIdx, timeIdx, typeIdx, amountIdx, totalAmountIdx, unitAmountIdx, countIdx,
            descIdx, categoryIdx, subCategoryIdx, walletIdx, toWalletIdx, memoIdx, recurringIdx, currencyIdx
        )
    }

    private fun parseRow(row: List<String>, h: HeaderIndices): ParsedCsvTransaction? {
        fun cell(idx: Int): String = if (idx in row.indices) row[idx].trim() else ""

        val rawTotal = cell(h.totalAmountIdx).ifBlank { cell(h.amountIdx) }.ifBlank { cell(h.unitAmountIdx) }
        val signedTotalMinor = parseSignedMinor(rawTotal)
        val countVal = cell(h.countIdx).toLongOrNull()?.coerceAtLeast(1L) ?: 1L
        val unitVal = cell(h.unitAmountIdx).let { if (it.isNotBlank()) kotlin.math.abs(parseSignedMinor(it)) else kotlin.math.abs(signedTotalMinor) }
        val absTotal = kotlin.math.abs(signedTotalMinor).takeIf { it > 0L } ?: (unitVal * countVal)

        if (absTotal <= 0L) return null

        val rawType = cell(h.typeIdx).lowercase(Locale.US)
        val resolvedType = when {
            rawType.contains("transfer") || rawType == "trans" -> "Transfer"
            rawType.contains("income") || rawType == "inc" || rawType == "credit" || rawType == "+" -> "Income"
            rawType.contains("expense") || rawType == "exp" || rawType == "debit" || rawType == "-" -> "Expense"
            signedTotalMinor > 0L && rawType.isBlank() && h.typeIdx < 0 -> "Income"
            else -> "Expense"
        }

        val parentCat = cell(h.categoryIdx)
        val subCat = cell(h.subCategoryIdx)
        val effectiveCat = if (subCat.isNotBlank()) subCat else parentCat.ifBlank { "Other" }

        var rawWallet = cell(h.walletIdx).ifBlank { "Cash" }
        var rawToWallet = cell(h.toWalletIdx)
        if (resolvedType == "Transfer" && rawToWallet.isBlank() && rawWallet.contains("→")) {
            val parts = rawWallet.split("→")
            if (parts.size >= 2) {
                rawWallet = parts[0].trim()
                rawToWallet = parts[1].trim()
            }
        } else if (resolvedType == "Transfer" && rawToWallet.isBlank() && rawWallet.contains("->")) {
            val parts = rawWallet.split("->")
            if (parts.size >= 2) {
                rawWallet = parts[0].trim()
                rawToWallet = parts[1].trim()
            }
        }

        // For this source backup, CSV Memo maps to the RMM Description field.
        // If a CSV also has a separate Description column, preserve that column and
        // keep its Memo in the app's memo field for backwards-compatible imports.
        val csvDescription = cell(h.descIdx)
        val csvMemo = cell(h.memoIdx)
        val hasSeparateDescription = h.descIdx >= 0
        val desc = if (resolvedType == "Transfer") {
            "Transfer"
        } else {
            when {
                hasSeparateDescription -> csvDescription.ifBlank { effectiveCat }
                h.memoIdx >= 0 -> csvMemo
                else -> effectiveCat
            }
        }
        val memo = if (hasSeparateDescription) csvMemo else ""
        val recRaw = cell(h.recurringIdx).lowercase(Locale.US)
        val recurring = recRaw == "yes" || recRaw == "true" || recRaw == "1"

        val dateRaw = cell(h.dateIdx)
        val timeRaw = cell(h.timeIdx)
        val combinedDate = if (timeRaw.isNotBlank() && !dateRaw.contains(":")) "$dateRaw $timeRaw" else dateRaw
        val ts = parseFlexibleDate(combinedDate) ?: return null

        return ParsedCsvTransaction(
            type = resolvedType,
            totalMinor = absTotal,
            unitMinor = if (unitVal > 0L) unitVal else absTotal,
            count = countVal,
            description = desc,
            category = effectiveCat,
            parentCategory = if (subCat.isNotBlank()) parentCat else "",
            wallet = rawWallet,
            toWallet = rawToWallet,
            memo = memo,
            recurring = recurring,
            timestampMillis = ts,
            currencyCode = cell(h.currencyIdx).uppercase(Locale.US).ifBlank { "LKR" }
        )
    }

    private fun parseSignedMinor(raw: String): Long {
        if (raw.isBlank()) return 0L
        val negative = raw.trim().startsWith("-") || (raw.trim().startsWith("(") && raw.trim().endsWith(")"))
        val digitsOnly = raw.replace(Regex("[^0-9.]"), "")
        if (digitsOnly.isBlank()) return 0L
        val absMinor = runCatching {
            BigDecimal(digitsOnly).setScale(2, RoundingMode.HALF_UP).multiply(BigDecimal(100)).toLong()
        }.getOrDefault(0L)
        return if (negative) -absMinor else absMinor
    }

    private fun parseFlexibleDate(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isBlank()) return null
        clean.toLongOrNull()?.let { num ->
            return if (num < 10_000_000_000L) num * 1000L else num
        }
        val patterns = listOf(
            // RSS Money Manager CSV export format; check first for fast large-file restores.
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            // Date format used by other exports, for example 12/14/2026, 8:14 PM.
            "M/d/yyyy, h:mm a",
            "MM/dd/yyyy, h:mm a",
            "M/d/yyyy, hh:mm a",
            "MM/dd/yyyy, hh:mm a",
            "M/d/yyyy, h:mm:ss a",
            "MM/dd/yyyy, h:mm:ss a",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
            "dd/MM/yyyy HH:mm:ss",
            "dd/MM/yyyy HH:mm",
            "dd/MM/yyyy",
            "MM/dd/yyyy HH:mm:ss",
            "MM/dd/yyyy HH:mm",
            "MM/dd/yyyy",
            "dd-MM-yyyy HH:mm",
            "dd-MM-yyyy",
            "yyyy/MM/dd HH:mm",
            "yyyy/MM/dd",
            "dd MMM yyyy HH:mm",
            "dd MMM yyyy",
            "MMM dd, yyyy",
            "EEE, dd MMM yyyy"
        )
        for (p in patterns) {
            runCatching {
                val fmt = SimpleDateFormat(p, Locale.US)
                fmt.isLenient = false
                val position = java.text.ParsePosition(0)
                val parsed = fmt.parse(clean, position)
                if (parsed != null && position.index == clean.length) return parsed.time
            }
        }
        return null
    }

    private fun detectDelimiter(text: String): Char {
        val candidates = listOf(',', ';', '\t', '|')
        val firstRecord = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '"') {
                if (quoted && i + 1 < text.length && text[i + 1] == '"') {
                    i++
                } else {
                    quoted = !quoted
                }
            }
            if ((c == '\n' || c == '\r') && !quoted) break
            firstRecord.append(c)
            i++
        }
        val record = firstRecord.toString()
        return candidates.maxByOrNull { delimiter ->
            var inQuotes = false
            var count = 0
            var index = 0
            while (index < record.length) {
                val char = record[index]
                if (char == '"') {
                    if (inQuotes && index + 1 < record.length && record[index + 1] == '"') {
                        index++
                    } else inQuotes = !inQuotes
                } else if (char == delimiter && !inQuotes) {
                    count++
                }
                index++
            }
            count
        }?.takeIf { candidate ->
            var inQuotes = false
            var count = 0
            var index = 0
            while (index < record.length) {
                val char = record[index]
                if (char == '"') inQuotes = !inQuotes
                else if (char == candidate && !inQuotes) count++
                index++
            }
            count > 0
        } ?: ','
    }

    /**
     * RFC-4180-style parser. Quoted commas, escaped quotes and embedded newlines are
     * preserved. Invalid quoting and characters after a closing quote are rejected
     * instead of silently shifting columns and importing corrupted transactions.
     */
    private fun parseCsvRows(content: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var quoteClosed = false
        var i = 0

        fun finishField() {
            currentRow.add(field.toString())
            field.setLength(0)
            quoteClosed = false
        }

        fun finishRow() {
            finishField()
            rows.add(currentRow)
            currentRow = mutableListOf()
        }

        while (i < content.length) {
            val c = content[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < content.length && content[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                        quoteClosed = true
                    }
                } else {
                    field.append(c)
                }
            } else {
                when {
                    quoteClosed && c == delimiter -> finishField()
                    quoteClosed && c == '\n' -> finishRow()
                    quoteClosed && c.isWhitespace() -> Unit
                    quoteClosed -> throw IllegalArgumentException("unexpected character '$c' after a closing quote at character ${i + 1}")
                    c == '"' && field.isEmpty() -> inQuotes = true
                    c == '"' -> throw IllegalArgumentException("quote inside an unquoted field at character ${i + 1}")
                    c == delimiter -> finishField()
                    c == '\n' -> finishRow()
                    else -> field.append(c)
                }
            }
            i++
        }

        if (inQuotes) throw IllegalArgumentException("a quoted field was never closed")
        if (field.isNotEmpty() || currentRow.isNotEmpty() || quoteClosed) finishRow()
        return rows
    }
}
