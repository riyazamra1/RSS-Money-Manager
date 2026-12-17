package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HistoricalCurrencyConversionTest {
    @Test fun lkrUsesIdentityRate() {
        assertEquals(12345L, HistoricalCurrencyConversion.convertMinorToLkr(12345L, "LKR", 0L))
    }

    @Test fun convertsForeignMinorUnitsUsingScaledRate() {
        // USD 1.00 at LKR 300.00 => LKR 30,000.00 in minor units.
        assertEquals(
            3_000_000L,
            HistoricalCurrencyConversion.convertMinorToLkr(
                100L, "USD", 30_000L * HistoricalCurrencyConversion.RATE_SCALE
            )
        )
    }

    @Test fun roundsHalfUpToNearestMinorUnit() {
        // 1 source minor unit × 1.005 = 1.005 LKR minor units => 1.
        assertEquals(
            1L,
            HistoricalCurrencyConversion.convertMinorToLkr(
                1L, "EUR", 1_005_000_00L
            )
        )
    }

    @Test fun rejectsMissingForeignRate() {
        assertThrows(IllegalArgumentException::class.java) {
            HistoricalCurrencyConversion.convertMinorToLkr(100L, "USD", 0L)
        }
    }

    @Test fun snapshotRetainsTransactionCurrencyAndRate() {
        val result = HistoricalCurrencyConversion.snapshot(250L, "USD", 30_000L * 100_000_000L, 0L)
        assertEquals("USD", result.currencyCode)
        assertEquals(7_500_000L, result.lkrAmountMinor)
        assertEquals(30_000L * 100_000_000L, result.rateToLkrScaled)
        assertEquals("1970-01-01", result.rateDate)
    }
}
