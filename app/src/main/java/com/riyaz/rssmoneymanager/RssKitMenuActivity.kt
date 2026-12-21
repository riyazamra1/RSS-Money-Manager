package com.riyaz.rssmoneymanager

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import java.io.File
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
import androidx.core.content.FileProvider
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
    private var selectorModeValue: TextView? = null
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

    private val importRmmLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            RssMoneyManagerApplication.externalDocumentPickerActive = false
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
        buildRssSettingsSections()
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


    /**
     * RSS-native settings hub: nine independent cards with persisted Grid/List/Icon-only
     * layouts. Existing row instances are reparented so their current actions stay wired.
     */
    private fun buildRssSettingsSections() {
        binding.root.setBackgroundColor(Color.WHITE)
        binding.settingsPage.setBackgroundColor(Color.WHITE)
        binding.settingsScrollView.setBackgroundColor(Color.WHITE)
        val content = binding.settingsScrollView.getChildAt(0) as? LinearLayout ?: return
        val status = binding.settingsStatus
        val footer = findViewById<View>(R.id.settings_footer_brand_logo)?.parent as? View

        data class SectionSpec(val key: String, val title: String, val ids: List<Int>)
        val specs = listOf(
            SectionSpec("management", "MANAGEMENT", listOf(R.id.mgmt_account_row, R.id.mgmt_wallet_row, R.id.setting_currency_selector, R.id.mgmt_category_row, R.id.mgmt_budget_row, R.id.mgmt_goal_row, R.id.mgmt_debt_row, R.id.mgmt_recurring_row)),
            SectionSpec("configuration", "CONFIGURATION", listOf(R.id.cfg_first_day_week_row, R.id.cfg_first_day_month_row, R.id.cfg_startup_screen_row, R.id.cfg_language_row, R.id.cfg_smart_reminder_row, R.id.setting_color_theme_selector, R.id.cfg_income_expense_colors_row, R.id.cfg_keyboard_zero_row, R.id.cfg_currency_format_row, R.id.cfg_floating_add_row, R.id.cfg_carry_over_row, R.id.cfg_ignore_future_row)),
            SectionSpec("security", "SECURITY", listOf(R.id.cfg_password_row)),
            SectionSpec("sync_backup", "SYNC & IMPORT", listOf(R.id.cfg_auto_sync_row, R.id.cfg_exports_row, R.id.cfg_backup_restore_row, R.id.cfg_sd_card_row)),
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
        val selectorMode = createSecurityActionRow(
            "▦", "Category & Wallet Picker",
            if (prefs.getBoolean("selector_full_screen", true)) "Full-screen • Enabled" else "Compact dropdown • Enabled"
        )
        selectorModeValue = selectorMode.second
        selectorMode.first.contentDescription = "Category and wallet selector display mode"
        selectorMode.first.setOnClickListener { showPickerDisplayModeDialog() }
        rows["configuration"]?.add(selectorMode.first)

        content.removeAllViews()

        specs.forEach { spec ->
            content.addView(
                createRssSettingsSectionCard(spec.title, spec.key, rows[spec.key].orEmpty()),
                LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(7), dp(12), dp(7)) }
            )
        }
        content.addView(status, LinearLayout.LayoutParams(-1, -2))
        if (footer != null) {
            (footer.parent as? ViewGroup)?.removeView(footer)
            content.addView(footer, LinearLayout.LayoutParams(-1, -2))
        }
    }


    private fun createRssSettingsSectionCard(title: String, key: String, rows: List<View>): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(15).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#E8EDF4"))
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.rss_text))
            letterSpacing = 0.06f
            setPadding(dp(3), 0, dp(3), dp(7))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#F8FAFC"))
                setStroke(dp(1), Color.parseColor("#E8EDF4"))
            }
        }
        val host = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "settings_section_host_" + key
        }
        card.tag = "settings_section_card_" + key
        listOf("Grid", "List", "Icons").forEachIndexed { index, mode ->
            controls.addView(TextView(this).apply {
                text = when (mode) {
                    "Grid" -> "▦"
                    "List" -> "☷"
                    else -> "⠿"
                }
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minHeight = 0
                tag = "settings_section_mode_" + key + "_" + mode.lowercase()
                contentDescription = mode + " view for " + title.lowercase()
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    prefs.edit().putString("settings_section_view_$key", mode).apply()
                    renderRssSectionRows(host, rows, mode)
                    updateRssModeSelectors(controls, mode)
                }
            }, LinearLayout.LayoutParams(dp(40), dp(34)).apply { if (index > 0) marginStart = dp(2) })
        }
        header.addView(controls, LinearLayout.LayoutParams(dp(132), dp(40)))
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
        val iconColors = listOf("#2F80ED", "#16A34A", "#8B5CF6")
        for (i in 0 until controls.childCount) {
            val view = controls.getChildAt(i) as? TextView ?: continue
            val active = view.contentDescription?.toString()?.startsWith("$selected view ") == true
            val iconColor = Color.parseColor(iconColors[i % iconColors.size])
            view.background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(if (active) CategoryIconHelper.softTintFromAccent(iconColor) else Color.WHITE)
                setStroke(dp(1), if (active) iconColor else Color.parseColor("#E8EDF4"))
            }
            view.setTextColor(iconColor)
            view.isSelected = active
            view.setTypeface(view.typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun renderRssSectionRows(host: LinearLayout, rows: List<View>, mode: String) {
        host.removeAllViews()
        rows.forEach {
            setIconOnlyTextVisibility(it, mode == "Icons")
            fitSettingsRowText(it, mode)
        }
        when (mode) {
            "Grid", "Icons" -> {
                val columns = if (mode == "Grid") 2 else 4
                val grid = GridLayout(this).apply { columnCount = columns; useDefaultMargins = false }
                rows.forEach { row ->
                    (row.parent as? ViewGroup)?.removeView(row)
                    grid.addView(row, GridLayout.LayoutParams(
                        GridLayout.spec(GridLayout.UNDEFINED, 1f),
                        GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    ).apply {
                        width = 0
                        height = dp(if (mode == "Grid") 104 else 84)
                        setMargins(dp(2), dp(2), dp(2), dp(2))
                    })
                    row.minimumHeight = dp(if (mode == "Grid") 96 else 78)
                    row.setPadding(dp(6), dp(5), dp(6), dp(5))
                    (row as? LinearLayout)?.gravity = if (mode == "Icons") Gravity.CENTER else Gravity.CENTER_VERTICAL
                    row.background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.WHITE)
                        setStroke(dp(1), Color.parseColor("#E8EDF4"))
                    }
                }
                host.addView(grid, LinearLayout.LayoutParams(-1, -2))
            }
            "List", "Tree" -> rows.forEachIndexed { index, row ->
                (row.parent as? ViewGroup)?.removeView(row)
                row.minimumHeight = 0
                row.setPadding(dp(18), dp(7), dp(8), dp(7))
                (row as? LinearLayout)?.gravity = Gravity.CENTER_VERTICAL
                row.background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.parseColor("#E8EDF4"))
                }
                host.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = if (index == 0) 0 else dp(5)
                    marginStart = dp(8)
                })
            }
            else -> rows.forEach { row ->
                (row.parent as? ViewGroup)?.removeView(row)
                row.minimumHeight = 0
                host.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        }
    }

    private fun setIconOnlyTextVisibility(view: View, iconOnly: Boolean) {
        if (view is TextView && view.tag != "setting_row_icon") {
            if (!originalSettingTextVisibility.containsKey(view)) originalSettingTextVisibility[view] = view.visibility
            view.visibility = if (iconOnly) View.GONE else originalSettingTextVisibility[view] ?: View.VISIBLE
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) setIconOnlyTextVisibility(view.getChildAt(i), iconOnly)
    }

    private fun fitSettingsRowText(view: View, mode: String) {
        if (view is TextView && view.tag != "setting_row_icon" && view.text.length > 2) {
            when (mode) {
                "Grid" -> {
                    view.maxLines = 2
                    view.ellipsize = android.text.TextUtils.TruncateAt.END
                    view.textSize = minOf(view.textSize / resources.displayMetrics.scaledDensity, 14f)
                    view.includeFontPadding = false
                }
                "List" -> {
                    view.maxLines = 2
                    view.ellipsize = android.text.TextUtils.TruncateAt.END
                    view.textSize = minOf(view.textSize / resources.displayMetrics.scaledDensity, 15f)
                }
                else -> {
                    view.maxLines = Int.MAX_VALUE
                    view.ellipsize = null
                }
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) fitSettingsRowText(view.getChildAt(index), mode)
        }
    }

    private fun showPickerDisplayModeDialog() {
        val options = arrayOf("Full-screen selector", "Compact dropdown selector")
        val fullScreen = prefs.getBoolean("selector_full_screen", true)
        MaterialAlertDialogBuilder(this)
            .setTitle("Category & Wallet Picker")
            .setMessage("Choose how category and wallet selection opens. Grid and Tree views are available in both modes.")
            .setSingleChoiceItems(options, if (fullScreen) 0 else 1) { dialog, which ->
                val enabled = which == 0
                prefs.edit().putBoolean("selector_full_screen", enabled).apply()
                selectorModeValue?.text = if (enabled) "Full-screen • Enabled" else "Compact dropdown • Enabled"
                binding.settingsStatus.text = if (enabled) {
                    "Category and wallet selectors will open full-screen."
                } else {
                    "Category and wallet selectors will open in a compact dropdown."
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun createSecurityActionRow(icon: String, title: String, subtitle: String): Pair<LinearLayout, TextView> {
        val accent = when (title) {
            "Biometric Authentication" -> Color.parseColor("#0EA5E9")
            "Lock Interval" -> Color.parseColor("#8B5CF6")
            else -> Color.parseColor("#10B981")
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(9), dp(10), dp(9), dp(10))
            minimumHeight = dp(62)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#E8EDF4"))
            }
        }
        row.addView(TextView(this).apply {
            text = icon
            tag = "setting_row_icon"
            gravity = Gravity.CENTER
            textSize = 18f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(CategoryIconHelper.softTintFromAccent(accent))
                setStroke(dp(1), Color.argb(64, Color.red(accent), Color.green(accent), Color.blue(accent)))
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
                val walletNames = (savedWalletNames + transactions.flatMap { tx ->
                    listOf(tx.wallet) + WalletSplitHelper.parseExplicitSplits(tx.walletSplitsJson).map { it.wallet }
                }).filter { it.isNotBlank() }.distinctBy { it.trim().lowercase() }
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
        val options = if (securityManager.isPinEnabled()) arrayOf("Change PIN", "Turn PIN Lock OFF") else arrayOf("Set 4-digit PIN", "Cancel")
        MaterialAlertDialogBuilder(this).setTitle("PIN Lock").setItems(options) { dialog, which ->
            when (which) {
                0 -> promptSetNewPin()
                1 -> if (securityManager.isPinEnabled()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Disable PIN Lock?")
                        .setMessage("This will also disable biometric authentication.")
                        .setNegativeButton("Keep enabled", null)
                        .setPositiveButton("Turn off") { _, _ -> securityManager.disablePin(); refreshAllSettingsValues() }
                        .show()
                } else dialog.dismiss()
            }
        }.show()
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
            val options = arrayOf("Green/Red", "Blue/Orange", "Emerald/Crimson")
            val current = prefs.getString(KEY_INCOME_EXPENSE_COLORS, "Green/Red") ?: "Green/Red"
            val idx = options.indexOf(current).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Income/Expense colors settings")
                .setSingleChoiceItems(options, idx) { d, which ->
                    prefs.edit().putString(KEY_INCOME_EXPENSE_COLORS, options[which]).apply()
                    refreshAllSettingsValues()
                    binding.settingsStatus.text = "Income/Expense colours changed to ${options[which]}. They will be applied when you return to the ledger."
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

        binding.clearLocalData.setOnClickListener { showClearLocalDataScreen() }
    }

    private fun showUtilityPage(title: String, content: (LinearLayout) -> Unit) {
        val root = binding.root as? ViewGroup ?: return
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); isClickable = true }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(5), dp(16), dp(5)) }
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
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.WHITE); setStroke(dp(1), accent) }
            setOnClickListener { click() }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }
    private fun openAutoSyncSettingsScreen() {
        showUtilityPage("Auto Sync") { body ->
            val toggle = Switch(this).apply {
                text = "Enable Auto Sync"; textSize = 16f
                isChecked = RssCoreSyncManager.isAutoSyncEnabled(this@RssKitMenuActivity) || GoogleDriveSyncManager.isAutoSyncEnabled(this@RssKitMenuActivity)
            }
            body.addView(toggle, LinearLayout.LayoutParams(-1, dp(56)))
            val driveEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this).ifBlank { "Not connected" }
            val stat = android.os.StatFs(filesDir.absolutePath)
            val storage = android.text.format.Formatter.formatFileSize(this, stat.availableBytes) + " available / " + android.text.format.Formatter.formatFileSize(this, stat.totalBytes)
            body.addView(TextView(this).apply {
                text = "SIGNED-IN USER\n" + AuthAccountStore(this@RssKitMenuActivity).currentEmail().ifBlank { "Not signed in" } +
                    "\n\nGOOGLE DRIVE\n" + driveEmail + "\n\nLAST SYNC\n" + GoogleDriveSyncManager.getLastSyncSummary(this@RssKitMenuActivity) +
                    "\n\nDEVICE STORAGE\n" + storage
                textSize = 13f; setTextColor(getColor(R.color.rss_muted)); setPadding(dp(14), dp(14), dp(14), dp(14))
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.WHITE); setStroke(dp(1), Color.parseColor("#E9EDF3")) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
            toggle.setOnCheckedChangeListener { _, enabled ->
                RssCoreSyncManager.setAutoSyncEnabled(this, enabled); GoogleDriveSyncManager.setAutoSyncEnabled(this, enabled); refreshAllSettingsValues()
                if (enabled) lifecycleScope.launch { RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = true); if (!isFinishing && !isDestroyed) refreshAllSettingsValues() }
            }
            utilityAction(body, "SYNC INTERVAL  •  " + GoogleDriveSyncManager.getSyncIntervalLabel(this), "#8B5CF6") { showSyncIntervalSettingsScreen() }
            if (driveEmail == "Not connected") utilityAction(body, "LOGIN WITH GOOGLE DRIVE", "#4285F4") { googleDriveSignInLauncher.launch(GoogleDriveSyncManager.getSignInIntent(this)) }
            else {
                utilityAction(body, "BACKUP TO GOOGLE DRIVE", "#0D8BFF") { lifecycleScope.launch { val r = GoogleDriveSyncManager.uploadEncryptedBackupToDrive(this@RssKitMenuActivity); r.fold({ Snackbar.make(binding.root, "Google Drive backup completed.", Snackbar.LENGTH_LONG).show() }, { Snackbar.make(binding.root, it.localizedMessage ?: "Backup failed.", Snackbar.LENGTH_LONG).show() }) } }
                utilityAction(body, "RESTORE FROM GOOGLE DRIVE", "#10B981") { lifecycleScope.launch { val r = GoogleDriveSyncManager.downloadAndRestoreFromDrive(this@RssKitMenuActivity); r.fold({ refreshAllSettingsValues(); Snackbar.make(binding.root, "Google Drive restore completed.", Snackbar.LENGTH_LONG).show() }, { Snackbar.make(binding.root, it.localizedMessage ?: "Restore failed.", Snackbar.LENGTH_LONG).show() }) } }
            }
        }
    }
    private fun showSyncIntervalSettingsScreen() {
        showUtilityPage("Auto Sync Interval") { body ->
            GoogleDriveSyncManager.INTERVAL_OPTIONS.forEach { option ->
                val active = option.minutes == GoogleDriveSyncManager.getSyncIntervalMinutes(this)
                body.addView(TextView(this).apply {
                    text = (if (active) "✓  " else "    ") + option.label; textSize = 15f
                    setTextColor(if (active) Color.parseColor("#0D8BFF") else getColor(R.color.rss_text)); setPadding(dp(16), dp(16), dp(16), dp(16))
                    background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.WHITE); setStroke(dp(1), if (active) Color.parseColor("#0D8BFF") else Color.parseColor("#E9EDF3")) }
                    setOnClickListener { GoogleDriveSyncManager.setSyncIntervalMinutes(this@RssKitMenuActivity, option.minutes); refreshAllSettingsValues(); showSyncIntervalSettingsScreen() }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
    }
    private fun openImportSettingsScreen() {
        showUtilityPage("Import") { body ->
            body.addView(TextView(this).apply {
                text = "Bring your existing financial records into RSS Money Manager."
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(getColor(R.color.rss_text))
                setPadding(dp(2), dp(2), dp(2), dp(8))
            })
            body.addView(TextView(this).apply {
                text = "Choose a supported backup file. The app validates the file and shows its contents before restoring anything."
                textSize = 13f
                setTextColor(getColor(R.color.rss_muted))
                setPadding(dp(2), 0, dp(2), dp(16))
            })
            val formats = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.parseColor("#E8EDF4"))
                }
            }
            listOf(
                Triple("🔐", ".rmm — Encrypted RSS backup", "#8B5CF6"),
                Triple("🗄️", ".db — SQLite database backup", "#10B981"),
                Triple("📄", ".csv — CSV transaction file", "#2F80ED")
            ).forEach { (icon, label, hex) ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                }
                row.addView(TextView(this).apply {
                    text = icon
                    textSize = 22f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(CategoryIconHelper.softTintFromAccent(Color.parseColor(hex)))
                    }
                })
                row.addView(TextView(this).apply {
                    text = label
                    textSize = 14f
                    setTextColor(getColor(R.color.rss_text))
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                formats.addView(row)
            }
            body.addView(formats, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
            utilityAction(body, "📥  SELECT FILE TO IMPORT", "#2F80ED") {
                RssMoneyManagerApplication.externalDocumentPickerActive = true
                runCatching { importRmmLauncher.launch(arrayOf("*/*")) }
                    .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
            }
            utilityAction(body, "💾  BROWSE DEVICE / SD CARD BACKUPS", "#10B981") { openSdCardScreen() }
        }
    }

    private fun showClearLocalDataScreen() {
        showUtilityPage("Clear Local Data") { body ->
            val warning = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#FFF7F7"))
                    setStroke(dp(1), Color.parseColor("#FECACA"))
                }
            }
            warning.addView(TextView(this).apply {
                text = "⚠️  Clear all local financial data"
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor("#B91C1C"))
            })
            warning.addView(TextView(this).apply {
                text = "This removes transaction history, wallets, categories, budgets, goals, debts, recurring records, templates, Smart Memory and receipt photos from this device. Your sign-in, app lock, appearance settings and Google Drive connection are kept. Cloud data and existing backup files are not changed."
                textSize = 13f
                setTextColor(getColor(R.color.rss_text))
                setPadding(0, dp(10), 0, 0)
            })
            body.addView(warning, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
            utilityAction(body, "VERIFY PIN & CLEAR ALL LOCAL DATA", "#EF4444") {
                if (!securityManager.hasPin()) {
                    Snackbar.make(binding.root, "Set a PIN in Security → Lock App before clearing financial data.", Snackbar.LENGTH_LONG).show()
                    return@utilityAction
                }
                promptVerifyCurrentPin {
                    lifecycleScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { LocalDataManager.clearFinancialData(applicationContext) }
                        }
                        result.fold(
                            onSuccess = {
                                CategoryIconHelper.reloadFromPrefs(this@RssKitMenuActivity)
                                android.widget.Toast.makeText(this@RssKitMenuActivity, "All local financial data was cleared.", android.widget.Toast.LENGTH_LONG).show()
                                setResult(RESULT_OK)
                                finish()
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

        val items = arrayOf(
            if (pinOn) "PIN Lock: ON • Change 4-Digit PIN" else "PIN Lock: OFF • Set 4-Digit PIN",
            if (bioOn) "Biometric Unlock: ON (Tap to turn Off)" else "Biometric Unlock: OFF (Tap to turn On)",
            "Lock Interval: $intervalLabel",
            if (pinOn) "Turn PIN Lock OFF" else "Cancel"
        )

        MaterialAlertDialogBuilder(this)
            .setTitle("Password, PIN & Biometric Security")
            .setItems(items) { dialog, which ->
                when (which) {
                    0 -> promptSetNewPin()
                    1 -> {
                        if (!securityManager.isPinEnabled()) {
                            Snackbar.make(binding.root, "Set a 4-digit PIN first to enable Biometric unlock.", Snackbar.LENGTH_LONG).show()
                            promptSetNewPin(enableBiometricAfter = false)
                        } else {
                            val next = !securityManager.isBiometricEnabled()
                            if (next && !securityManager.isBiometricAvailableOnDevice()) {
                                Snackbar.make(binding.root, "No enrolled fingerprint or biometric credential is available on this device.", Snackbar.LENGTH_LONG).show()
                                return@setItems
                            }
                            securityManager.setBiometricEnabled(next)
                            refreshAllSettingsValues()
                            Snackbar.make(
                                binding.root,
                                if (next) "Biometric Fingerprint unlock enabled" else "Biometric unlock disabled",
                                Snackbar.LENGTH_SHORT
                            ).show()
                        }
                    }
                    2 -> showLockIntervalPickerDialog()
                    3 -> {
                        if (pinOn) {
                            securityManager.disablePin()
                            refreshAllSettingsValues()
                            Snackbar.make(binding.root, "PIN & Biometric lock disabled", Snackbar.LENGTH_SHORT).show()
                        } else {
                            dialog.dismiss()
                        }
                    }
                }
            }
            .show()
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
                RssMoneyManagerApplication.sessionUnlocked = false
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
                    RssMoneyManagerApplication.sessionUnlocked = false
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
            onPickExternalBackupFile = { RssMoneyManagerApplication.externalDocumentPickerActive = true; runCatching { importRmmLauncher.launch(arrayOf("*/*")) }.onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false } },
            onExportRmmExternal = {
                if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Sign In Required")
                        .setMessage("Sign in to your account before exporting an encrypted .rmm file.")
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    RssMoneyManagerApplication.externalDocumentPickerActive = true; runCatching { exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName()) }.onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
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
                    2 -> { RssMoneyManagerApplication.externalDocumentPickerActive = true; runCatching { importRmmLauncher.launch(arrayOf("*/*")) }.onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false } }
                    3 -> {
                        if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) {
                            MaterialAlertDialogBuilder(this)
                                .setTitle("Sign In Required")
                                .setMessage("Sign in to your account before creating an encrypted .rmm export.")
                                .setPositiveButton("OK", null)
                                .show()
                        } else {
                            RssMoneyManagerApplication.externalDocumentPickerActive = true; runCatching { exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName()) }.onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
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
