package com.riyaz.rssmoneymanager

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exact currency conversion primitives. Rates are stored as LKR major units per one
 * source-currency major unit, scaled by 1e8. A rate is snapshotted on each transaction.
 * This class deliberately does not invent or silently substitute exchange rates.
 */
object HistoricalCurrencyConversion {
    const val RATE_SCALE = 100_000_000L

    data class Snapshot(
        val currencyCode: String,
        val lkrAmountMinor: Long,
        val rateToLkrScaled: Long,
        val rateDate: String
    )

    fun convertMinorToLkr(
        sourceAmountMinor: Long,
        sourceCurrency: String,
        rateToLkrScaled: Long
    ): Long {
        require(sourceAmountMinor >= 0L) { "Amount cannot be negative." }
        require(sourceCurrency.isNotBlank()) { "Currency code is required." }
        if (sourceCurrency.equals("LKR", ignoreCase = true)) return sourceAmountMinor
        require(rateToLkrScaled > 0L) { "A valid exchange rate is required." }
        return BigDecimal.valueOf(sourceAmountMinor)
            .multiply(BigDecimal.valueOf(rateToLkrScaled))
            .divide(BigDecimal.valueOf(RATE_SCALE), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun convertMinorBetweenCurrencies(
        sourceAmountMinor: Long,
        sourceCurrency: String,
        sourceRateToLkrScaled: Long,
        targetCurrency: String,
        targetRateToLkrScaled: Long
    ): Long {
        require(sourceAmountMinor >= 0L) { "Amount cannot be negative." }
        val sourceCode = sourceCurrency.trim().uppercase(Locale.ROOT)
        val targetCode = targetCurrency.trim().uppercase(Locale.ROOT)
        require(sourceCode.isNotBlank() && targetCode.isNotBlank()) { "Currency codes are required." }
        if (sourceCode == targetCode) return sourceAmountMinor
        val sourceRate = if (sourceCode == "LKR") RATE_SCALE else sourceRateToLkrScaled
        val targetRate = if (targetCode == "LKR") RATE_SCALE else targetRateToLkrScaled
        require(sourceRate > 0L && targetRate > 0L) { "Valid exchange rates are required for both currencies." }
        return BigDecimal.valueOf(sourceAmountMinor)
            .multiply(BigDecimal.valueOf(sourceRate))
            .divide(BigDecimal.valueOf(targetRate), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun snapshot(
        sourceAmountMinor: Long,
        sourceCurrency: String,
        rateToLkrScaled: Long,
        transactionDateMillis: Long
    ): Snapshot {
        val code = sourceCurrency.trim().uppercase(Locale.ROOT)
        val rate = if (code == "LKR") RATE_SCALE else rateToLkrScaled
        val amount = convertMinorToLkr(sourceAmountMinor, code, rate)
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(transactionDateMillis))
        return Snapshot(code, amount, rate, date)
    }
}
