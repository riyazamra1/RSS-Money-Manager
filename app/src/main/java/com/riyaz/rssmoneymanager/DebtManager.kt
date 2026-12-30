package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class DebtRepayment(
    val id: String = UUID.randomUUID().toString(),
    val amountMinor: Long,
    val timestampMillis: Long = System.currentTimeMillis(),
    val note: String = "",
    val walletName: String = "",
    val linkedTxMarker: String = "",
    val currencyCode: String = "",
    val exchangeRateToLkrScaled: Long = 0L
)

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
    var dontUseWallet: Boolean = true,
    var repayments: List<DebtRepayment> = emptyList(),
    var currencyCode: String = "",
    var exchangeRateToLkrScaled: Long = 0L,
    var linkedTxMarker: String = ""
) {
    val updateWalletAndTransactions: Boolean get() = !dontUseWallet
}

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
    fun getAllDebts(): List<Debt> = debts.map { it.copy(repayments = it.repayments.toList()) }

    @Synchronized
    fun addDebt(debt: Debt) {
        validateDebt(debt)
        require(debts.none { it.id == debt.id }) { "A debt with this ID already exists." }
        validateRepaymentHistory(debt)
        debts.add(0, debt.copy(repayments = debt.repayments.toList()))
        save()
    }

    @Synchronized
    fun updateDebt(debt: Debt) {
        validateDebt(debt)
        val index = debts.indexOfFirst { it.id == debt.id }
        if (index != -1) {
            val previous = debts[index]
            if (previous.repayments.isNotEmpty()) {
                val previousPaid = previous.repayments.fold(0L) { total, repayment ->
                    Math.addExact(total, repayment.amountMinor)
                }
                val updatedPaid = Math.subtractExact(debt.initialMinor, debt.remainingMinor)
                require(updatedPaid == previousPaid) {
                    "The original and remaining amounts cannot change the recorded repayment total. Add a repayment entry instead."
                }
            }
            validateRepaymentHistory(debt)
            debts[index] = debt.copy(repayments = previous.repayments.toList())
            save()
        }
    }

    @Synchronized
    fun deleteDebt(id: String) {
        debts.removeAll { it.id == id }
        save()
    }

    @Synchronized
    fun recordRepaymentEntry(
        debtId: String,
        repaymentMinor: Long,
        note: String = "",
        repaymentId: String = UUID.randomUUID().toString(),
        walletName: String = "",
        linkedTxMarker: String = "",
        currencyCode: String = "",
        exchangeRateToLkrScaled: Long = 0L
    ): DebtRepayment? {
        if (repaymentMinor <= 0L) return null
        val debt = debts.find { it.id == debtId } ?: return null
        if (debt.isSettled || repaymentMinor > debt.remainingMinor) return null
        if (debt.repayments.any { it.id == repaymentId }) return null

        val updatedRemaining = runCatching { Math.subtractExact(debt.remainingMinor, repaymentMinor) }
            .getOrNull() ?: return null
        val nextTimestamp = maxOf(
            System.currentTimeMillis(),
            debt.repayments.maxOfOrNull { it.timestampMillis }?.let { Math.addExact(it, 1L) } ?: 0L
        )
        val entry = DebtRepayment(
            id = repaymentId,
            amountMinor = repaymentMinor,
            timestampMillis = nextTimestamp,
            note = note.trim(),
            walletName = walletName.trim(),
            linkedTxMarker = linkedTxMarker.trim(),
            currencyCode = currencyCode.trim(),
            exchangeRateToLkrScaled = exchangeRateToLkrScaled
        )
        debt.repayments = debt.repayments + entry
        debt.remainingMinor = updatedRemaining
        debt.isSettled = updatedRemaining == 0L
        save()
        return entry
    }

    @Synchronized
    fun recordRepayment(debtId: String, repaymentMinor: Long, note: String = ""): Boolean =
        recordRepaymentEntry(debtId, repaymentMinor, note) != null

    @Synchronized
    fun getRepaymentHistory(debtId: String): List<DebtRepayment> =
        debts.firstOrNull { it.id == debtId }?.repayments?.sortedByDescending { it.timestampMillis }.orEmpty()

    private fun validateRepaymentHistory(debt: Debt) {
        require(debt.repayments.all { it.amountMinor > 0L && it.id.isNotBlank() }) {
            "Repayment history contains an invalid entry."
        }
        val ids = debt.repayments.map { it.id }
        require(ids.distinct().size == ids.size) { "Repayment history contains duplicate entries." }
        val paid = debt.repayments.fold(0L) { total, repayment ->
            Math.addExact(total, repayment.amountMinor)
        }
        require(paid <= debt.initialMinor) { "Repayments cannot exceed the original debt amount." }
        if (debt.repayments.isNotEmpty()) {
            require(paid == Math.subtractExact(debt.initialMinor, debt.remainingMinor)) {
                "Repayment history must reconcile with the remaining debt balance."
            }
        }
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
            .fold(0L) { total, debt -> Math.addExact(total, debt.remainingMinor) }

    @Synchronized
    fun getTotalBorrowedMinor(): Long =
        debts.filter { it.type.equals("Borrowed", ignoreCase = true) && !it.isSettled }
            .fold(0L) { total, debt -> Math.addExact(total, debt.remainingMinor) }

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
                        dontUseWallet = obj.optBoolean("dontUseWallet", true),
                        currencyCode = obj.optString("currencyCode", ""),
                        exchangeRateToLkrScaled = obj.optLong("exchangeRateToLkrScaled", 0L),
                        linkedTxMarker = obj.optString("linkedTxMarker", ""),
                        repayments = obj.optJSONArray("repayments")?.let { history ->
                            (0 until history.length()).mapNotNull { index ->
                                history.optJSONObject(index)?.let { entry ->
                                    DebtRepayment(
                                        id = entry.optString("id", UUID.randomUUID().toString()),
                                        amountMinor = entry.optLong("amountMinor", 0L),
                                        timestampMillis = entry.optLong("timestampMillis", System.currentTimeMillis()),
                                        note = entry.optString("note", ""),
                                        walletName = entry.optString("walletName", ""),
                                        linkedTxMarker = entry.optString("linkedTxMarker", ""),
                                        currencyCode = entry.optString("currencyCode", ""),
                                        exchangeRateToLkrScaled = entry.optLong("exchangeRateToLkrScaled", 0L)
                                    )
                                }
                            }
                        }.orEmpty()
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
                if (debt.currencyCode.isNotBlank()) put("currencyCode", debt.currencyCode)
                if (debt.exchangeRateToLkrScaled > 0L) put("exchangeRateToLkrScaled", debt.exchangeRateToLkrScaled)
                if (debt.linkedTxMarker.isNotBlank()) put("linkedTxMarker", debt.linkedTxMarker)
                put("repayments", JSONArray().apply {
                    debt.repayments.forEach { repayment ->
                        put(JSONObject().apply {
                            put("id", repayment.id)
                            put("amountMinor", repayment.amountMinor)
                            put("timestampMillis", repayment.timestampMillis)
                            put("note", repayment.note)
                            if (repayment.walletName.isNotBlank()) put("walletName", repayment.walletName)
                            if (repayment.linkedTxMarker.isNotBlank()) put("linkedTxMarker", repayment.linkedTxMarker)
                            if (repayment.currencyCode.isNotBlank()) put("currencyCode", repayment.currencyCode)
                            if (repayment.exchangeRateToLkrScaled > 0L) put("exchangeRateToLkrScaled", repayment.exchangeRateToLkrScaled)
                        })
                    }
                })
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
