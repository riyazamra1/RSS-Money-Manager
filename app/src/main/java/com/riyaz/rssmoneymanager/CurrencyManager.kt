package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val name: String
)

object CurrencyManager {
    private const val PREF_NAME = "money_manager"
    private const val KEY_CURRENCY_CODE = "selected_currency_code"
    private const val KEY_FIRST_TIME_SETUP_DONE = "first_time_workspace_setup_done"

    val SUPPORTED_CURRENCIES = listOf(
        CurrencyInfo("LKR", "Rs", "Sri Lankan Rupee"),
        CurrencyInfo("USD", "$", "US Dollar"),
        CurrencyInfo("EUR", "€", "Euro"),
        CurrencyInfo("GBP", "£", "British Pound"),
        CurrencyInfo("INR", "₹", "Indian Rupee"),
        CurrencyInfo("AED", "AED", "UAE Dirham"),
        CurrencyInfo("SAR", "SAR", "Saudi Riyal"),
        CurrencyInfo("QAR", "QAR", "Qatari Riyal"),
        CurrencyInfo("KWD", "KWD", "Kuwaiti Dinar"),
        CurrencyInfo("OMR", "OMR", "Omani Rial"),
        CurrencyInfo("BHD", "BHD", "Bahraini Dinar"),
        CurrencyInfo("MYR", "RM", "Malaysian Ringgit"),
        CurrencyInfo("SGD", "S$", "Singapore Dollar"),
        CurrencyInfo("IDR", "Rp", "Indonesian Rupiah"),
        CurrencyInfo("THB", "฿", "Thai Baht"),
        CurrencyInfo("PHP", "₱", "Philippine Peso"),
        CurrencyInfo("PKR", "Rs", "Pakistani Rupee"),
        CurrencyInfo("BDT", "৳", "Bangladeshi Taka"),
        CurrencyInfo("NPR", "Rs", "Nepalese Rupee"),
        CurrencyInfo("MVR", "Rf", "Maldivian Rufiyaa"),
        CurrencyInfo("CNY", "¥", "Chinese Yuan"),
        CurrencyInfo("JPY", "¥", "Japanese Yen"),
        CurrencyInfo("KRW", "₩", "South Korean Won"),
        CurrencyInfo("HKD", "HK$", "Hong Kong Dollar"),
        CurrencyInfo("TWD", "NT$", "New Taiwan Dollar"),
        CurrencyInfo("VND", "₫", "Vietnamese Dong"),
        CurrencyInfo("AUD", "A$", "Australian Dollar"),
        CurrencyInfo("NZD", "NZ$", "New Zealand Dollar"),
        CurrencyInfo("CAD", "CA$", "Canadian Dollar"),
        CurrencyInfo("CHF", "CHF", "Swiss Franc"),
        CurrencyInfo("SEK", "kr", "Swedish Krona"),
        CurrencyInfo("NOK", "kr", "Norwegian Krone"),
        CurrencyInfo("DKK", "kr", "Danish Krone"),
        CurrencyInfo("PLN", "zł", "Polish Zloty"),
        CurrencyInfo("CZK", "Kč", "Czech Koruna"),
        CurrencyInfo("HUF", "Ft", "Hungarian Forint"),
        CurrencyInfo("RON", "lei", "Romanian Leu"),
        CurrencyInfo("TRY", "₺", "Turkish Lira"),
        CurrencyInfo("RUB", "₽", "Russian Ruble"),
        CurrencyInfo("ZAR", "R", "South African Rand"),
        CurrencyInfo("NGN", "₦", "Nigerian Naira"),
        CurrencyInfo("KES", "KSh", "Kenyan Shilling"),
        CurrencyInfo("EGP", "E£", "Egyptian Pound"),
        CurrencyInfo("GHS", "GH₵", "Ghanaian Cedi"),
        CurrencyInfo("MAD", "MAD", "Moroccan Dirham"),
        CurrencyInfo("BRL", "R$", "Brazilian Real"),
        CurrencyInfo("MXN", "MX$", "Mexican Peso"),
        CurrencyInfo("ARS", "ARS$", "Argentine Peso"),
        CurrencyInfo("CLP", "CLP$", "Chilean Peso"),
        CurrencyInfo("COP", "COP$", "Colombian Peso")
    )

    fun findByCode(code: String?): CurrencyInfo? =
        if (code.isNullOrBlank()) null
        else SUPPORTED_CURRENCIES.find { it.code.equals(code.trim(), ignoreCase = true) }

    fun getSelectedCurrency(context: Context): CurrencyInfo {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val code = prefs.getString(KEY_CURRENCY_CODE, "LKR") ?: "LKR"
        return SUPPORTED_CURRENCIES.find { it.code == code } ?: SUPPORTED_CURRENCIES.first()
    }

