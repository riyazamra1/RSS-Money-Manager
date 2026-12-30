package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

data class RecurringSchedule(
    val id: String = UUID.randomUUID().toString(),
    var description: String,
    var type: String, // Income or Expense
    var count: Long = 1L,
    var unitMinor: Long,
    var totalMinor: Long,
    var category: String,
    var wallet: String,
    var frequency: String, // "Daily", "Weekly", "Monthly", "Yearly"
    var nextDueDateMillis: Long,
    var isActive: Boolean = true,
    var icon: String = "",
    var color: Int = 0,
    var interval: Int = 1,
    var weeklyDaysCsv: String = "",
    var monthlyMode: String = RecurringSpec.MONTHLY_SAME_DAY,
    var endType: String = RecurringSpec.END_FOREVER,
    var untilMillis: Long = 0L,
    var timesCount: Int = 12,
    var memo: String = "",
    var showFutureTransactions: Boolean = false,
    var autoUpdateWallet: Boolean = false,
    var currencyCode: String = "",
    var executedCount: Int = 0,
    var executedOccurrenceKeys: MutableSet<String> = mutableSetOf()
) {
    fun weeklyDaysSet(): Set<Int> = weeklyDaysCsv
        .split(",")
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it in Calendar.SUNDAY..Calendar.SATURDAY }
        .toSet()

    fun hasExecutedOccurrence(occurrenceKey: String): Boolean =
        occurrenceKey.isNotBlank() && occurrenceKey in executedOccurrenceKeys

    fun formatRepeatSentence(): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nextDueDateMillis }
        val step = interval.coerceAtLeast(1)
        val base = when (frequency) {
            "Daily" -> if (step == 1) "Every day" else "Every $step days"
            "Weekly" -> {
                val weekBase = if (step == 1) "Every week" else "Every $step weeks"
                val days = weeklyDaysSet()
                if (days.isEmpty()) weekBase else {
                    val names = listOf(
                        Calendar.SUNDAY to "Sun",
                        Calendar.MONDAY to "Mon",
                        Calendar.TUESDAY to "Tue",
                        Calendar.WEDNESDAY to "Wed",
                        Calendar.THURSDAY to "Thu",
                        Calendar.FRIDAY to "Fri",
                        Calendar.SATURDAY to "Sat"
                    ).filter { it.first in days }.joinToString(", ") { it.second }
                    "$weekBase on $names"
                }
            }
            "Monthly" -> {
                val monthBase = if (step == 1) "Every month" else "Every $step months"
                if (monthlyMode == RecurringSpec.MONTHLY_END_OF_MONTH) {
                    "$monthBase on the last day"
                } else {
                    "$monthBase on the day ${cal.get(Calendar.DAY_OF_MONTH)}"
                }
            }
            "Yearly" -> {
                val yearBase = if (step == 1) "Every year" else "Every $step years"
                val md = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(java.util.Date(nextDueDateMillis))
                "$yearBase on $md"
            }
            else -> frequency
        }
        val endSuffix = when (endType) {
            RecurringSpec.END_UNTIL -> if (untilMillis > 0L) {
                " Until ${java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.getDefault()).format(java.util.Date(untilMillis))}."
            } else ""
            RecurringSpec.END_FOR_TIMES -> " For ${timesCount.coerceAtLeast(1)} time(s)."
            else -> ""
        }
        return "$base.$endSuffix"
    }
}

