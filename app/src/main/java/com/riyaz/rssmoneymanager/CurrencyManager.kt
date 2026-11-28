package com.riyaz.rssmoneymanager

import android.content.Context
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val displayName: String
)

object CurrencyManager {
    private const val PREFS = "money_manager_currency"
    private const val KEY_CURRENCY = "selected_currency_code"

    val SUPPORTED_CURRENCIES = listOf(
        CurrencyInfo("LKR", "Rs.", "Sri Lankan Rupee (Rs.)"),
        CurrencyInfo("USD", "$", "US Dollar ($)"),
        CurrencyInfo("EUR", "€", "Euro (€)"),
        CurrencyInfo("GBP", "£", "British Pound (£)"),
        CurrencyInfo("INR", "₹", "Indian Rupee (₹)"),
        CurrencyInfo("AED", "AED", "UAE Dirham (AED)"),
        CurrencyInfo("CAD", "CA$", "Canadian Dollar (CA$)"),
        CurrencyInfo("AUD", "AU$", "Australian Dollar (AU$)"),
        CurrencyInfo("JPY", "¥", "Japanese Yen (¥)"),
        CurrencyInfo("SGD", "SG$", "Singapore Dollar (SG$)")
    )

    fun getSelectedCurrency(context: Context): CurrencyInfo {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = prefs.getString(KEY_CURRENCY, "LKR") ?: "LKR"
        return SUPPORTED_CURRENCIES.find { it.code.equals(code, ignoreCase = true) }
            ?: SUPPORTED_CURRENCIES.first()
    }

    fun setSelectedCurrency(context: Context, code: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CURRENCY, code).apply()
    }

    fun formatMinor(context: Context, minorUnits: Long): String {
        val currency = getSelectedCurrency(context)
        return formatMinorWithSymbol(minorUnits, currency.symbol)
    }

    fun formatMinorWithSymbol(minorUnits: Long, symbol: String): String {
        val isNegative = minorUnits < 0
        val absMinor = kotlin.math.abs(minorUnits)
        val decimal = BigDecimal.valueOf(absMinor, 2)
        val formatSymbols = DecimalFormatSymbols(Locale.US).apply {
            groupingSeparator = ','
            decimalSeparator = '.'
        }
        val df = DecimalFormat("#,##0.00", formatSymbols)
        val formatted = df.format(decimal)
        return if (isNegative) "-$symbol $formatted" else "$symbol $formatted"
    }

    fun parseMinor(text: String): Long = try {
        val cleaned = text.trim()
            .replace(",", "")
            .replace(Regex("[^0-9.-]"), "")
        if (cleaned.isEmpty() || cleaned == "-" || cleaned == ".") 0L
        else {
            BigDecimal(cleaned)
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact()
        }
    } catch (_: Exception) {
        0L
    }
}
