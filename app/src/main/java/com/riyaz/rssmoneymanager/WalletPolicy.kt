package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import java.util.Locale

/** Central rules for wallet types, Pay Later liability accounts, and the permanent default Cash account. */
object WalletPolicy {
    private val bankLogoWalletTypes = setOf("bank", "card", "savings", "credit", "credit card")

    fun supportsBankLogo(walletType: String): Boolean =
        walletType.trim().lowercase() in bankLogoWalletTypes

    /** The first Cash-type wallet is permanent; additional Cash wallets remain deletable. */
    fun isPrimaryCashWallet(wallets: List<Pair<String, String>>, targetName: String): Boolean {
        val primaryCashName = wallets.firstOrNull { (name, type) ->
            type.equals("Cash", ignoreCase = true) ||
                (type.isBlank() && name.equals("Cash", ignoreCase = true))
        }?.first ?: return false
        return primaryCashName.equals(targetName, ignoreCase = true)
    }

    fun loadPayableWalletNames(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val raw = listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
            .firstOrNull { candidate ->
                !candidate.isNullOrBlank() && runCatching { JSONArray(candidate).length() > 0 }.getOrDefault(false)
            } ?: return emptySet()
        val result = HashSet<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("payLaterEnabled", false)) {
                    val name = obj.optString("name").trim().lowercase(Locale.ROOT)
                    if (name.isNotEmpty()) result.add(name)
                }
            }
        }
        return result
    }

    fun isPayableWallet(context: Context, walletName: String): Boolean {
        val key = walletName.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return false
        return key in loadPayableWalletNames(context)
    }

    fun filterNormalWalletNames(context: Context, walletNames: List<String>): List<String> {
        val payable = loadPayableWalletNames(context)
        if (payable.isEmpty()) return walletNames
        return walletNames.filter { it.trim().lowercase(Locale.ROOT) !in payable }
    }
}
