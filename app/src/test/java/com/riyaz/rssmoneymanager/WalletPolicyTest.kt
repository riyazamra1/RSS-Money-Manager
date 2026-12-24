package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletPolicyTest {
    @Test
    fun walletChoicesExcludeSyntheticSplitLabelsButKeepRealWallets() {
        assertEquals(
            listOf("Cash", "Commercial", "HNB", "Savings + Investments"),
            WalletSplitHelper.realWalletNames(
                listOf("Cash", "Commercial", "HNB", "Commercial + HNB", "Savings + Investments")
            )
        )
    }

    @Test
    fun walletChoicesExcludeSplitLabelsWithoutSpacesAroundPlus() {
        assertEquals(
            listOf("Cash", "Commercial", "HNB", "Savings + Investments"),
            WalletSplitHelper.realWalletNames(
                listOf("Cash", "Commercial", "HNB", "Commercial+hnb", "Cash+Commercial", "Savings + Investments")
            )
        )
    }

    @Test
    fun walletChoicesRemoveDuplicateNamesIgnoringCase() {
        assertEquals(
            listOf("Cash", "Commercial"),
            WalletSplitHelper.realWalletNames(listOf("Cash", "cash", "Commercial", "commercial"))
        )
    }

    @Test
    fun bankLogosAreLimitedToBankCardSavingsAndCreditCardWalletTypes() {
        assertTrue(WalletPolicy.supportsBankLogo("Bank"))
        assertTrue(WalletPolicy.supportsBankLogo("Card"))
        assertTrue(WalletPolicy.supportsBankLogo("Savings"))
        assertTrue(WalletPolicy.supportsBankLogo("Credit Card"))
        assertTrue(WalletPolicy.supportsBankLogo("Credit"))
        assertFalse(WalletPolicy.supportsBankLogo("Cash"))
        assertFalse(WalletPolicy.supportsBankLogo("Investment"))
        assertFalse(WalletPolicy.supportsBankLogo("Other"))
    }

    @Test
    fun onlyFirstCashWalletIsProtectedFromDeletion() {
        val wallets = listOf("Cash" to "Cash", "Daily Cash" to "Cash", "Bank" to "Bank")
        assertTrue(WalletPolicy.isPrimaryCashWallet(wallets, "Cash"))
        assertFalse(WalletPolicy.isPrimaryCashWallet(wallets, "Daily Cash"))
        assertFalse(WalletPolicy.isPrimaryCashWallet(wallets, "Bank"))
    }
}
