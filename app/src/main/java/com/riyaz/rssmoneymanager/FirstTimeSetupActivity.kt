package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import com.riyaz.rssmoneymanager.databinding.ActivityFirstTimeSetupBinding
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Full-screen Interactive First-Time Setup / Workspace Configuration activity
 * replacing old dialog boxes. Covers Currency, Account Name & Type, Opening Balance,
 * First day of week/month, Startup Screen, and Auto Sync preferences.
 */
class FirstTimeSetupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFirstTimeSetupBinding
    private var isInitialLaunch: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityFirstTimeSetupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        isInitialLaunch = intent.getBooleanExtra(EXTRA_INITIAL_LAUNCH, false)
        ThemeManager.applyAccentPill(binding.setupSaveButton)

        setupVersionAndBranding()
        populateFormValues()
        setupActions()
    }

    private fun setupVersionAndBranding() {
        val versionInfo = runCatching {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            "Version ${pInfo.versionName} (Build ${pInfo.longVersionCode})"
        }.getOrDefault("Version 1.0 (Build 1)")
        binding.setupFooterVersion.text = versionInfo

        if (isInitialLaunch) {
            binding.setupBackButton.visibility = View.GONE
            binding.setupSkipButton.visibility = View.VISIBLE
        } else {
            binding.setupBackButton.visibility = View.VISIBLE
            binding.setupSkipButton.visibility = View.GONE
        }
    }

    private fun populateFormValues() {
        val currentCurrency = CurrencyManager.getSelectedCurrency(this)
        val mainPrefs = getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val settingsPrefs = getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE)

        val walletsArray = runCatching {
            org.json.JSONArray(mainPrefs.getString("wallets", mainPrefs.getString("wallets_json", "[]")))
        }.getOrDefault(org.json.JSONArray())
        val firstWallet = walletsArray.optJSONObject(0)
        val initialAccountName = firstWallet?.optString("name")?.takeIf { it.isNotBlank() } ?: "Cash"
        val initialAccountType = firstWallet?.optString("type")?.takeIf { it.isNotBlank() } ?: "Cash"
        val initialOpeningMinor = firstWallet?.optLong("openingMinor", 0L) ?: 0L

        // 1. Currency Spinner
        val currencyLabels = CurrencyManager.SUPPORTED_CURRENCIES.map { "${it.code} (${it.symbol}) — ${it.name}" }
        binding.setupCurrencySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, currencyLabels)
        val currencyIdx = CurrencyManager.SUPPORTED_CURRENCIES.indexOfFirst { it.code == currentCurrency.code }.coerceAtLeast(0)
        binding.setupCurrencySpinner.setSelection(currencyIdx)

        // 2. Account Name
        binding.setupAccountNameInput.setText(initialAccountName)

        // 3. Account Type
        val accountTypes = listOf("Cash", "Bank", "Savings", "Card", "Mobile Wallet")
        binding.setupAccountTypeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, accountTypes)
        val typeIdx = accountTypes.indexOfFirst { it.equals(initialAccountType, ignoreCase = true) }.coerceAtLeast(0)
        binding.setupAccountTypeSpinner.setSelection(typeIdx)

        // 4. Start Money
        val formattedInitial = if (initialOpeningMinor > 0L) {
            String.format(Locale.US, "%d.%02d", initialOpeningMinor / 100, initialOpeningMinor % 100)
        } else {
            "0.00"
        }
        binding.setupStartMoneyInput.setText(formattedInitial)

        // 5. First Day of Week
        val daysOfWeek = listOf("Monday", "Sunday", "Saturday")
        val currentFirstDayWeek = settingsPrefs.getString("first_day_week", "Monday") ?: "Monday"
        binding.setupFirstDayWeekSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, daysOfWeek)
        binding.setupFirstDayWeekSpinner.setSelection(daysOfWeek.indexOf(currentFirstDayWeek).coerceAtLeast(0))

        // 6. First Day of Month
        val daysOfMonth = (1..28).map { "Day $it" }
        val currentFirstDayMonth = settingsPrefs.getInt("first_day_month", 1).coerceIn(1, 28)
        binding.setupFirstDayMonthSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, daysOfMonth)
        binding.setupFirstDayMonthSpinner.setSelection(currentFirstDayMonth - 1)

        // 7. Startup Screen
        val startupScreens = listOf("Home (Dashboard)", "Reports", "Accounts")
        val currentStartup = settingsPrefs.getString("startup_screen", "Home (Dashboard)") ?: "Home (Dashboard)"
        binding.setupStartupScreenSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, startupScreens)
        binding.setupStartupScreenSpinner.setSelection(startupScreens.indexOf(currentStartup).coerceAtLeast(0))

        // Checkboxes
        binding.setupCarryOverCheckbox.isChecked = settingsPrefs.getBoolean("carry_over", true)
        binding.setupAutoSyncCheckbox.isChecked = GoogleDriveSyncManager.isAutoSyncEnabled(this)
    }

    private fun setupActions() {
        binding.setupBackButton.setOnClickListener { finish() }
        binding.setupSkipButton.setOnClickListener {
            CurrencyManager.setFirstTimeWorkspaceSetupCompleted(this, true)
            finishInitialSetupIfNeeded()
        }
        binding.setupSaveButton.setOnClickListener {
            val selectedCurrency = CurrencyManager.SUPPORTED_CURRENCIES.getOrElse(
                binding.setupCurrencySpinner.selectedItemPosition
            ) { CurrencyManager.SUPPORTED_CURRENCIES.first() }

            val accountName = binding.setupAccountNameInput.text?.toString().orEmpty().trim().ifBlank { "Cash" }
            val accountTypes = listOf("Cash", "Bank", "Savings", "Card", "Mobile Wallet")
            val accountType = accountTypes.getOrElse(binding.setupAccountTypeSpinner.selectedItemPosition) { "Cash" }
            val startMoneyMinor = parseDecimalMinor(binding.setupStartMoneyInput.text?.toString().orEmpty())

            val daysOfWeek = listOf("Monday", "Sunday", "Saturday")
            val firstDayWeek = daysOfWeek.getOrElse(binding.setupFirstDayWeekSpinner.selectedItemPosition) { "Monday" }
            val firstDayMonth = (binding.setupFirstDayMonthSpinner.selectedItemPosition + 1).coerceIn(1, 28)

            val startupScreens = listOf("Home (Dashboard)", "Reports", "Accounts")
            val startupScreen = startupScreens.getOrElse(binding.setupStartupScreenSpinner.selectedItemPosition) { "Home (Dashboard)" }

            CurrencyManager.applyFirstTimeWorkspaceSetup(
                context = this,
                currencyCode = selectedCurrency.code,
                accountName = accountName,
                accountType = accountType,
                startMoneyMinor = startMoneyMinor,
                firstDayOfWeek = firstDayWeek,
                firstDayOfMonth = firstDayMonth,
                startupScreen = startupScreen,
                carryOverEnabled = binding.setupCarryOverCheckbox.isChecked,
                autoSyncEnabled = binding.setupAutoSyncCheckbox.isChecked
            )
            finishInitialSetupIfNeeded()
        }
    }

    private fun finishInitialSetupIfNeeded() {
        if (isInitialLaunch) {
            startActivity(Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
        }
        finish()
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

    companion object {
        const val EXTRA_INITIAL_LAUNCH = "extra_initial_launch"
    }
}
