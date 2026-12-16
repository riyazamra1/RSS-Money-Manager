package com.riyaz.rssmoneymanager

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletPolicyTest {
    @Test
    fun bankLogosAreLimitedToBankCardSavingsAndCreditCardWalletTypes() {
        assertTrue(WalletPolicy.supportsBankLogo("Bank"))
        assertTrue(WalletPolicy.supportsBankLogo("Card"))
        assertTrue(WalletPolicy.supportsBankLogo("Savings"))
        assertTrue(WalletPolicy.supportsBankLogo("Credit Card"))
        assertTrue(WalletPolicy.supportsBankLogo("Credit"))
        assertTrue(WalletPolicy.supportsBankLogo("Credit Card"))
        assertFalse(WalletPolicy.supportsBankLogo("Cash"))
        assertFalse(WalletPolicy.supportsBankLogo("Savings"))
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
