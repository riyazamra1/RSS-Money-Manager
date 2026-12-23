package com.riyaz.rssmoneymanager

/** Central rules for wallet types and the permanent default Cash account. */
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
}
