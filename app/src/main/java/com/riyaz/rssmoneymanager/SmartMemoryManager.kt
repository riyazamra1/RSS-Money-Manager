package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SmartMemoryEntry(
    val normalizedKey: String,
    val sampleDescription: String,
    var category: String,
    var usageCount: Int,
    var lastUsedMillis: Long
)

class SmartMemoryManager(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val memory = mutableMapOf<String, SmartMemoryEntry>()

    init {
        loadMemory()
    }

    @Synchronized
    fun learn(description: String, category: String) {
        val norm = normalize(description)
        val cleanCat = category.trim()
        if (norm.isBlank() || cleanCat.isBlank() || cleanCat.equals("Uncategorized", ignoreCase = true)) {
            return
        }

        val existing = memory[norm]
        val now = System.currentTimeMillis()
        if (existing != null) {
            if (existing.category.equals(cleanCat, ignoreCase = true)) {
                existing.usageCount++
                existing.lastUsedMillis = now
            } else {
                // User corrected category — shift to new category with priority
                existing.category = cleanCat
                existing.usageCount = (existing.usageCount / 2).coerceAtLeast(1) + 1
                existing.lastUsedMillis = now
            }
        } else {
            memory[norm] = SmartMemoryEntry(
                normalizedKey = norm,
                sampleDescription = description.trim(),
                category = cleanCat,
                usageCount = 1,
                lastUsedMillis = now
            )
        }
        saveMemory()
    }

    @Synchronized
    fun suggestCategory(description: String): String? {
        val norm = normalize(description)
        if (norm.isBlank()) return null

        // 1. Direct exact match
        memory[norm]?.let { return it.category }

        // 2. Prefix or substring matching
        val candidates = memory.values.filter {
            norm.contains(it.normalizedKey) || it.normalizedKey.contains(norm)
        }
        if (candidates.isNotEmpty()) {
            return candidates.maxWithOrNull(
                compareBy<SmartMemoryEntry> { it.usageCount }
                    .thenBy { it.lastUsedMillis }
            )?.category
        }

        // 3. Word-level token match
        val tokens = norm.split(Regex("\\s+")).filter { it.length >= 3 }
        for (token in tokens) {
            val tokenMatch = memory.values.filter { it.normalizedKey.contains(token) }
                .maxWithOrNull(compareBy<SmartMemoryEntry> { it.usageCount })
            if (tokenMatch != null) {
                return tokenMatch.category
            }
        }

        return null
    }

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
                memory[key] = SmartMemoryEntry(key, sample, cat, count, time)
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
            })
        }
        prefs.edit().putString(KEY_MAPPINGS, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "money_manager_smart_memory"
        private const val KEY_MAPPINGS = "learned_mappings"

        @Volatile
        private var INSTANCE: SmartMemoryManager? = null

        fun getInstance(context: Context): SmartMemoryManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: SmartMemoryManager(context.applicationContext).also { INSTANCE = it }
            }
    }
}
