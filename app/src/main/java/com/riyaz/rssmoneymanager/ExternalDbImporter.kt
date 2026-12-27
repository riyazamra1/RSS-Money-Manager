package com.riyaz.rssmoneymanager

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Restores SQLite `.db` backup files exported from other Money Manager / finance apps
 * (as well as generic SQLite finance databases) using Android's native read-only SQLite engine.
 * Automatically discovers Wallet, Category/Subcategory, Transaction, Goal, and Budget tables,
 * shows a restore preview, saves an encrypted `.rmm` emergency backup before destructive replace,
 * and syncs Room + SharedPreferences + Categories + Widgets.
 */
object ExternalDbImporter {

    data class ParsedDbWallet(
        val keyId: String,
        val name: String,
        val type: String,
        val openingMinor: Long,
        val excluded: Boolean,
        val currencyCode: String,
        val icon: String,
        val color: Int
    )

    data class ParsedDbCategory(
        val keyId: String,
        val name: String,
        val parentKeyOrName: String,
        val type: String, // "Expense" or "Income"
        val color: Int
    )

    data class ParsedDbTransaction(
        val type: String, // "Expense", "Income", "Transfer"
        val totalMinor: Long,
        val unitMinor: Long,
        val count: Long,
        val description: String,
        val category: String,
        val wallet: String,
        val toWallet: String,
        val memo: String,
        val recurring: Boolean,
        val timestampMillis: Long
    )

    data class DbPreviewResult(
        val isValid: Boolean,
        val message: String,
        val discoveredTables: List<String> = emptyList(),
        val wallets: List<ParsedDbWallet> = emptyList(),
        val categories: List<ParsedDbCategory> = emptyList(),
        val transactions: List<ParsedDbTransaction> = emptyList(),
        val goals: List<SavingsGoalRecord> = emptyList(),
        val budgets: List<BudgetRecord> = emptyList(),
        val parentCategoryLinks: Map<String, String> = emptyMap()
    )

    data class DbImportSummary(
        val importedTransactions: Int,
        val addedWallets: Int,
        val addedCategories: Int,
        val addedGoals: Int,
        val addedBudgets: Int,
        val mode: String
    )

