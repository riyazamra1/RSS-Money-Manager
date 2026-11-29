package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Interactive First-Time Setup dialog for configuring:
 * 1. Currency (50 global currencies)
 * 2. Primary Account / Wallet Name & Type (Cash, Bank, Savings, Card)
 * 3. Start Money (Opening Balance)
 * 4. More Settings (First day of week, First day of month, Startup screen, Carry over, Auto Sync)
 */
object FirstTimeSetupHelper {

    fun showSetupDialog(
        activity: Activity,
        isInitialLaunch: Boolean = false,
        onCompleted: (() -> Unit)? = null
    ) {
        val currentCurrency = CurrencyManager.getSelectedCurrency(activity)
        val mainPrefs = activity.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val settingsPrefs = activity.getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE)

        val walletsArray = runCatching {
            JSONArray(mainPrefs.getString("wallets", mainPrefs.getString("wallets_json", "[]")))
        }.getOrDefault(JSONArray())
        val firstWallet = walletsArray.optJSONObject(0)
        val initialAccountName = firstWallet?.optString("name")?.takeIf { it.isNotBlank() } ?: "Cash"
        val initialAccountType = firstWallet?.optString("type")?.takeIf { it.isNotBlank() } ?: "Cash"
        val initialOpeningMinor = firstWallet?.optLong("openingMinor", 0L) ?: 0L

        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val scrollView = ScrollView(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }
        scrollView.addView(container)

        fun addLabel(title: String) {
            container.addView(
                TextView(activity).apply {
                    text = title
                    textSize = 13f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(0, dp(10), 0, dp(4))
                }
            )
        }

