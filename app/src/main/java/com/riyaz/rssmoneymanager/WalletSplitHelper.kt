package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class WalletSplit(
    val wallet: String,
    val amountMinor: Long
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
                var delta = 0L
                if (parts[0].equals(targetWallet, ignoreCase = true)) delta -= totalMinor
                if (parts[1].equals(targetWallet, ignoreCase = true)) delta += totalMinor
                return delta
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
        if (type == "Transfer") return totalMinor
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
