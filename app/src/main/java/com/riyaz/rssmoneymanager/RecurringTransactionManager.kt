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
    var frequency: String, // "Daily", "Weekly", "Monthly"
    var nextDueDateMillis: Long,
    var isActive: Boolean = true
)

class RecurringTransactionManager(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val schedules = mutableListOf<RecurringSchedule>()

    init {
        load()
    }

    @Synchronized
    fun getAll(): List<RecurringSchedule> = schedules.toList()

    @Synchronized
    fun add(schedule: RecurringSchedule) {
        schedules.add(0, schedule)
        save()
    }

    @Synchronized
    fun update(schedule: RecurringSchedule) {
        val index = schedules.indexOfFirst { it.id == schedule.id }
        if (index != -1) {
            schedules[index] = schedule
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

    fun calculateNextDate(fromMillis: Long, frequency: String): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = fromMillis }
        when (frequency) {
            "Daily" -> cal.add(Calendar.DAY_OF_YEAR, 1)
            "Weekly" -> cal.add(Calendar.WEEK_OF_YEAR, 1)
            "Monthly" -> cal.add(Calendar.MONTH, 1)
            else -> cal.add(Calendar.MONTH, 1)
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
                        isActive = obj.optBoolean("isActive", true)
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
            })
        }
        prefs.edit().putString(KEY_SCHEDULES, array.toString()).apply()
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
