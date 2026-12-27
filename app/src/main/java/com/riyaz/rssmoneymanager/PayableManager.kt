package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.UUID

enum class PayableStatus(val label: String) {
    UNPAID("Unpaid"),
    PARTIALLY_PAID("Partially Paid"),
    FULLY_PAID("Fully Paid")
}

data class PayablePayment(
    val id: String = UUID.randomUUID().toString(),
    val payableTxRef: String,
    val payableTxId: Long = 0L,
    val originalSignature: String = "",
    val payableWallet: String,
    val paymentDateMillis: Long,
    val totalPaidMinor: Long,
    val allocations: List<WalletSplit>,
    val note: String = "",
    val idempotencyKey: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class PayableTransactionState(
    val tx: Transaction,
    val txRef: String,
    val originalMinor: Long,
    val paidMinor: Long,
    val outstandingMinor: Long,
    val status: PayableStatus,
    val payments: List<PayablePayment>
)

sealed class PayablePaymentResult {
    data class Success(
        val payment: PayablePayment,
        val stateAfter: PayableTransactionState
    ) : PayablePaymentResult()

    data class ValidationError(val message: String) : PayablePaymentResult()

    data class DuplicateGuard(val existingPayment: PayablePayment) : PayablePaymentResult()
}

/**
 * Local-first manager for the Payable Wallet / Pay Later ledger.
 *
 * Payable expense transactions stay on their original transaction dates as Expense records.
 * Settlements (single-wallet or split-wallet, full or partial) are persisted here with full
 * allocation breakdown and deducted directly from paying normal wallets without creating
 * duplicate Expense transactions.
 */
class PayableManager private constructor(private val appContext: Context) {

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val payments = mutableListOf<PayablePayment>()

    init {
        loadFromPrefs()
    }

    @Synchronized
    fun reloadFromPrefs() {
        loadFromPrefs()
    }

    @Synchronized
    fun clearAll() {
        payments.clear()
        prefs.edit().remove(KEY_PAYMENTS).commit()
    }

    @Synchronized
    fun getAllPayments(): List<PayablePayment> = payments.toList()

    @Synchronized
    fun getPaymentsForTransaction(tx: Transaction): List<PayablePayment> {
        val txRef = resolveTxRef(tx)
        val signature = buildTxSignature(tx.date, tx.amount, tx.wallet, tx.description)
        return payments.filter { p -> matchesPayment(p, txRef, tx.id, signature) }
            .sortedWith(compareByDescending<PayablePayment> { it.paymentDateMillis }.thenByDescending { it.createdAtMillis })
    }

    @Synchronized
    fun getPaymentsForSnapshot(snap: AnalyticsTxSnapshot): List<PayablePayment> =
        getPaymentsForTransaction(snapshotToEntity(snap))

    @Synchronized
    fun stateForTransaction(tx: Transaction): PayableTransactionState {
        val txRef = resolveTxRef(tx)
        val matched = getPaymentsForTransaction(tx)
        val rawPaid = matched.sumOf { it.totalPaidMinor }.coerceAtLeast(0L)
        val original = tx.amount.coerceAtLeast(0L)
        val paid = rawPaid.coerceAtMost(original)
        val outstanding = (original - paid).coerceAtLeast(0L)
        val status = when {
            paid <= 0L -> PayableStatus.UNPAID
            outstanding <= 0L -> PayableStatus.FULLY_PAID
            else -> PayableStatus.PARTIALLY_PAID
        }
        return PayableTransactionState(
            tx = tx,
            txRef = txRef,
            originalMinor = original,
            paidMinor = paid,
            outstandingMinor = outstanding,
            status = status,
            payments = matched
        )
    }

    @Synchronized
    fun stateForSnapshot(snap: AnalyticsTxSnapshot): PayableTransactionState =
        stateForTransaction(snapshotToEntity(snap))

    @Synchronized
    fun statesForPayableWallet(
        walletName: String,
        transactions: List<Transaction>
    ): List<PayableTransactionState> {
        val target = walletName.trim()
        if (target.isEmpty()) return emptyList()
        return transactions.asSequence()
            .filter { tx ->
                tx.id >= 0L &&
                    tx.type.equals("Expense", ignoreCase = true) &&
                    tx.wallet.trim().equals(target, ignoreCase = true)
            }
            .sortedByDescending { it.date }
            .map { stateForTransaction(it) }
            .toList()
    }

    @Synchronized
    fun statesForPayableWalletSnapshots(
        walletName: String,
        snapshots: List<AnalyticsTxSnapshot>
    ): List<PayableTransactionState> =
        statesForPayableWallet(walletName, snapshots.map(::snapshotToEntity))

    @Synchronized
    fun paidByNormalWallet(): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (p in payments) {
            for (alloc in p.allocations) {
                val key = alloc.wallet.trim().lowercase(Locale.ROOT)
                if (key.isNotEmpty() && alloc.amountMinor > 0L) {
                    out[key] = (out[key] ?: 0L) + alloc.amountMinor
                }
            }
        }
        return out
    }

    @Synchronized
    fun paidAmountForNormalWallet(walletName: String): Long {
        val key = walletName.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return 0L
        return paidByNormalWallet()[key] ?: 0L
    }

    @Synchronized
    fun totalOutstandingForWallet(walletName: String, transactions: List<Transaction>): Long =
        statesForPayableWallet(walletName, transactions).sumOf { it.outstandingMinor }

    @Synchronized
    fun totalSummaryForWallet(walletName: String, transactions: List<Transaction>): Triple<Long, Long, Long> {
        val states = statesForPayableWallet(walletName, transactions)
        var original = 0L
        var paid = 0L
        var outstanding = 0L
        for (s in states) {
            original += s.originalMinor
            paid += s.paidMinor
            outstanding += s.outstandingMinor
        }
        return Triple(original, paid, outstanding)
    }

    @Synchronized
    fun totalOutstandingLiabilityLkr(
        payableWalletExclusionsLower: Map<String, Boolean>,
        transactions: List<Transaction>
    ): Long {
        if (payableWalletExclusionsLower.isEmpty()) return 0L
        var totalLkr = 0L
        for (tx in transactions) {
            if (tx.id < 0L || !tx.type.equals("Expense", ignoreCase = true)) continue
            val walletLower = tx.wallet.trim().lowercase(Locale.ROOT)
            val excluded = payableWalletExclusionsLower[walletLower] ?: continue
            if (excluded) continue
            val state = stateForTransaction(tx)
            if (state.outstandingMinor <= 0L || state.originalMinor <= 0L) continue
            val lkrShare = if (state.outstandingMinor == state.originalMinor) {
                tx.lkrAmountMinor
            } else {
                BigDecimal.valueOf(tx.lkrAmountMinor)
                    .multiply(BigDecimal.valueOf(state.outstandingMinor))
                    .divide(BigDecimal.valueOf(state.originalMinor), 0, RoundingMode.HALF_UP)
                    .longValueExact()
            }
            totalLkr = Math.addExact(totalLkr, lkrShare)
        }
        return totalLkr
    }

    @Synchronized
    fun paidFromIncludedNormalWalletsLkr(
        includedNormalWalletsLower: Set<String>,
        transactions: List<Transaction>
    ): Long {
        if (includedNormalWalletsLower.isEmpty() || payments.isEmpty()) return 0L
        val txByRef = HashMap<String, Transaction>()
        val txById = HashMap<Long, Transaction>()
        val txBySig = HashMap<String, Transaction>()
        for (tx in transactions) {
            val ref = resolveTxRef(tx)
            txByRef[ref] = tx
            if (tx.id > 0L) txById[tx.id] = tx
            txBySig[buildTxSignature(tx.date, tx.amount, tx.wallet, tx.description)] = tx
        }
        var totalLkr = 0L
        for (payment in payments) {
            var eligibleAllocMinor = 0L
            for (alloc in payment.allocations) {
                val key = alloc.wallet.trim().lowercase(Locale.ROOT)
                if (key in includedNormalWalletsLower && alloc.amountMinor > 0L) {
                    eligibleAllocMinor += alloc.amountMinor
                }
            }
            if (eligibleAllocMinor <= 0L) continue
            val linkedTx = txByRef[payment.payableTxRef]
                ?: (if (payment.payableTxId > 0L) txById[payment.payableTxId] else null)
                ?: (if (payment.originalSignature.isNotBlank()) txBySig[payment.originalSignature] else null)
            val lkrAmt = if (linkedTx != null && linkedTx.amount > 0L && linkedTx.lkrAmountMinor != linkedTx.amount) {
                BigDecimal.valueOf(linkedTx.lkrAmountMinor)
                    .multiply(BigDecimal.valueOf(eligibleAllocMinor))
                    .divide(BigDecimal.valueOf(linkedTx.amount), 0, RoundingMode.HALF_UP)
                    .longValueExact()
            } else {
                eligibleAllocMinor
            }
            totalLkr = Math.addExact(totalLkr, lkrAmt)
        }
        return totalLkr
    }

    /**
     * Validates a candidate settlement (single-wallet or split-wallet) without persisting anything.
     * Used both for live UI feedback and inside [recordPayment].
     */
    @Synchronized
    fun validatePayment(
        targetTx: Transaction,
        paymentAmountMinor: Long,
        allocations: List<WalletSplit>,
        isSplitMode: Boolean,
        normalWalletBalances: Map<String, Long>,
        payableWalletNamesLower: Set<String>,
        walletCurrenciesByLower: Map<String, String> = emptyMap()
    ): String? {
        val targetWalletLower = targetTx.wallet.trim().lowercase(Locale.ROOT)
        if (!targetTx.type.equals("Expense", ignoreCase = true) || targetTx.amount <= 0L) {
            return "Only positive expense obligations can be paid."
        }
        if (targetWalletLower !in payableWalletNamesLower) {
            return "\"${targetTx.wallet}\" is not a Pay Later wallet."
        }

        val stateBefore = stateForTransaction(targetTx)
        if (stateBefore.outstandingMinor <= 0L) {
            return "This payable transaction is already fully paid."
        }
        if (paymentAmountMinor <= 0L) {
            return "Enter a payment amount greater than zero."
        }
        if (paymentAmountMinor > stateBefore.outstandingMinor) {
            return "Payment amount exceeds outstanding balance (${CurrencyManager.formatMinor(appContext, stateBefore.outstandingMinor)})."
        }

        if (allocations.isEmpty()) {
            return "Select at least one normal payment wallet."
        }
        if (isSplitMode && allocations.size < 2) {
            return "Split Wallet payment requires at least 2 distinct normal wallets."
        }

        val balancesLower = HashMap<String, Long>(normalWalletBalances.size * 2)
        normalWalletBalances.forEach { (name, bal) ->
            balancesLower[name.trim().lowercase(Locale.ROOT)] = bal
        }

        val seenWallets = HashSet<String>()
        val targetCur = targetTx.currencyCode.ifBlank { CurrencyManager.getSelectedCurrency(appContext).code }
            .uppercase(Locale.ROOT)

        var sum = 0L
        for (alloc in allocations) {
            val wName = alloc.wallet.trim()
            val wKey = wName.lowercase(Locale.ROOT)
            if (wName.isEmpty()) {
                return "Choose a valid wallet for every payment row."
            }
            if (!seenWallets.add(wKey)) {
                return "Wallet \"$wName\" is selected more than once. Choose distinct wallets."
            }
            if (wKey == targetWalletLower || wKey in payableWalletNamesLower) {
                return "Payable wallet \"$wName\" cannot be used as a payment source."
            }
            val available = balancesLower[wKey]
                ?: return "Wallet \"$wName\" is not an eligible normal wallet."
            val sourceCur = walletCurrenciesByLower[wKey]?.ifBlank { targetCur }?.uppercase(Locale.ROOT)
            if (sourceCur != null && sourceCur != targetCur) {
                return "Payment wallet \"$wName\" ($sourceCur) must match obligation currency ($targetCur)."
            }
            if (alloc.amountMinor <= 0L) {
                return "Each wallet allocation must be greater than zero."
            }
            if (alloc.amountMinor > available) {
                return "Insufficient balance in \"$wName\" (available: ${CurrencyManager.formatMinor(appContext, available)})."
            }
            sum = try {
                Math.addExact(sum, alloc.amountMinor)
            } catch (_: ArithmeticException) {
                return "Total split amount is too large."
            }
        }

        if (sum != paymentAmountMinor) {
            return if (isSplitMode) {
                "Split allocations (${CurrencyManager.formatMinor(appContext, sum)}) must equal payment amount (${CurrencyManager.formatMinor(appContext, paymentAmountMinor)})."
            } else {
                "Allocation amount must equal the entered payment amount."
            }
        }
        return null
    }

    /**
     * Atomically validates and records a single-wallet or split-wallet payment event for [targetTx].
     * Preserves original transaction date and prevents duplicate execution for matching [idempotencyKey].
     */
    @Synchronized
    fun recordPayment(
        targetTx: Transaction,
        paymentAmountMinor: Long,
        paymentDateMillis: Long,
        allocations: List<WalletSplit>,
        isSplitMode: Boolean,
        normalWalletBalances: Map<String, Long>,
        payableWalletNamesLower: Set<String>,
        walletCurrenciesByLower: Map<String, String> = emptyMap(),
        note: String = "",
        idempotencyKey: String = ""
    ): PayablePaymentResult {
        val cleanKey = idempotencyKey.trim()
        if (cleanKey.isNotEmpty()) {
            val existing = payments.firstOrNull { it.idempotencyKey == cleanKey }
            if (existing != null) {
                return PayablePaymentResult.DuplicateGuard(existing)
            }
        }

        val validationError = validatePayment(
            targetTx = targetTx,
            paymentAmountMinor = paymentAmountMinor,
            allocations = allocations,
            isSplitMode = isSplitMode,
            normalWalletBalances = normalWalletBalances,
            payableWalletNamesLower = payableWalletNamesLower,
            walletCurrenciesByLower = walletCurrenciesByLower
        )
        if (validationError != null) {
            return PayablePaymentResult.ValidationError(validationError)
        }

        val normalizedAllocs = allocations.map { WalletSplit(it.wallet.trim(), it.amountMinor) }
        val payment = PayablePayment(
            id = UUID.randomUUID().toString(),
            payableTxRef = resolveTxRef(targetTx),
            payableTxId = targetTx.id,
            originalSignature = buildTxSignature(
                targetTx.date,
                targetTx.amount,
                targetTx.wallet,
                targetTx.description
            ),
            payableWallet = targetTx.wallet.trim(),
            paymentDateMillis = paymentDateMillis,
            totalPaidMinor = paymentAmountMinor,
            allocations = normalizedAllocs,
            note = note.trim(),
            idempotencyKey = cleanKey,
            createdAtMillis = System.currentTimeMillis()
        )
        payments.add(0, payment)
        saveToPrefs()

        val stateAfter = stateForTransaction(targetTx)
        runCatching { WidgetDataHelper.refreshAllWidgetsAsync(appContext) }
        runCatching { RssCoreSyncManager.markLocalDataChanged(appContext, triggerPush = true) }
        return PayablePaymentResult.Success(payment, stateAfter)
    }

    @Synchronized
    fun hasPaymentsForWallet(walletName: String): Boolean {
        val clean = walletName.trim()
        if (clean.isEmpty()) return false
        return payments.any { p ->
            p.payableWallet.equals(clean, ignoreCase = true) ||
                p.allocations.any { it.wallet.equals(clean, ignoreCase = true) }
        }
    }

    @Synchronized
    fun hasPaymentsForPayableWallet(walletName: String): Boolean {
        val clean = walletName.trim()
        if (clean.isEmpty()) return false
        return payments.any { it.payableWallet.equals(clean, ignoreCase = true) }
    }

    @Synchronized
    fun renameWallet(oldName: String, newName: String) {
        val cleanOld = oldName.trim()
        val cleanNew = newName.trim()
        if (cleanOld.isEmpty() || cleanNew.isEmpty() || cleanOld == cleanNew) return
        var changed = false
        for (i in payments.indices) {
            val p = payments[i]
            val newPayableWallet = if (p.payableWallet.equals(cleanOld, ignoreCase = true)) cleanNew else p.payableWallet
            var allocChanged = false
            val newAllocs = p.allocations.map { alloc ->
                if (alloc.wallet.equals(cleanOld, ignoreCase = true)) {
                    allocChanged = true
                    alloc.copy(wallet = cleanNew)
                } else alloc
            }
            if (newPayableWallet != p.payableWallet || allocChanged) {
                payments[i] = p.copy(payableWallet = newPayableWallet, allocations = newAllocs)
                changed = true
            }
        }
        if (changed) saveToPrefs()
    }

    @Synchronized
    fun deletePaymentsForTransaction(tx: Transaction): Int {
        val txRef = resolveTxRef(tx)
        val signature = buildTxSignature(tx.date, tx.amount, tx.wallet, tx.description)
        val before = payments.size
        payments.removeAll { matchesPayment(it, txRef, tx.id, signature) }
        val removed = before - payments.size
        if (removed > 0) saveToPrefs()
        return removed
    }

    @Synchronized
    fun exportJsonArray(): JSONArray = toJsonArray(payments)

    @Synchronized
    fun replaceAllFromJsonArray(arr: JSONArray) {
        payments.clear()
        payments.addAll(fromJsonArray(arr))
        saveToPrefs()
    }

    @Synchronized
    private fun loadFromPrefs() {
        payments.clear()
        val raw = prefs.getString(KEY_PAYMENTS, null) ?: return
        runCatching {
            payments.addAll(fromJsonArray(JSONArray(raw)))
        }
    }

    @Synchronized
    private fun saveToPrefs() {
        prefs.edit().putString(KEY_PAYMENTS, toJsonArray(payments).toString()).commit()
    }

    private fun matchesPayment(
        p: PayablePayment,
        txRef: String,
        txId: Long,
        signature: String
    ): Boolean {
        if (txRef.startsWith("ref:") && p.payableTxRef.startsWith("ref:")) {
            return p.payableTxRef == txRef
        }
        if (p.payableTxRef == txRef) return true
        if (txId > 0L && p.payableTxId > 0L && p.payableTxId == txId) return true
        if (signature.isNotBlank() && p.originalSignature == signature && !p.payableTxRef.startsWith("ref:")) {
            return true
        }
        return false
    }

    companion object {
        private const val PREFS_NAME = "money_manager_payables"
        private const val KEY_PAYMENTS = "payable_payments_json"

        @Volatile
        private var INSTANCE: PayableManager? = null

        @Volatile
        private var CACHED_APP_CONTEXT: Context? = null

        @Synchronized
        fun getInstance(context: Context): PayableManager {
            val appCtx = context.applicationContext ?: context
            if (INSTANCE == null || CACHED_APP_CONTEXT !== appCtx) {
                CACHED_APP_CONTEXT = appCtx
                INSTANCE = PayableManager(appCtx)
            }
            return INSTANCE!!
        }

        fun buildTxSignature(
            dateMillis: Long,
            amountMinor: Long,
            walletName: String,
            description: String
        ): String = "${dateMillis}|${amountMinor}|${walletName.trim().lowercase(Locale.ROOT)}|${description.trim().lowercase(Locale.ROOT)}"

        fun resolveTxRef(tx: Transaction): String = resolveTxRef(
            dateMillis = tx.date,
            amountMinor = tx.amount,
            walletName = tx.wallet,
            description = tx.description,
            memo = tx.memo
        )

        fun resolveTxRef(
            dateMillis: Long,
            amountMinor: Long,
            walletName: String,
            description: String,
            memo: String
        ): String {
            val tag = WalletSplitHelper.extractPayableRef(memo)
            return if (tag.isNotEmpty()) "ref:$tag"
            else "sig:${buildTxSignature(dateMillis, amountMinor, walletName, description)}"
        }

        fun snapshotToEntity(snap: AnalyticsTxSnapshot): Transaction = Transaction(
            id = snap.id,
            amount = snap.totalMinor,
            description = snap.description,
            category = snap.category,
            date = snap.timestampMillis,
            type = snap.type,
            count = 1L,
            unitMinor = snap.totalMinor,
            wallet = snap.wallet,
            memo = snap.memo,
            recurring = snap.recurring,
            walletSplitsJson = snap.walletSplitsJson,
            currencyCode = snap.currencyCode,
            lkrAmountMinor = snap.lkrAmountMinor,
            exchangeRateToLkrScaled = snap.exchangeRateToLkrScaled
        )

        /**
         * Computes live spendable balances for every normal (non-Pay-Later) wallet from Room transactions
         * minus any recorded PayablePayment allocations paid out from that wallet.
         */
        fun computeAvailableNormalWalletBalances(
            context: Context,
            transactions: List<Transaction>,
            ignoreFuture: Boolean = false,
            nowMs: Long = System.currentTimeMillis()
        ): Map<String, Long> {
            val appCtx = context.applicationContext ?: context
            val prefs = appCtx.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            val rawWallets = listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
                .firstOrNull { !it.isNullOrBlank() && runCatching { JSONArray(it).length() > 0 }.getOrDefault(false) }

            val normalWallets = mutableListOf<Pair<String, Long>>()
            val payableNamesLower = HashSet<String>()
            if (!rawWallets.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(rawWallets)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        if (name.isEmpty()) continue
                        if (obj.optBoolean("payLaterEnabled", false)) {
                            payableNamesLower.add(name.lowercase(Locale.ROOT))
                        } else {
                            normalWallets.add(name to obj.optLong("openingMinor", 0L))
                        }
                    }
                }
            }
            if (normalWallets.isEmpty() && payableNamesLower.isEmpty()) {
                normalWallets.add("Cash" to 0L)
            }

            val eligible = if (ignoreFuture) transactions.filter { it.date <= nowMs } else transactions
            val entries = eligible.filter { it.id >= 0L }.map {
                WalletBalanceEntry(it.type, it.amount, it.wallet, it.walletSplitsJson)
            }
            val paidByNormal = getInstance(appCtx).paidByNormalWallet()
            return WalletSplitHelper.computeWalletBalances(
                wallets = normalWallets,
                entries = entries,
                extraDeductionsByLower = paidByNormal
            )
        }

        fun toJsonArray(list: List<PayablePayment>): JSONArray = JSONArray().apply {
            list.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("payableTxRef", p.payableTxRef)
                    put("payableTxId", p.payableTxId)
                    put("originalSignature", p.originalSignature)
                    put("payableWallet", p.payableWallet)
                    put("paymentDateMillis", p.paymentDateMillis)
                    put("totalPaidMinor", p.totalPaidMinor)
                    put("note", p.note)
                    if (p.idempotencyKey.isNotBlank()) put("idempotencyKey", p.idempotencyKey)
                    put("createdAtMillis", p.createdAtMillis)
                    put("allocations", JSONArray().apply {
                        p.allocations.forEach { a ->
                            put(JSONObject().apply {
                                put("wallet", a.wallet)
                                put("amountMinor", a.amountMinor)
                            })
                        }
                    })
                })
            }
        }

        fun fromJsonArray(arr: JSONArray): MutableList<PayablePayment> {
            val out = mutableListOf<PayablePayment>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim().ifBlank { UUID.randomUUID().toString() }
                val ref = obj.optString("payableTxRef").trim()
                val wallet = obj.optString("payableWallet").trim()
                val total = obj.optLong("totalPaidMinor", 0L)
                val allocArr = obj.optJSONArray("allocations") ?: JSONArray()
                val allocs = mutableListOf<WalletSplit>()
                for (j in 0 until allocArr.length()) {
                    val aObj = allocArr.optJSONObject(j) ?: continue
                    val aw = aObj.optString("wallet").trim()
                    val am = aObj.optLong("amountMinor", 0L)
                    if (aw.isNotEmpty() && am > 0L) {
                        allocs.add(WalletSplit(aw, am))
                    }
                }
                if (ref.isNotEmpty() && wallet.isNotEmpty() && total > 0L && allocs.isNotEmpty()) {
                    out.add(
                        PayablePayment(
                            id = id,
                            payableTxRef = ref,
                            payableTxId = obj.optLong("payableTxId", 0L),
                            originalSignature = obj.optString("originalSignature", ""),
                            payableWallet = wallet,
                            paymentDateMillis = obj.optLong("paymentDateMillis", System.currentTimeMillis()),
                            totalPaidMinor = total,
                            allocations = allocs,
                            note = obj.optString("note", ""),
                            idempotencyKey = obj.optString("idempotencyKey", ""),
                            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                        )
                    )
                }
            }
            return out
        }

        fun mergeJsonArrays(localArr: JSONArray, remoteArr: JSONArray): JSONArray {
            val byKey = linkedMapOf<String, JSONObject>()
            fun ingest(arr: JSONArray) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val idem = obj.optString("idempotencyKey").trim()
                    val key = idem.ifBlank { id }.ifBlank { obj.toString() }
                    byKey[key] = obj
                }
            }
            ingest(remoteArr)
            ingest(localArr)
            val result = JSONArray()
            byKey.values
                .sortedByDescending { it.optLong("paymentDateMillis", 0L) }
                .forEach { result.put(it) }
            return result
        }
    }
}
