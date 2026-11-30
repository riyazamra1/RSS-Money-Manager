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
    var lastUnitAmountMinor: Long = 0L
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

    @Synchronized
    fun learn(description: String, category: String, unitAmountMinor: Long = 0L) {
        val norm = normalize(description)
        val cleanCat = category.trim()
        val hasValidCategory = cleanCat.isNotBlank() && !cleanCat.equals("Uncategorized", ignoreCase = true)
        if (norm.isBlank() || (!hasValidCategory && unitAmountMinor <= 0L)) {
            return
        }

        val resolvedCategory = if (hasValidCategory) cleanCat else "Other"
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
            } else {
                existing.usageCount++
                existing.lastUsedMillis = now
            }
            if (unitAmountMinor > 0L) {
                existing.lastUnitAmountMinor = unitAmountMinor
            }
        } else {
            memory[norm] = SmartMemoryEntry(
                normalizedKey = norm,
                sampleDescription = description.trim(),
                category = resolvedCategory,
                usageCount = 1,
                lastUsedMillis = now,
                lastUnitAmountMinor = unitAmountMinor.coerceAtLeast(0L)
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
        if (prefs.getBoolean(KEY_AMOUNTS_BACKFILLED, false)) return
        if (transactions.isEmpty()) return

        var changed = false
        transactions
            .filter { it.type != "Transfer" }
            .sortedBy { it.date }
            .forEach { tx ->
                val norm = normalize(tx.description)
                val unitMinor = if (tx.unitMinor > 0L) tx.unitMinor else tx.amount
                if (norm.isNotBlank() && unitMinor > 0L) {
                    val existing = memory[norm]
                    if (existing != null) {
                        if (existing.lastUnitAmountMinor <= 0L) {
                            existing.lastUnitAmountMinor = unitMinor
                            changed = true
                        }
                    } else {
                        val cat = tx.category.trim().ifBlank { "Other" }
                        memory[norm] = SmartMemoryEntry(
                            normalizedKey = norm,
                            sampleDescription = tx.description.trim(),
                            category = cat,
                            usageCount = 1,
                            lastUsedMillis = tx.date,
                            lastUnitAmountMinor = unitMinor
                        )
                        changed = true
                    }
                }
            }

        if (changed) {
            saveMemory()
        }
        prefs.edit().putBoolean(KEY_AMOUNTS_BACKFILLED, true).apply()
    }

    @Synchronized
    fun suggest(description: String): SmartMemoryEntry? {
        val norm = normalize(description)
        if (norm.isBlank()) return null

        // 1. Direct exact match
        memory[norm]?.let { return it }

        // 2. Prefix or substring matching
        val candidates = memory.values.filter {
            norm.contains(it.normalizedKey) || it.normalizedKey.contains(norm)
        }
        if (candidates.isNotEmpty()) {
            return candidates.maxWithOrNull(
                compareBy<SmartMemoryEntry> { it.usageCount }
                    .thenBy { it.lastUsedMillis }
            )
        }

        // 3. Word-level token match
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
                memory[key] = SmartMemoryEntry(key, sample, cat, count, time, unitMinor)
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
            })
        }
        prefs.edit().putString(KEY_MAPPINGS, array.toString()).apply()
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
    }

    companion object {
        private const val PREFS_NAME = "money_manager_smart_memory"
        private const val KEY_MAPPINGS = "learned_mappings"
        private const val KEY_AMOUNTS_BACKFILLED = "amounts_backfilled_v1"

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
