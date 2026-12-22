package com.riyaz.rssmoneymanager

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Represents a separate financial ledger/account book owned by the same signed-in user
 * (for example: Personal, Business, Family). Each account has its own independent
 * transactions, wallets, categories, currency, budgets, goals, debts, recurring rules,
 * templates, and Smart Memory mappings.
 */
data class UserAccountBook(
    val id: String,
    val name: String,
    val icon: String = "👤",
    val colorHex: String = "#0D8BFF",
    val currencyCode: String = "LKR",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val transactionCount: Int = 0,
    val balanceMinor: Long = 0L
)

/**
 * Manages multiple independent financial accounts (books/ledgers) under a single signed-in user.
 *
 * Keeps Room `AppDatabase` and existing SharedPreferences as the fast offline-first source of
 * truth for the currently active account, while persisting snapshots of inactive accounts in
 * app-private storage (`filesDir/rss_account_books/`). This guarantees 100% compatibility with
 * all existing screens, widgets, and encrypted `.rmm` / RSS Core multi-device sync payloads.
 */
object AccountBookManager {
    private const val PREFS_NAME = "rss_account_books"
    private const val KEY_ACCOUNTS_JSON = "accounts_json"
    private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"
    const val DEFAULT_ACCOUNT_ID = "default"
    const val DEFAULT_ACCOUNT_NAME = "Personal"
    private const val BOOKS_DIR_NAME = "rss_account_books"

    val ACCOUNT_ICONS = listOf(
        "👤", "💼", "👨‍👩‍👧", "🏠", "🏪", "🚀", "🎯", "✈️", "💰", "📚", "🚗", "🌟"
    )

    val ACCOUNT_COLORS = listOf(
        "#0D8BFF", "#10B981", "#8B5CF6", "#F59E0B",
        "#EF4444", "#EC4899", "#06B6D4", "#6366F1"
    )

