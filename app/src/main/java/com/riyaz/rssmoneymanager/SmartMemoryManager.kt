package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SmartMemoryEntry(
    val normalizedKey: String,
    val sampleDescription: String,
    var category: String,
    var usageCount: Int,
    var lastUsedMillis: Long,
    var lastUnitAmountMinor: Long = 0L,
    var lastTotalAmountMinor: Long = 0L,
    var transactionType: String = "",
    var lastCount: Long = 1L,
    var wallet: String = "",
    var memo: String = "",
    var recurring: Boolean = false,
    var itemsJson: String = "[]",
    var walletSplitsJson: String = "",
    var currencyCode: String = "LKR",
    var exchangeRateToLkrScaled: Long = 100_000_000L,
    var parentCategory: String = ""
)

class SmartMemoryManager(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val memory = mutableMapOf<String, SmartMemoryEntry>()

    init {
        loadMemory()
    }

    @Synchronized
    fun reloadFromPrefs() {
        loadMemory()
    }

    private fun splitCategoryPath(rawCategory: String, explicitParent: String, txType: String?): Pair<String, String> {
        val clean = rawCategory.trim()
        val slashIdx = clean.indexOf('/')
        val angleIdx = clean.indexOf('›')
        val sepIdx = when {
            slashIdx > 0 -> slashIdx
            angleIdx > 0 -> angleIdx
            else -> -1
        }
        if (sepIdx > 0 && sepIdx < clean.lastIndex) {
            val parsedParent = clean.substring(0, sepIdx).trim()
            val parsedChild = clean.substring(sepIdx + 1).trim()
            return parsedChild to explicitParent.trim().ifBlank { parsedParent }
        }
        val resolvedParent = explicitParent.trim().ifBlank {
            CategoryIconHelper.getParentCategory(context, clean, txType?.takeIf { it.isNotBlank() })
        }
        return clean to resolvedParent
    }

    @Synchronized
    fun learn(
        description: String,
        category: String,
        unitAmountMinor: Long = 0L,
        parentCategory: String = ""
    ) {
        val norm = normalize(description)
        val (cleanCat, resolvedParent) = splitCategoryPath(category, parentCategory, null)
        val hasValidCategory = cleanCat.isNotBlank() && !cleanCat.equals("Uncategorized", ignoreCase = true)
        if (norm.isBlank() || (!hasValidCategory && unitAmountMinor <= 0L)) {
            return
        }

        val resolvedCategory = if (hasValidCategory) cleanCat else "Other"
        val cleanDesc = description.trim()
        val existing = memory[norm]
        val now = System.currentTimeMillis()
        if (existing != null) {
            if (hasValidCategory) {
                if (existing.category.equals(resolvedCategory, ignoreCase = true)) {
                    existing.usageCount++
                    existing.lastUsedMillis = now
                } else {
                    // User corrected category — shift to new category with priority
                    existing.category = resolvedCategory
                    existing.usageCount = (existing.usageCount / 2).coerceAtLeast(1) + 1
                    existing.lastUsedMillis = now
                }
                existing.parentCategory = resolvedParent
            } else {
                existing.usageCount++
                existing.lastUsedMillis = now
            }
            if (cleanDesc.isNotBlank()) {
                existing.sampleDescription = cleanDesc
            }
            if (unitAmountMinor > 0L) {
                existing.lastUnitAmountMinor = unitAmountMinor
            }
        } else {
            memory[norm] = SmartMemoryEntry(
                normalizedKey = norm,
                sampleDescription = cleanDesc,
                category = resolvedCategory,
                usageCount = 1,
                lastUsedMillis = now,
                lastUnitAmountMinor = unitAmountMinor.coerceAtLeast(0L),
                parentCategory = if (hasValidCategory) resolvedParent else ""
            )
        }
        saveMemory()
    }

    /**
     * One-time backfill of remembered unit amounts from historical Room transactions so items
     * entered before Smart Memory amount learning was enabled also auto-fill smoothly.
     */
    @Synchronized
    fun backfillAmountsFromTransactionsOnce(transactions: List<Transaction>) {
        val amountBackfillDone = prefs.getBoolean(KEY_AMOUNTS_BACKFILLED, false)
        val profileBackfillDone = prefs.getBoolean(KEY_PROFILES_BACKFILLED, false)
        if (amountBackfillDone && profileBackfillDone) return
        if (transactions.isEmpty()) return

        var changed = false
        transactions
            .filter { it.type != "Transfer" }
            .sortedBy { it.date }
            .forEach { tx ->
                val norm = normalize(tx.description)
                val unitMinor = if (tx.unitMinor > 0L) tx.unitMinor else tx.amount
                if (norm.isNotBlank()) {
                    val existing = memory[norm]
                    val entry = existing ?: SmartMemoryEntry(
                        normalizedKey = norm,
                        sampleDescription = tx.description.trim(),
                        category = tx.category.trim().ifBlank { "Other" },
                        usageCount = 1,
                        lastUsedMillis = tx.date
                    ).also { memory[norm] = it }
                    if (!amountBackfillDone && unitMinor > 0L && entry.lastUnitAmountMinor <= 0L) {
                        entry.lastUnitAmountMinor = unitMinor
                        changed = true
                    }
                    if (!profileBackfillDone) {
                        entry.lastTotalAmountMinor = tx.amount
                        entry.transactionType = tx.type
                        entry.lastCount = tx.count.coerceAtLeast(1L)
                        entry.wallet = tx.wallet
                        entry.memo = tx.memo
                        entry.recurring = tx.recurring
                        entry.itemsJson = tx.itemsJson
                        entry.walletSplitsJson = tx.walletSplitsJson
                        entry.currencyCode = tx.currencyCode
                        entry.exchangeRateToLkrScaled = tx.exchangeRateToLkrScaled
                        entry.lastUnitAmountMinor = unitMinor.coerceAtLeast(entry.lastUnitAmountMinor)
                        entry.lastUsedMillis = tx.date
                        val (_, pCat) = splitCategoryPath(tx.category, "", tx.type)
                        if (pCat.isNotBlank()) entry.parentCategory = pCat
                        changed = true
                    }
                }
            }

        if (changed) {
            saveMemory()
        }
        prefs.edit()
            .putBoolean(KEY_AMOUNTS_BACKFILLED, true)
            .putBoolean(KEY_PROFILES_BACKFILLED, true)
            .apply()
    }

    /** Learn the complete reusable transaction profile after a transaction is saved. */
    @Synchronized
    fun learnTransaction(transaction: Transaction) {
        if (transaction.type == "Transfer") return
        val unitMinor = transaction.unitMinor.takeIf { it > 0L } ?: transaction.amount
        val (cleanCat, parentCat) = splitCategoryPath(transaction.category, "", transaction.type)
        learn(transaction.description, cleanCat, unitMinor, parentCat)
        val entry = memory[normalize(transaction.description)] ?: return
        entry.lastTotalAmountMinor = transaction.amount
        entry.transactionType = transaction.type
        entry.lastCount = transaction.count.coerceAtLeast(1L)
        entry.wallet = transaction.wallet
        entry.memo = transaction.memo
        entry.recurring = transaction.recurring
        entry.itemsJson = transaction.itemsJson
        entry.walletSplitsJson = transaction.walletSplitsJson
        entry.currencyCode = transaction.currencyCode
        entry.exchangeRateToLkrScaled = transaction.exchangeRateToLkrScaled
        entry.lastUsedMillis = transaction.date
        if (parentCat.isNotBlank()) {
            entry.parentCategory = parentCat
        }
        saveMemory()
    }

    @Synchronized
    fun suggest(description: String): SmartMemoryEntry? {
        val norm = normalize(description)
        if (norm.isBlank()) return null

        // 1. Direct exact match
        memory[norm]?.let { return it }

        // 2. Prefix match (prioritize saved entries starting with typed prefix, e.g. "cig" -> "cigarette")
        val prefixMatches = memory.values.filter { it.normalizedKey.startsWith(norm) }
        if (prefixMatches.isNotEmpty()) {
            return prefixMatches.maxWithOrNull(
                compareBy<SmartMemoryEntry> { it.usageCount }
                    .thenBy { it.lastUsedMillis }
            )
        }

        // 3. Substring matching
        val candidates = memory.values.filter {
            norm.contains(it.normalizedKey) || it.normalizedKey.contains(norm)
        }
        if (candidates.isNotEmpty()) {
            return candidates.maxWithOrNull(
                compareBy<SmartMemoryEntry> { it.usageCount }
                    .thenBy { it.lastUsedMillis }
            )
        }

        // 4. Word-level token match
        val tokens = norm.split(Regex("\\s+")).filter { it.length >= 3 }
        for (token in tokens) {
            val tokenMatch = memory.values.filter { it.normalizedKey.contains(token) }
                .maxWithOrNull(compareBy<SmartMemoryEntry> { it.usageCount })
            if (tokenMatch != null) {
                return tokenMatch
            }
        }

        return null
    }

    @Synchronized
    fun suggestCategory(description: String): String? = suggest(description)?.category

    /**
     * High-precision match for auto-filling unit amount so partial short typing (1-2 chars)
     * never misfires, while exact matches, emoji/case variants, or 3+ char prefixes fill cleanly.
     */
    @Synchronized
    fun suggestAmountEntry(description: String): SmartMemoryEntry? {
        val norm = normalize(description)
        if (norm.isBlank()) return null

        // 1. Direct exact match (e.g. "cigarette" == "Cigarette 🚬")
        memory[norm]?.takeIf { it.lastUnitAmountMinor > 0L }?.let { return it }

        if (norm.length < 3) return null

        // 2. High-confidence prefix match or full-key containment (e.g. "cigar" -> "cigarette")
        val prefixCandidates = memory.values.filter { entry ->
            entry.lastUnitAmountMinor > 0L && (
                entry.normalizedKey.startsWith(norm) ||
                    norm.startsWith(entry.normalizedKey)
                )
        }
        if (prefixCandidates.isNotEmpty()) {
            return prefixCandidates.maxWithOrNull(
                compareBy<SmartMemoryEntry> { it.usageCount }
                    .thenBy { it.lastUsedMillis }
            )
        }

        return null
    }

    @Synchronized
    fun suggestAmountMinor(description: String): Long? =
        suggestAmountEntry(description)?.lastUnitAmountMinor?.takeIf { it > 0L }

    @Synchronized
    fun getAll(): List<SmartMemoryEntry> {
        return memory.values.sortedWith(
            compareByDescending<SmartMemoryEntry> { it.usageCount }
                .thenByDescending { it.lastUsedMillis }
        )
    }

    @Synchronized
    fun remove(key: String) {
        memory.remove(key)
        saveMemory()
    }

    @Synchronized
    fun clear() {
        memory.clear()
        saveMemory()
    }

    private fun normalize(input: String): String {
        return input.trim()
            .lowercase()
            // Strip emojis and punctuation, keeping letters, digits, and spaces
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun loadMemory() {
        memory.clear()
        val raw = prefs.getString(KEY_MAPPINGS, null) ?: return
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val key = obj.getString("key")
                val sample = obj.optString("sample", key)
                val cat = obj.getString("cat")
                val count = obj.optInt("count", 1)
                val time = obj.optLong("time", System.currentTimeMillis())
                val unitMinor = obj.optLong("unitMinor", 0L)
                memory[key] = SmartMemoryEntry(
                    normalizedKey = key,
                    sampleDescription = sample,
                    category = cat,
                    usageCount = count,
                    lastUsedMillis = time,
                    lastUnitAmountMinor = unitMinor,
                    lastTotalAmountMinor = obj.optLong("totalMinor", 0L),
                    transactionType = obj.optString("type", ""),
                    lastCount = obj.optLong("countValue", 1L).coerceAtLeast(1L),
                    wallet = obj.optString("wallet", ""),
                    memo = obj.optString("memo", ""),
                    recurring = obj.optBoolean("recurring", false),
                    itemsJson = obj.optString("itemsJson", "[]"),
                    walletSplitsJson = obj.optString("walletSplitsJson", ""),
                    currencyCode = obj.optString("currencyCode", "LKR"),
                    exchangeRateToLkrScaled = obj.optLong("exchangeRateToLkrScaled", 100_000_000L),
                    parentCategory = obj.optString("parentCat", "")
                )
            }
        } catch (_: Exception) {
            memory.clear()
        }
    }

    private fun saveMemory() {
        val array = JSONArray()
        memory.values.forEach { entry ->
            array.put(JSONObject().apply {
                put("key", entry.normalizedKey)
                put("sample", entry.sampleDescription)
                put("cat", entry.category)
                put("count", entry.usageCount)
                put("time", entry.lastUsedMillis)
                put("unitMinor", entry.lastUnitAmountMinor)
                put("totalMinor", entry.lastTotalAmountMinor)
                put("type", entry.transactionType)
                put("countValue", entry.lastCount)
                put("wallet", entry.wallet)
                put("memo", entry.memo)
                put("recurring", entry.recurring)
                put("itemsJson", entry.itemsJson)
                put("walletSplitsJson", entry.walletSplitsJson)
                put("currencyCode", entry.currencyCode)
                put("exchangeRateToLkrScaled", entry.exchangeRateToLkrScaled)
                put("parentCat", entry.parentCategory)
            })
        }
        prefs.edit().putString(KEY_MAPPINGS, array.toString()).apply()
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
    }

    companion object {
        private const val PREFS_NAME = "money_manager_smart_memory"
        private const val KEY_MAPPINGS = "learned_mappings"
        private const val KEY_AMOUNTS_BACKFILLED = "amounts_backfilled_v1"
        private const val KEY_PROFILES_BACKFILLED = "transaction_profiles_backfilled_v1"

        @Volatile
        private var INSTANCE: SmartMemoryManager? = null
        @Volatile
        private var INSTANCE_APP_CONTEXT: Context? = null

        fun getInstance(context: Context): SmartMemoryManager {
            val appCtx = context.applicationContext
            val current = INSTANCE
            if (current != null && INSTANCE_APP_CONTEXT === appCtx) {
                return current
            }
            return synchronized(this) {
                val existing = INSTANCE
                if (existing != null && INSTANCE_APP_CONTEXT === appCtx) {
                    existing
                } else {
                    SmartMemoryManager(appCtx).also {
                        INSTANCE = it
                        INSTANCE_APP_CONTEXT = appCtx
                    }
                }
            }
        }
    }
}
