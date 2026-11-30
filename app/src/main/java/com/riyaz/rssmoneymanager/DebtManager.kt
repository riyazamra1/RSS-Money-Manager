package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Debt(
    val id: String = UUID.randomUUID().toString(),
    var personName: String,
    var type: String, // "Lent" (Owed to me) or "Borrowed" (I owe)
    var initialMinor: Long,
    var remainingMinor: Long,
    var dueDate: String = "",
    var notes: String = "",
    var isSettled: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis(),
    var icon: String = "",
    var color: Int = 0
)

class DebtManager(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val debts = mutableListOf<Debt>()

    init {
        load()
    }

    @Synchronized
    fun reloadFromPrefs() {
        load()
    }

    @Synchronized
    fun getAllDebts(): List<Debt> = debts.toList()

    @Synchronized
    fun addDebt(debt: Debt) {
        debts.add(0, debt)
        save()
    }

    @Synchronized
    fun updateDebt(debt: Debt) {
        val index = debts.indexOfFirst { it.id == debt.id }
        if (index != -1) {
            debts[index] = debt
            save()
        }
    }

    @Synchronized
    fun deleteDebt(id: String) {
        debts.removeAll { it.id == id }
        save()
    }

    @Synchronized
    fun recordRepayment(debtId: String, repaymentMinor: Long): Boolean {
        val debt = debts.find { it.id == debtId } ?: return false
        val newRemaining = (debt.remainingMinor - repaymentMinor).coerceAtLeast(0L)
        debt.remainingMinor = newRemaining
        if (newRemaining == 0L) {
            debt.isSettled = true
        }
        save()
        return true
    }

    @Synchronized
    fun getTotalLentMinor(): Long =
        debts.filter { it.type.equals("Lent", ignoreCase = true) && !it.isSettled }
            .sumOf { it.remainingMinor }

    @Synchronized
    fun getTotalBorrowedMinor(): Long =
        debts.filter { it.type.equals("Borrowed", ignoreCase = true) && !it.isSettled }
            .sumOf { it.remainingMinor }

    private fun load() {
        debts.clear()
        val raw = prefs.getString(KEY_DEBTS, null) ?: return
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                debts.add(
                    Debt(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        personName = obj.optString("personName"),
                        type = obj.optString("type", "Lent"),
                        initialMinor = obj.optLong("initialMinor", 0L),
                        remainingMinor = obj.optLong("remainingMinor", 0L),
                        dueDate = obj.optString("dueDate", ""),
                        notes = obj.optString("notes", ""),
                        isSettled = obj.optBoolean("isSettled", false),
                        timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                        icon = obj.optString("icon", ""),
                        color = obj.optInt("color", 0)
                    )
                )
            }
        } catch (_: Exception) {
            debts.clear()
        }
    }

    private fun save() {
        val array = JSONArray()
        debts.forEach { debt ->
            array.put(JSONObject().apply {
                put("id", debt.id)
                put("personName", debt.personName)
                put("type", debt.type)
                put("initialMinor", debt.initialMinor)
                put("remainingMinor", debt.remainingMinor)
                put("dueDate", debt.dueDate)
                put("notes", debt.notes)
                put("isSettled", debt.isSettled)
                put("timestampMillis", debt.timestampMillis)
                if (debt.icon.isNotBlank()) put("icon", debt.icon)
                if (debt.color != 0) put("color", debt.color)
            })
        }
        prefs.edit().putString(KEY_DEBTS, array.toString()).apply()
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
    }

    companion object {
        private const val PREFS_NAME = "money_manager_debts"
        private const val KEY_DEBTS = "debts_list"

        @Volatile
        private var INSTANCE: DebtManager? = null

        fun getInstance(context: Context): DebtManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: DebtManager(context.applicationContext).also { INSTANCE = it }
            }
    }
}