    val ACCOUNT_PRESETS = listOf(
        Triple("Personal", "👤", "#0D8BFF"),
        Triple("Business", "💼", "#8B5CF6"),
        Triple("Family", "👨‍👩‍👧", "#10B981"),
        Triple("Home", "🏠", "#F59E0B"),
        Triple("Shop", "🏪", "#EC4899"),
        Triple("Travel", "✈️", "#06B6D4")
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun booksDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, BOOKS_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun bookFile(context: Context, accountId: String): File {
        val safeId = accountId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { DEFAULT_ACCOUNT_ID }
        return File(booksDir(context), "book_$safeId.json")
    }

    @Synchronized
    fun ensureDefaultAccount(context: Context): List<UserAccountBook> {
        val loaded = loadAccountMetadata(context).toMutableList()
        if (loaded.isEmpty()) {
            val now = System.currentTimeMillis()
            val cur = CurrencyManager.getSelectedCurrency(context).code
            val defaultBook = UserAccountBook(
                id = DEFAULT_ACCOUNT_ID,
                name = DEFAULT_ACCOUNT_NAME,
                icon = "👤",
                colorHex = "#0D8BFF",
                currencyCode = cur,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            loaded.add(defaultBook)
            saveAccountMetadata(context, loaded, DEFAULT_ACCOUNT_ID)
        } else {
            val activeId = prefs(context).getString(KEY_ACTIVE_ACCOUNT_ID, "").orEmpty()
            if (activeId.isBlank() || loaded.none { it.id == activeId }) {
                saveAccountMetadata(context, loaded, loaded.first().id)
            }
        }
        return loaded
    }

    @Synchronized
    fun getActiveAccountId(context: Context): String {
        val all = ensureDefaultAccount(context)
        val stored = prefs(context).getString(KEY_ACTIVE_ACCOUNT_ID, "").orEmpty()
        return if (all.any { it.id == stored }) stored else all.first().id
    }

    @Synchronized
    fun getActiveAccount(context: Context): UserAccountBook {
        val all = getAllAccounts(context)
        val activeId = getActiveAccountId(context)
        return all.firstOrNull { it.id == activeId } ?: all.first()
    }

    @Synchronized
    fun getAllAccounts(context: Context): List<UserAccountBook> {
        // This method is called by screen rendering code on the Android main thread.
        // Do not synchronously query Room here: exportRoomTransactionsJson uses runBlocking,
        // which can wait for Robolectric/Android main-thread work and deadlock UI refreshes.
        // Account summaries are refreshed when saveActiveAccountSnapshot persists the
        // active workspace, while this accessor remains a fast metadata-only read.
        return ensureDefaultAccount(context)
    }

    /**
     * Snapshots the active Room + SharedPreferences workspace into the active account's book file
     * and updates its summary metadata (transaction count, balance, currency, updatedAtMillis).
     */
    @Synchronized
    fun saveActiveAccountSnapshot(context: Context): JSONObject {
        val all = ensureDefaultAccount(context).toMutableList()
        val activeId = getActiveAccountId(context)
        val snapshot = exportActiveWorkspaceJson(context)
        runCatching {
            bookFile(context, activeId).writeText(snapshot.toString())
        }
        val txCount = snapshot.optJSONArray("transactions")?.length() ?: 0
        val balance = snapshot.optLong("balanceMinor", 0L)
        val currency = snapshot.optString("currencyCode", CurrencyManager.getSelectedCurrency(context).code)
        val now = System.currentTimeMillis()
        for (i in all.indices) {
            if (all[i].id == activeId) {
                all[i] = all[i].copy(
                    currencyCode = currency.ifBlank { all[i].currencyCode },
                    transactionCount = txCount,
                    balanceMinor = balance,
                    updatedAtMillis = now
                )
            }
        }
        saveAccountMetadata(context, all, activeId)
        return snapshot
    }

    /**
     * Creates a brand-new separate financial account for the same signed-in user.
     * Saves the currently active account first so zero transactions or settings are ever lost.
     */
    @Synchronized
    fun createAccount(
        context: Context,
        name: String,
        icon: String = "💼",
        colorHex: String = "#8B5CF6",
        currencyCode: String = CurrencyManager.getSelectedCurrency(context).code,
        openingCashMinor: Long = 0L,
        switchImmediately: Boolean = true
    ): Result<UserAccountBook> = runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Account name cannot be empty." }

        // Save current active account snapshot before adding/switching
        saveActiveAccountSnapshot(context)
        val all = ensureDefaultAccount(context).toMutableList()
        require(all.none { it.name.equals(cleanName, ignoreCase = true) }) {
            "An account named \"$cleanName\" already exists."
        }

        val now = System.currentTimeMillis()
        val newId = "acc_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val resolvedCurrency = CurrencyManager.findByCode(currencyCode)?.code ?: "LKR"
        val resolvedIcon = icon.trim().ifBlank { "💼" }
        val resolvedColor = colorHex.trim().ifBlank { "#8B5CF6" }

        val freshWorkspace = buildFreshWorkspaceJson(resolvedCurrency, openingCashMinor)
        bookFile(context, newId).writeText(freshWorkspace.toString())

        val newBook = UserAccountBook(
            id = newId,
            name = cleanName,
            icon = resolvedIcon,
            colorHex = resolvedColor,
            currencyCode = resolvedCurrency,
            createdAtMillis = now,
            updatedAtMillis = now,
            transactionCount = 0,
            balanceMinor = openingCashMinor
        )
        all.add(newBook)

        val nextActiveId = if (switchImmediately) newId else getActiveAccountId(context)
        saveAccountMetadata(context, all, nextActiveId)

        if (switchImmediately) {
            applyWorkspaceJson(context, freshWorkspace)
        }
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
        newBook
    }

    /**
     * Switches the active financial account, persisting the outgoing account snapshot first
     * and atomically loading the target account's Room transactions, wallets, categories,
     * currency, budgets, goals, debts, recurring rules, and templates.
     */
    @Synchronized
    fun switchAccount(context: Context, targetAccountId: String): Result<UserAccountBook> = runCatching {
        val all = ensureDefaultAccount(context)
        val target = all.firstOrNull { it.id == targetAccountId }
            ?: error("Account not found.")
        val currentId = getActiveAccountId(context)
        if (currentId == targetAccountId) {
            return@runCatching getActiveAccount(context)
        }

        // Persist outgoing account cleanly
        saveActiveAccountSnapshot(context)

        // Load incoming account snapshot
        val file = bookFile(context, targetAccountId)
        val incomingWorkspace = if (file.exists()) {
            runCatching { JSONObject(file.readText()) }.getOrElse {
                buildFreshWorkspaceJson(target.currencyCode, 0L)
            }
        } else {
            buildFreshWorkspaceJson(target.currencyCode, 0L)
        }

        saveAccountMetadata(context, ensureDefaultAccount(context), targetAccountId)
        applyWorkspaceJson(context, incomingWorkspace)

        // Update active metadata timestamp without clobbering the loaded data
        val refreshed = getActiveAccount(context)
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
        refreshed
    }

    @Synchronized
    fun updateAccount(
        context: Context,
        accountId: String,
        newName: String,
        newIcon: String,
        newColorHex: String
    ): Result<UserAccountBook> = runCatching {
        val cleanName = newName.trim()
        require(cleanName.isNotEmpty()) { "Account name cannot be empty." }
        val all = ensureDefaultAccount(context).toMutableList()
        val idx = all.indexOfFirst { it.id == accountId }
        require(idx >= 0) { "Account not found." }
        require(all.none { it.id != accountId && it.name.equals(cleanName, ignoreCase = true) }) {
            "Another account named \"$cleanName\" already exists."
        }
        val updated = all[idx].copy(
            name = cleanName,
            icon = newIcon.trim().ifBlank { all[idx].icon },
            colorHex = newColorHex.trim().ifBlank { all[idx].colorHex },
            updatedAtMillis = System.currentTimeMillis()
        )
        all[idx] = updated
        saveAccountMetadata(context, all, getActiveAccountId(context))
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
        updated
    }

    @Synchronized
    fun deleteAccount(context: Context, accountId: String): Result<UserAccountBook> = runCatching {
        val all = ensureDefaultAccount(context).toMutableList()
        require(all.size > 1) { "You must keep at least one account." }
        val idx = all.indexOfFirst { it.id == accountId }
        require(idx >= 0) { "Account not found." }

        val activeId = getActiveAccountId(context)
        val remaining = all.filterNot { it.id == accountId }
        val nextActiveId = if (activeId == accountId) remaining.first().id else activeId

        if (activeId == accountId) {
            val nextBook = remaining.first()
            val file = bookFile(context, nextBook.id)
            val nextWorkspace = if (file.exists()) {
                runCatching { JSONObject(file.readText()) }.getOrElse {
                    buildFreshWorkspaceJson(nextBook.currencyCode, 0L)
                }
            } else {
                buildFreshWorkspaceJson(nextBook.currencyCode, 0L)
            }
            saveAccountMetadata(context, remaining, nextActiveId)
            applyWorkspaceJson(context, nextWorkspace)
        } else {
            saveAccountMetadata(context, remaining, nextActiveId)
        }

        runCatching { bookFile(context, accountId).delete() }
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
        getActiveAccount(context)
    }

    /**
     * Clears every local financial workspace while preserving sign-in, security and app settings.
     * Room history and the legacy app_state snapshot are both reset to prevent deleted transactions
     * from being reseeded after the next process restart.
     */
    @Synchronized
    fun clearAllLocalFinancialData(context: Context) {
        val appCtx = context.applicationContext
        val currency = CurrencyManager.getSelectedCurrency(appCtx).code
        val now = System.currentTimeMillis()
        booksDir(appCtx).listFiles()?.forEach { file ->
            if (file.isFile) check(file.delete()) { "Could not remove local account snapshot: ${file.name}" }
        }
        val defaultBook = UserAccountBook(
            id = DEFAULT_ACCOUNT_ID, name = DEFAULT_ACCOUNT_NAME, icon = "👤",
            colorHex = "#0D8BFF", currencyCode = currency,
            createdAtMillis = now, updatedAtMillis = now, transactionCount = 0, balanceMinor = 0L
        )
        saveAccountMetadata(appCtx, listOf(defaultBook), DEFAULT_ACCOUNT_ID)
        applyWorkspaceJson(appCtx, buildFreshWorkspaceJson(currency, 0L))
        val database = AppDatabase.getInstance(appCtx)
        runBlocking(Dispatchers.IO) {
            database.appStateDao().upsertState(
                AppStateEntity(balanceMinor = 0L, incomeMinor = 0L, expenseMinor = 0L, transactionsJson = "[]")
            )
        }
        File(appCtx.filesDir, "receipt_photos").deleteRecursively()
    }

    /**
     * Exports the currently active Room + SharedPreferences workspace as a self-contained JSONObject.
     */
    @Synchronized
    fun exportActiveWorkspaceJson(context: Context): JSONObject {
        val appCtx = context.applicationContext
        val mainPrefs = appCtx.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val dbTx = exportRoomTransactionsJson(appCtx)
        val prefTx = runCatching { JSONArray(mainPrefs.getString("transactions", "[]")) }.getOrDefault(JSONArray())
        val transactionsArray = if (dbTx.length() >= prefTx.length()) dbTx else prefTx

        val walletsArray = runCatching {
            JSONArray(mainPrefs.getString("wallets", mainPrefs.getString("wallets_json", "[]")))
        }.getOrDefault(JSONArray())

        val categoriesArray = runCatching {
            JSONArray(mainPrefs.getString("categories", mainPrefs.getString("categories_json", "[]")))
        }.getOrDefault(JSONArray())

        val computed = computeTotalsFromJson(walletsArray, transactionsArray)
        val storedBalance = mainPrefs.getLong("balanceMinor", 0L)
        val storedIncome = mainPrefs.getLong("incomeMinor", 0L)
        val storedExpense = mainPrefs.getLong("expenseMinor", 0L)

        val debtPrefs = appCtx.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
        val recPrefs = appCtx.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
        val smPrefs = appCtx.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE)
        val catStylePrefs = appCtx.getSharedPreferences("rss_category_styles", Context.MODE_PRIVATE)

        return JSONObject().apply {
            put("currencyCode", CurrencyManager.getSelectedCurrency(appCtx).code)
            put("transactions", transactionsArray)
            put("wallets", walletsArray)
            put("categories", categoriesArray)
            put("budgets", runCatching { JSONArray(mainPrefs.getString("budgets", "[]")) }.getOrDefault(JSONArray()))
            put("savingsGoals", runCatching { JSONArray(mainPrefs.getString("savingsGoals", "[]")) }.getOrDefault(JSONArray()))
            put("balanceMinor", if (transactionsArray.length() > 0 || walletsArray.length() > 0) computed.first else storedBalance)
            put("incomeMinor", if (transactionsArray.length() > 0) computed.second else storedIncome)
            put("expenseMinor", if (transactionsArray.length() > 0) computed.third else storedExpense)
            put("transactionTemplates", runCatching { JSONArray(mainPrefs.getString("transaction_templates_json", "[]")) }.getOrDefault(JSONArray()))
            put("debts", runCatching { JSONArray(debtPrefs.getString("debts_list", "[]")) }.getOrDefault(JSONArray()))
            put("recurring", runCatching { JSONArray(recPrefs.getString("recurring_schedules", "[]")) }.getOrDefault(JSONArray()))
            put("smartMemory", runCatching { JSONArray(smPrefs.getString("learned_mappings", "[]")) }.getOrDefault(JSONArray()))
            put("categoryStyles", runCatching { JSONObject(catStylePrefs.getString("custom_styles_json", "{}") ?: "{}") }.getOrDefault(JSONObject()))
            put("categoryParents", runCatching { JSONObject(catStylePrefs.getString("category_parents_json", "{}") ?: "{}") }.getOrDefault(JSONObject()))
            put("categoryTypes", runCatching { JSONObject(catStylePrefs.getString("category_types_json", "{}") ?: "{}") }.getOrDefault(JSONObject()))
        }
    }

