package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class WalletSplit(
    val wallet: String,
    val amountMinor: Long
)

data class TransferCurrencyDetails(
    val targetAmountMinor: Long,
    val targetCurrencyCode: String,
    val targetExchangeRateToLkrScaled: Long
)

data class WalletBalanceEntry(
    val type: String,
    val totalMinor: Long,
    val wallet: String,
    val walletSplitsJson: String
)

/**
 * Helper for single-transaction multi-wallet (split account) payments.
 * Example: Expense "Leasing" total 75,000 split across Cash (40,000) + Bank (35,000).
 */
object WalletSplitHelper {

    fun parseExplicitSplits(walletSplitsJson: String): List<WalletSplit> {
        if (walletSplitsJson.isBlank() || walletSplitsJson == "[]") return emptyList()
        val out = mutableListOf<WalletSplit>()
        runCatching {
            val arr = JSONArray(walletSplitsJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val w = obj.optString("wallet").trim()
                val amt = obj.optLong("amountMinor", 0L)
                if (w.isNotEmpty() && amt > 0L) {
                    out.add(WalletSplit(w, amt))
                }
            }
        }
        return out
    }

    fun parseSplits(
        walletSplitsJson: String,
        fallbackWallet: String = "",
        totalMinor: Long = 0L
    ): List<WalletSplit> {
        val explicit = parseExplicitSplits(walletSplitsJson)
        if (explicit.isNotEmpty()) return explicit
        return if (fallbackWallet.isNotBlank()) {
            listOf(WalletSplit(fallbackWallet.trim(), totalMinor.coerceAtLeast(0L)))
        } else {
            emptyList()
        }
    }

    fun encodeSplits(splits: List<WalletSplit>): String {
        val valid = normalizeSplits(splits)
        if (valid.size <= 1) return ""
        val arr = JSONArray()
        valid.forEach { split ->
            arr.put(JSONObject().apply {
                put("wallet", split.wallet)
                put("amountMinor", split.amountMinor)
            })
        }
        return arr.toString()
    }

    fun normalizeSplits(splits: List<WalletSplit>): List<WalletSplit> {
        val merged = linkedMapOf<String, WalletSplit>()
        splits.forEach { s ->
            val name = s.wallet.trim()
            if (name.isNotEmpty() && s.amountMinor > 0L) {
                val key = name.lowercase()
                val prev = merged[key]
                merged[key] = if (prev == null) {
                    WalletSplit(name, s.amountMinor)
                } else {
                    WalletSplit(prev.wallet, prev.amountMinor + s.amountMinor)
                }
            }
        }
        return merged.values.toList()
    }

    fun displayWalletLabel(splits: List<WalletSplit>, fallbackWallet: String): String {
        val valid = normalizeSplits(splits)
        return when {
            valid.isEmpty() -> fallbackWallet.ifBlank { "Cash" }
            valid.size == 1 -> valid.first().wallet
            else -> valid.joinToString(" + ") { it.wallet }
        }
    }

    /**
     * Returns selectable, persisted wallet names only. A joined split label such as
     * "Commercial + HNB" is a transaction display value, not a wallet, when each
     * component already exists as its own wallet.
     */
    fun realWalletNames(walletNames: List<String>): List<String> {
        val names = walletNames.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        val known = names.map { it.lowercase() }.toSet()
        return names.filterNot { candidate ->
            val splitParts = candidate.split(Regex("\\s*\\+\\s*")).map { it.trim() }
            val transferParts = candidate.split("→").map { it.trim() }
            (splitParts.size > 1 && splitParts.all { it.isNotEmpty() && it.lowercase() in known }) ||
                (transferParts.size == 2 && transferParts.all { it.isNotEmpty() && it.lowercase() in known })
        }
    }

    fun detailedWalletSummary(
        context: Context,
        walletSplitsJson: String,
        fallbackWallet: String,
        maskAmounts: Boolean = false
    ): String {
        val explicit = parseExplicitSplits(walletSplitsJson)
        if (explicit.size <= 1) return fallbackWallet
        return explicit.joinToString(" + ") { s ->
            if (maskAmounts) s.wallet
            else "${s.wallet} (${CurrencyManager.formatMinor(context, s.amountMinor)})"
        }
    }

