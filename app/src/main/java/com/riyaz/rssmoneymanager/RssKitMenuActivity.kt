package com.riyaz.rssmoneymanager

import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityRssKitMenuBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full Settings & Company hub matching the MANAGEMENT and CONFIGURATION reference screenshots,
 * plus Auto Sync (On/Off + Interval), Google Drive / Local user-matched encrypted `.rmm` Backup & Restore,
 * PIN & Biometric Security with Lock Interval from Immediately, Auto-Update controls,
 * First-Time Setup (Currency, Account, Start Money), About, Short `rssapps.net` Privacy Policy, and Contact Form.
 */
class RssKitMenuActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRssKitMenuBinding
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }
    private val securityManager by lazy { SecurityManager.getInstance(this) }
    private val appUpdateController by lazy { AppUpdateController(this) }
    private var isUpdatingSwitches = false
    private val activeOverlays = mutableListOf<View>()

    private val exportRmmLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) {
                val ownerEmail = BackupRestoreManager.resolveCurrentUserEmail(this)
                BackupRestoreManager.writeEncryptedRmmToUri(this, uri)
                    .onSuccess { bytes ->
                        val userTag = if (ownerEmail.isNotBlank()) " for $ownerEmail" else ""
                        val msg = "✓ Encrypted .rmm backup exported$userTag ($bytes bytes)."
                        binding.settingsStatus.text = msg
                        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
                    }
                    .onFailure { err ->
                        val msg = "Export failed: ${err.localizedMessage}"
                        binding.settingsStatus.text = msg
                        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
                    }
            }
        }

    private val importRmmLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                BackupScreensHelper.handleImportedBackupUri(
                    activity = this,
                    uri = uri,
                    lifecycleScope = lifecycleScope,
                    onRestored = {
                        refreshAllSettingsValues()
                        binding.settingsStatus.text = "Backup restored successfully."
                    }
                )
            }
        }

    private val googleDriveSignInLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            runCatching {
                val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                task.result
            }.onSuccess { account ->
                if (account != null) {
                    GoogleDriveSyncManager.recordConnectedAccount(this, account)
                    refreshAllSettingsValues()
                    lifecycleScope.launch {
                        val syncRes = GoogleDriveSyncManager.uploadEncryptedBackupToDrive(this@RssKitMenuActivity)
                        refreshAllSettingsValues()
                        val msg = syncRes.getOrElse { "Connected Google Drive (${account.email})" }
                        binding.settingsStatus.text = msg
                        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
                    }
                } else {
                    binding.settingsStatus.text = "Google Drive sign-in cancelled. Local encrypted mirror active."
                }
            }.onFailure {
                binding.settingsStatus.text = "Using local encrypted .rmm backup (Google Drive sign-in unavailable)."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityRssKitMenuBinding.inflate(layoutInflater)
        setContentView(binding.root)

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeOverlays.isNotEmpty()) {
                    val top = activeOverlays.removeAt(activeOverlays.lastIndex)
                    (binding.root as? android.view.ViewGroup)?.removeView(top)
                    return
                }
                if (binding.aboutPage.visibility == View.VISIBLE ||
                    binding.contactPage.visibility == View.VISIBLE ||
                    binding.privacyPage.visibility == View.VISIBLE ||
                    binding.termsPage.visibility == View.VISIBLE
                ) {
                    showPage(binding.settingsPage)
                } else {
                    finish()
                }
            }
        })

        val authStore = AuthAccountStore(this)
        binding.drawerProfileName.text = authStore.currentDisplayName().ifBlank { "RSS Money Manager" }
        binding.drawerProfileEmail.text = authStore.currentEmail().ifBlank { "Razeen Smart Solution" }
        val versionLabel = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        binding.drawerVersionText.text = versionLabel
        binding.cfgCheckUpdatesValue.text = versionLabel
        binding.aboutVersionText.text = "$versionLabel • Razeen Smart Solution"

        // Pre-fill contact form with current signed-in user info if available
        binding.contactNameInput.setText(authStore.currentDisplayName())
        binding.contactEmailInput.setText(authStore.currentEmail())

        setupNavigationControls()
        setupBottomNavigationBar()
        attachSettingsRowIcons()
        setupManagementSection()
        setupConfigurationSection()
        setupBackupAutoSyncAndUpdatesSection()
        setupAboutPrivacyAndContactSection()
        refreshAllSettingsValues()

        when (intent.getStringExtra(EXTRA_INITIAL_PAGE)) {
            "menu" -> showMenu()
            "about" -> showPage(binding.aboutPage)
            "contact" -> showPage(binding.contactPage)
            "privacy" -> showPage(binding.privacyPage)
            "terms" -> showPage(binding.termsPage)
            else -> showPage(binding.settingsPage)
        }
    }

    private fun setupNavigationControls() {
        binding.menuClose.setOnClickListener { finish() }
        binding.pageBackSettings.setOnClickListener { finish() }
        binding.openMenuFromSettings.setOnClickListener {
            GlobalSlideMenuHelper.showSlideMenu(this, activeScreenKey = "settings")
        }
        binding.menuHome.setOnClickListener { openMain("transactions") }
        binding.menuTransactions.setOnClickListener { openMain("calendar") }
        binding.menuAccounts.setOnClickListener { openMain("accounts") }
        binding.menuMore.setOnClickListener { openMain("more") }
        binding.menuSettings.setOnClickListener { showPage(binding.settingsPage) }
        binding.menuAbout.setOnClickListener { showPage(binding.aboutPage) }
        binding.menuContact.setOnClickListener { showPage(binding.contactPage) }
        binding.menuPrivacy.setOnClickListener { showPage(binding.privacyPage) }
        binding.menuTerms.setOnClickListener { showPage(binding.termsPage) }
        binding.pageBackAbout.setOnClickListener { showPage(binding.settingsPage) }
        binding.pageBackContact.setOnClickListener { showPage(binding.settingsPage) }
        binding.pageBackPrivacy.setOnClickListener { showPage(binding.settingsPage) }
        binding.pageBackTerms.setOnClickListener { showPage(binding.settingsPage) }
    }

    private fun setupBottomNavigationBar() {
        binding.navHome.setOnClickListener { openMain("transactions") }
        binding.navReports.setOnClickListener { openMain("reports") }
        val openAddTx = View.OnClickListener {
            startActivity(Intent(this, AddTransactionActivity::class.java))
        }
        binding.navAddTab.setOnClickListener(openAddTx)
        binding.addTransactionFab.setOnClickListener(openAddTx)
        binding.navAccounts.setOnClickListener { openMain("accounts") }
        binding.navSettings.setOnClickListener {
            showPage(binding.settingsPage)
            binding.settingsScrollView.smoothScrollTo(0, 0)
        }
        updateFloatingAddButtonUi()
    }

    private fun updateFloatingAddButtonUi() {
        val floatingAddOn = prefs.getBoolean(KEY_FLOATING_ADD_BUTTON, false)
        binding.navAddTab.visibility = if (floatingAddOn) View.GONE else View.VISIBLE
        binding.addTransactionFab.visibility = if (floatingAddOn) View.VISIBLE else View.GONE
    }

    private fun attachSettingsRowIcons() {
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val iconSpecs: List<Triple<LinearLayout, String, String>> = listOf(
            // MANAGEMENT
            Triple(binding.mgmtAccountRow, "👤", "#0EA5E9"),
            Triple(binding.mgmtWalletRow, "👛", "#8B5CF6"),
            Triple(binding.settingCurrencySelector, "💱", "#10B981"),
            Triple(binding.mgmtCategoryRow, "🏷️", "#F59E0B"),
            Triple(binding.mgmtBudgetRow, "📊", "#06B6D4"),
            Triple(binding.mgmtGoalRow, "🎯", "#6366F1"),
            Triple(binding.mgmtDebtRow, "🤝", "#EF4444"),
            Triple(binding.mgmtRecurringRow, "🔄", "#14B8A6"),
            // CONFIGURATION
            Triple(binding.cfgFirstDayWeekRow, "📅", "#3B82F6"),
            Triple(binding.cfgFirstDayMonthRow, "🗓️", "#0EA5E9"),
            Triple(binding.cfgStartupScreenRow, "🚀", "#8B5CF6"),
            Triple(binding.cfgLanguageRow, "🌐", "#10B981"),
            Triple(binding.cfgPasswordRow, "🔐", "#F59E0B"),
            Triple(binding.cfgSmartReminderRow, "🔔", "#EC4899"),
            Triple(binding.settingColorThemeSelector, "🎨", "#7C3AED"),
            Triple(binding.cfgIncomeExpenseColorsRow, "💹", "#16A34A"),
            Triple(binding.cfgKeyboardZeroRow, "🔢", "#6366F1"),
            Triple(binding.cfgCurrencyFormatRow, "💲", "#0284C7"),
            Triple(binding.cfgFloatingAddRow, "➕", "#0D8BFF"),
            Triple(binding.cfgCarryOverRow, "⏭️", "#14B8A6"),
            Triple(binding.cfgIgnoreFutureRow, "⏳", "#F97316"),
            // BACKUP, AUTO SYNC & UPDATES
            Triple(binding.cfgAutoSyncRow, "🔁", "#0EA5E9"),
            Triple(binding.cfgSyncIntervalRow, "⏱️", "#6366F1"),
            Triple(binding.cfgGoogleDriveRow, "☁️", "#2563EB"),
            Triple(binding.cfgSdCardRow, "💾", "#10B981"),
            Triple(binding.cfgExportsRow, "📤", "#F59E0B"),
            Triple(binding.cfgBackupRestoreRow, "🗄️", "#7C3AED"),
            Triple(binding.cfgAutoUpdateRow, "⚡", "#14B8A6"),
            Triple(binding.cfgCheckUpdatesRow, "🆕", "#0D8BFF"),
            Triple(binding.cfgInitialSetupRow, "🛠️", "#8B5CF6"),
            // ABOUT, PRIVACY & SUPPORT
            Triple(binding.cfgAboutRow, "ℹ️", "#3B82F6"),
            Triple(binding.cfgPrivacyRow, "🛡️", "#10B981"),
            Triple(binding.cfgContactRow, "✉️", "#EC4899"),
            Triple(binding.clearLocalData, "🗑️", "#EF4444")
        )

        iconSpecs.forEach { (row, emoji, hexColor) ->
            if (row.findViewWithTag<View>("setting_row_icon") != null) return@forEach
            val accent = Color.parseColor(hexColor)
            val badge = TextView(this).apply {
                tag = "setting_row_icon"
                text = emoji
                textSize = 17f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(CategoryIconHelper.softTintFromAccent(accent))
                    setStroke(dp(1), Color.argb(64, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    marginEnd = dp(14)
                }
            }
            row.addView(badge, 0)
        }
    }

    private fun setupManagementSection() {
        binding.mgmtAccountRow.setOnClickListener {
            AccountBooksUiHelper.showAccountManagerSheet(this) {
                refreshAllSettingsValues()
                val active = AccountBookManager.getActiveAccount(this)
                binding.settingsStatus.text = "Active account: ${active.icon} ${active.name} • ${RssCoreSyncManager.getLastSyncSummary(this)}"
            }
        }
        binding.mgmtWalletRow.setOnClickListener { openMain("accounts") }
        binding.settingCurrencySelector.setOnClickListener { showCurrencyDialog() }
        binding.mgmtCategoryRow.setOnClickListener { openMain("categories") }
        binding.mgmtBudgetRow.setOnClickListener { openMain("budgets") }
        binding.mgmtGoalRow.setOnClickListener { openMain("goals") }
        binding.mgmtDebtRow.setOnClickListener { openMain("debts") }
        binding.mgmtRecurringRow.setOnClickListener { openMain("recurring") }
    }

    private fun setupConfigurationSection() {
        binding.cfgFirstDayWeekRow.setOnClickListener {
            val options = arrayOf("Monday", "Sunday", "Saturday")
            val current = prefs.getString(KEY_FIRST_DAY_WEEK, "Monday") ?: "Monday"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Set first day of week")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_FIRST_DAY_WEEK, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgFirstDayMonthRow.setOnClickListener {
            val options = (1..28).map { day ->
                val suffix = when {
                    day in 11..13 -> "th"
                    day % 10 == 1 -> "st"
                    day % 10 == 2 -> "nd"
                    day % 10 == 3 -> "rd"
                    else -> "th"
                }
                "$day$suffix"
            }.toTypedArray()
            val current = prefs.getString(KEY_FIRST_DAY_MONTH, "1st") ?: "1st"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Set first day of month")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_FIRST_DAY_MONTH, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgStartupScreenRow.setOnClickListener {
            val options = arrayOf("Transaction", "Calendar", "Statistic", "Wallet")
            val current = prefs.getString(KEY_STARTUP_SCREEN, "Transaction") ?: "Transaction"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Startup screen")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_STARTUP_SCREEN, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgLanguageRow.setOnClickListener {
            val options = arrayOf("System default", "English", "தமிழ் (Tamil)", "සිංහල (Sinhala)")
            val current = prefs.getString(KEY_LANGUAGE, "System default") ?: "System default"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Language")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_LANGUAGE, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgPasswordRow.setOnClickListener { showPasswordAndBiometricDialog() }

        binding.cfgSmartReminderRow.setOnClickListener {
            val saved = prefs.getString(KEY_REMINDER_TIME, "19:00") ?: "19:00"
            val parts = saved.split(":")
            val hour = parts.getOrNull(0)?.toIntOrNull() ?: 19
            val min = parts.getOrNull(1)?.toIntOrNull() ?: 0
            TimePickerDialog(this, { _, h, m ->
                val formatted = String.format("%02d:%02d", h, m)
                prefs.edit().putString(KEY_REMINDER_TIME, formatted).apply()
                refreshAllSettingsValues()
            }, hour, min, true).show()
        }

        binding.settingColorThemeSelector.setOnClickListener { showColorThemeDialog() }
        binding.themeSystem.setOnClickListener { saveAppearance(ThemeManager.APPEARANCE_SYSTEM) }
        binding.themeLight.setOnClickListener { saveAppearance(ThemeManager.APPEARANCE_LIGHT) }
        binding.themeDark.setOnClickListener { saveAppearance(ThemeManager.APPEARANCE_DARK) }

        binding.cfgIncomeExpenseColorsRow.setOnClickListener {
            val options = arrayOf("Green/Red", "Blue/Orange", "Emerald/Crimson")
            val current = prefs.getString(KEY_INCOME_EXPENSE_COLORS, "Green/Red") ?: "Green/Red"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Income/Expense colors settings")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_INCOME_EXPENSE_COLORS, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgKeyboardZeroRow.setOnClickListener {
            val options = arrayOf("2 digits - 00", "3 digits - 000", "1 digit - 0")
            val current = prefs.getString(KEY_KEYBOARD_ZERO, "2 digits - 00") ?: "2 digits - 00"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Keyboard zero settings")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_KEYBOARD_ZERO, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgCurrencyFormatRow.setOnClickListener {
            val sym = CurrencyManager.getSelectedCurrency(this).symbol
            val options = arrayOf("$sym 1,234.56", "$sym 1,234", "1,234.56 $sym")
            val current = prefs.getString(KEY_CURRENCY_FORMAT, options[0]) ?: options[0]
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Currency format")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_CURRENCY_FORMAT, options[which]).apply()
                    refreshAllSettingsValues()
                    d.dismiss()
                }
                .show()
        }

        binding.cfgFloatingAddSwitch.setOnCheckedChangeListener { _, checked ->
            if (!isUpdatingSwitches) {
                prefs.edit().putBoolean(KEY_FLOATING_ADD_BUTTON, checked).apply()
                updateFloatingAddButtonUi()
                binding.settingsStatus.text = if (checked) {
                    "Floating Add button enabled (bottom bar Add button hidden)."
                } else {
                    "Add button shown in bottom navigation bar."
                }
            }
        }

        binding.cfgCarryOverSwitch.setOnCheckedChangeListener { _, checked ->
            if (!isUpdatingSwitches) {
                prefs.edit().putBoolean(KEY_CARRY_OVER, checked).apply()
            }
        }

        binding.cfgIgnoreFutureSwitch.setOnCheckedChangeListener { _, checked ->
            if (!isUpdatingSwitches) {
                prefs.edit().putBoolean(KEY_IGNORE_FUTURE, checked).apply()
            }
        }
    }

    private fun setupBackupAutoSyncAndUpdatesSection() {
        binding.cfgAutoSyncSwitch.setOnCheckedChangeListener { _, checked ->
            if (!isUpdatingSwitches) {
                RssCoreSyncManager.setAutoSyncEnabled(this, checked)
                GoogleDriveSyncManager.setAutoSyncEnabled(this, checked)
                refreshAllSettingsValues()
                if (checked) {
                    binding.settingsStatus.text = "RSS Core Auto-Sync enabled — your data syncs automatically across devices."
                    lifecycleScope.launch {
                        RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = true)
                        if (!isFinishing && !isDestroyed) refreshAllSettingsValues()
                    }
                } else {
                    binding.settingsStatus.text = "Auto-Sync turned off."
                }
            }
        }

        binding.cfgSyncIntervalRow.setOnClickListener { showSyncIntervalDialog() }
        binding.cfgGoogleDriveRow.setOnClickListener { openGoogleDriveScreen() }
        binding.cfgSdCardRow.setOnClickListener { openSdCardScreen() }
        binding.cfgExportsRow.setOnClickListener { BackupScreensHelper.showCsvExportDialog(this) }
        binding.cfgBackupRestoreRow.setOnClickListener { showBackupAndRestoreHubDialog() }

        binding.cfgAutoUpdateSwitch.setOnCheckedChangeListener { _, checked ->
            if (!isUpdatingSwitches) {
                appUpdateController.setAutoUpdateEnabled(checked)
                refreshAllSettingsValues()
            }
        }

        binding.cfgCheckUpdatesRow.setOnClickListener {
            appUpdateController.checkForUpdates(this, manualCheck = true)
        }

        binding.cfgInitialSetupRow.setOnClickListener {
            FirstTimeSetupHelper.showSetupDialog(
                activity = this,
                isInitialLaunch = false,
                onCompleted = {
                    refreshAllSettingsValues()
                    Snackbar.make(binding.root, "✓ Currency, primary account & start money updated!", Snackbar.LENGTH_LONG).show()
                }
            )
        }

        binding.clearLocalData.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Clear Local Data")
                .setMessage("Are you sure you want to clear all local transaction and finance records? This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear Data") { _, _ ->
                    prefs.edit().clear().apply()
                    binding.settingsStatus.text = "Local Money Manager data cleared."
                }
                .show()
        }
    }

    private fun setupAboutPrivacyAndContactSection() {
        binding.cfgAboutRow.setOnClickListener { showPage(binding.aboutPage) }
        binding.cfgPrivacyRow.setOnClickListener { showPage(binding.privacyPage) }
        binding.cfgContactRow.setOnClickListener { showPage(binding.contactPage) }

        binding.contactSendButton.setOnClickListener {
            val senderName = binding.contactNameInput.text.toString().trim()
            val senderEmail = binding.contactEmailInput.text.toString().trim()
            val subject = binding.contactSubjectInput.text.toString().trim()
            val message = binding.contactMessageInput.text.toString().trim()

            if (message.isBlank()) {
                binding.contactFormStatus.visibility = View.VISIBLE
                binding.contactFormStatus.text = "Please enter your message before sending."
                return@setOnClickListener
            }

            binding.contactSendButton.isEnabled = false
            binding.contactFormStatus.visibility = View.VISIBLE
            binding.contactFormStatus.text = "Sending message to support@rssapps.net..."

            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) {
                    RssKitAccountClient(applicationContext).sendSupportMessage(
                        name = senderName,
                        email = senderEmail,
                        subject = subject,
                        message = message
                    )
                }
                binding.contactSendButton.isEnabled = true
                if (res.ok) {
                    binding.contactSubjectInput.setText("")
                    binding.contactMessageInput.setText("")
                    binding.contactFormStatus.text = "✓ Message sent to support@rssapps.net. Thank you for contacting Razeen Smart Solution!"
                    Snackbar.make(binding.root, res.message, Snackbar.LENGTH_LONG).show()
                } else {
                    binding.contactFormStatus.text = res.message
                    Snackbar.make(binding.root, res.message, Snackbar.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showPasswordAndBiometricDialog() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        fun label(text: String, size: Float = 13f, bold: Boolean = false) = TextView(this).apply { this.text = text; textSize = size; setTextColor(androidx.core.content.ContextCompat.getColor(this@RssKitMenuActivity, R.color.rss_text)); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD) }
        fun section(title: String, description: String) { root.addView(label(title, 13f, true).apply { setPadding(0, dp(14), 0, dp(4)) }); root.addView(label(description, 11f)) }
        fun divider() { root.addView(View(this).apply { setBackgroundColor(androidx.core.content.ContextCompat.getColor(this@RssKitMenuActivity, R.color.rss_card_border)); layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(12) } }) }
        var securityDialog: android.app.Dialog? = null
        var lockSwitch: android.widget.Switch? = null
        fun switchRow(title: String, checked: Boolean, enabled: Boolean = true, changed: (Boolean) -> Unit): android.widget.Switch {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, dp(54)) }
            row.addView(label(title, 14f), LinearLayout.LayoutParams(0, -2, 1f))
            val toggle = android.widget.Switch(this).apply { isChecked = checked; isEnabled = enabled; setOnCheckedChangeListener { _, value -> changed(value) } }
            row.addView(toggle); root.addView(row); return toggle
        }
        val pinEnabled = securityManager.isPinEnabled()
        section("APP LOCK", "Turn app protection on or off.")
        lockSwitch = switchRow("Lock", pinEnabled) { enabled ->
            if (enabled && !securityManager.hasPin()) promptSetNewPin()
            else if (!enabled && securityManager.isPinEnabled()) PinLockOverlay.show(context = this, root = binding.root, titleText = "Confirm PIN", subtitleText = "Enter your current PIN to turn off app lock", cancellable = true) { pin, dismiss, showError ->
                if (securityManager.verifyPin(pin)) { securityManager.disablePin(); dismiss(); securityDialog?.dismiss(); refreshAllSettingsValues() }
                else { showError("Incorrect PIN."); lockSwitch?.isChecked = true }
            }
            refreshAllSettingsValues()
        }
        divider()
        section("PIN", if (pinEnabled) "A PIN is configured for this app." else "Set a PIN before enabling biometric unlock.")
        root.addView(label(if (pinEnabled) "Change 4-Digit PIN" else "Set 4-Digit PIN", 14f).apply { setTextColor(androidx.core.content.ContextCompat.getColor(this@RssKitMenuActivity, R.color.rss_blue)); setPadding(0, dp(12), 0, dp(12)); isClickable = true; setOnClickListener { promptSetNewPin() } })
        divider()
        section("BIOMETRIC UNLOCK", "Use fingerprint or face unlock when supported by this device.")
        val biometricAvailable = securityManager.isBiometricAvailableOnDevice()
        switchRow("Enable biometric", securityManager.isBiometricEnabled(), pinEnabled && biometricAvailable) { enabled -> securityManager.setBiometricEnabled(enabled); refreshAllSettingsValues() }
        if (!biometricAvailable) root.addView(label("Biometric authentication is not available on this device.", 11f))
        divider()
        section("LOCK INTERVAL", "Choose when the app should require your PIN again.")
        root.addView(label("Lock interval     •     ${securityManager.getLockIntervalLabel()}   ›", 14f).apply { setPadding(0, dp(14), 0, dp(14)); isClickable = true; isEnabled = pinEnabled; alpha = if (pinEnabled) 1f else 0.45f; setOnClickListener { showLockIntervalPickerDialog() } })
        securityDialog = MaterialAlertDialogBuilder(this).setTitle("Security").setView(root).setPositiveButton("Done", null).show()
    }
    private fun promptSetNewPin(enableBiometricAfter: Boolean = false) {
        val root = binding.root
        PinLockOverlay.show(
            context = this,
            root = root,
            titleText = "Set 4-Digit PIN",
            subtitleText = "Protect RSS Money Manager with PIN & Fingerprint",
            cancellable = true
        ) { pin, dismiss, _ ->
            securityManager.setPin(pin)
            if (enableBiometricAfter) {
                securityManager.setBiometricEnabled(true)
            }
            dismiss()
            refreshAllSettingsValues()
            Snackbar.make(root, "✓ PIN protection enabled (Lock interval: ${securityManager.getLockIntervalLabel()})", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun showLockIntervalPickerDialog() {
        val options = SecurityManager.LOCK_INTERVAL_OPTIONS
        val labels = options.map { it.label }.toTypedArray()
        val currentMillis = securityManager.getLockIntervalMillis()
        val selectedIdx = options.indexOfFirst { it.millis == currentMillis }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("Auto-Lock Interval")
            .setSingleChoiceItems(labels, selectedIdx) { dialog, which ->
                val chosen = options[which]
                securityManager.setLockIntervalMillis(chosen.millis)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Auto-lock interval set to ${chosen.label}"
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSyncIntervalDialog() {
        val options = GoogleDriveSyncManager.INTERVAL_OPTIONS
        val labels = options.map { it.label }.toTypedArray()
        val currentMin = GoogleDriveSyncManager.getSyncIntervalMinutes(this)
        val idx = options.indexOfFirst { it.minutes == currentMin }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("Select Auto Sync Interval")
            .setSingleChoiceItems(labels, idx) { dialog, which ->
                val chosen = options[which]
                GoogleDriveSyncManager.setSyncIntervalMinutes(this, chosen.minutes)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Auto sync interval set to ${chosen.label}"
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openGoogleDriveScreen() {
        val root = binding.root as? android.view.ViewGroup ?: return
        BackupScreensHelper.showGoogleDriveBackupScreen(
            activity = this,
            root = root,
            activeOverlays = activeOverlays,
            lifecycleScope = lifecycleScope,
            onSignInRequested = {
                googleDriveSignInLauncher.launch(GoogleDriveSyncManager.getSignInIntent(this))
            },
            onRestored = { refreshAllSettingsValues() }
        )
    }

    private fun openSdCardScreen() {
        val root = binding.root as? android.view.ViewGroup ?: return
        BackupScreensHelper.showSdCardBackupScreen(
            activity = this,
            root = root,
            activeOverlays = activeOverlays,
            lifecycleScope = lifecycleScope,
            onPickExternalBackupFile = { importRmmLauncher.launch(arrayOf("*/*")) },
            onExportRmmExternal = {
                if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Sign In Required")
                        .setMessage("Sign in to your account before exporting an encrypted .rmm file.")
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName())
                }
            },
            onRestored = { refreshAllSettingsValues() }
        )
    }

    private fun showBackupAndRestoreHubDialog() {
        val connectedEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this)
        val driveStatus = if (connectedEmail.isNotBlank()) "Connected ($connectedEmail)" else "Connect Google Account"
        val actions = arrayOf(
            "☁️  Google Drive Backup / Restore ($driveStatus)",
            "💾  SD Card / Local Backups (Create & Browse)",
            "📥  Import .db (SQLite), .rmm, or .csv/.cvs Backup",
            "📤  Export Encrypted .rmm File (Local / SD / USB)",
            "📊  Exports (CSV Share / Copy)"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Backup, Import (.db/.rmm/.csv) & Drive")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> openGoogleDriveScreen()
                    1 -> openSdCardScreen()
                    2 -> importRmmLauncher.launch(arrayOf("*/*"))
                    3 -> {
                        if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) {
                            MaterialAlertDialogBuilder(this)
                                .setTitle("Sign In Required")
                                .setMessage("Sign in to your account before creating an encrypted .rmm export.")
                                .setPositiveButton("OK", null)
                                .show()
                        } else {
                            exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName())
                        }
                    }
                    4 -> BackupScreensHelper.showCsvExportDialog(this)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun refreshAllSettingsValues() {
        val cur = CurrencyManager.getSelectedCurrency(this)
        binding.currencyRowTitle.text = "Currency (${cur.code} • ${cur.symbol})"

        binding.cfgFirstDayWeekValue.text = prefs.getString(KEY_FIRST_DAY_WEEK, "Monday") ?: "Monday"
        binding.cfgFirstDayMonthValue.text = prefs.getString(KEY_FIRST_DAY_MONTH, "1st") ?: "1st"
        binding.cfgStartupScreenValue.text = prefs.getString(KEY_STARTUP_SCREEN, "Transaction") ?: "Transaction"
        binding.cfgLanguageValue.text = prefs.getString(KEY_LANGUAGE, "System default") ?: "System default"
        binding.cfgPasswordValue.text = securityManager.getSecuritySummary()

        val reminderTime = prefs.getString(KEY_REMINDER_TIME, "19:00") ?: "19:00"
        binding.cfgSmartReminderValue.text = "Fire remind notification at $reminderTime"

        val colorTheme = ThemeManager.getColorTheme(this)
        val appearance = ThemeManager.getAppearanceMode(this)
        val appearanceLabel = ThemeManager.getAppearanceLabel(this)
        binding.cfgThemeValue.text = "$appearanceLabel • ${colorTheme.displayName}"
        binding.themeLight.text = if (appearance == ThemeManager.APPEARANCE_LIGHT) "☀️ Light ✓" else "☀️ Light"
        binding.themeDark.text = if (appearance == ThemeManager.APPEARANCE_DARK) "🌙 Dark ✓" else "🌙 Dark"
        binding.themeSystem.text = if (appearance == ThemeManager.APPEARANCE_SYSTEM) "📱 System ✓" else "📱 System"

        binding.cfgIncomeExpenseColorsValue.text = prefs.getString(KEY_INCOME_EXPENSE_COLORS, "Green/Red") ?: "Green/Red"
        binding.cfgKeyboardZeroValue.text = prefs.getString(KEY_KEYBOARD_ZERO, "2 digits - 00") ?: "2 digits - 00"
        binding.cfgCurrencyFormatValue.text =
            prefs.getString(KEY_CURRENCY_FORMAT, "${cur.symbol} 1,234.56") ?: "${cur.symbol} 1,234.56"

        isUpdatingSwitches = true
        binding.cfgFloatingAddSwitch.isChecked = prefs.getBoolean(KEY_FLOATING_ADD_BUTTON, false)
        binding.cfgCarryOverSwitch.isChecked = prefs.getBoolean(KEY_CARRY_OVER, false)
        binding.cfgIgnoreFutureSwitch.isChecked = prefs.getBoolean(KEY_IGNORE_FUTURE, false)

        val rssAutoSyncOn = RssCoreSyncManager.isAutoSyncEnabled(this)
        val driveAutoSyncOn = GoogleDriveSyncManager.isAutoSyncEnabled(this)
        val autoSyncOn = rssAutoSyncOn || driveAutoSyncOn
        binding.cfgAutoSyncSwitch.isChecked = autoSyncOn
        binding.cfgSyncIntervalValue.text = GoogleDriveSyncManager.getSyncIntervalLabel(this)
        binding.cfgAutoSyncSubtitle.text = if (rssAutoSyncOn) {
            "ON • Instant RSS Core multi-device auto-sync • ${RssCoreSyncManager.getLastSyncSummary(this)}"
        } else if (driveAutoSyncOn) {
            "Active (${GoogleDriveSyncManager.getSyncIntervalLabel(this)}) • ${GoogleDriveSyncManager.getLastSyncSummary(this)}"
        } else {
            "Off • Turn on to automatically sync all accounts & transactions across devices via RSS Core."
        }

        val autoUpdateOn = appUpdateController.isAutoUpdateEnabled()
        binding.cfgAutoUpdateSwitch.isChecked = autoUpdateOn
        binding.cfgAutoUpdateSubtitle.text = if (autoUpdateOn) {
            "ON • Checks for new releases at startup and shows an update prompt. Android confirms installation."
        } else {
            "OFF • Automatic startup prompts are disabled. Use Check for Updates to check manually."
        }
        isUpdatingSwitches = false
        updateFloatingAddButtonUi()
    }

    private fun showColorThemeDialog() {
        val themes = ThemeManager.AVAILABLE_THEMES
        val names = themes.map { it.displayName }.toTypedArray()
        val current = ThemeManager.getColorTheme(this)
        val selectedIndex = themes.indexOfFirst { it.id == current.id }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("Select Color Theme")
            .setSingleChoiceItems(names, selectedIndex) { dialog, which ->
                val chosen = ThemeManager.setColorTheme(this, themes[which].id)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Color theme changed to ${chosen.displayName}"
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showCurrencyDialog() {
        val names = CurrencyManager.SUPPORTED_CURRENCIES.map { "${it.code} (${it.symbol}) — ${it.name}" }.toTypedArray()
        val current = CurrencyManager.getSelectedCurrency(this)
        val selectedIndex = CurrencyManager.SUPPORTED_CURRENCIES.indexOfFirst { it.code == current.code }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("Select Currency (${CurrencyManager.SUPPORTED_CURRENCIES.size} currencies)")
            .setSingleChoiceItems(names, selectedIndex) { dialog, which ->
                val chosen = CurrencyManager.SUPPORTED_CURRENCIES[which]
                CurrencyManager.setSelectedCurrency(this, chosen.code)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Currency changed to ${chosen.code} (${chosen.symbol})"
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveAppearance(mode: String) {
        if (ThemeManager.getAppearanceMode(this) == mode) {
            refreshAllSettingsValues()
            return
        }
        // setDefaultNightMode recreates AppCompat activities. Do not touch the old
        // binding after requesting the mode change; the recreated activity refreshes it.
        ThemeManager.setAppearanceMode(this, mode)
    }

    private fun openMain(screen: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("open_screen", screen)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    private fun showMenu() {
        binding.drawerPanel.visibility = View.VISIBLE
        binding.settingsPage.visibility = View.GONE
        binding.aboutPage.visibility = View.GONE
        binding.contactPage.visibility = View.GONE
        binding.privacyPage.visibility = View.GONE
        binding.termsPage.visibility = View.GONE
    }

    private fun showPage(page: View) {
        binding.drawerPanel.visibility = View.GONE
        listOf(binding.settingsPage, binding.aboutPage, binding.contactPage, binding.privacyPage, binding.termsPage)
            .forEach { it.visibility = if (it === page) View.VISIBLE else View.GONE }
    }

    companion object {
        const val EXTRA_INITIAL_PAGE = "extra_initial_page"
        const val KEY_FIRST_DAY_WEEK = "cfg_first_day_week"
        const val KEY_FIRST_DAY_MONTH = "cfg_first_day_month"
        const val KEY_STARTUP_SCREEN = "cfg_startup_screen"
        const val KEY_LANGUAGE = "cfg_language"
        const val KEY_REMINDER_TIME = "cfg_reminder_time"
        const val KEY_INCOME_EXPENSE_COLORS = "cfg_income_expense_colors"
        const val KEY_KEYBOARD_ZERO = "cfg_keyboard_zero"
        const val KEY_CURRENCY_FORMAT = "cfg_currency_format"
        const val KEY_CARRY_OVER = "cfg_carry_over"
        const val KEY_IGNORE_FUTURE = "cfg_ignore_future"
        const val KEY_FLOATING_ADD_BUTTON = "cfg_floating_add_button"
    }
}