    fun setSelectedCurrency(context: Context, code: String, notifySync: Boolean = true) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val previous = prefs.getString(KEY_CURRENCY_CODE, "LKR") ?: "LKR"
        prefs.edit().putString(KEY_CURRENCY_CODE, code).apply()
        if (notifySync && !previous.equals(code, ignoreCase = true)) {
            RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
        }
    }

    fun isFirstTimeWorkspaceSetupCompleted(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_FIRST_TIME_SETUP_DONE, false)
    }

    fun setFirstTimeWorkspaceSetupCompleted(context: Context, completed: Boolean) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_FIRST_TIME_SETUP_DONE, completed).apply()
    }

    /**
     * Applies first-time setup for Currency, Primary Account/Wallet, Start Money (Opening Balance),
     * and core configuration preferences, updating both SharedPreferences and widget state.
     */
    fun applyFirstTimeWorkspaceSetup(
        context: Context,
        currencyCode: String,
        accountName: String,
        accountType: String,
        startMoneyMinor: Long,
        firstDayOfWeek: String = "Monday",
        firstDayOfMonth: Int = 1,
        startupScreen: String = "Home (Dashboard)",
        carryOverEnabled: Boolean = true,
        autoSyncEnabled: Boolean = false
    ) {
        val cleanName = accountName.trim().ifBlank { "Cash" }
        val cleanType = accountType.trim().ifBlank { "Cash" }
        setSelectedCurrency(context, currencyCode)

        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val existingWalletsRaw = prefs.getString("wallets", prefs.getString("wallets_json", "[]")).orEmpty()
        val existingArray = runCatching { JSONArray(existingWalletsRaw) }.getOrDefault(JSONArray())

        val newWalletsArray = JSONArray()
        newWalletsArray.put(
            JSONObject().apply {
                put("name", cleanName)
                put("type", cleanType)
                put("openingMinor", startMoneyMinor)
            }
        )

        for (i in 0 until existingArray.length()) {
            val w = existingArray.optJSONObject(i) ?: continue
            val wName = w.optString("name")
            if (!wName.equals(cleanName, ignoreCase = true) && newWalletsArray.length() < 4) {
                newWalletsArray.put(w)
            }
        }

        if (newWalletsArray.length() == 1) {
            if (!cleanName.equals("Bank Account", ignoreCase = true)) {
                newWalletsArray.put(
                    JSONObject().apply {
                        put("name", "Bank Account")
                        put("type", "Bank")
                        put("openingMinor", 0L)
                    }
                )
            }
            if (!cleanName.equals("Savings", ignoreCase = true)) {
                newWalletsArray.put(
                    JSONObject().apply {
                        put("name", "Savings")
                        put("type", "Savings")
                        put("openingMinor", 0L)
                    }
                )
            }
        }

        var totalOpeningMinor = 0L
        for (i in 0 until newWalletsArray.length()) {
            val w = newWalletsArray.optJSONObject(i)
            if (w != null && !w.optBoolean("excluded", false)) {
                totalOpeningMinor += w.optLong("openingMinor", 0L)
            }
        }

        val incomeMinor = prefs.getLong("incomeMinor", 0L)
        val expenseMinor = prefs.getLong("expenseMinor", 0L)
        val netBalanceMinor = totalOpeningMinor + incomeMinor - expenseMinor

        prefs.edit()
            .putString(KEY_CURRENCY_CODE, currencyCode)
            .putString("wallets", newWalletsArray.toString())
            .putString("wallets_json", newWalletsArray.toString())
            .putLong("balanceMinor", netBalanceMinor)
            .putBoolean(KEY_FIRST_TIME_SETUP_DONE, true)
            .apply()

        val settingsPrefs = context.getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE)
        settingsPrefs.edit()
            .putString("first_day_week", firstDayOfWeek)
            .putInt("first_day_month", firstDayOfMonth.coerceIn(1, 28))
            .putString("startup_screen", startupScreen)
            .putBoolean("carry_over", carryOverEnabled)
            .apply()

        GoogleDriveSyncManager.setAutoSyncEnabled(context, autoSyncEnabled)
        RssMoneyWidgetProvider.updateAllWidgets(context)
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
    }

    fun formatMinorWithCurrency(context: Context, minor: Long, currency: CurrencyInfo): String {
        return formatMinorWithSymbol(minor, currency.symbol)
    }

    fun formatMinor(minor: Long, currency: CurrencyInfo): String {
        return formatMinorWithSymbol(minor, currency.symbol)
    }

    fun formatMinorWithSymbol(minor: Long, symbol: String): String {
        val sign = if (minor < 0) "-" else ""
        val abs = kotlin.math.abs(minor)
        return String.format(Locale.US, "%s%s %,d.%02d", sign, symbol, abs / 100, abs % 100)
    }

    fun formatMinor(context: Context, minor: Long): String {
        return formatMinor(minor, getSelectedCurrency(context))
    }

    fun parseMinor(raw: String): Long {
        val cleaned = raw.trim().replace(",", "").replace(Regex("[^0-9.-]"), "")
        if (cleaned.isBlank()) return 0L
        return runCatching {
            BigDecimal(cleaned)
                .setScale(2, RoundingMode.HALF_UP)
                .multiply(BigDecimal(100))
                .toLong()
        }.getOrDefault(0L)
    }
}