    fun encodeTransferCurrencyDetails(
        targetAmountMinor: Long,
        targetCurrencyCode: String,
        targetExchangeRateToLkrScaled: Long
    ): String {
        require(targetAmountMinor >= 0L)
        require(targetCurrencyCode.isNotBlank())
        require(targetExchangeRateToLkrScaled > 0L)
        return JSONObject().apply {
            put("kind", "rss_transfer_currency_v1")
            put("targetAmountMinor", targetAmountMinor)
            put("targetCurrencyCode", targetCurrencyCode.trim().uppercase())
            put("targetExchangeRateToLkrScaled", targetExchangeRateToLkrScaled)
        }.toString()
    }

    fun parseTransferCurrencyDetails(walletSplitsJson: String): TransferCurrencyDetails? {
        val trimmed = walletSplitsJson.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null
        return runCatching {
            val obj = JSONObject(trimmed)
            if (obj.optString("kind") != "rss_transfer_currency_v1") {
                null
            } else {
                val amount = obj.optLong("targetAmountMinor", -1L)
                val code = obj.optString("targetCurrencyCode").trim().uppercase()
                val rate = obj.optLong("targetExchangeRateToLkrScaled", 0L)
                if (amount < 0L || code.isBlank() || rate <= 0L) null
                else TransferCurrencyDetails(amount, code, rate)
            }
        }.getOrNull()
    }

    private val payableRefRegex = Regex("""\s*\[\[RSS_PAYABLE_REF:([A-Za-z0-9_-]+)]]""")

    fun isLinkedTransferFeeMemo(memo: String): Boolean =
        Regex("""\[\[RSS_TRANSFER_FEE_FOR:\d+]]""").containsMatchIn(memo)

    fun extractPayableRef(memo: String): String =
        payableRefRegex.find(memo)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    fun stripPayableRef(memo: String): String =
        payableRefRegex.replace(memo, "").trim()

    fun attachPayableRef(userMemo: String, refId: String): String {
        val cleanMemo = stripPayableRef(userMemo)
        val cleanRef = refId.trim()
        if (cleanRef.isEmpty()) return cleanMemo
        return if (cleanMemo.isEmpty()) "[[RSS_PAYABLE_REF:$cleanRef]]"
        else "$cleanMemo [[RSS_PAYABLE_REF:$cleanRef]]"
    }

    /** Internal fee-link and payable-reference markers are never user-facing notes. */
    fun displayableMemo(memo: String): String =
        if (isLinkedTransferFeeMemo(memo)) "" else stripPayableRef(memo)

    fun computeWalletBalances(
        wallets: List<Pair<String, Long>>,
        entries: Iterable<WalletBalanceEntry>,
        extraDeductionsByLower: Map<String, Long> = emptyMap()
    ): Map<String, Long> {
        val deltasByLower = HashMap<String, Long>(wallets.size.coerceAtLeast(16))
        for (entry in entries) {
            when (entry.type.trim().lowercase()) {
                "transfer" -> {
                    val arrowIdx = entry.wallet.indexOf('→')
                    if (arrowIdx >= 0 && entry.wallet.indexOf('→', arrowIdx + 1) < 0) {
                        val fromLower = entry.wallet.substring(0, arrowIdx).trim().lowercase()
                        val toLower = entry.wallet.substring(arrowIdx + 1).trim().lowercase()
                        if (fromLower.isNotEmpty() && toLower.isNotEmpty() && fromLower == toLower) {
                            continue
                        }
                        if (fromLower.isNotEmpty()) {
                            deltasByLower[fromLower] = (deltasByLower[fromLower] ?: 0L) - entry.totalMinor
                        }
                        if (toLower.isNotEmpty() && toLower != fromLower) {
                            val targetAmt = parseTransferCurrencyDetails(entry.walletSplitsJson)?.targetAmountMinor
                                ?: entry.totalMinor
                            deltasByLower[toLower] = (deltasByLower[toLower] ?: 0L) + targetAmt
                        }
                    }
                }
                "income", "expense" -> {
                    val sign = if (entry.type.trim().equals("Income", ignoreCase = true)) 1L else -1L
                    val explicit = parseExplicitSplits(entry.walletSplitsJson)
                    if (explicit.isNotEmpty()) {
                        for (split in explicit) {
                            val key = split.wallet.trim().lowercase()
                            if (key.isNotEmpty()) {
                                deltasByLower[key] = (deltasByLower[key] ?: 0L) + sign * split.amountMinor
                            }
                        }
                    } else {
                        val key = entry.wallet.trim().lowercase()
                        if (key.isNotEmpty()) {
                            deltasByLower[key] = (deltasByLower[key] ?: 0L) + sign * entry.totalMinor
                        }
                    }
                }
            }
        }
        val result = LinkedHashMap<String, Long>(wallets.size)
        for ((name, openingMinor) in wallets) {
            val key = name.trim().lowercase()
            val extraDeduction = extraDeductionsByLower[key] ?: 0L
            result[name] = openingMinor + (deltasByLower[key] ?: 0L) - extraDeduction
        }
        return result
    }