    fun isSqliteDatabaseBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val header = String(bytes, 0, 15, StandardCharsets.US_ASCII)
        return header == "SQLite format 3"
    }

    fun inspectDatabaseUri(context: Context, uri: Uri): DbPreviewResult {
        val tempFile = File.createTempFile("rss_import_", ".db", context.cacheDir)
        return try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { out ->
                    input.copyTo(out)
                }
                true
            } ?: false
            if (!copied || !tempFile.exists() || tempFile.length() < 16L) {
                return DbPreviewResult(false, "Unable to read the selected .db file.")
            }

            val magic = ByteArray(16)
            tempFile.inputStream().use { it.read(magic) }
            if (!isSqliteDatabaseBytes(magic)) {
                return DbPreviewResult(
                    false,
                    "The selected file is not a valid SQLite (.db) database backup."
                )
            }

            inspectDatabaseFile(tempFile)
        } catch (e: Exception) {
            DbPreviewResult(false, "Failed to inspect .db backup: ${e.localizedMessage ?: "Invalid SQLite format"}")
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    fun inspectDatabaseFile(dbFile: File): DbPreviewResult {
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        return db.use { sqlite ->
            val tables = mutableListOf<String>()
            sqlite.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' AND name NOT LIKE 'room_%'",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    c.getString(0)?.takeIf { it.isNotBlank() }?.let { tables.add(it) }
                }
            }

            if (tables.isEmpty()) {
                return DbPreviewResult(false, "No user tables found inside the selected .db file.")
            }

            val walletTable = pickBestTable(
                tables,
                sqlite,
                listOf("wallet", "wallets", "account", "accounts"),
                requiredAnyCol = listOf("name", "title", "wallet_name", "account_name")
            )
            val categoryTable = pickBestTable(
                tables,
                sqlite,
                listOf("category", "categories", "cat"),
                requiredAnyCol = listOf("name", "title", "category_name")
            )
            val txTable = pickBestTable(
                tables,
                sqlite,
                listOf("transaction", "transactions", "record", "records", "entry", "entries", "expense", "expenses", "ledger", "history"),
                requiredAnyCol = listOf("amount", "total", "value", "money", "price", "totalminor")
            ) ?: tables.firstOrNull { t ->
                val cols = readColumns(sqlite, t)
                cols.any { it.contains("amount") || it.contains("money") || it.contains("value") || it.contains("total") } &&
                    cols.any { it.contains("date") || it.contains("time") || it.contains("created") }
            }

            if (txTable == null && walletTable == null && categoryTable == null) {
                return DbPreviewResult(
                    false,
                    "Unsupported .db structure. Tables found: ${tables.joinToString(", ")}",
                    discoveredTables = tables
                )
            }

            val wallets = if (walletTable != null) parseWallets(sqlite, walletTable) else emptyList()
            val walletNameById = wallets.associateBy({ it.keyId }, { it.name })

            val categories = if (categoryTable != null) parseCategories(sqlite, categoryTable) else emptyList()
            val catById = categories.associateBy { it.keyId }

            val parentLinks = mutableMapOf<String, String>()
            categories.forEach { cat ->
                if (cat.parentKeyOrName.isNotBlank()) {
                    val resolvedParent = catById[cat.parentKeyOrName]?.name
                        ?: categories.find { it.name.equals(cat.parentKeyOrName, ignoreCase = true) }?.name
                        ?: cat.parentKeyOrName
                    if (resolvedParent.isNotBlank() && !resolvedParent.equals(cat.name, ignoreCase = true)) {
                        parentLinks[cat.name] = resolvedParent
                    }
                }
            }

            val transactions = if (txTable != null) {
                parseTransactions(sqlite, txTable, walletNameById, catById)
            } else {
                emptyList()
            }

            val goalTable = pickBestTable(tables, sqlite, listOf("goal", "goals", "saving", "savings_goal", "savings_goals"))
            val goals = if (goalTable != null) parseGoals(sqlite, goalTable) else emptyList()

            val budgetTable = pickBestTable(tables, sqlite, listOf("budget", "budgets"))
            val budgets = if (budgetTable != null) parseBudgets(sqlite, budgetTable, catById) else emptyList()

            val expCount = transactions.count { it.type == "Expense" }
            val incCount = transactions.count { it.type == "Income" }
            val trCount = transactions.count { it.type == "Transfer" }

            DbPreviewResult(
                isValid = transactions.isNotEmpty() || wallets.isNotEmpty() || categories.isNotEmpty(),
                message = buildString {
                    append("SQLite .db verified: ")
                    append("${transactions.size} transactions ($expCount exp, $incCount inc, $trCount xfer)")
                    if (wallets.isNotEmpty()) append(", ${wallets.size} wallets")
                    if (categories.isNotEmpty()) append(", ${categories.size} categories")
                    if (goals.isNotEmpty()) append(", ${goals.size} goals")
                    if (budgets.isNotEmpty()) append(", ${budgets.size} budgets")
                    append(".")
                },
                discoveredTables = tables,
                wallets = wallets,
                categories = categories,
                transactions = transactions,
                goals = goals,
                budgets = budgets,
                parentCategoryLinks = parentLinks
            )
        }
    }

    fun applyDbImport(
        context: Context,
        preview: DbPreviewResult,
        replaceExisting: Boolean
    ): DbImportSummary {
        require(preview.isValid) { "No valid data found in .db backup." }

        // Save automatic encrypted emergency backup before modifying app state
        runCatching {
            val email = BackupRestoreManager.resolveCurrentUserEmail(context)
            val suffix = if (email.isNotBlank()) {
                MessageDigest.getInstance("SHA-256")
                    .digest(email.toByteArray(StandardCharsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                    .take(12)
            } else "guest"
            val emergencyFile = File(context.filesDir, "emergency_pre_db_restore_$suffix.rmm")
            emergencyFile.writeBytes(BackupRestoreManager.createEncryptedRmmBytes(context))
        }

        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val dao = AppDatabase.getInstance(context.applicationContext).transactionDao()

        // 1. Wallets
        val walletsList = if (replaceExisting && preview.wallets.isNotEmpty()) {
            mutableListOf()
        } else {
            loadExistingWallets(prefs)
        }
        var addedWallets = 0
        preview.wallets.forEach { w ->
            if (w.name.isNotBlank() && walletsList.none { it.optString("name").equals(w.name, ignoreCase = true) }) {
                walletsList.add(JSONObject().apply {
                    put("name", w.name)
                    put("type", w.type)
                    put("openingMinor", w.openingMinor)
                    put("icon", w.icon)
                    put("color", w.color)
                    put("excluded", w.excluded)
                    if (w.currencyCode.isNotBlank()) put("currencyCode", w.currencyCode)
                })
                addedWallets++
            }
        }
        preview.transactions.forEach { tx ->
            val candidates = if (tx.type == "Transfer") listOf(tx.wallet, tx.toWallet) else listOf(tx.wallet)
            candidates.forEach { wName ->
                val clean = wName.trim()
                if (clean.isNotBlank() && walletsList.none { it.optString("name").equals(clean, ignoreCase = true) }) {
                    val badge = CategoryIconHelper.badgeForWallet(clean)
                    walletsList.add(JSONObject().apply {
                        put("name", clean)
                        put("type", "General")
                        put("openingMinor", 0L)
                        put("icon", badge.emoji)
                        put("color", badge.accentColor)
                    })
                    addedWallets++
                }
            }
        }
        if (walletsList.isEmpty()) {
            walletsList.add(JSONObject().apply { put("name", "Cash"); put("type", "Cash"); put("openingMinor", 0L) })
        }
        val walletsArr = JSONArray().apply { walletsList.forEach { put(it) } }

        // 2. Categories & Hierarchy & Styles
        val catSet = linkedSetOf<String>()
        if (!replaceExisting) {
            runCatching {
                val arr = JSONArray(prefs.getString("categories", "[]") ?: "[]")
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { catSet.add(it) }
                }
            }
        }
        val beforeCatCount = catSet.size
        preview.categories.forEach { cat ->
            if (cat.name.isNotBlank()) {
                catSet.add(cat.name)
                CategoryIconHelper.setCategoryType(context, cat.name, cat.type)
                if (cat.color != 0) {
                    val defaultEmoji = CategoryIconHelper.suggestBadgeForName(cat.name).emoji
                    CategoryIconHelper.saveCustomStyle(context, cat.name, defaultEmoji, cat.color)
                }
            }
        }
        preview.parentCategoryLinks.forEach { (child, parent) ->
            catSet.add(child)
            catSet.add(parent)
            CategoryIconHelper.setParentCategory(context, child, parent)
        }
        preview.transactions.forEach { tx ->
            if (tx.type != "Transfer" && tx.category.isNotBlank()) {
                catSet.add(tx.category)
                if (tx.type == "Income") CategoryIconHelper.setCategoryType(context, tx.category, "Income")
            }
        }
        val addedCategories = (catSet.size - beforeCatCount).coerceAtLeast(0)
        val catsArr = JSONArray().apply { catSet.forEach { put(it) } }

        // 3. Transactions -> Room & Prefs
        val entities = preview.transactions.map { p ->
            val storedWallet = if (p.type == "Transfer" && p.toWallet.isNotBlank()) {
                "${p.wallet} → ${p.toWallet}"
            } else {
                p.wallet.ifBlank { walletsList.first().optString("name", "Cash") }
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
                itemsJson = "[]"
            )
        }

        runBlocking {
            if (replaceExisting) {
                dao.deleteAllTransactions()
            }
            entities.forEach { dao.insertTransaction(it) }
        }

        val finalTxList = runBlocking { dao.getAllTransactionsSnapshot() }
        val txJsonArr = JSONArray()
        var incMinor = 0L
        var expMinor = 0L
        finalTxList.forEach { t ->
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

        val payableManager = PayableManager.getInstance(context.applicationContext).also { it.reloadFromPrefs() }
        val paidByNormal = payableManager.paidByNormalWallet()
        val netBalance = walletsList.filter { !it.optBoolean("excluded", false) }.sumOf { w ->
            val wName = w.optString("name")
            if (w.optBoolean("payLaterEnabled", false)) {
                -payableManager.totalOutstandingForWallet(wName, finalTxList)
            } else {
                var bal = w.optLong("openingMinor", 0L) - (paidByNormal[wName.trim().lowercase(Locale.ROOT)] ?: 0L)
                finalTxList.forEach { t ->
                    bal += WalletSplitHelper.signedDeltaForWallet(
                        type = t.type,
                        targetWallet = wName,
                        totalMinor = t.amount,
                        walletField = t.wallet,
                        walletSplitsJson = t.walletSplitsJson
                    )
                }
                bal
            }
        }

        // 4. Optional Goals & Budgets
        val existingGoals = if (replaceExisting && preview.goals.isNotEmpty()) mutableListOf() else {
            runCatching { SavingsGoalRecord.fromJsonArray(prefs.getString("savingsGoals", "[]") ?: "[]") }.getOrDefault(mutableListOf())
        }
        var addedGoals = 0
        preview.goals.forEach { g ->
            if (existingGoals.none { it.name.equals(g.name, ignoreCase = true) }) {
                existingGoals.add(g)
                addedGoals++
            }
        }

        val existingBudgets = if (replaceExisting && preview.budgets.isNotEmpty()) mutableListOf() else {
            runCatching { BudgetRecord.fromJsonArray(prefs.getString("budgets", "[]") ?: "[]") }.getOrDefault(mutableListOf())
        }
        var addedBudgets = 0
        preview.budgets.forEach { b ->
            if (existingBudgets.none { it.name.equals(b.name, ignoreCase = true) }) {
                existingBudgets.add(b)
                addedBudgets++
            }
        }

        prefs.edit()
            .putString("wallets", walletsArr.toString())
            .putString("wallets_json", walletsArr.toString())
            .putString("categories", catsArr.toString())
            .putString("categories_json", catsArr.toString())
            .putString("transactions", txJsonArr.toString())
            .putString("savingsGoals", SavingsGoalRecord.toJsonArray(existingGoals).toString())
            .putString("budgets", BudgetRecord.toJsonArray(existingBudgets).toString())
            .putLong("incomeMinor", incMinor)
            .putLong("expenseMinor", expMinor)
            .putLong("balanceMinor", netBalance)
            .apply()

        runCatching { WidgetDataHelper.refreshAllWidgetsAsync(context) }
        runCatching { RssMoneyWidgetProvider.updateAllWidgets(context) }
        runCatching { RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true) }

        return DbImportSummary(
            importedTransactions = entities.size,
            addedWallets = addedWallets,
            addedCategories = addedCategories,
            addedGoals = addedGoals,
            addedBudgets = addedBudgets,
            mode = if (replaceExisting) "Replace All" else "Merge"
        )
    }

    private fun pickBestTable(
        tables: List<String>,
        db: SQLiteDatabase,
        preferredNames: List<String>,
        requiredAnyCol: List<String> = emptyList()
    ): String? {
        for (pref in preferredNames) {
            val match = tables.firstOrNull { t ->
                val lower = t.lowercase(Locale.US)
                lower == pref || lower == "${pref}s" || lower.contains(pref)
            }
            if (match != null) {
                if (requiredAnyCol.isEmpty()) return match
                val cols = readColumns(db, match)
                if (cols.any { c -> requiredAnyCol.any { req -> c.contains(req) } }) return match
            }
        }
        return null
    }

    private fun readColumns(db: SQLiteDatabase, table: String): List<String> {
        val cols = mutableListOf<String>()
        runCatching {
            db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0) cols.add(c.getString(nameIdx).lowercase(Locale.US))
                }
            }
        }
        return cols
    }

    private fun Cursor.col(vararg candidates: String): Int {
        for (cand in candidates) {
            val idx = columnNames.indexOfFirst { it.equals(cand, ignoreCase = true) }
            if (idx >= 0) return idx
        }
        for (cand in candidates) {
            val idx = columnNames.indexOfFirst { it.lowercase(Locale.US).replace("_", "").contains(cand.replace("_", "").lowercase(Locale.US)) }
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun Cursor.str(idx: Int): String = if (idx >= 0 && !isNull(idx)) runCatching { getString(idx)?.trim().orEmpty() }.getOrDefault("") else ""

    private fun Cursor.moneyMinor(idx: Int, colName: String = ""): Long {
        if (idx < 0 || isNull(idx)) return 0L
        val lowerCol = colName.lowercase(Locale.US)
        if (lowerCol.contains("minor") || lowerCol.contains("cents")) {
            return runCatching { getLong(idx) }.getOrDefault(0L)
        }
        val raw = str(idx)
        if (raw.isBlank()) return 0L
        val negative = raw.startsWith("-")
        val clean = raw.replace(Regex("[^0-9.]"), "")
        if (clean.isBlank()) return 0L
        val minor = runCatching {
            BigDecimal(clean).setScale(2, RoundingMode.HALF_UP).multiply(BigDecimal(100)).toLong()
        }.getOrDefault(0L)
        return if (negative) -minor else minor
    }

    private fun parseWallets(db: SQLiteDatabase, table: String): List<ParsedDbWallet> {
        val out = mutableListOf<ParsedDbWallet>()
        runCatching {
            db.rawQuery("SELECT * FROM `$table`", null).use { c ->
                val idIdx = c.col("id", "_id", "wallet_id", "account_id", "uid")
                val nameIdx = c.col("name", "title", "wallet_name", "account_name")
                val typeIdx = c.col("type", "account_type", "wallet_type")
                val balIdx = c.col("initial_amount", "initial_balance", "openingMinor", "opening_balance", "init_amount", "balance", "amount")
                val excIdx = c.col("exclude", "excluded", "is_excluded")
                val curIdx = c.col("currency", "currency_code")
                val colorIdx = c.col("color", "color_hex", "accent_color")

                while (c.moveToNext()) {
                    val name = c.str(nameIdx)
                    if (name.isBlank()) continue
                    val idStr = c.str(idIdx).ifBlank { name }
                    val rawType = c.str(typeIdx)
                    val typeLabel = when {
                        rawType == "0" || rawType.contains("general", true) -> "General"
                        rawType == "1" || rawType.contains("credit", true) -> "Credit card"
                        rawType.contains("cash", true) -> "Cash"
                        rawType.contains("bank", true) -> "Bank"
                        rawType.contains("saving", true) -> "Savings"
                        rawType.isNotBlank() -> rawType
                        else -> "General"
                    }
                    val balName = if (balIdx >= 0) c.getColumnName(balIdx) else ""
                    val openingMinor = c.moneyMinor(balIdx, balName)
                    val excRaw = c.str(excIdx).lowercase(Locale.US)
                    val excluded = excRaw == "1" || excRaw == "true"
                    val parsedColor = parseColorValue(c.str(colorIdx))
                    val badge = CategoryIconHelper.badgeForWallet(name, customColor = parsedColor)
                    out.add(
                        ParsedDbWallet(
                            keyId = idStr,
                            name = name,
                            type = typeLabel,
                            openingMinor = openingMinor,
                            excluded = excluded,
                            currencyCode = c.str(curIdx),
                            icon = badge.emoji,
                            color = badge.accentColor
                        )
                    )
                }
            }
        }
        return out
    }

    private fun parseCategories(db: SQLiteDatabase, table: String): List<ParsedDbCategory> {
        val out = mutableListOf<ParsedDbCategory>()
        runCatching {
            db.rawQuery("SELECT * FROM `$table`", null).use { c ->
                val idIdx = c.col("id", "_id", "category_id", "cat_id")
                val nameIdx = c.col("name", "title", "category_name")
                val parentIdx = c.col("parent_id", "parent", "parent_category_id", "parent_category")
                val typeIdx = c.col("type", "category_type", "is_income")
                val colorIdx = c.col("color", "color_hex", "accent_color")

                while (c.moveToNext()) {
                    val name = c.str(nameIdx)
                    if (name.isBlank()) continue
                    val idStr = c.str(idIdx).ifBlank { name }
                    val parentStr = c.str(parentIdx).takeIf { it != "0" && it != "-1" }.orEmpty()
                    val rawType = c.str(typeIdx).lowercase(Locale.US)
                    val catType = if (rawType == "1" || rawType.contains("income") || rawType == "inc") "Income" else "Expense"
                    val color = parseColorValue(c.str(colorIdx))
                    out.add(ParsedDbCategory(idStr, name, parentStr, catType, color))
                }
            }
        }
        return out
    }

    private fun parseTransactions(
        db: SQLiteDatabase,
        table: String,
        walletById: Map<String, String>,
        catById: Map<String, ParsedDbCategory>
    ): List<ParsedDbTransaction> {
        val out = mutableListOf<ParsedDbTransaction>()
        runCatching {
            db.rawQuery("SELECT * FROM `$table`", null).use { c ->
                val typeIdx = c.col("type", "tx_type", "transaction_type", "kind")
                val amountIdx = c.col("totalMinor", "total_minor", "total_amount", "amount", "value", "money", "price")
                val unitIdx = c.col("unitMinor", "unit_minor", "unit_amount")
                val countIdx = c.col("count", "qty", "quantity")
                val descIdx = c.col("description", "title", "name", "payee", "details")
                val catIdx = c.col("category_id", "cat_id", "category", "category_name")
                val walletIdx = c.col("wallet_id", "account_id", "from_wallet_id", "from_account_id", "wallet", "account")
                val toWalletIdx = c.col("to_wallet_id", "to_account_id", "target_wallet_id", "to_wallet", "to_account")
                val memoIdx = c.col("memo", "note", "notes", "remark", "comment")
                val dateIdx = c.col("date", "timestampMillis", "timestamp", "created_at", "time")
                val recIdx = c.col("recurring", "is_recurring", "repeat")

                while (c.moveToNext()) {
                    val amtColName = if (amountIdx >= 0) c.getColumnName(amountIdx) else ""
                    val rawMinor = c.moneyMinor(amountIdx, amtColName)
                    val countVal = c.str(countIdx).toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                    val unitMinor = if (unitIdx >= 0) kotlin.math.abs(c.moneyMinor(unitIdx, c.getColumnName(unitIdx))) else kotlin.math.abs(rawMinor)
                    val totalMinor = kotlin.math.abs(rawMinor).takeIf { it > 0L } ?: (unitMinor * countVal)
                    if (totalMinor <= 0L) continue

                    val catKey = c.str(catIdx)
                    val resolvedCatObj = catById[catKey]
                    val catName = resolvedCatObj?.name ?: catKey.ifBlank { "Other" }

                    val rawType = c.str(typeIdx).lowercase(Locale.US)
                    val toWalletRaw = c.str(toWalletIdx)
                    val toWalletName = walletById[toWalletRaw] ?: toWalletRaw.takeIf { it != "0" && it != "-1" }.orEmpty()

                    val typeLabel = when {
                        rawType == "2" || rawType.contains("transfer") || toWalletName.isNotBlank() -> "Transfer"
                        rawType == "1" || rawType.contains("income") || rawType == "inc" || (resolvedCatObj?.type == "Income" && rawType.isBlank()) -> "Income"
                        rawType == "0" || rawType.contains("expense") || rawType == "exp" -> "Expense"
                        rawMinor > 0 && rawType.isBlank() && typeIdx < 0 -> "Income"
                        else -> "Expense"
                    }

                    val walletRaw = c.str(walletIdx)
                    val walletName = walletById[walletRaw] ?: walletRaw.ifBlank { "Cash" }
                    val memo = c.str(memoIdx)
                    val desc = c.str(descIdx).ifBlank {
                        if (typeLabel == "Transfer") "Transfer" else memo.ifBlank { catName }
                    }
                    val recRaw = c.str(recIdx).lowercase(Locale.US)
                    val recurring = recRaw == "1" || recRaw == "true"
                    val ts = parseDbDate(c.str(dateIdx))

                    out.add(
                        ParsedDbTransaction(
                            type = typeLabel,
                            totalMinor = totalMinor,
                            unitMinor = if (unitMinor > 0L) unitMinor else totalMinor,
                            count = countVal,
                            description = desc,
                            category = if (typeLabel == "Transfer") "Transfer" else catName,
                            wallet = walletName,
                            toWallet = toWalletName,
                            memo = memo,
                            recurring = recurring,
                            timestampMillis = ts
                        )
                    )
                }
            }
        }
        return out
    }

    private fun parseGoals(db: SQLiteDatabase, table: String): List<SavingsGoalRecord> {
        val out = mutableListOf<SavingsGoalRecord>()
        runCatching {
            db.rawQuery("SELECT * FROM `$table`", null).use { c ->
                val nameIdx = c.col("name", "title")
                val targetIdx = c.col("target_amount", "targetMinor", "target", "goal_amount", "amount")
                val savedIdx = c.col("saved_amount", "savedMinor", "saved", "current_amount")
                val dateIdx = c.col("target_date", "targetDate", "end_date")
                val colorIdx = c.col("color")
                while (c.moveToNext()) {
                    val name = c.str(nameIdx)
                    if (name.isBlank()) continue
                    val targetMinor = kotlin.math.abs(c.moneyMinor(targetIdx, if (targetIdx >= 0) c.getColumnName(targetIdx) else ""))
                    val savedMinor = kotlin.math.abs(c.moneyMinor(savedIdx, if (savedIdx >= 0) c.getColumnName(savedIdx) else ""))
                    if (targetMinor <= 0L) continue
                    val color = parseColorValue(c.str(colorIdx))
                    val badge = CategoryIconHelper.badgeForName(name, color)
                    out.add(
                        SavingsGoalRecord(
                            name = name,
                            targetMinor = targetMinor,
                            currentMinor = savedMinor,
                            targetDate = c.str(dateIdx),
                            icon = badge.emoji,
                            color = badge.accentColor
                        )
                    )
                }
            }
        }
        return out
    }

    private fun parseBudgets(db: SQLiteDatabase, table: String, catById: Map<String, ParsedDbCategory>): List<BudgetRecord> {
        val out = mutableListOf<BudgetRecord>()
        runCatching {
            db.rawQuery("SELECT * FROM `$table`", null).use { c ->
                val nameIdx = c.col("name", "title")
                val limitIdx = c.col("amount", "limitMinor", "limit", "budget_amount")
                val catIdx = c.col("category_id", "category")
                val colorIdx = c.col("color")
                while (c.moveToNext()) {
                    val catKey = c.str(catIdx)
                    val resolvedCat = catById[catKey]?.name ?: catKey
                    val name = c.str(nameIdx).ifBlank { resolvedCat.ifBlank { "Budget" } }
                    val limitMinor = kotlin.math.abs(c.moneyMinor(limitIdx, if (limitIdx >= 0) c.getColumnName(limitIdx) else ""))
                    if (limitMinor <= 0L) continue
                    val color = parseColorValue(c.str(colorIdx))
                    val badge = CategoryIconHelper.badgeForName(resolvedCat.ifBlank { name }, color)
                    out.add(
                        BudgetRecord(
                            name = name,
                            category = resolvedCat,
                            limitMinor = limitMinor,
                            icon = badge.emoji,
                            color = badge.accentColor
                        )
                    )
                }
            }
        }
        return out
    }

    private fun CategoryIconHelper.badgeForName(name: String, customColor: Int): CategoryBadge {
        val base = suggestBadgeForName(name)
        val finalColor = if (customColor != 0) customColor else base.accentColor
        return CategoryBadge(base.emoji, finalColor, softTintFromAccent(finalColor))
    }

    private fun parseColorValue(raw: String): Int {
        if (raw.isBlank()) return 0
        raw.toIntOrNull()?.let { return it }
        if (raw.startsWith("#")) {
            return runCatching { android.graphics.Color.parseColor(raw) }.getOrDefault(0)
        }
        return 0
    }

    private fun parseDbDate(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        raw.toLongOrNull()?.let { num ->
            return when {
                num > 100_000_000_000L -> num
                num > 1_000_000_000L -> num * 1000L
                else -> System.currentTimeMillis()
            }
        }
        val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd", "dd/MM/yyyy HH:mm", "dd/MM/yyyy")
        for (f in formats) {
            runCatching {
                val sdf = SimpleDateFormat(f, Locale.US)
                sdf.isLenient = false
                val d = sdf.parse(raw)
                if (d != null) return d.time
            }
        }
        return System.currentTimeMillis()
    }

    private fun loadExistingWallets(prefs: android.content.SharedPreferences): MutableList<JSONObject> {
        val list = mutableListOf<JSONObject>()
        val raw = prefs.getString("wallets", prefs.getString("wallets_json", "[]")).orEmpty()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(it) }
            }
        }
        return list
    }
}