class RecurringTransactionManager(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val schedules = mutableListOf<RecurringSchedule>()

    init {
        load()
    }

    @Synchronized
    fun reloadFromPrefs() {
        load()
    }

    @Synchronized
    fun getAll(): List<RecurringSchedule> = schedules.map {
        it.copy(executedOccurrenceKeys = it.executedOccurrenceKeys.toMutableSet())
    }

    @Synchronized
    fun getById(id: String): RecurringSchedule? = schedules.find { it.id == id }?.let {
        it.copy(executedOccurrenceKeys = it.executedOccurrenceKeys.toMutableSet())
    }

    @Synchronized
    fun add(schedule: RecurringSchedule) {
        schedules.add(0, schedule.copy(executedOccurrenceKeys = schedule.executedOccurrenceKeys.toMutableSet()))
        save()
    }

    @Synchronized
    fun update(schedule: RecurringSchedule) {
        val index = schedules.indexOfFirst { it.id == schedule.id }
        if (index != -1) {
            schedules[index] = schedule.copy(executedOccurrenceKeys = schedule.executedOccurrenceKeys.toMutableSet())
            save()
        }
    }

    @Synchronized
    fun delete(id: String) {
        schedules.removeAll { it.id == id }
        save()
    }

    @Synchronized
    fun toggleActive(id: String) {
        val item = schedules.find { it.id == id } ?: return
        item.isActive = !item.isActive
        save()
    }

    @Synchronized
    fun markOccurrenceExecuted(
        scheduleId: String,
        occurrenceKey: String,
        nextDueDateMillis: Long,
        incrementExecutedCount: Boolean = false,
        deactivateIfEnded: Boolean = false
    ): Boolean {
        val item = schedules.find { it.id == scheduleId } ?: return false
        val added = if (occurrenceKey.isNotBlank()) item.executedOccurrenceKeys.add(occurrenceKey) else false
        if (incrementExecutedCount && added) {
            item.executedCount += 1
        }
        if (nextDueDateMillis > item.nextDueDateMillis) {
            item.nextDueDateMillis = nextDueDateMillis
        }
        if (deactivateIfEnded) {
            item.isActive = false
        }
        save()
        return added
    }

    fun calculateNextDate(fromMillis: Long, frequency: String, interval: Int = 1): Long {
        val step = interval.coerceAtLeast(1)
        val cal = Calendar.getInstance().apply { timeInMillis = fromMillis }
        when (frequency) {
            "Daily" -> cal.add(Calendar.DAY_OF_YEAR, step)
            "Weekly" -> cal.add(Calendar.WEEK_OF_YEAR, step)
            "Monthly" -> cal.add(Calendar.MONTH, step)
            "Yearly" -> cal.add(Calendar.YEAR, step)
            else -> cal.add(Calendar.MONTH, step)
        }
        return cal.timeInMillis
    }

    private fun load() {
        schedules.clear()
        val raw = prefs.getString(KEY_SCHEDULES, null) ?: return
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                schedules.add(
                    RecurringSchedule(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        description = obj.optString("description"),
                        type = obj.optString("type", "Expense"),
                        count = obj.optLong("count", 1L),
                        unitMinor = obj.optLong("unitMinor", 0L),
                        totalMinor = obj.optLong("totalMinor", 0L),
                        category = obj.optString("category", "General"),
                        wallet = obj.optString("wallet", "Cash"),
                        frequency = obj.optString("frequency", "Monthly"),
                        nextDueDateMillis = obj.optLong("nextDueDateMillis", System.currentTimeMillis()),
                        isActive = obj.optBoolean("isActive", true),
                        icon = obj.optString("icon", ""),
                        color = obj.optInt("color", 0),
                        interval = obj.optInt("interval", 1).coerceAtLeast(1),
                        weeklyDaysCsv = obj.optString("weeklyDaysCsv", ""),
                        monthlyMode = obj.optString("monthlyMode", RecurringSpec.MONTHLY_SAME_DAY),
                        endType = obj.optString("endType", RecurringSpec.END_FOREVER),
                        untilMillis = obj.optLong("untilMillis", 0L),
                        timesCount = obj.optInt("timesCount", 12).coerceAtLeast(1),
                        memo = obj.optString("memo", ""),
                        showFutureTransactions = obj.optBoolean("showFutureTransactions", false),
                        autoUpdateWallet = obj.optBoolean("autoUpdateWallet", false),
                        currencyCode = obj.optString("currencyCode", ""),
                        executedCount = obj.optInt("executedCount", 0).coerceAtLeast(0),
                        executedOccurrenceKeys = obj.optJSONArray("executedOccurrenceKeys")?.let { keysArr ->
                            val set = mutableSetOf<String>()
                            for (k in 0 until keysArr.length()) {
                                val key = keysArr.optString(k).trim()
                                if (key.isNotEmpty()) set.add(key)
                            }
                            set
                        } ?: mutableSetOf()
                    )
                )
            }
        } catch (_: Exception) {
            schedules.clear()
        }
    }

    private fun save() {
        val array = JSONArray()
        schedules.forEach { s ->
            array.put(JSONObject().apply {
                put("id", s.id)
                put("description", s.description)
                put("type", s.type)
                put("count", s.count)
                put("unitMinor", s.unitMinor)
                put("totalMinor", s.totalMinor)
                put("category", s.category)
                put("wallet", s.wallet)
                put("frequency", s.frequency)
                put("nextDueDateMillis", s.nextDueDateMillis)
                put("isActive", s.isActive)
                if (s.icon.isNotBlank()) put("icon", s.icon)
                if (s.color != 0) put("color", s.color)
                put("interval", s.interval.coerceAtLeast(1))
                if (s.weeklyDaysCsv.isNotBlank()) put("weeklyDaysCsv", s.weeklyDaysCsv)
                put("monthlyMode", s.monthlyMode)
                put("endType", s.endType)
                if (s.untilMillis > 0L) put("untilMillis", s.untilMillis)
                put("timesCount", s.timesCount.coerceAtLeast(1))
                put("memo", s.memo)
                put("showFutureTransactions", s.showFutureTransactions)
                put("autoUpdateWallet", s.autoUpdateWallet)
                if (s.currencyCode.isNotBlank()) put("currencyCode", s.currencyCode)
                if (s.executedCount > 0) put("executedCount", s.executedCount)
                if (s.executedOccurrenceKeys.isNotEmpty()) {
                    put("executedOccurrenceKeys", JSONArray().apply {
                        s.executedOccurrenceKeys.sorted().forEach { put(it) }
                    })
                }
            })
        }
        prefs.edit().putString(KEY_SCHEDULES, array.toString()).apply()
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
    }

    companion object {
        private const val PREFS_NAME = "money_manager_recurring"
        private const val KEY_SCHEDULES = "recurring_schedules"

        @Volatile
        private var INSTANCE: RecurringTransactionManager? = null

        fun getInstance(context: Context): RecurringTransactionManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: RecurringTransactionManager(context.applicationContext).also { INSTANCE = it }
            }
    }
}