    /**
     * Atomically writes a workspace snapshot into Room `AppDatabase`, all SharedPreferences stores,
     * `CategoryIconHelper`, and updates home-screen widgets.
     */
    @Synchronized
    fun applyWorkspaceJson(context: Context, workspace: JSONObject) {
        val appCtx = context.applicationContext
        val currencyCode = workspace.optString("currencyCode", "").trim()
        if (currencyCode.isNotBlank()) {
            CurrencyManager.setSelectedCurrency(appCtx, currencyCode, notifySync = false)
        }

        val transactionsArr = workspace.optJSONArray("transactions") ?: JSONArray()
        val walletsArr = workspace.optJSONArray("wallets") ?: defaultWalletsJson(0L)
        val categoriesArr = workspace.optJSONArray("categories") ?: JSONArray(CategoryIconHelper.DEFAULT_CATEGORIES)
        val budgetsArr = workspace.optJSONArray("budgets") ?: JSONArray()
        val goalsArr = workspace.optJSONArray("savingsGoals") ?: JSONArray()
        val templatesArr = workspace.optJSONArray("transactionTemplates") ?: JSONArray()

        val computed = computeTotalsFromJson(walletsArr, transactionsArr)
        val balanceMinor = if (workspace.has("balanceMinor") && transactionsArr.length() == 0 && walletsArr.length() == 0) {
            workspace.optLong("balanceMinor", 0L)
        } else {
            computed.first
        }
        val incomeMinor = if (transactionsArr.length() > 0) computed.second else workspace.optLong("incomeMinor", 0L)
        val expenseMinor = if (transactionsArr.length() > 0) computed.third else workspace.optLong("expenseMinor", 0L)

        restoreRoomTransactionsJson(appCtx, transactionsArr)

        appCtx.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit()
            .putString("transactions", transactionsArr.toString())
            .putString("wallets", walletsArr.toString())
            .putString("wallets_json", walletsArr.toString())
            .putString("categories", categoriesArr.toString())
            .putString("categories_json", categoriesArr.toString())
            .putString("budgets", budgetsArr.toString())
            .putString("savingsGoals", goalsArr.toString())
            .putString("transaction_templates_json", templatesArr.toString())
            .putLong("balanceMinor", balanceMinor)
            .putLong("incomeMinor", incomeMinor)
            .putLong("expenseMinor", expenseMinor)
            .apply()

        appCtx.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).edit()
            .putString("debts_list", (workspace.optJSONArray("debts") ?: JSONArray()).toString())
            .apply()

