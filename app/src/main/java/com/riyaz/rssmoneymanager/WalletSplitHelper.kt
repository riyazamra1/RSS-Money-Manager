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
        return runCatching {
            val obj = JSONObject(walletSplitsJson)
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

    fun isLinkedTransferFeeMemo(memo: String): Boolean =
        Regex("""\[\[RSS_TRANSFER_FEE_FOR:\d+]]""").containsMatchIn(memo)

    /** Internal fee-link markers are never user-facing notes. */
    fun displayableMemo(memo: String): String =
        if (isLinkedTransferFeeMemo(memo)) "" else memo.trim()

    fun signedDeltaForWallet(
        type: String,
        targetWallet: String,
        totalMinor: Long,
        walletField: String,
        walletSplitsJson: String
    ): Long {
        if (type == "Transfer") {
            val parts = walletField.split("→").map { it.trim() }
            if (parts.size == 2) {
                if (parts[0].equals(targetWallet, ignoreCase = true)) return -totalMinor
                if (parts[1].equals(targetWallet, ignoreCase = true)) {
                    return parseTransferCurrencyDetails(walletSplitsJson)?.targetAmountMinor ?: totalMinor
                }
            }
            return 0L
        }
        val explicit = parseExplicitSplits(walletSplitsJson)
        val matchedAmt = if (explicit.isNotEmpty()) {
            explicit.filter { it.wallet.equals(targetWallet, ignoreCase = true) }.sumOf { it.amountMinor }
        } else if (walletField.equals(targetWallet, ignoreCase = true)) {
            totalMinor
        } else {
            0L
        }
        if (matchedAmt == 0L) return 0L
        return when (type) {
            "Income" -> matchedAmt
            "Expense" -> -matchedAmt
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
            val parts = walletField.split("→").map { it.trim() }
            if (parts.size != 2) return 0L
            if (parts[0].equals(targetWallet, ignoreCase = true)) return totalMinor
            if (parts[1].equals(targetWallet, ignoreCase = true)) {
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
            val parts = walletField.split("→").map { it.trim() }
            return parts.any { it.equals(targetWallet, ignoreCase = true) }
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