        // 1. Currency Spinner
        addLabel("1. Primary Currency (${CurrencyManager.SUPPORTED_CURRENCIES.size} currencies)")
        val currencyLabels = CurrencyManager.SUPPORTED_CURRENCIES.map { "${it.code} (${it.symbol}) — ${it.name}" }
        val currencySpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, currencyLabels)
            val idx = CurrencyManager.SUPPORTED_CURRENCIES.indexOfFirst { it.code == currentCurrency.code }.coerceAtLeast(0)
            setSelection(idx)
        }
        container.addView(currencySpinner)

        // 2. Primary Account / Wallet Name
        addLabel("2. Primary Account / Wallet Name")
        val accountNameInput = EditText(activity).apply {
            hint = "e.g. Cash, Main Bank, Commercial Bank"
            setText(initialAccountName)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        container.addView(accountNameInput)

        // 3. Account Type
        addLabel("3. Account Type")
        val accountTypes = listOf("Cash", "Bank", "Savings", "Card", "Mobile Wallet")
        val accountTypeSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, accountTypes)
            val typeIdx = accountTypes.indexOfFirst { it.equals(initialAccountType, ignoreCase = true) }.coerceAtLeast(0)
            setSelection(typeIdx)
        }
        container.addView(accountTypeSpinner)

        // 4. Start Money (Opening Balance)
        addLabel("4. Start Money (Opening Balance)")
        val startMoneyInput = EditText(activity).apply {
            hint = "0.00"
            val formattedInitial = if (initialOpeningMinor > 0L) {
                String.format(Locale.US, "%d.%02d", initialOpeningMinor / 100, initialOpeningMinor % 100)
            } else {
                "0.00"
            }
            setText(formattedInitial)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        container.addView(startMoneyInput)

        // 5. More Settings: First day of week
        addLabel("5. First Day of Week")
        val daysOfWeek = listOf("Monday", "Sunday", "Saturday")
        val currentFirstDayWeek = settingsPrefs.getString("first_day_week", "Monday") ?: "Monday"
        val firstDayWeekSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, daysOfWeek)
            setSelection(daysOfWeek.indexOf(currentFirstDayWeek).coerceAtLeast(0))
        }
        container.addView(firstDayWeekSpinner)

        // 6. More Settings: First day of month
        addLabel("6. First Day of Month (1–28)")
        val daysOfMonth = (1..28).map { "Day $it" }
        val currentFirstDayMonth = settingsPrefs.getInt("first_day_month", 1).coerceIn(1, 28)
        val firstDayMonthSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, daysOfMonth)
            setSelection(currentFirstDayMonth - 1)
        }
        container.addView(firstDayMonthSpinner)

        // 7. More Settings: Startup Screen
        addLabel("7. Startup Screen")
        val startupScreens = listOf("Home (Dashboard)", "Reports", "Accounts")
        val currentStartup = settingsPrefs.getString("startup_screen", "Home (Dashboard)") ?: "Home (Dashboard)"
        val startupSpinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, startupScreens)
            setSelection(startupScreens.indexOf(currentStartup).coerceAtLeast(0))
        }
        container.addView(startupSpinner)

        // 8. Carry over & Auto Sync checkboxes
        val carryOverCheckbox = CheckBox(activity).apply {
            text = "Carry over balances to next month"
            isChecked = settingsPrefs.getBoolean("carry_over", true)
            setPadding(0, dp(8), 0, dp(4))
        }
        container.addView(carryOverCheckbox)

        val autoSyncCheckbox = CheckBox(activity).apply {
            text = "Enable periodic encrypted .rmm Auto Sync"
            isChecked = GoogleDriveSyncManager.isAutoSyncEnabled(activity)
            setPadding(0, dp(4), 0, dp(4))
        }
        container.addView(autoSyncCheckbox)

        val builder = AlertDialog.Builder(activity)
            .setTitle(if (isInitialLaunch) "Welcome — Initial Workspace Setup" else "Currency, Account & Start Money Setup")
            .setView(scrollView)
            .setPositiveButton("Save & Apply") { _, _ ->
                val selectedCurrency = CurrencyManager.SUPPORTED_CURRENCIES.getOrElse(
                    currencySpinner.selectedItemPosition
                ) { CurrencyManager.SUPPORTED_CURRENCIES.first() }

                val accountName = accountNameInput.text?.toString().orEmpty().trim().ifBlank { "Cash" }
                val accountType = accountTypes.getOrElse(accountTypeSpinner.selectedItemPosition) { "Cash" }
                val startMoneyMinor = parseDecimalMinor(startMoneyInput.text?.toString().orEmpty())
                val firstDayWeek = daysOfWeek.getOrElse(firstDayWeekSpinner.selectedItemPosition) { "Monday" }
                val firstDayMonth = (firstDayMonthSpinner.selectedItemPosition + 1).coerceIn(1, 28)
                val startupScreen = startupScreens.getOrElse(startupSpinner.selectedItemPosition) { "Home (Dashboard)" }

                CurrencyManager.applyFirstTimeWorkspaceSetup(
                    context = activity,
                    currencyCode = selectedCurrency.code,
                    accountName = accountName,
                    accountType = accountType,
                    startMoneyMinor = startMoneyMinor,
                    firstDayOfWeek = firstDayWeek,
                    firstDayOfMonth = firstDayMonth,
                    startupScreen = startupScreen,
                    carryOverEnabled = carryOverCheckbox.isChecked,
                    autoSyncEnabled = autoSyncCheckbox.isChecked
                )
                onCompleted?.invoke()
            }

        if (!isInitialLaunch) {
            builder.setNegativeButton("Cancel", null)
        } else {
            builder.setNegativeButton("Skip for now") { _, _ ->
                CurrencyManager.setFirstTimeWorkspaceSetupCompleted(activity, true)
                onCompleted?.invoke()
            }
        }

        builder.show()
    }

    private fun parseDecimalMinor(raw: String): Long {
        val cleaned = raw.trim().replace(",", "")
        if (cleaned.isBlank()) return 0L
        return runCatching {
            BigDecimal(cleaned)
                .setScale(2, RoundingMode.HALF_UP)
                .multiply(BigDecimal(100))
                .toLong()
                .coerceAtLeast(0L)
        }.getOrDefault(0L)
    }
}