        appCtx.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit()
            .putString("recurring_schedules", (workspace.optJSONArray("recurring") ?: JSONArray()).toString())
            .apply()

        appCtx.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE).edit()
            .putString("learned_mappings", (workspace.optJSONArray("smartMemory") ?: JSONArray()).toString())
            .apply()

        val styleObj = workspace.optJSONObject("categoryStyles") ?: JSONObject()
        val parentObj = workspace.optJSONObject("categoryParents") ?: JSONObject()
        val typeObj = workspace.optJSONObject("categoryTypes") ?: JSONObject()
        appCtx.getSharedPreferences("rss_category_styles", Context.MODE_PRIVATE).edit()
            .putString("custom_styles_json", styleObj.toString())
            .putString("category_parents_json", parentObj.toString())
            .putString("category_types_json", typeObj.toString())
            .apply()

        CategoryIconHelper.reloadFromPrefs(appCtx)
        runCatching { DebtManager.getInstance(appCtx).reloadFromPrefs() }
        runCatching { RecurringTransactionManager.getInstance(appCtx).reloadFromPrefs() }
        runCatching { SmartMemoryManager.getInstance(appCtx).reloadFromPrefs() }
        runCatching { WidgetDataHelper.refreshAllWidgetsAsync(appCtx) }
        runCatching { RssMoneyWidgetProvider.updateAllWidgets(appCtx) }
    }

    /**
     * Exports ALL accounts (metadata + every account's full snapshot) for encrypted `.rmm` backups
     * and RSS Core multi-device cloud sync.
     */
    @Synchronized
    fun exportAllAccountsBundleJson(context: Context): JSONObject {
        val activeSnapshot = saveActiveAccountSnapshot(context)
        val all = getAllAccounts(context)
        val activeId = getActiveAccountId(context)

        val booksArr = JSONArray()
        val snapshotsObj = JSONObject()
        all.forEach { book ->
            booksArr.put(bookToJson(book))
            val snap = if (book.id == activeId) {
                activeSnapshot
            } else {
                val f = bookFile(context, book.id)
                if (f.exists()) {
                    runCatching { JSONObject(f.readText()) }.getOrElse {
                        buildFreshWorkspaceJson(book.currencyCode, 0L)
                    }
                } else {
                    buildFreshWorkspaceJson(book.currencyCode, 0L)
                }
            }
            snapshotsObj.put(book.id, snap)
        }

        return JSONObject().apply {
            put("activeAccountId", activeId)
            put("accountBooks", booksArr)
            put("accountSnapshots", snapshotsObj)
        }
    }

    /**
     * Restores ALL accounts and their snapshots from an encrypted `.rmm` backup or RSS Core cloud
     * payload, switching Room & SharedPreferences cleanly to the bundle's active account.
     */
    @Synchronized
    fun importAllAccountsBundleJson(context: Context, bundleData: JSONObject) {
        val booksArr = bundleData.optJSONArray("accountBooks")
        val snapshotsObj = bundleData.optJSONObject("accountSnapshots")
        if (booksArr == null || booksArr.length() == 0 || snapshotsObj == null) {
            // Single-account legacy payload: apply directly into current active account
            applyWorkspaceJson(context, bundleData)
            saveActiveAccountSnapshot(context)
            return
        }

        // Remove stale local book files first so deleted accounts don't linger
        runCatching {
            booksDir(context).listFiles()?.forEach { file ->
                if (file.name.startsWith("book_") && file.name.endsWith(".json")) {
                    file.delete()
                }
            }
        }

        val parsedBooks = mutableListOf<UserAccountBook>()
        for (i in 0 until booksArr.length()) {
            val obj = booksArr.optJSONObject(i) ?: continue
            val book = jsonToBook(obj) ?: continue
            parsedBooks.add(book)
            val snap = snapshotsObj.optJSONObject(book.id) ?: buildFreshWorkspaceJson(book.currencyCode, 0L)
            runCatching {
                bookFile(context, book.id).writeText(snap.toString())
            }
        }

        if (parsedBooks.isEmpty()) {
            applyWorkspaceJson(context, bundleData)
            saveActiveAccountSnapshot(context)
            return
        }

        val requestedActive = bundleData.optString("activeAccountId", "").trim()
        val resolvedActiveId = if (parsedBooks.any { it.id == requestedActive }) {
            requestedActive
        } else {
            parsedBooks.first().id
        }

        saveAccountMetadata(context, parsedBooks, resolvedActiveId)
        val activeSnapshot = snapshotsObj.optJSONObject(resolvedActiveId)
            ?: buildFreshWorkspaceJson(parsedBooks.first { it.id == resolvedActiveId }.currencyCode, 0L)
        applyWorkspaceJson(context, activeSnapshot)
        saveActiveAccountSnapshot(context)
    }

    /**
     * Safe multi-device merge when both devices made offline edits before syncing with RSS Core.
     * Preserves every account from both devices and unions all transactions (with exact dates/amounts),
     * wallets, categories, styles, budgets, goals, debts, recurring rules, and templates.
     */
    @Synchronized
    fun mergeWithRemoteBundle(context: Context, remoteData: JSONObject) {
        val localBundle = exportAllAccountsBundleJson(context)
        val localBooksArr = localBundle.optJSONArray("accountBooks") ?: JSONArray()
        val localSnaps = localBundle.optJSONObject("accountSnapshots") ?: JSONObject()
        val localActiveId = localBundle.optString("activeAccountId", DEFAULT_ACCOUNT_ID)

        val remoteBooksArr = remoteData.optJSONArray("accountBooks")
        val remoteSnaps = remoteData.optJSONObject("accountSnapshots")

        val mergedBooks = linkedMapOf<String, UserAccountBook>()
        val mergedSnapshots = linkedMapOf<String, JSONObject>()

        for (i in 0 until localBooksArr.length()) {
            val book = localBooksArr.optJSONObject(i)?.let(::jsonToBook) ?: continue
            mergedBooks[book.id] = book
            localSnaps.optJSONObject(book.id)?.let { mergedSnapshots[book.id] = it }
        }

        if (remoteBooksArr != null && remoteBooksArr.length() > 0 && remoteSnaps != null) {
            for (i in 0 until remoteBooksArr.length()) {
                val remoteBook = remoteBooksArr.optJSONObject(i)?.let(::jsonToBook) ?: continue
                val remoteSnap = remoteSnaps.optJSONObject(remoteBook.id)
                    ?: buildFreshWorkspaceJson(remoteBook.currencyCode, 0L)
                val existingBook = mergedBooks[remoteBook.id]
                val existingSnap = mergedSnapshots[remoteBook.id]
                if (existingBook == null || existingSnap == null) {
                    mergedBooks[remoteBook.id] = remoteBook
                    mergedSnapshots[remoteBook.id] = remoteSnap
                } else {
                    val combinedSnap = mergeWorkspaces(existingSnap, remoteSnap)
                    val txCount = combinedSnap.optJSONArray("transactions")?.length() ?: 0
                    val balance = combinedSnap.optLong("balanceMinor", 0L)
                    val newerBook = if (remoteBook.updatedAtMillis > existingBook.updatedAtMillis) remoteBook else existingBook
                    mergedBooks[remoteBook.id] = newerBook.copy(
                        transactionCount = txCount,
                        balanceMinor = balance,
                        updatedAtMillis = maxOf(existingBook.updatedAtMillis, remoteBook.updatedAtMillis)
                    )
                    mergedSnapshots[remoteBook.id] = combinedSnap
                }
            }
        } else {
            // Remote was a legacy single-account payload -> merge into default/active book
            val targetId = if (mergedBooks.containsKey(DEFAULT_ACCOUNT_ID)) DEFAULT_ACCOUNT_ID else localActiveId
            val existingSnap = mergedSnapshots[targetId] ?: exportActiveWorkspaceJson(context)
            mergedSnapshots[targetId] = mergeWorkspaces(existingSnap, remoteData)
        }

        val combinedBundle = JSONObject().apply {
            val outBooks = JSONArray()
            val outSnaps = JSONObject()
            mergedBooks.values.forEach { b ->
                outBooks.put(bookToJson(b))
                mergedSnapshots[b.id]?.let { outSnaps.put(b.id, it) }
            }
            val nextActive = if (mergedBooks.containsKey(localActiveId)) localActiveId else mergedBooks.keys.first()
            put("activeAccountId", nextActive)
            put("accountBooks", outBooks)
            put("accountSnapshots", outSnaps)
        }

        importAllAccountsBundleJson(context, combinedBundle)
    }

    /**
     * Returns true when this device has only the fresh empty default account with zero user records,
     * so RSS Core sync knows to pull existing cloud data instead of pushing an empty install.
     */
    @Synchronized
    fun isLocalWorkspaceEmpty(context: Context): Boolean {
        val all = ensureDefaultAccount(context)
        if (all.size > 1) return false

        val ws = exportActiveWorkspaceJson(context)
        val defaultWorkspace = buildFreshWorkspaceJson(
            CurrencyManager.getSelectedCurrency(context).code,
            0L
        )

        // An empty transaction list does NOT mean the workspace is disposable.
        // Wallets, categories, opening balances, templates and other setup can be
        // created before the first transaction. Treat any non-default local data
        // as user data so a first cloud pull cannot overwrite it.
        val nonEmptyArrays = listOf(
            "transactions",
            "budgets",
            "savingsGoals",
            "debts",
            "recurring",
            "smartMemory",
            "transactionTemplates"
        )
        if (nonEmptyArrays.any { key ->
                (ws.optJSONArray(key)?.length() ?: 0) > 0
            }
        ) return false

        val localWallets = ws.optJSONArray("wallets") ?: JSONArray()
        val defaultWallets = defaultWorkspace.optJSONArray("wallets") ?: JSONArray()
        // Older/brand-new installs may not have materialised the default wallet
        // preferences yet; an absent wallet list is still a fresh workspace.
        if (localWallets.length() > 0 && localWallets.toString() != defaultWallets.toString()) return false

        val localCategories = ws.optJSONArray("categories") ?: JSONArray()
        val defaultCategories = defaultWorkspace.optJSONArray("categories") ?: JSONArray()
        // A fresh install may not have persisted the built-in category list yet.
        // An absent/empty list is therefore equivalent to the built-in defaults,
        // not evidence of user-created workspace data.
        if (localCategories.length() > 0 && localCategories.toString() != defaultCategories.toString()) return false

        if (ws.optLong("balanceMinor", 0L) != 0L ||
            ws.optLong("incomeMinor", 0L) != 0L ||
            ws.optLong("expenseMinor", 0L) != 0L
        ) return false

        if ((ws.optJSONObject("categoryStyles")?.length() ?: 0) > 0 ||
            (ws.optJSONObject("categoryParents")?.length() ?: 0) > 0 ||
            (ws.optJSONObject("categoryTypes")?.length() ?: 0) > 0
        ) return false

        return true
    }

    /**
     * Resets all local accounts and workspace data cleanly (e.g., when switching to a brand-new user).
     */
    @Synchronized
    fun resetAllAccounts(context: Context) {
        runCatching {
            booksDir(context).listFiles()?.forEach { it.delete() }
        }
        prefs(context).edit().clear().apply()
        val fresh = buildFreshWorkspaceJson(CurrencyManager.getSelectedCurrency(context).code, 0L)
        applyWorkspaceJson(context, fresh)
        ensureDefaultAccount(context)
        saveActiveAccountSnapshot(context)
    }

    private fun mergeWorkspaces(local: JSONObject, remote: JSONObject): JSONObject {
        val mergedTx = mergeTransactionsJson(
            local.optJSONArray("transactions") ?: JSONArray(),
            remote.optJSONArray("transactions") ?: JSONArray()
        )
        val mergedWallets = mergeNamedObjectsJson(
            local.optJSONArray("wallets") ?: JSONArray(),
            remote.optJSONArray("wallets") ?: JSONArray(),
            keyField = "name"
        )
        val mergedCategories = mergeStringArraysJson(
            local.optJSONArray("categories") ?: JSONArray(),
            remote.optJSONArray("categories") ?: JSONArray()
        )
        val mergedBudgets = mergeNamedObjectsJson(
            local.optJSONArray("budgets") ?: JSONArray(),
            remote.optJSONArray("budgets") ?: JSONArray(),
            keyField = "category"
        )
        val mergedGoals = mergeNamedObjectsJson(
            local.optJSONArray("savingsGoals") ?: JSONArray(),
            remote.optJSONArray("savingsGoals") ?: JSONArray(),
            keyField = "name"
        )
        val mergedDebts = mergeNamedObjectsJson(
            local.optJSONArray("debts") ?: JSONArray(),
            remote.optJSONArray("debts") ?: JSONArray(),
            keyField = "id"
        )
        val mergedRecurring = mergeNamedObjectsJson(
            local.optJSONArray("recurring") ?: JSONArray(),
            remote.optJSONArray("recurring") ?: JSONArray(),
            keyField = "id"
        )
        val mergedSmartMemory = mergeNamedObjectsJson(
            local.optJSONArray("smartMemory") ?: JSONArray(),
            remote.optJSONArray("smartMemory") ?: JSONArray(),
            keyField = "normalizedDescription"
        )
        val mergedTemplates = mergeNamedObjectsJson(
            local.optJSONArray("transactionTemplates") ?: JSONArray(),
            remote.optJSONArray("transactionTemplates") ?: JSONArray(),
            keyField = "id"
        )
        val mergedStyles = mergeJsonObjects(
            remote.optJSONObject("categoryStyles"),
            local.optJSONObject("categoryStyles")
        )
        val mergedParents = mergeJsonObjects(
            remote.optJSONObject("categoryParents"),
            local.optJSONObject("categoryParents")
        )
        val mergedTypes = mergeJsonObjects(
            remote.optJSONObject("categoryTypes"),
            local.optJSONObject("categoryTypes")
        )

        val totals = computeTotalsFromJson(mergedWallets, mergedTx)
        val currency = local.optString("currencyCode", "").ifBlank {
            remote.optString("currencyCode", "LKR")
        }

        return JSONObject().apply {
            put("currencyCode", currency)
            put("transactions", mergedTx)
            put("wallets", mergedWallets)
            put("categories", mergedCategories)
            put("budgets", mergedBudgets)
            put("savingsGoals", mergedGoals)
            put("balanceMinor", totals.first)
            put("incomeMinor", totals.second)
            put("expenseMinor", totals.third)
            put("transactionTemplates", mergedTemplates)
            put("debts", mergedDebts)
            put("recurring", mergedRecurring)
            put("smartMemory", mergedSmartMemory)
            put("categoryStyles", mergedStyles)
            put("categoryParents", mergedParents)
            put("categoryTypes", mergedTypes)
        }
    }

    private fun mergeTransactionsJson(localArr: JSONArray, remoteArr: JSONArray): JSONArray {
        val bySignature = linkedMapOf<String, JSONObject>()
        fun signature(o: JSONObject): String {
            val type = o.optString("type", "")
            val ts = o.optLong("timestampMillis", 0L)
            val total = o.optLong("totalMinor", o.optLong("amount", 0L))
            val unit = o.optLong("unitMinor", total)
            val count = o.optLong("count", 1L)
            val desc = o.optString("description", "").trim().lowercase(Locale.US)
            val cat = o.optString("category", "").trim().lowercase(Locale.US)
            val wallet = o.optString("wallet", "").trim().lowercase(Locale.US)
            val memo = o.optString("memo", "").trim().lowercase(Locale.US)
            return "$type|$ts|$total|$unit|$count|$desc|$cat|$wallet|$memo"
        }
        for (i in 0 until remoteArr.length()) {
            val o = remoteArr.optJSONObject(i) ?: continue
            bySignature[signature(o)] = o
        }
        for (i in 0 until localArr.length()) {
            val o = localArr.optJSONObject(i) ?: continue
            bySignature[signature(o)] = o
        }
        val sorted = bySignature.values.sortedByDescending { it.optLong("timestampMillis", 0L) }
        val result = JSONArray()
        sorted.forEach { result.put(it) }
        return result
    }

    private fun mergeNamedObjectsJson(localArr: JSONArray, remoteArr: JSONArray, keyField: String): JSONArray {
        val map = linkedMapOf<String, JSONObject>()
        for (i in 0 until remoteArr.length()) {
            val o = remoteArr.optJSONObject(i) ?: continue
            val k = o.optString(keyField, "").trim().lowercase(Locale.US).ifBlank { o.toString() }
            map[k] = o
        }
        for (i in 0 until localArr.length()) {
            val o = localArr.optJSONObject(i) ?: continue
            val k = o.optString(keyField, "").trim().lowercase(Locale.US).ifBlank { o.toString() }
            map[k] = o
        }
        val result = JSONArray()
        map.values.forEach { result.put(it) }
        return result
    }

    private fun mergeStringArraysJson(localArr: JSONArray, remoteArr: JSONArray): JSONArray {
        val seen = linkedSetOf<String>()
        val result = JSONArray()
        fun addAll(arr: JSONArray) {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty() && seen.add(s.lowercase(Locale.US))) {
                    result.put(s)
                }
            }
        }
        addAll(localArr)
        addAll(remoteArr)
        return result
    }

    private fun mergeJsonObjects(base: JSONObject?, override: JSONObject?): JSONObject {
        val out = JSONObject()
        base?.keys()?.forEach { k -> out.put(k, base.get(k)) }
        override?.keys()?.forEach { k -> out.put(k, override.get(k)) }
        return out
    }

    private fun buildFreshWorkspaceJson(currencyCode: String, openingCashMinor: Long): JSONObject {
        return JSONObject().apply {
            put("currencyCode", currencyCode)
            put("transactions", JSONArray())
            put("wallets", defaultWalletsJson(openingCashMinor))
            put("categories", JSONArray(CategoryIconHelper.DEFAULT_CATEGORIES))
            put("budgets", JSONArray())
            put("savingsGoals", JSONArray())
            put("balanceMinor", openingCashMinor)
            put("incomeMinor", 0L)
            put("expenseMinor", 0L)
            put("transactionTemplates", JSONArray())
            put("debts", JSONArray())
            put("recurring", JSONArray())
            put("smartMemory", JSONArray())
            put("categoryStyles", JSONObject())
            put("categoryParents", JSONObject())
            put("categoryTypes", JSONObject())
        }
    }

    private fun defaultWalletsJson(openingCashMinor: Long): JSONArray = JSONArray().apply {
        put(JSONObject().apply {
            put("name", "Cash")
            put("type", "Cash")
            put("openingMinor", openingCashMinor)
        })
        put(JSONObject().apply {
            put("name", "Bank Account")
            put("type", "Bank")
            put("openingMinor", 0L)
        })
        put(JSONObject().apply {
            put("name", "Savings")
            put("type", "Savings")
            put("openingMinor", 0L)
        })
    }

    private data class LiveWorkspaceMetrics(
        val currencyCode: String,
        val transactionCount: Int,
        val balanceMinor: Long
    )

    private fun computeLiveWorkspaceMetrics(context: Context): LiveWorkspaceMetrics {
        val appCtx = context.applicationContext
        val mainPrefs = appCtx.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val currency = CurrencyManager.getSelectedCurrency(appCtx).code
        val dbTx = exportRoomTransactionsJson(appCtx)
        val txArr = if (dbTx.length() > 0) dbTx else runCatching {
            JSONArray(mainPrefs.getString("transactions", "[]"))
        }.getOrDefault(JSONArray())
        val walletsArr = runCatching {
            JSONArray(mainPrefs.getString("wallets", mainPrefs.getString("wallets_json", "[]")))
        }.getOrDefault(JSONArray())
        val totals = computeTotalsFromJson(walletsArr, txArr)
        val balance = if (txArr.length() > 0 || walletsArr.length() > 0) {
            totals.first
        } else {
            mainPrefs.getLong("balanceMinor", 0L)
        }
        return LiveWorkspaceMetrics(currency, txArr.length(), balance)
    }

    private fun computeTotalsFromJson(walletsArr: JSONArray, txArr: JSONArray): Triple<Long, Long, Long> {
        var openingTotal = 0L
        val excludedWallets = hashSetOf<String>()
        for (i in 0 until walletsArr.length()) {
            val w = walletsArr.optJSONObject(i) ?: continue
            val wName = w.optString("name", "").trim()
            if (w.optBoolean("excluded", false)) {
                if (wName.isNotEmpty()) excludedWallets.add(wName.lowercase(Locale.US))
            } else {
                openingTotal += w.optLong("openingMinor", 0L)
            }
        }
        var income = 0L
        var expense = 0L
        var txNetBalance = 0L
        for (i in 0 until txArr.length()) {
            val t = txArr.optJSONObject(i) ?: continue
            val type = t.optString("type", "Expense")
            val amount = t.optLong("totalMinor", t.optLong("amount", 0L))
            val walletName = t.optString("wallet", "").trim()
            val excluded = walletName.lowercase(Locale.US) in excludedWallets
            if (type.equals("Income", ignoreCase = true)) {
                income += amount
                if (!excluded) txNetBalance += amount
            } else if (type.equals("Expense", ignoreCase = true)) {
                expense += amount
                if (!excluded) txNetBalance -= amount
            }
        }
        return Triple(openingTotal + txNetBalance, income, expense)
    }

    private fun exportRoomTransactionsJson(context: Context): JSONArray = runCatching {
        val dao = AppDatabase.getInstance(context.applicationContext).transactionDao()
        val list = runBlocking { dao.getAllTransactionsSnapshot() }
        val arr = JSONArray()
        list.forEach { tx ->
            arr.put(JSONObject().apply {
                put("id", tx.id)
                put("type", tx.type)
                put("count", tx.count)
                put("unitMinor", tx.unitMinor)
                put("totalMinor", tx.amount)
                put("description", tx.description)
                put("category", tx.category)
                put("wallet", tx.wallet)
                put("memo", tx.memo)
                put("recurring", tx.recurring)
                put("timestampMillis", tx.date)
                put("items", runCatching { JSONArray(tx.itemsJson) }.getOrDefault(JSONArray()))
                val receiptFile = tx.photoPath.takeIf { it.isNotBlank() }?.let(::File)
                if (receiptFile != null && receiptFile.isFile && receiptFile.length() in 1..(5L * 1024L * 1024L)) {
                    put("photoDataBase64", Base64.encodeToString(receiptFile.readBytes(), Base64.NO_WRAP))
                }
                if (tx.walletSplitsJson.isNotBlank()) {
                    put("walletSplitsJson", tx.walletSplitsJson)
                }
            })
        }
        arr
    }.getOrDefault(JSONArray())

    private fun restoreRoomTransactionsJson(context: Context, arr: JSONArray) {
        BackupRestoreManager.restoreTransactionsToRoom(context, arr)
    }

    private fun restoreReceiptPhoto(context: Context, encodedPhoto: String): String {
        if (encodedPhoto.isBlank()) return ""
        return runCatching {
            val bytes = Base64.decode(encodedPhoto, Base64.DEFAULT)
            require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024)
            val directory = File(context.filesDir, "receipt_photos")
            check(directory.exists() || directory.mkdirs())
            val destination = File(directory, "receipt_${UUID.randomUUID()}.img")
            destination.writeBytes(bytes)
            destination.absolutePath
        }.getOrDefault("")
    }

    private fun loadAccountMetadata(context: Context): List<UserAccountBook> {
        val raw = prefs(context).getString(KEY_ACCOUNTS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    jsonToBook(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAccountMetadata(context: Context, books: List<UserAccountBook>, activeId: String) {
        val arr = JSONArray()
        books.forEach { arr.put(bookToJson(it)) }
        prefs(context).edit()
            .putString(KEY_ACCOUNTS_JSON, arr.toString())
            .putString(KEY_ACTIVE_ACCOUNT_ID, activeId)
            .apply()
    }

    private fun bookToJson(book: UserAccountBook): JSONObject = JSONObject().apply {
        put("id", book.id)
        put("name", book.name)
        put("icon", book.icon)
        put("colorHex", book.colorHex)
        put("currencyCode", book.currencyCode)
        put("createdAtMillis", book.createdAtMillis)
        put("updatedAtMillis", book.updatedAtMillis)
        put("transactionCount", book.transactionCount)
        put("balanceMinor", book.balanceMinor)
    }

    private fun jsonToBook(obj: JSONObject): UserAccountBook? {
        val id = obj.optString("id", "").trim()
        val name = obj.optString("name", "").trim()
        if (id.isEmpty() || name.isEmpty()) return null
        return UserAccountBook(
            id = id,
            name = name,
            icon = obj.optString("icon", "👤").ifBlank { "👤" },
            colorHex = obj.optString("colorHex", "#0D8BFF").ifBlank { "#0D8BFF" },
            currencyCode = obj.optString("currencyCode", "LKR").ifBlank { "LKR" },
            createdAtMillis = obj.optLong("createdAtMillis", 0L),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
            transactionCount = obj.optInt("transactionCount", 0),
            balanceMinor = obj.optLong("balanceMinor", 0L)
        )
    }
}
