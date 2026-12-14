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
    var color: Int = 0,
    var walletName: String = "",
    var dontUseWallet: Boolean = true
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
        validateDebt(debt)
        require(debts.none { it.id == debt.id }) { "A debt with this ID already exists." }
        debts.add(0, debt.copy())
        save()
    }

    @Synchronized
    fun updateDebt(debt: Debt) {
        validateDebt(debt)
        val index = debts.indexOfFirst { it.id == debt.id }
        if (index != -1) {
            debts[index] = debt.copy()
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
        if (repaymentMinor <= 0L) return false
        val debt = debts.find { it.id == debtId } ?: return false
        if (debt.isSettled || repaymentMinor > debt.remainingMinor) return false

        debt.remainingMinor = Math.subtractExact(debt.remainingMinor, repaymentMinor)
        debt.isSettled = debt.remainingMinor == 0L
        save()
        return true
    }

    private fun validateDebt(debt: Debt) {
        require(debt.id.isNotBlank()) { "Debt ID is required." }
        require(debt.personName.isNotBlank()) { "Person or entity name is required." }
        require(debt.type.equals("Lent", ignoreCase = true) ||
            debt.type.equals("Borrowed", ignoreCase = true)) {
            "Debt type must be Lent or Borrowed."
        }
        require(debt.initialMinor > 0L) { "Debt amount must be greater than zero." }
        require(debt.remainingMinor in 0L..debt.initialMinor) {
            "Remaining balance must be between zero and the original debt amount."
        }
        require(debt.isSettled == (debt.remainingMinor == 0L)) {
            "Settlement status must match the remaining balance."
        }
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
                        color = obj.optInt("color", 0),
                        walletName = obj.optString("walletName", ""),
                        dontUseWallet = obj.optBoolean("dontUseWallet", true)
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
                put("walletName", debt.walletName)
                put("dontUseWallet", debt.dontUseWallet)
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
