package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CurrencyAwareTransferTest {
    @Test
    fun localToForeignTransferConvertsDestinationAmount() {
        // LKR 5,000.00 / 300 LKR per USD = USD 16.67 (rounded to cents).
        assertEquals(
            1_667L,
            HistoricalCurrencyConversion.convertMinorBetweenCurrencies(
                sourceAmountMinor = 500_000L,
                sourceCurrency = "LKR",
                sourceRateToLkrScaled = HistoricalCurrencyConversion.RATE_SCALE,
                targetCurrency = "USD",
                targetRateToLkrScaled = 300L * HistoricalCurrencyConversion.RATE_SCALE
            )
        )
    }

    @Test
    fun foreignToLocalTransferConvertsDestinationAmount() {
        assertEquals(
            500_100L,
            HistoricalCurrencyConversion.convertMinorBetweenCurrencies(
                sourceAmountMinor = 1_667L,
                sourceCurrency = "USD",
                sourceRateToLkrScaled = 300L * HistoricalCurrencyConversion.RATE_SCALE,
                targetCurrency = "LKR",
                targetRateToLkrScaled = HistoricalCurrencyConversion.RATE_SCALE
            )
        )
    }

    @Test
    fun transferDebitsSourceAndCreditsConvertedDestinationAmount() {
        val details = WalletSplitHelper.encodeTransferCurrencyDetails(
            targetAmountMinor = 1_667L,
            targetCurrencyCode = "USD",
            targetExchangeRateToLkrScaled = 300L * HistoricalCurrencyConversion.RATE_SCALE
        )
        assertEquals(1_667L, WalletSplitHelper.parseTransferCurrencyDetails(details)?.targetAmountMinor)
        assertEquals(
            -500_000L,
            WalletSplitHelper.signedDeltaForWallet("Transfer", "Local Cash", 500_000L,
                "Local Cash → USD Wallet", details)
        )
        assertEquals(
            1_667L,
            WalletSplitHelper.signedDeltaForWallet("Transfer", "USD Wallet", 500_000L,
                "Local Cash → USD Wallet", details)
        )
        assertEquals(
            500_000L,
            WalletSplitHelper.amountShareForWallet("Transfer", "Local Cash", 500_000L,
                "Local Cash → USD Wallet", details)
        )
        assertEquals(
            1_667L,
            WalletSplitHelper.amountShareForWallet("Transfer", "USD Wallet", 500_000L,
                "Local Cash → USD Wallet", details)
        )
    }

    @Test
    fun legacySameCurrencyTransferKeepsOriginalAmount() {
        assertEquals(
            500_000L,
            WalletSplitHelper.signedDeltaForWallet("Transfer", "Destination", 500_000L,
                "Source → Destination", "")
        )
        assertNull(WalletSplitHelper.parseTransferCurrencyDetails(""))
    }

    @Test
    fun internalTransferFeeMarkerIsNeverDisplayedAsMemo() {
        val memo = "Transfer fee (BOC → HNB) [[RSS_TRANSFER_FEE_FOR:20]]"
        assertTrue(WalletSplitHelper.isLinkedTransferFeeMemo(memo))
        assertFalse(WalletSplitHelper.displayableMemo(memo).contains("RSS_TRANSFER_FEE_FOR"))
        assertEquals("", WalletSplitHelper.displayableMemo(memo))
    }
}
