package com.riyaz.rssmoneymanager

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import java.io.File
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.widget.ImageViewCompat
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityRssKitMenuBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Full Settings & Company hub matching the MANAGEMENT and CONFIGURATION reference screenshots,
 * plus Auto Sync (On/Off + Interval), Google Drive / Local user-matched encrypted `.rmm` Backup & Restore,
 * PIN & Biometric Security with Lock Interval from Immediately, Auto-Update controls,
 * First-Time Setup (Currency, Account, Start Money), About, Short `rssapps.net` Privacy Policy, and Contact Form.
 */
class RssKitMenuActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRssKitMenuBinding
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }
    private var pendingExportPayload: ReportExportManager.ExportPayload? = null
    private val exportDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            RssMoneyManagerApplication.externalDocumentPickerActive = false
            val payload = pendingExportPayload
            pendingExportPayload = null
            if (uri != null && payload != null) {
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.openOutputStream(uri)?.use { it.write(payload.bytes) }
                                ?: error("Could not open the selected save location.")
                        }
                    }
                    val message = if (result.isSuccess) "Export saved: " + payload.fileName
                    else result.exceptionOrNull()?.localizedMessage ?: "Could not save export."
                    Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
                }
            }
        }
    private val securityManager by lazy { SecurityManager.getInstance(this) }
    private val appUpdateController by lazy { AppUpdateController(this) }
    private var isUpdatingSwitches = false
    private val activeOverlays = mutableListOf<View>()
    private var securityBiometricValue: TextView? = null
    private var securityIntervalValue: TextView? = null
    private val originalSettingTextVisibility = java.util.WeakHashMap<View, Int>()

    private val exportRmmLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            RssMoneyManagerApplication.externalDocumentPickerActive = false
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

    private val pendingCsvRecoveryUris = mutableListOf<Uri>()

    private val importRmmLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            RssMoneyManagerApplication.externalDocumentPickerActive = false
            if (uris.isNullOrEmpty()) return@registerForActivityResult
            uris.forEach { uri ->
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            BackupScreensHelper.handleImportedBackupUris(
                activity = this,
                uris = uris,
                lifecycleScope = lifecycleScope,
                collectedUris = pendingCsvRecoveryUris,
                onPickNext = { launchImportBackupPicker() },
                onRestored = {
                    pendingCsvRecoveryUris.clear()
                    refreshAllSettingsValues()
                    binding.settingsStatus.text = "Backup restored successfully."
                }
            )
        }

    private val importFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
            RssMoneyManagerApplication.externalDocumentPickerActive = false
            if (treeUri == null) return@registerForActivityResult
            runCatching {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            pendingCsvRecoveryUris.clear()
            BackupScreensHelper.showFolderBackupPicker(
                activity = this,
                treeUri = treeUri,
                lifecycleScope = lifecycleScope,
                onRestored = {
                    refreshAllSettingsValues()
                    binding.settingsStatus.text = "Backup restored successfully."
                }
            )
        }

    private fun launchImportBackupPicker() {
        RssMoneyManagerApplication.externalDocumentPickerActive = true
        runCatching { importRmmLauncher.launch(arrayOf("*/*")) }
            .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
    }

    private fun launchImportFolderPicker() {
        RssMoneyManagerApplication.externalDocumentPickerActive = true
        runCatching { importFolderLauncher.launch(null) }
            .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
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
            }.onFailure { error ->
                val message = GoogleDriveSignInDiagnostics.describe(
                    error,
                    GoogleDriveSyncManager.getInstalledSigningCertificateSha1(this)
                )
                binding.settingsStatus.text = message
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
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
                    (top.parent as? android.view.ViewGroup)?.removeView(top)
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
        buildRssSettingsSections()
        refreshAllSettingsValues()
        applyActiveColorTheme()

        when (intent.getStringExtra(EXTRA_INITIAL_PAGE)) {
            "menu" -> showMenu()
            "about" -> showPage(binding.aboutPage)
            "contact" -> showPage(binding.contactPage)
            "privacy" -> showPage(binding.privacyPage)
            "terms" -> showPage(binding.termsPage)
            else -> showPage(binding.settingsPage)
        }
    }

    override fun onResume() {
        super.onResume()
        applyActiveColorTheme()
    }

    private fun applyActiveColorTheme() {
        val colorTheme = ThemeManager.getColorTheme(this)
        val accent = colorTheme.accent
        val isDark = ThemeManager.isDarkActive(this)

        // FAB and Nav Add circle follow the active theme exactly like MainActivity
        ThemeManager.applyFabTheme(binding.addTransactionFab, binding.addTransactionFabIcon)
        binding.navAddCircle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
        }
        ImageViewCompat.setImageTintList(binding.navAddIcon, ColorStateList.valueOf(colorTheme.onAccent))

        // Bottom nav: preserve colorful vector icons and apply active oval badge on Settings tab
        val activeText = ContextCompat.getColor(this, R.color.rss_text)
        val mutedText = ContextCompat.getColor(this, R.color.rss_muted)
        val navEntries = listOf(
            Triple(binding.navHomeIcon, binding.navHomeLabel, false),
            Triple(binding.navReportsIcon, binding.navReportsLabel, false),
            Triple(binding.navAccountsIcon, binding.navAccountsLabel, false),
            Triple(binding.navSettingsIcon, binding.navSettingsLabel, true)
        )
        navEntries.forEach { (icon, label, active) ->
            ImageViewCompat.setImageTintList(icon, null)
            icon.alpha = if (active) 1f else 0.78f
            icon.background = if (active) {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    setStroke(dp(1), accent)
                }
            } else null
            icon.setPadding(dp(if (active) 3 else 1), dp(if (active) 3 else 1), dp(if (active) 3 else 1), dp(if (active) 3 else 1))
            label.setTextColor(if (active) activeText else mutedText)
            label.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }

        // Theme switches with active accent
        val trackStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
            intArrayOf(
                Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)),
                if (isDark) Color.parseColor("#3B3F4A") else Color.parseColor("#CBD5E1")
            )
        )
        val thumbStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
            intArrayOf(accent, Color.WHITE)
        )
        listOf(
            binding.cfgFloatingAddSwitch,
            binding.cfgCarryOverSwitch,
            binding.cfgIgnoreFutureSwitch,
            binding.cfgAutoSyncSwitch,
            binding.cfgAutoUpdateSwitch
        ).forEach { sw ->
            sw.thumbTintList = thumbStates
            sw.trackTintList = trackStates
        }

        // Value text for Theme and color theme selector
        binding.cfgThemeValue.text = colorTheme.displayName
        binding.cfgThemeValue.setTextColor(accent)
        binding.settingColorThemeSelector.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(colorTheme.accentSoft(isDark))
            setStroke(dp(1), Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent)))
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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
                val isDark = ThemeManager.isDarkActive(this@RssKitMenuActivity)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(
                        if (isDark) Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
                        else CategoryIconHelper.softTintFromAccent(accent)
                    )
                    setStroke(dp(1), Color.argb(if (isDark) 110 else 64, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    marginEnd = dp(14)
                }
            }
            row.addView(badge, 0)
        }
    }


    /**
     * RSS-native settings hub: nine independent cards with persisted Grid/List/Icon-only
     * layouts. Existing row instances are reparented so their current actions stay wired.
     */
    private fun buildRssSettingsSections() {
        val pageBg = getColor(R.color.rss_surface_soft)
        binding.root.setBackgroundColor(pageBg)
        binding.settingsPage.setBackgroundColor(pageBg)
        binding.settingsScrollView.setBackgroundColor(pageBg)
        val content = binding.settingsScrollView.getChildAt(0) as? LinearLayout ?: return
        val status = binding.settingsStatus
        val footer = findViewById<View>(R.id.settings_footer_brand_logo)?.parent as? View

        data class SectionSpec(val key: String, val title: String, val ids: List<Int>)
        val specs = listOf(
            SectionSpec("management", "MANAGEMENT", listOf(R.id.mgmt_account_row, R.id.mgmt_wallet_row, R.id.setting_currency_selector, R.id.mgmt_category_row, R.id.mgmt_budget_row, R.id.mgmt_goal_row, R.id.mgmt_debt_row, R.id.mgmt_recurring_row)),
            SectionSpec("configuration", "CONFIGURATION", listOf(R.id.cfg_first_day_week_row, R.id.cfg_first_day_month_row, R.id.cfg_startup_screen_row, R.id.cfg_language_row, R.id.cfg_smart_reminder_row, R.id.setting_color_theme_selector, R.id.cfg_income_expense_colors_row, R.id.cfg_keyboard_zero_row, R.id.cfg_currency_format_row, R.id.cfg_floating_add_row, R.id.cfg_carry_over_row, R.id.cfg_ignore_future_row)),
            SectionSpec("security", "SECURITY", listOf(R.id.cfg_password_row)),
            SectionSpec("sync_backup", "SYNC AND BACKUP & RESTORE", listOf(R.id.cfg_auto_sync_row, R.id.cfg_exports_row, R.id.cfg_backup_restore_row, R.id.cfg_sd_card_row)),
            SectionSpec("updates", "UPDATES", listOf(R.id.cfg_auto_update_row, R.id.cfg_check_updates_row, R.id.cfg_initial_setup_row)),
            SectionSpec("privacy_support", "PRIVACY, CONTACT AND SUPPORT", listOf(R.id.cfg_privacy_row, R.id.clear_local_data, R.id.cfg_contact_row)),
            SectionSpec("about", "ABOUT", listOf(R.id.cfg_about_row))
        )
        val rows = linkedMapOf<String, MutableList<View>>()
        specs.forEach { spec ->
            rows[spec.key] = spec.ids.mapNotNull { id ->
                findViewById<View>(id)?.also { (it.parent as? ViewGroup)?.removeView(it) }
            }.toMutableList()
        }

        val pinRow = rows["security"]?.firstOrNull()
        if (pinRow != null) {
            findFirstSettingsLabel(pinRow)?.text = "Lock App"
            pinRow.contentDescription = "Open full-screen Lock App settings"
            pinRow.setOnClickListener { showAppLockSettingsScreen() }
        }
        val biometric = createSecurityActionRow("◉", "Biometric Authentication", "Use enrolled fingerprint or face")
        securityBiometricValue = biometric.second
        biometric.first.setOnClickListener {
            if (!securityManager.isPinEnabled()) {
                Snackbar.make(binding.root, "Set a PIN before enabling biometric authentication.", Snackbar.LENGTH_LONG).show()
                promptSetNewPin()
            } else if (!securityManager.isBiometricAvailableOnDevice()) {
                Snackbar.make(binding.root, "No enrolled biometric credential is available on this device.", Snackbar.LENGTH_LONG).show()
            } else {
                securityManager.setBiometricEnabled(!securityManager.isBiometricEnabled())
                refreshAllSettingsValues()
            }
        }
        val interval = createSecurityActionRow("⏱", "Lock Interval", securityManager.getLockIntervalLabel())
        securityIntervalValue = interval.second
        interval.first.setOnClickListener { showLockIntervalPickerDialog() }
        rows["security"]?.add(biometric.first)
        rows["security"]?.add(interval.first)

        binding.cfgAutoSyncSwitch.visibility = View.GONE
        val syncRows = rows["sync_backup"].orEmpty()
        syncRows.getOrNull(0)?.let { findFirstSettingsLabel(it)?.text = "Auto Sync" }
        syncRows.getOrNull(1)?.let { findFirstSettingsLabel(it)?.text = "Export" }
        syncRows.getOrNull(2)?.let { findFirstSettingsLabel(it)?.text = "Import" }
        syncRows.getOrNull(3)?.let { findFirstSettingsLabel(it)?.text = "SD Card" }
        rows["configuration"]?.add(createPickerModeSwitchRow("🏷️", "Category View Mode", "category_selector_full_screen"))
        rows["configuration"]?.add(createPickerModeSwitchRow("👛", "Wallet View Mode", "wallet_selector_full_screen"))

        content.removeAllViews()

        specs.forEach { spec ->
            content.addView(
                createRssSettingsSectionCard(spec.title, spec.key, rows[spec.key].orEmpty()),
                LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(7), dp(12), dp(7)) }
            )
        }
        content.addView(status, LinearLayout.LayoutParams(-1, -2))
        if (footer != null) {
            fun hideFooterText(view: View) {
                if (view is TextView) view.visibility = View.GONE
                else if (view is ViewGroup) for (i in 0 until view.childCount) hideFooterText(view.getChildAt(i))
            }
            hideFooterText(footer)
            (footer.parent as? ViewGroup)?.removeView(footer)
            content.addView(footer, LinearLayout.LayoutParams(-1, -2))
        }
    }


    private fun createRssSettingsSectionCard(title: String, key: String, rows: List<View>): View {
        val surfaceColor = getColor(R.color.rss_surface)
        val borderColor = getColor(R.color.rss_card_border)
        val pillBg = getColor(R.color.rss_pill_bg)
        val accentColor = ThemeManager.getColorTheme(this).accent
        val isDark = ThemeManager.isDarkActive(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 0f
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(surfaceColor)
                setStroke(dp(1), borderColor)
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        header.addView(View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(accentColor)
            }
            layoutParams = LinearLayout.LayoutParams(dp(4), dp(18)).apply { marginEnd = dp(8) }
        })
        header.addView(TextView(this).apply {
            text = title.uppercase()
            textSize = 15.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.rss_text))
            letterSpacing = 0.06f
            setPadding(0, 0, dp(4), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(pillBg)
                setStroke(dp(1), borderColor)
            }
        }
        val host = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "settings_section_host_" + key
        }
        card.tag = "settings_section_card_" + key
        val modeColors = listOf("#0D8BFF", "#10B981", "#8B5CF6")
        listOf("Grid", "List", "Icons").forEachIndexed { index, mode ->
            val accent = Color.parseColor(modeColors[index])
            controls.addView(TextView(this).apply {
                text = listOf("▦", "☰", "⠿")[index]
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minHeight = 0
                tag = "settings_section_mode_" + key + "_" + mode.lowercase()
                contentDescription = mode + " view for " + title.lowercase()
                isFocusable = true
                isClickable = true
                setTextColor(accent)
                background = GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(
                        if (isDark) Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
                        else CategoryIconHelper.softTintFromAccent(accent)
                    )
                    setStroke(dp(1), Color.argb(if (isDark) 110 else 80, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                setOnClickListener {
                    prefs.edit().putString("settings_section_view_$key", mode).apply()
                    renderRssSectionRows(host, rows, mode)
                    updateRssModeSelectors(controls, mode)
                }
            }, LinearLayout.LayoutParams(dp(38), dp(32)).apply { if (index > 0) marginStart = dp(2) })
        }
        header.addView(controls, LinearLayout.LayoutParams(dp(126), dp(38)))
        card.addView(header)
        card.addView(host)
        val saved = prefs.getString("settings_section_view_$key", "Grid") ?: "Grid"
        val mode = when (saved) {
            "Tree" -> "List"
            "Grid", "List", "Icons" -> saved
            else -> "Grid"
        }
        if (saved != mode) prefs.edit().putString("settings_section_view_$key", mode).apply()
        renderRssSectionRows(host, rows, mode)
        updateRssModeSelectors(controls, mode)
        return card
    }

    private fun updateRssModeSelectors(controls: LinearLayout, selected: String) {
        val modeColors = mapOf(
            "Grid" to Color.parseColor("#0D8BFF"),
            "List" to Color.parseColor("#10B981"),
            "Icons" to Color.parseColor("#8B5CF6")
        )
        for (i in 0 until controls.childCount) {
            val view = controls.getChildAt(i) as? TextView ?: continue
            val mode = view.contentDescription?.toString()?.substringBefore(" view for") ?: continue
            val accent = modeColors[mode] ?: continue
            val active = mode == selected
            view.background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                val alpha = if (active) 56 else 14
                setColor(Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent)))
                setStroke(dp(1), Color.argb(if (active) 180 else 65, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            // All three modes retain their own accent, including inactive controls.
            view.setTextColor(accent)
            view.isSelected = active
            view.setTypeface(view.typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun renderRssSectionRows(host: LinearLayout, rows: List<View>, mode: String) {
        host.removeAllViews()
        val isDark = ThemeManager.isDarkActive(this)
        val rowBg = if (isDark) getColor(R.color.rss_surface_soft) else getColor(R.color.rss_surface)
        val rowBorder = getColor(R.color.rss_card_border)
        rows.forEach { setIconOnlyTextVisibility(it, mode == "Icons") }
        when (mode) {
            "Grid", "Icons" -> {
                val isIconsMode = mode == "Icons"
                val accentColor = ThemeManager.getColorTheme(this).accent
                val columns = if (mode == "Grid") 2 else 3
                val grid = GridLayout(this).apply { columnCount = columns; useDefaultMargins = false }
                rows.forEach { row ->
                    (row.parent as? ViewGroup)?.removeView(row)
                    grid.addView(row, GridLayout.LayoutParams(
                        GridLayout.spec(GridLayout.UNDEFINED, 1f),
                        GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    ).apply {
                        width = 0
                        height = dp(if (mode == "Grid") 98 else 80)
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                    row.minimumHeight = dp(if (mode == "Grid") 92 else 74)
                    row.setPadding(dp(8), dp(6), dp(8), dp(6))
                    if (mode == "Grid") constrainSettingsCardText(row)
                    (row as? LinearLayout)?.gravity = if (isIconsMode) Gravity.CENTER else Gravity.CENTER_VERTICAL
                    row.background = GradientDrawable().apply {
                        cornerRadius = dp(if (isIconsMode) 16 else 13).toFloat()
                        setColor(
                            if (isIconsMode) androidx.core.graphics.ColorUtils.blendARGB(rowBg, accentColor, 0.06f)
                            else rowBg
                        )
                        setStroke(
                            dp(1),
                            if (isIconsMode) androidx.core.graphics.ColorUtils.setAlphaComponent(accentColor, 70)
                            else rowBorder
                        )
                    }
                    if (isIconsMode) {
                        row.elevation = 0f
                        row.findViewWithTag<View>("setting_row_icon")?.let { iconView ->
                            iconView.background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(Color.WHITE)
                                setStroke(dp(2), androidx.core.graphics.ColorUtils.setAlphaComponent(accentColor, 175))
                            }
                            iconView.elevation = 0f
                            val iconLp = iconView.layoutParams
                            iconLp.width = dp(40)
                            iconLp.height = dp(40)
                            iconView.layoutParams = iconLp
                            if (iconView is TextView) iconView.gravity = Gravity.CENTER
                        }
                    }
                }
                host.addView(grid, LinearLayout.LayoutParams(-1, -2))
            }
            "List", "Tree" -> rows.forEachIndexed { index, row ->
                (row.parent as? ViewGroup)?.removeView(row)
                row.minimumHeight = dp(52)
                row.setPadding(dp(14), dp(8), dp(10), dp(8))
                (row as? LinearLayout)?.gravity = Gravity.CENTER_VERTICAL
                row.background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(rowBg)
                    setStroke(dp(1), rowBorder)
                }
                host.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = if (index == 0) 0 else dp(6)
                    marginStart = dp(4)
                    marginEnd = dp(4)
                })
            }
            else -> rows.forEach { row ->
                (row.parent as? ViewGroup)?.removeView(row)
                row.minimumHeight = 0
                host.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        }
    }

    private fun constrainSettingsCardText(view: View) {
        if (view is TextView && view.tag != "setting_row_icon") {
            view.maxLines = 2
            view.ellipsize = android.text.TextUtils.TruncateAt.END
            view.gravity = Gravity.CENTER_VERTICAL
            val isSubtitle = view.currentTextColor == getColor(R.color.rss_muted) ||
                (view.id != View.NO_ID && resources.getResourceEntryName(view.id).contains("value", ignoreCase = true)) ||
                (view.id != View.NO_ID && resources.getResourceEntryName(view.id).contains("subtitle", ignoreCase = true))
            if (isSubtitle) {
                view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            } else {
                view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f)
                view.setTypeface(view.typeface, android.graphics.Typeface.BOLD)
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) constrainSettingsCardText(view.getChildAt(i))
    }

    private fun setIconOnlyTextVisibility(view: View, iconOnly: Boolean) {
        if (view is TextView && view.tag != "setting_row_icon") {
            if (!originalSettingTextVisibility.containsKey(view)) originalSettingTextVisibility[view] = view.visibility
            view.visibility = if (iconOnly) View.GONE else originalSettingTextVisibility[view] ?: View.VISIBLE
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) setIconOnlyTextVisibility(view.getChildAt(i), iconOnly)
    }

    private fun createPickerModeSwitchRow(icon: String, title: String, preferenceKey: String): LinearLayout {
        val isDark = ThemeManager.isDarkActive(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minimumHeight = dp(64)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (isDark) getColor(R.color.rss_surface_soft) else getColor(R.color.rss_surface))
                setStroke(dp(1), getColor(R.color.rss_card_border))
            }
        }
        row.addView(TextView(this).apply {
            text = icon
            textSize = 19f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        row.addView(TextView(this).apply {
            text = title + "\nFull-screen / Compact dropdown"
            textSize = 14f
            setTextColor(getColor(R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        row.addView(Switch(this).apply {
            isChecked = prefs.getBoolean(preferenceKey, prefs.getBoolean("selector_full_screen", true))
            contentDescription = "$title full-screen selector"
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean(preferenceKey, enabled).apply()
                binding.settingsStatus.text = "$title set to " + if (enabled) "Full-screen" else "Compact dropdown"
            }
        })
        return row
    }

    private fun createSecurityActionRow(icon: String, title: String, subtitle: String): Pair<LinearLayout, TextView> {
        val accent = when (title) {
            "Biometric Authentication" -> Color.parseColor("#0EA5E9")
            "Lock Interval" -> Color.parseColor("#8B5CF6")
            else -> Color.parseColor("#10B981")
        }
        val isDark = ThemeManager.isDarkActive(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(9), dp(10), dp(9), dp(10))
            minimumHeight = dp(62)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (isDark) getColor(R.color.rss_surface_soft) else getColor(R.color.rss_surface))
                setStroke(dp(1), getColor(R.color.rss_card_border))
            }
        }
        row.addView(TextView(this).apply {
            text = icon
            tag = "setting_row_icon"
            gravity = Gravity.CENTER
            textSize = 18f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    if (isDark) Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
                    else CategoryIconHelper.softTintFromAccent(accent)
                )
                setStroke(dp(1), Color.argb(if (isDark) 110 else 64, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
        }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) })
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(getColor(R.color.rss_text))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val value = TextView(this).apply {
            text = subtitle
            textSize = 11.5f
            setTextColor(getColor(R.color.rss_muted))
            tag = "rss_security_value"
        }
        labels.addView(value)
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply { text = "›"; textSize = 22f; setTextColor(getColor(R.color.rss_muted)) })
        return row to value
    }

    private fun findFirstSettingsLabel(root: View): TextView? {
        if (root !is ViewGroup) return null
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is TextView && child.id != R.id.cfg_password_value && child.tag != "setting_row_icon") return child
            findFirstSettingsLabel(child)?.let { return it }
        }
        return null
    }

    private fun showAppLockSettingsScreen() {
        val root = binding.root as? ViewGroup ?: return
        AppLockSettingsScreen.show(
            activity = this,
            root = root,
            overlays = activeOverlays,
            security = securityManager,
            onChoosePin = { length, done ->
                val createPin = {
                    promptChooseNewPin(requestedLength = length, onComplete = {
                        refreshAllSettingsValues()
                        done()
                        showImmediateAppLock()
                    })
                }
                if (securityManager.hasPin()) promptVerifyCurrentPin(onVerified = createPin) else createPin()
            },
            onChangePin = { done ->
                promptVerifyCurrentPin {
                    promptChooseNewPin(onComplete = {
                        refreshAllSettingsValues()
                        done()
                        showImmediateAppLock()
                    })
                }
            },
            onPinLengthChange = { length, done ->
                promptVerifyCurrentPin {
                    promptChooseNewPin(requestedLength = length, onComplete = {
                        refreshAllSettingsValues()
                        done()
                        showImmediateAppLock()
                    })
                }
            }
        )
    }

    private fun showImmediateAppLock() {
        val root = binding.root as? ViewGroup ?: return
        if (root.findViewWithTag<View>("pin_lock_overlay_root") != null) return
        lateinit var lockOverlay: View
        lockOverlay = PinLockOverlay.show(
            context = this,
            root = root,
            titleText = "Enter Password",
            subtitleText = "",
            cancellable = false,
            allowBiometric = securityManager.isBiometricEnabled(),
            onBiometricAuthenticated = { activeOverlays.remove(lockOverlay) },
            onPinEntered = { pin, dismiss, showError ->
                if (securityManager.verifyPin(pin)) {
                    dismiss()
                    activeOverlays.remove(lockOverlay)
                } else {
                    showError("Incorrect PIN. Please try again.")
                }
            }
        )
        activeOverlays.add(lockOverlay)
    }

    private fun showExportReportsScreen() {
        lifecycleScope.launch {
            try {
                val transactions = withContext(Dispatchers.IO) {
                    AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                }
                // Wallets are stored independently of transactions. Load that full list first,
                // then include historical transaction and explicit split-wallet names as fallback.
                val savedWalletNames = runCatching {
                    val raw = getSharedPreferences("money_manager", MODE_PRIVATE).getString("wallets", null)
                    val array = if (raw.isNullOrBlank()) org.json.JSONArray() else org.json.JSONArray(raw)
                    buildList {
                        for (index in 0 until array.length()) {
                            val name = array.optJSONObject(index)?.optString("name", "")?.trim().orEmpty()
                            if (name.isNotEmpty()) add(name)
                        }
                    }
                }.getOrDefault(emptyList())
                // Export wallet choices must come only from actual saved wallet records.
                // Transaction wallet strings can contain legacy labels or split summaries,
                // which are not independently selectable wallets.
                val walletNames = savedWalletNames
                    .filter { it.isNotBlank() }
                    .distinctBy { it.trim().lowercase() }
                val root = binding.root as? ViewGroup ?: return@launch
                ReportExportScreen.show(
                    activity = this@RssKitMenuActivity,
                    root = root,
                    overlays = activeOverlays,
                    walletNames = walletNames,
                    onShare = { shareExportPayload(it) },
                    onSave = { saveExportPayload(it) },
                    onExport = { selection, onReady, onError ->
                        lifecycleScope.launch {
                            try {
                                val currentTransactions = withContext(Dispatchers.IO) {
                                    AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                                }
                                val payload = withContext(Dispatchers.IO) {
                                    ReportExportManager.create(this@RssKitMenuActivity, currentTransactions, selection)
                                }
                                onReady(payload)
                            } catch (error: Exception) {
                                onError(error.localizedMessage ?: "Unable to create this export.")
                            }
                        }
                    }
                )
            } catch (error: Exception) {
                Snackbar.make(binding.root, error.localizedMessage ?: "Unable to open Export Reports.", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun shareExportPayload(payload: ReportExportManager.ExportPayload) {
        runCatching {
            val directory = File(cacheDir, "exports").apply { mkdirs() }
            val file = File(directory, payload.fileName).apply { writeBytes(payload.bytes) }
            val uri = FileProvider.getUriForFile(this, packageName + ".fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = payload.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, payload.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share RSS Money Manager export"))
        }.onFailure {
            Snackbar.make(binding.root, it.localizedMessage ?: "Unable to share export.", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun saveExportPayload(payload: ReportExportManager.ExportPayload) {
        pendingExportPayload = payload
        RssMoneyManagerApplication.externalDocumentPickerActive = true
        runCatching { exportDocumentLauncher.launch(payload.fileName) }.onFailure {
            pendingExportPayload = null
            RssMoneyManagerApplication.externalDocumentPickerActive = false
            Snackbar.make(binding.root, it.localizedMessage ?: "Unable to open save location.", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun showPinLockDialog() {
        val root = binding.root as? ViewGroup ?: return
        val actions = if (securityManager.isPinEnabled()) {
            listOf(
                "Change PIN" to { promptSetNewPin() },
                "Turn PIN Lock OFF" to {
                    IconColorPickerHelper.showActionConfirm(
                        context = this,
                        icon = "🔓",
                        title = "Disable PIN Lock?",
                        message = "This will also disable biometric authentication.",
                        confirmLabel = "Turn off",
                        danger = true
                    ) {
                        securityManager.disablePin()
                        refreshAllSettingsValues()
                    }
                }
            )
        } else {
            listOf("Set 4-digit PIN" to { promptSetNewPin() })
        }
        IconColorPickerHelper.openOptionsOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "PIN Lock",
            options = actions
        )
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
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val options = listOf("Monday", "Sunday", "Saturday")
            val current = prefs.getString(KEY_FIRST_DAY_WEEK, "Monday") ?: "Monday"
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Set first day of week",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_FIRST_DAY_WEEK, options[which]).apply()
                    refreshAllSettingsValues()
                }
            )
        }

        binding.cfgFirstDayMonthRow.setOnClickListener {
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val options = (1..28).map { day ->
                val suffix = when {
                    day in 11..13 -> "th"
                    day % 10 == 1 -> "st"
                    day % 10 == 2 -> "nd"
                    day % 10 == 3 -> "rd"
                    else -> "th"
                }
                "$day$suffix"
            }
            val current = prefs.getString(KEY_FIRST_DAY_MONTH, "1st") ?: "1st"
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Set first day of month",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_FIRST_DAY_MONTH, options[which]).apply()
                    refreshAllSettingsValues()
                }
            )
        }

        binding.cfgStartupScreenRow.setOnClickListener {
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val options = listOf("Transaction", "Calendar", "Statistic", "Wallet")
            val current = prefs.getString(KEY_STARTUP_SCREEN, "Transaction") ?: "Transaction"
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Startup screen",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_STARTUP_SCREEN, options[which]).apply()
                    refreshAllSettingsValues()
                }
            )
        }

        binding.cfgLanguageRow.setOnClickListener {
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val options = listOf("System default", "English", "தமிழ் (Tamil)", "සිංහල (Sinhala)")
            val current = prefs.getString(KEY_LANGUAGE, "System default") ?: "System default"
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Language",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_LANGUAGE, options[which]).apply()
                    refreshAllSettingsValues()
                }
            )
        }

        binding.cfgPasswordRow.setOnClickListener { showAppLockSettingsScreen() }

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

        binding.cfgIncomeExpenseColorsRow.setOnClickListener {
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val options = listOf("Green/Red", "Blue/Orange", "Emerald/Crimson")
            val current = prefs.getString(KEY_INCOME_EXPENSE_COLORS, "Green/Red") ?: "Green/Red"
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Income/Expense colors settings",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_INCOME_EXPENSE_COLORS, options[which]).apply()
                    refreshAllSettingsValues()
                    binding.settingsStatus.text = "Income/Expense colours changed to ${options[which]}. They will be applied when you return to the ledger."
                }
            )
        }

        binding.cfgKeyboardZeroRow.setOnClickListener {
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val options = listOf("2 digits - 00", "3 digits - 000", "1 digit - 0")
            val current = prefs.getString(KEY_KEYBOARD_ZERO, "2 digits - 00") ?: "2 digits - 00"
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Keyboard zero settings",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_KEYBOARD_ZERO, options[which]).apply()
                    refreshAllSettingsValues()
                }
            )
        }

        binding.cfgCurrencyFormatRow.setOnClickListener {
            val root = binding.root as? ViewGroup ?: return@setOnClickListener
            val sym = CurrencyManager.getSelectedCurrency(this).symbol
            val options = listOf("$sym 1,234.56", "$sym 1,234", "1,234.56 $sym")
            val current = prefs.getString(KEY_CURRENCY_FORMAT, options[0]) ?: options[0]
            val idx = options.indexOf(current).coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Currency format",
                items = options,
                selectedIndex = idx,
                onSelected = { which ->
                    prefs.edit().putString(KEY_CURRENCY_FORMAT, options[which]).apply()
                    refreshAllSettingsValues()
                }
            )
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

        binding.cfgAutoSyncRow.setOnClickListener { openAutoSyncSettingsScreen() }
        binding.cfgSyncIntervalRow.setOnClickListener { showSyncIntervalSettingsScreen() }
        binding.cfgGoogleDriveRow.setOnClickListener { openGoogleDriveScreen() }
        binding.cfgSdCardRow.setOnClickListener { openSdCardScreen() }
        binding.cfgExportsRow.setOnClickListener { showExportReportsScreen() }
        binding.cfgBackupRestoreRow.setOnClickListener { openImportSettingsScreen() }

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
            if (!securityManager.isPinEnabled()) {
                Snackbar.make(binding.root, "Set an App Lock PIN before clearing local data.", Snackbar.LENGTH_LONG).show()
                return@setOnClickListener
            }
            IconColorPickerHelper.showActionConfirm(
                context = this,
                icon = "🗑️",
                title = "Clear All Local Money Manager Data",
                message = "This permanently clears the active account's wallets, transactions, categories, budgets, goals, debts, recurring records and templates. Sign-in and Google Drive connection settings are preserved. Verify your PIN to continue.",
                confirmLabel = "Continue",
                danger = true
            ) {
                promptVerifyCurrentPin {
                    lifecycleScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                RssCoreSyncManager.withExclusiveLocalRestore {
                                    RssCoreSyncManager.beginLocalWorkspaceReset(applicationContext)
                                    AccountBookManager.applyWorkspaceJson(applicationContext, JSONObject().put("transactions", JSONArray()))
                                    AccountBookManager.saveActiveAccountSnapshot(applicationContext)
                                }
                            }
                        }
                        result.fold(
                            onSuccess = {
                                refreshAllSettingsValues()
                                binding.settingsStatus.text = "All local finance records in the active account were cleared."
                                Snackbar.make(binding.root, "Local Money Manager data cleared.", Snackbar.LENGTH_LONG).show()
                            },
                            onFailure = { error ->
                                Snackbar.make(binding.root, error.localizedMessage ?: "Could not clear local data.", Snackbar.LENGTH_LONG).show()
                            }
                        )
                    }
                }
            }
        }
    }

    private fun showUtilityPage(title: String, content: (LinearLayout) -> Unit) {
        val root = binding.root as? ViewGroup ?: return
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.rss_surface_soft))
            isClickable = true
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(getColor(R.color.rss_surface))
            setPadding(dp(8), dp(5), dp(16), dp(5))
        }
        val back = TextView(this).apply { text = "←"; textSize = 25f; gravity = Gravity.CENTER; setTextColor(getColor(R.color.rss_text)); layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }
        bar.addView(back); bar.addView(TextView(this).apply { text = title; textSize = 20f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(getColor(R.color.rss_text)) })
        page.addView(bar, LinearLayout.LayoutParams(-1, dp(58)))
        val scroll = android.widget.ScrollView(this).apply { isFillViewport = true }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(28)) }
        scroll.addView(body); page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        back.setOnClickListener { activeOverlays.remove(page); root.removeView(page) }
        content(body); root.addView(page, ViewGroup.LayoutParams(-1, -1)); activeOverlays.add(page)
    }
    private fun utilityAction(body: LinearLayout, label: String, color: String, click: () -> Unit) {
        val accent = Color.parseColor(color)
        body.addView(TextView(this).apply {
            text = label; textSize = 14f; gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(accent); isClickable = true; isFocusable = true; setPadding(dp(14), dp(15), dp(14), dp(15))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(getColor(R.color.rss_surface)); setStroke(dp(1), accent) }
            setOnClickListener { click() }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }
    private fun openAutoSyncSettingsScreen() {
        showUtilityPage("Auto Sync") { body ->
            lateinit var renderAutoSyncBody: () -> Unit
            renderAutoSyncBody = {
                body.removeAllViews()
                val toggle = Switch(this).apply {
                    text = "Enable Auto Sync"; textSize = 16f
                    setTextColor(getColor(R.color.rss_text))
                    isChecked = RssCoreSyncManager.isAutoSyncEnabled(this@RssKitMenuActivity) || GoogleDriveSyncManager.isAutoSyncEnabled(this@RssKitMenuActivity)
                }
                body.addView(toggle, LinearLayout.LayoutParams(-1, dp(56)))
                body.addView(TextView(this).apply {
                    text = "Every single transaction (add, edit, delete) syncs automatically on your chosen schedule."
                    textSize = 12.5f
                    setTextColor(getColor(R.color.rss_muted))
                    setPadding(dp(2), 0, dp(2), dp(12))
                })
                val connectedDriveEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this)
                val driveEmail = connectedDriveEmail.ifBlank { "Not connected" }
                val stat = android.os.StatFs(filesDir.absolutePath)
                val storage = android.text.format.Formatter.formatFileSize(this, stat.availableBytes) + " available / " + android.text.format.Formatter.formatFileSize(this, stat.totalBytes)
                body.addView(TextView(this).apply {
                    text = "SIGNED-IN USER\n" + AuthAccountStore(this@RssKitMenuActivity).currentEmail().ifBlank { "Not signed in" } +
                        "\n\nRSS CORE CLOUD\n" + RssCoreSyncManager.getLastSyncSummary(this@RssKitMenuActivity) +
                        "\n\nGOOGLE DRIVE\n" + driveEmail + "\n\nLAST DRIVE SYNC\n" + GoogleDriveSyncManager.getLastSyncSummary(this@RssKitMenuActivity) +
                        "\n\nDEVICE STORAGE\n" + storage
                    textSize = 13f; setTextColor(getColor(R.color.rss_muted)); setPadding(dp(14), dp(14), dp(14), dp(14))
                    background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(getColor(R.color.rss_surface)); setStroke(dp(1), getColor(R.color.rss_card_border)) }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
                toggle.setOnCheckedChangeListener { _, enabled ->
                    RssCoreSyncManager.setAutoSyncEnabled(this, enabled); GoogleDriveSyncManager.setAutoSyncEnabled(this, enabled); refreshAllSettingsValues()
                    if (enabled) lifecycleScope.launch { RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = true); if (!isFinishing && !isDestroyed) refreshAllSettingsValues() }
                }
                utilityAction(body, "SYNC INTERVAL  •  " + GoogleDriveSyncManager.getSyncIntervalLabel(this), "#8B5CF6") { showSyncIntervalSettingsScreen() }
                if (connectedDriveEmail.isBlank()) {
                    utilityAction(body, "LOGIN WITH GOOGLE DRIVE", "#4285F4") {
                        googleDriveSignInLauncher.launch(GoogleDriveSyncManager.getSignInIntent(this))
                    }
                } else {
                    utilityAction(body, "BACKUP TO GOOGLE DRIVE", "#0D8BFF") {
                        lifecycleScope.launch {
                            val r = GoogleDriveSyncManager.uploadEncryptedBackupToDrive(this@RssKitMenuActivity)
                            r.fold({
                                renderAutoSyncBody()
                                Snackbar.make(binding.root, "Google Drive backup completed.", Snackbar.LENGTH_LONG).show()
                            }, {
                                Snackbar.make(binding.root, it.localizedMessage ?: "Backup failed.", Snackbar.LENGTH_LONG).show()
                            })
                        }
                    }
                    utilityAction(body, "RESTORE FROM GOOGLE DRIVE", "#10B981") {
                        lifecycleScope.launch {
                            val r = GoogleDriveSyncManager.downloadAndRestoreFromDrive(this@RssKitMenuActivity)
                            r.fold({
                                refreshAllSettingsValues()
                                renderAutoSyncBody()
                                Snackbar.make(binding.root, "Google Drive restore completed.", Snackbar.LENGTH_LONG).show()
                            }, {
                                Snackbar.make(binding.root, it.localizedMessage ?: "Restore failed.", Snackbar.LENGTH_LONG).show()
                            })
                        }
                    }
                    utilityAction(body, "SIGN OUT OF GOOGLE DRIVE", "#EF4444") {
                        IconColorPickerHelper.showActionConfirm(
                            context = this,
                            icon = "☁️",
                            title = "Sign out of Google Drive?",
                            message = "This disconnects $connectedDriveEmail from Google Drive Backup & Auto Sync. Your Google Drive files, local backups, and synced account data will not be deleted.",
                            confirmLabel = "SIGN OUT",
                            danger = true
                        ) {
                            GoogleDriveSyncManager.signOut(this@RssKitMenuActivity) {
                                body.post {
                                    refreshAllSettingsValues()
                                    renderAutoSyncBody()
                                    Snackbar.make(
                                        binding.root,
                                        "Signed out of Google Drive. Tap LOGIN to connect another account.",
                                        Snackbar.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                }
            }
            renderAutoSyncBody()
        }
    }
    private fun showSyncIntervalSettingsScreen() {
        showUtilityPage("Auto Sync Interval") { body ->
            lateinit var renderIntervals: () -> Unit
            renderIntervals = {
                body.removeAllViews()
                body.addView(TextView(this).apply {
                    text = "Choose how often transactions and ledger updates sync automatically (Instant syncs every transaction right away)."
                    textSize = 13f
                    setTextColor(getColor(R.color.rss_muted))
                    setPadding(dp(4), 0, dp(4), dp(12))
                })
                GoogleDriveSyncManager.INTERVAL_OPTIONS.forEach { option ->
                    val active = option.minutes == GoogleDriveSyncManager.getSyncIntervalMinutes(this)
                    body.addView(TextView(this).apply {
                        text = (if (active) "✓  " else "    ") + option.label; textSize = 15f
                        setTextColor(if (active) getColor(R.color.rss_blue) else getColor(R.color.rss_text)); setPadding(dp(16), dp(16), dp(16), dp(16))
                        background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(getColor(R.color.rss_surface)); setStroke(dp(1), if (active) getColor(R.color.rss_blue) else getColor(R.color.rss_card_border)) }
                        setOnClickListener {
                            GoogleDriveSyncManager.setSyncIntervalMinutes(this@RssKitMenuActivity, option.minutes)
                            RssCoreSyncManager.setSyncIntervalMinutes(this@RssKitMenuActivity, option.minutes)
                            refreshAllSettingsValues()
                            renderIntervals()
                        }
                    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                }
            }
            renderIntervals()
        }
    }
    private fun openImportSettingsScreen() {
        showUtilityPage("Import") { body ->
            body.addView(TextView(this).apply {
                text = "Restore a .rmm, .db, or one or more CSV files (transactions, categories, or wallets — no file count limit). Select one file, multi-select files, or choose from a folder with checkboxes."
                textSize = 14f
                setTextColor(getColor(R.color.rss_muted))
                setPadding(dp(4), dp(4), dp(4), dp(16))
            })
            utilityAction(body, "CHOOSE BACKUP FILES (MULTI-SELECT)", "#8B5CF6") {
                pendingCsvRecoveryUris.clear()
                launchImportBackupPicker()
            }
            utilityAction(body, "SELECT BACKUP FILES FROM FOLDER (CHECKBOXES)", "#0D8BFF") {
                launchImportFolderPicker()
            }
            utilityAction(body, "BROWSE LOCAL / SD CARD BACKUPS", "#10B981") { openSdCardScreen() }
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
        val pinOn = securityManager.isPinEnabled()
        val bioOn = securityManager.isBiometricEnabled()
        val intervalLabel = securityManager.getLockIntervalLabel()

        val options = listOf<Pair<String, () -> Unit>>(
            (if (pinOn) "PIN Lock: ON • Change 4-Digit PIN" else "PIN Lock: OFF • Set 4-Digit PIN") to {
                promptSetNewPin()
            },
            (if (bioOn) "Biometric Unlock: ON (Tap to turn Off)" else "Biometric Unlock: OFF (Tap to turn On)") to {
                if (!securityManager.isPinEnabled()) {
                    Snackbar.make(binding.root, "Set a 4-digit PIN first to enable Biometric unlock.", Snackbar.LENGTH_LONG).show()
                    promptSetNewPin(enableBiometricAfter = false)
                } else {
                    val next = !securityManager.isBiometricEnabled()
                    if (next && !securityManager.isBiometricAvailableOnDevice()) {
                        Snackbar.make(binding.root, "No enrolled fingerprint or biometric credential is available on this device.", Snackbar.LENGTH_LONG).show()
                    } else {
                        securityManager.setBiometricEnabled(next)
                        refreshAllSettingsValues()
                        Snackbar.make(
                            binding.root,
                            if (next) "Biometric Fingerprint unlock enabled" else "Biometric unlock disabled",
                            Snackbar.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            "Lock Interval: $intervalLabel" to {
                showLockIntervalPickerDialog()
            }
        ) + if (pinOn) {
            listOf("Turn PIN Lock OFF" to {
                securityManager.disablePin()
                refreshAllSettingsValues()
                Snackbar.make(binding.root, "PIN & Biometric lock disabled", Snackbar.LENGTH_SHORT).show()
            })
        } else {
            emptyList()
        }

        IconColorPickerHelper.openOptionsOverlay(
            context = this,
            root = findViewById(android.R.id.content),
            activeOverlays = activeOverlays,
            title = "Password, PIN & Biometric Security",
            options = options
        )
    }

    private fun promptSetNewPin(
        enableBiometricAfter: Boolean = false,
        requestedLength: Int = securityManager.getPinLength(),
        onComplete: (() -> Unit)? = null
    ) {
        val root = binding.root
        PinLockOverlay.show(
            context = this,
            root = root,
            titleText = "Set $requestedLength-Digit PIN",
            subtitleText = "Protect RSS Money Manager with PIN & Fingerprint",
            cancellable = true,
            pinLength = requestedLength,
            onPinEntered = { pin, dismiss, showError ->
                if (!securityManager.setPin(pin, requestedLength)) {
                    showError("Enter exactly $requestedLength digits.")
                    return@show
                }
                if (enableBiometricAfter) securityManager.setBiometricEnabled(true)
                dismiss()
                refreshAllSettingsValues()
                Snackbar.make(root, "✓ PIN protection enabled (Lock interval: ${securityManager.getLockIntervalLabel()})", Snackbar.LENGTH_LONG).show()
                onComplete?.invoke()
            }
        )
    }

    private fun promptChooseNewPin(
        requestedLength: Int = securityManager.getPinLength(),
        onComplete: (() -> Unit)? = null
    ) {
        var firstPin: String? = null
        lateinit var overlay: View
        overlay = PinLockOverlay.show(
            context = this,
            root = binding.root,
            titleText = "Choose New PIN",
            subtitleText = "Enter a new $requestedLength-digit PIN",
            cancellable = true,
            pinLength = requestedLength,
            onPinEntered = { _, _, _ -> },
            onPinEnteredWithPrompt = { pin, dismiss, showError, showPrompt ->
                val first = firstPin
                if (first == null) {
                    firstPin = pin
                    showPrompt("Confirm your new $requestedLength-digit PIN")
                } else if (first == pin) {
                    if (!securityManager.setPin(pin, requestedLength)) {
                        firstPin = null
                        showError("Unable to save PIN. Please try again.")
                        return@show
                    }
                    securityManager.setPinLockEnabled(true)
                    dismiss()
                    activeOverlays.remove(overlay)
                    refreshAllSettingsValues()
                    Snackbar.make(binding.root, "PIN changed successfully.", Snackbar.LENGTH_LONG).show()
                    onComplete?.invoke()
                } else {
                    firstPin = null
                    showPrompt("PINs do not match. Enter a new PIN.")
                }
            }
        )
        activeOverlays.add(overlay)
    }

    private fun promptVerifyCurrentPin(onVerified: () -> Unit) {
        val root = binding.root
        PinLockOverlay.show(
            context = this,
            root = root,
            titleText = "Verify Current PIN",
            subtitleText = "Enter your existing PIN to continue",
            cancellable = true,
            pinLength = securityManager.getPinLength(),
            onPinEntered = { pin, dismiss, showError ->
                if (securityManager.verifyPin(pin)) {
                    dismiss()
                    onVerified()
                } else {
                    showError("Incorrect current PIN. Please try again.")
                }
            }
        )
    }

    private fun showLockIntervalPickerDialog() {
        val root = binding.root as? ViewGroup ?: return
        val options = SecurityManager.LOCK_INTERVAL_OPTIONS
        val labels = options.map { it.label }
        val currentMillis = securityManager.getLockIntervalMillis()
        val selectedIdx = options.indexOfFirst { it.millis == currentMillis }.coerceAtLeast(0)

        IconColorPickerHelper.openSingleChoiceOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Auto-Lock Interval",
            items = labels,
            selectedIndex = selectedIdx,
            onSelected = { which ->
                val chosen = options[which]
                securityManager.setLockIntervalMillis(chosen.millis)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Auto-lock interval set to ${chosen.label}"
            }
        )
    }

    private fun showSyncIntervalDialog() {
        val root = binding.root as? ViewGroup ?: return
        val options = GoogleDriveSyncManager.INTERVAL_OPTIONS
        val labels = options.map { it.label }
        val currentMin = GoogleDriveSyncManager.getSyncIntervalMinutes(this)
        val idx = options.indexOfFirst { it.minutes == currentMin }.coerceAtLeast(0)

        IconColorPickerHelper.openSingleChoiceOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Select Auto Sync Interval",
            items = labels,
            selectedIndex = idx,
            onSelected = { which ->
                val chosen = options[which]
                GoogleDriveSyncManager.setSyncIntervalMinutes(this, chosen.minutes)
                RssCoreSyncManager.setSyncIntervalMinutes(this, chosen.minutes)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Auto sync interval set to ${chosen.label}"
            }
        )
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
            onPickExternalBackupFile = {
                pendingCsvRecoveryUris.clear()
                launchImportBackupPicker()
            },
            onExportRmmExternal = {
                if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) {
                    IconColorPickerHelper.showActionInfo(
                        context = this,
                        icon = "🔐",
                        title = "Sign In Required",
                        message = "Sign in to your account before exporting an encrypted .rmm file."
                    )
                } else {
                    RssMoneyManagerApplication.externalDocumentPickerActive = true; runCatching { exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName()) }.onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
                }
            },
            onRestored = { refreshAllSettingsValues() },
            onPickBackupFolder = { launchImportFolderPicker() }
        )
    }

    private fun showBackupAndRestoreHubDialog() {
        val root = binding.root as? ViewGroup ?: return
        val connectedEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this)
        val driveStatus = if (connectedEmail.isNotBlank()) "Connected ($connectedEmail)" else "Connect Google Account"
        IconColorPickerHelper.openOptionsOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Backup, Import (.db/.rmm/.csv) & Drive",
            options = listOf(
                "☁️  Google Drive Backup / Restore ($driveStatus)" to { openGoogleDriveScreen() },
                "💾  SD Card / Local Backups (Create & Browse)" to { openSdCardScreen() },
                "📥  Import .db (SQLite), .rmm, or .csv/.cvs Backup" to {
                    RssMoneyManagerApplication.externalDocumentPickerActive = true
                    runCatching { importRmmLauncher.launch(arrayOf("*/*")) }
                        .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
                },
                "📤  Export Encrypted .rmm File (Local / SD / USB)" to {
                    if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) {
                        IconColorPickerHelper.showActionInfo(
                            context = this,
                            icon = "🔐",
                            title = "Sign In Required",
                            message = "Sign in to your account before creating an encrypted .rmm export."
                        )
                    } else {
                        RssMoneyManagerApplication.externalDocumentPickerActive = true
                        runCatching { exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName()) }
                            .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
                    }
                },
                "📊  Exports (CSV Share / Copy)" to { BackupScreensHelper.showCsvExportDialog(this) }
            )
        )
    }

    private fun refreshAllSettingsValues() {
        val cur = CurrencyManager.getSelectedCurrency(this)
        binding.currencyRowTitle.text = "Currency (${cur.code} • ${cur.symbol})"

        binding.cfgFirstDayWeekValue.text = prefs.getString(KEY_FIRST_DAY_WEEK, "Monday") ?: "Monday"
        binding.cfgFirstDayMonthValue.text = prefs.getString(KEY_FIRST_DAY_MONTH, "1st") ?: "1st"
        binding.cfgStartupScreenValue.text = prefs.getString(KEY_STARTUP_SCREEN, "Transaction") ?: "Transaction"
        binding.cfgLanguageValue.text = prefs.getString(KEY_LANGUAGE, "System default") ?: "System default"
        binding.cfgPasswordValue.text = securityManager.getSecuritySummary()
        securityBiometricValue?.text = when { !securityManager.isPinEnabled() -> "Requires PIN Lock"; securityManager.isBiometricEnabled() -> "Enabled"; !securityManager.isBiometricAvailableOnDevice() -> "Not available on this device"; else -> "Off • Tap to enable" }
        securityIntervalValue?.text = securityManager.getLockIntervalLabel()

        val reminderTime = prefs.getString(KEY_REMINDER_TIME, "19:00") ?: "19:00"
        binding.cfgSmartReminderValue.text = "Fire remind notification at $reminderTime"

        val colorTheme = ThemeManager.getColorTheme(this)
        binding.cfgThemeValue.text = colorTheme.displayName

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
        val driveConnectedEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this)
        val driveSuffix = if (driveConnectedEmail.isNotBlank()) " • Drive: $driveConnectedEmail" else ""
        val intervalLabel = GoogleDriveSyncManager.getSyncIntervalLabel(this)
        val autoSyncOn = rssAutoSyncOn || driveAutoSyncOn
        binding.cfgAutoSyncSwitch.isChecked = autoSyncOn
        binding.cfgSyncIntervalValue.text = intervalLabel
        binding.cfgAutoSyncSubtitle.text = if (rssAutoSyncOn) {
            "ON • $intervalLabel auto-sync$driveSuffix • ${RssCoreSyncManager.getLastSyncSummary(this)}"
        } else if (driveAutoSyncOn) {
            "Active ($intervalLabel)$driveSuffix • ${GoogleDriveSyncManager.getLastSyncSummary(this)}"
        } else if (driveConnectedEmail.isNotBlank()) {
            "Off • Drive connected ($driveConnectedEmail). Turn on to automatically sync every transaction across devices."
        } else {
            "Off • Turn on to automatically sync every transaction & account across devices."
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
        val content = findViewById<android.view.ViewGroup>(android.R.id.content)
        val page = ThemeStudioScreen.show(this) { view ->
            content.removeView(view)
            activeOverlays.remove(view)
            applyActiveColorTheme()
            refreshAllSettingsValues()
        }
        content.addView(page, android.view.ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
    }

    private fun showCurrencyDialog() {
        val root = binding.root as? ViewGroup ?: return
        val names = CurrencyManager.SUPPORTED_CURRENCIES.map { "${it.code} (${it.symbol}) — ${it.name}" }
        val current = CurrencyManager.getSelectedCurrency(this)
        val selectedIndex = CurrencyManager.SUPPORTED_CURRENCIES.indexOfFirst { it.code == current.code }.coerceAtLeast(0)

        IconColorPickerHelper.openSingleChoiceOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Select Currency (${CurrencyManager.SUPPORTED_CURRENCIES.size} currencies)",
            items = names,
            selectedIndex = selectedIndex,
            onSelected = { which ->
                val chosen = CurrencyManager.SUPPORTED_CURRENCIES[which]
                CurrencyManager.setSelectedCurrency(this, chosen.code)
                refreshAllSettingsValues()
                binding.settingsStatus.text = "Currency changed to ${chosen.code} (${chosen.symbol})"
            }
        )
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