    fun signedDeltaForWallet(
        type: String,
        targetWallet: String,
        totalMinor: Long,
        walletField: String,
        walletSplitsJson: String
    ): Long {
        val normalizedTarget = targetWallet.trim()
        if (normalizedTarget.isEmpty()) return 0L
        if (type.trim().equals("Transfer", ignoreCase = true)) {
            val arrowIdx = walletField.indexOf('→')
            if (arrowIdx >= 0 && walletField.indexOf('→', arrowIdx + 1) < 0) {
                val from = walletField.substring(0, arrowIdx).trim()
                val to = walletField.substring(arrowIdx + 1).trim()
                if (from.isNotEmpty() && from.equals(to, ignoreCase = true)) return 0L
                if (from.equals(normalizedTarget, ignoreCase = true)) return -totalMinor
                if (to.equals(normalizedTarget, ignoreCase = true)) {
                    return parseTransferCurrencyDetails(walletSplitsJson)?.targetAmountMinor ?: totalMinor
                }
            }
            return 0L
        }
        val explicit = parseExplicitSplits(walletSplitsJson)
        val matchedAmt = if (explicit.isNotEmpty()) {
            explicit.filter { it.wallet.trim().equals(normalizedTarget, ignoreCase = true) }.sumOf { it.amountMinor }
        } else if (walletField.trim().equals(normalizedTarget, ignoreCase = true)) {
            totalMinor
        } else {
            0L
        }
        if (matchedAmt == 0L) return 0L
        return when {
            type.trim().equals("Income", ignoreCase = true) -> matchedAmt
            type.trim().equals("Expense", ignoreCase = true) -> -matchedAmt
            else -> 0L
        }
    }

    fun amountShareForWallet(
        type: String,
        targetWallet: String,
        totalMinor: Long,
        walletField: String,
        walletSplitsJson: String
    ): Long {
        if (type == "Transfer") {
            val arrowIdx = walletField.indexOf('→')
            if (arrowIdx < 0 || walletField.indexOf('→', arrowIdx + 1) >= 0) return 0L
            val from = walletField.substring(0, arrowIdx).trim()
            val to = walletField.substring(arrowIdx + 1).trim()
            if (from.equals(targetWallet, ignoreCase = true)) return totalMinor
            if (to.equals(targetWallet, ignoreCase = true)) {
                return parseTransferCurrencyDetails(walletSplitsJson)?.targetAmountMinor ?: totalMinor
            }
            return 0L
        }
        val explicit = parseExplicitSplits(walletSplitsJson)
        return if (explicit.isNotEmpty()) {
            explicit.filter { it.wallet.equals(targetWallet, ignoreCase = true) }.sumOf { it.amountMinor }
        } else if (walletField.equals(targetWallet, ignoreCase = true)) {
            totalMinor
        } else {
            0L
        }
    }

    fun matchesWallet(
        type: String,
        targetWallet: String,
        walletField: String,
        walletSplitsJson: String
    ): Boolean {
        if (type == "Transfer") {
            val arrowIdx = walletField.indexOf('→')
            if (arrowIdx >= 0 && walletField.indexOf('→', arrowIdx + 1) < 0) {
                val from = walletField.substring(0, arrowIdx).trim()
                val to = walletField.substring(arrowIdx + 1).trim()
                return from.equals(targetWallet, ignoreCase = true) || to.equals(targetWallet, ignoreCase = true)
            }
            return false
        }
        val explicit = parseExplicitSplits(walletSplitsJson)
        return if (explicit.isNotEmpty()) {
            explicit.any { it.wallet.equals(targetWallet, ignoreCase = true) }
        } else {
            walletField.equals(targetWallet, ignoreCase = true)
        }
    }

    fun renameWalletInSplitsJson(
        walletSplitsJson: String,
        oldName: String,
        newName: String
    ): String {
        val explicit = parseExplicitSplits(walletSplitsJson)
        if (explicit.isEmpty()) return walletSplitsJson
        var changed = false
        val updated = explicit.map { split ->
            if (split.wallet.equals(oldName, ignoreCase = true)) {
                changed = true
                split.copy(wallet = newName)
            } else {
                split
            }
        }
        return if (changed) encodeSplits(updated) else walletSplitsJson
    }
}
