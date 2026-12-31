package com.riyaz.rssmoneymanager

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.GravityCompat
import androidx.core.widget.ImageViewCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private var _binding: ActivityMainBinding? = null
    private val binding get() = checkNotNull(_binding)

    private var balanceMinor = 0L
    private var incomeMinor = 0L
    private var expenseMinor = 0L
    private val recentTransactions = mutableListOf<UiTransaction>()
    private val categories = mutableListOf<String>()
    private val defaultCategories = listOf(
        "Dining", "Beverages", "Transport", "House Expenses",
        "Bills", "Shopping", "Groceries", "Health",
        "Sports", "Digital", "Salary", "Other"
    )
    private val wallets = mutableListOf<Wallet>()
    private val budgets = mutableListOf<BudgetRecord>()
    private val savingsGoals = mutableListOf<SavingsGoalRecord>()
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }

    private var isSessionUnlocked = false
    private var hideAmounts = false
    private var currentTab = 0
    private var isCalendarMode = false
    private var calendarYear = Calendar.getInstance().get(Calendar.YEAR)
    private var calendarMonth = Calendar.getInstance().get(Calendar.MONTH)
    private var selectedCalendarDayOfMonth: Int? = null

    private var currentSearchQuery = ""
    private var historySortDescending = true
    private var periodFilterState = PeriodFilterState(PeriodMode.ALL)
    private val selectedPeriod: String get() = periodFilterState.displayTitle()
    private var reportTrendType = "Expense"
    private var reportRankingType = "Expense"
    private var reportRankingByWallet = false
    private var walletViewMode = "grid" // "grid" (default) | "list" | "icon"
    private var walletDensityMode = "full" // "full" | "compact"
    private lateinit var walletsDensityToggle: TextView
    private var photoUriHolder: Uri? = null
    private var isUpdatingAppearanceUi = false
    private var lastAdapterFormattingKey: String? = null
    private var hasCompletedInitialResume = false
    private var renderTransactionsGeneration = 0L
    private var savedDeepScrollPos: Int = -1
    private var savedDeepScrollOffset: Int = 0
    private var savedOuterScrollY: Int = 0
    private var hasSavedScrollCheckpoint: Boolean = false
    private var skipNextResumeReload: Boolean = false
    private var pendingScrollToNewestOnAdd: Boolean = false

    private val transactionRepository: TransactionRepository by lazy {
        TransactionRepository(AppDatabase.getInstance(applicationContext).transactionDao())
    }
    private var dbTransactions: List<Transaction> = emptyList()
    private lateinit var transactionAdapter: TransactionAdapter
    private lateinit var transactionDateHeaderDecoration: TransactionDateHeaderDecoration
    internal lateinit var swipeToDeleteCallback: TransactionSwipeCallback
    private lateinit var transactionItemTouchHelper: ItemTouchHelper

    private lateinit var trendChartView: TrendLineChartView
    private lateinit var pieChartView: CategoryPieChartView
    private var chartsInitialized = false
    private lateinit var appUpdateController: AppUpdateController
    private val activeOverlays = mutableListOf<View>()

    private val exportRmmLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(BackupRestoreManager.RMM_MIME_TYPE)
    ) { uri: Uri? ->
        RssMoneyManagerApplication.externalDocumentPickerActive = false
        if (uri != null) {
            lifecycleScope.launch {
                val ownerEmail = BackupRestoreManager.resolveCurrentUserEmail(this@MainActivity)
                val res = withContext(Dispatchers.IO) {
                    BackupRestoreManager.writeEncryptedRmmToUri(this@MainActivity, uri)
                }
                val msg = if (res.isSuccess) {
                    if (ownerEmail.isNotBlank()) "Encrypted .rmm backup saved for $ownerEmail!" else "Encrypted .rmm backup saved!"
                } else {
                    "Could not write .rmm backup file."
                }
                Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private var pendingReportPayload: ReportExportManager.ExportPayload? = null

    private val saveReportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        RssMoneyManagerApplication.externalDocumentPickerActive = false
        if (uri != null) writePendingReport(uri) else pendingReportPayload = null
    }

    // Collect the three legacy CSV exports through separate ordinary file-picker
    // launches. This does not depend on Android's unsupported/inconsistent multi-select UI.
    private val pendingCsvRecoveryUris = mutableListOf<Uri>()
    private val importBackupFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        RssMoneyManagerApplication.externalDocumentPickerActive = false
        if (uris.isEmpty()) return@registerForActivityResult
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
            onPickNext = { launchImportBackupFilePicker() },
            onRestored = {
                pendingCsvRecoveryUris.clear()
                refreshAfterRestore()
            }
        )
    }

    private val importBackupFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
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
            onRestored = { refreshAfterRestore() }
        )
    }

    private fun launchImportBackupFilePicker() {
        RssMoneyManagerApplication.externalDocumentPickerActive = true
        runCatching { importBackupFileLauncher.launch(arrayOf("*/*")) }
            .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
    }

    private fun launchImportBackupFolderPicker() {
        RssMoneyManagerApplication.externalDocumentPickerActive = true
        runCatching { importBackupFolderLauncher.launch(null) }
            .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
    }

    private val driveSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        val account = runCatching { task.result }.getOrElse { error ->
            GoogleDriveSyncManager.clearConnectedAccount(this)
            val statusCode = (error as? com.google.android.gms.common.api.ApiException)?.statusCode
            val detail = error.localizedMessage ?: error.javaClass.simpleName
            val message = if (statusCode != null) "Google Drive sign-in failed (code $statusCode): $detail" else "Google Drive sign-in failed: $detail"
            Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        GoogleDriveSyncManager.recordConnectedAccount(this, account)
        Snackbar.make(binding.root, "Connected Google Drive: ${account.email}", Snackbar.LENGTH_LONG).show()
    }

    private var hasLoadedInitialRoomSnapshot = false

    private val roomSortComparator = Comparator<Transaction> { left, right ->
        val dateCmp = right.date.compareTo(left.date)
        if (dateCmp != 0) return@Comparator dateCmp
        val leftFee = if (WalletSplitHelper.isLinkedTransferFeeMemo(left.memo)) 1 else 0
        val rightFee = if (WalletSplitHelper.isLinkedTransferFeeMemo(right.memo)) 1 else 0
        val feeCmp = leftFee.compareTo(rightFee)
        if (feeCmp != 0) return@Comparator feeCmp
        right.id.compareTo(left.id)
    }

    private val addTransactionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) {
            return@registerForActivityResult
        }
        skipNextResumeReload = true
        CategoryIconHelper.reloadFromPrefs(this)
        PayableManager.getInstance(this).reloadFromPrefs()
        loadPersistedState(forceReloadTransactionsFromPrefs = false)
        val patch = AddTransactionActivity.consumePendingSavedPatch()
        if (patch != null && applySavedTransactionPatchImmediately(patch)) {
            return@registerForActivityResult
        }
        pendingScrollToNewestOnAdd = true
        reloadTransactionsFromRoomImmediately()
    }

    private val categoryManagerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        CategoryIconHelper.reloadFromPrefs(this)
        loadPersistedState(forceReloadTransactionsFromPrefs = false)
        refreshAllScreens()
        transactionAdapter.refreshFormatting()
    }

    private val addWalletLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        PayableManager.getInstance(this).reloadFromPrefs()
        loadPersistedState(forceReloadTransactionsFromPrefs = false)
        reloadTransactionsFromRoomImmediately()
        refreshAllScreens()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val security = SecurityManager.getInstance(this)
        val restoredUnlocked = savedInstanceState?.getBoolean(KEY_SESSION_UNLOCKED, false) == true &&
            !security.wasMinimizedLocked()
        if (restoredUnlocked && security.isPinEnabled()) {
            security.markSessionUnlocked()
        }
        isSessionUnlocked = restoredUnlocked || security.hasUnlockedSession()
        _binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        observeRssCoreSyncEvents()

        setupTransactionsRecyclerView()
        setupBottomNavigation()
        setupSlideDrawer()
        setupHomeControls()
        setupHomeStickyHeader()
        setupReportsControls()
        setupAccountsControls()
        setupMineControls()
        setupBackNavigation()

        loadPersistedState()
        if (prefs.contains("balanceMinor")) {
            renderDashboard()
        }
        lastAdapterFormattingKey = currentAdapterFormattingKey()
        observeTransactionsFromDatabase()
        applyActiveColorTheme()

        val openScreen = intent.getStringExtra("open_screen")
        if (openScreen == "calendar") {
            isCalendarMode = true
        } else if (prefs.getString("cfg_startup_screen", "Transaction") == "Calendar" && savedInstanceState == null) {
            isCalendarMode = true
        }
        updateHomeViewModeUi()

        val isSecondaryFeature = openScreen in setOf("budgets", "backup", "categories", "goals", "debts", "recurring")
        val initialTab = when {
            isSecondaryFeature -> 0
            openScreen == "reports" -> 1
            openScreen == "accounts" -> 2
            openScreen == "more" -> 3
            else -> savedInstanceState?.getInt(KEY_CURRENT_TAB, -1)?.takeIf { it in 0..3 } ?: 0
        }
        selectTab(initialTab)
        handleSecondaryOpenScreenAction(openScreen)

        // Defer non-essential startup work, update listener, network, and WorkManager checks off launch frames
        binding.root.postDelayed({
            if (!isFinishing && !isDestroyed) {
                if (!::appUpdateController.isInitialized) {
                    appUpdateController = AppUpdateController(this)
                    appUpdateController.startListening(
                        downloadProgressCallback = { downloading, percent ->
                            binding.homeDownloadProgressContainer.visibility =
                                if (downloading) View.VISIBLE else View.GONE
                            binding.homeDownloadProgress.setProgressCompat(percent.coerceIn(0, 100), true)
                            binding.homeDownloadProgressText.text = percent.coerceIn(0, 100).toString()
                        }
                    )
                }
                RssDynamicPricing.refresh(this)
                appUpdateController.checkForUpdates(this, manualCheck = false)
                RssCoreSyncManager.scheduleOrCancelPeriodicAutoSync(this)
                GoogleDriveSyncManager.scheduleOrCancelAutoSync(this)
                refreshOnlineExchangeRates()
            }
        }, 1500L)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val openScreen = intent.getStringExtra("open_screen")
        when (openScreen) {
            "transactions" -> {
                isCalendarMode = false
                selectedCalendarDayOfMonth = null
                updateHomeViewModeUi()
                selectTab(0)
            }
            "calendar" -> {
                isCalendarMode = true
                updateHomeViewModeUi()
                selectTab(0)
                renderMonthlyCalendar()
            }
            "reports" -> selectTab(1)
            "accounts" -> selectTab(2)
            "more" -> selectTab(3)
            else -> {
                if (openScreen in setOf("budgets", "backup", "categories", "goals", "debts", "recurring")) {
                    selectTab(0)
                }
                handleSecondaryOpenScreenAction(openScreen)
            }
        }
        if (intent.getBooleanExtra("open_forgot_pin_recovery", false)) {
            binding.root.post { startForgotPinRecovery() }
        }
    }

    private fun handleSecondaryOpenScreenAction(openScreen: String?) {
        when (openScreen) {
            "budgets" -> binding.root.post { showBudgetManager() }
            "backup" -> binding.root.post { showBackupRestoreDialog() }
            "categories" -> binding.root.post { showCategoryManager() }
            "goals" -> binding.root.post { showSavingsGoalManager() }
            "debts" -> binding.root.post { showDebtTracker() }
            "recurring" -> binding.root.post { showRecurringManager() }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.root.findViewWithTag<View>("pin_lock_overlay_root") != null) {
                    moveTaskToBack(true)
                    return
                }
                if (activeOverlays.isNotEmpty()) {
                    val topOverlay = activeOverlays.removeAt(activeOverlays.lastIndex)
                    (topOverlay.parent as? ViewGroup)?.removeView(topOverlay)
                    return
                }
                if (binding.mainDrawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
                    return
                }
                if (currentTab != 0) {
                    selectTab(0)
                    return
                }
                if (isCalendarMode) {
                    isCalendarMode = false
                    selectedCalendarDayOfMonth = null
                    updateHomeViewModeUi()
                    updateBottomNavAccent(ThemeManager.getColorTheme(this@MainActivity))
                    renderTransactions()
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_CURRENT_TAB, currentTab)
        // A theme switch recreates this Activity; it is not a real app-background event.
        // Preserve the authenticated in-memory session so the PIN overlay is not shown again.
        outState.putBoolean(KEY_SESSION_UNLOCKED, isSessionUnlocked)
    }

    private fun currentAdapterFormattingKey(): String {
        val code = CurrencyManager.getSelectedCurrency(this).code
        val colors = prefs.getString("cfg_income_expense_colors", "Green/Red") ?: "Green/Red"
        val format = prefs.getString(RssKitMenuActivity.KEY_CURRENCY_FORMAT, "") ?: ""
        val walletsRaw = prefs.getString("wallets", "") ?: ""
        return "$code|$colors|$format|${walletsRaw.hashCode()}"
    }

    override fun onStart() {
        super.onStart()
        checkPinProtection()
    }

    override fun onResume() {
        super.onResume()
        // Keep Android screenshots and screen recording enabled, including on the PIN lock screen.
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        checkPinProtection()
        if (::appUpdateController.isInitialized) appUpdateController.onResume(this)
        if (!hasCompletedInitialResume) {
            hasCompletedInitialResume = true
            startForegroundAutoSyncLoop()
            return
        }
        if (skipNextResumeReload) {
            skipNextResumeReload = false
            startForegroundAutoSyncLoop()
            return
        }
        CategoryIconHelper.reloadFromPrefs(this)
        AccountBookManager.ensureDefaultAccount(this)
        loadPersistedState(forceReloadTransactionsFromPrefs = false)
        applyActiveColorTheme()
        refreshAllScreens()
        val formattingKey = currentAdapterFormattingKey()
        if (formattingKey != lastAdapterFormattingKey) {
            lastAdapterFormattingKey = formattingKey
            transactionAdapter.refreshFormatting()
        }
        reloadTransactionsFromRoomImmediately()
        processOverdueRecurringSchedulesAsync()
        startForegroundAutoSyncLoop()
    }

    private var foregroundAutoSyncJob: kotlinx.coroutines.Job? = null
    private var recurringCheckInProgress = false

    private fun processOverdueRecurringSchedulesAsync() {
        if (recurringCheckInProgress || isFinishing || isDestroyed) return
        recurringCheckInProgress = true
        lifecycleScope.launch {
            try {
                val result = WalletIntegrationHelper.processOverdueRecurringSchedules(
                    context = applicationContext,
                    dao = AppDatabase.getInstance(applicationContext).transactionDao(),
                    recManager = RecurringTransactionManager.getInstance(applicationContext)
                )
                if (result.createdCount > 0 && !isFinishing && !isDestroyed) {
                    reloadTransactionsFromRoomImmediately()
                    WidgetDataHelper.refreshAllWidgetsAsync(this@MainActivity)
                }
            } catch (_: Exception) {
                // Keep app startup resilient if recurring catch-up encounters an I/O issue.
            } finally {
                recurringCheckInProgress = false
            }
        }
    }

    private fun observeRssCoreSyncEvents() {
        lifecycleScope.launch {
            RssCoreSyncManager.syncEvents.collect { result ->
                if (!isFinishing && !isDestroyed && result.ok && result.dataChangedLocally) {
                    applySyncedDataToUi(result.message)
                }
            }
        }
    }

    private fun applySyncedDataToUi(statusMessage: String) {
        CategoryIconHelper.reloadFromPrefs(this)
        runCatching { DebtManager.getInstance(this).reloadFromPrefs() }
        runCatching { RecurringTransactionManager.getInstance(this).reloadFromPrefs() }
        runCatching { SmartMemoryManager.getInstance(this).reloadFromPrefs() }
        loadPersistedState(forceReloadTransactionsFromPrefs = true)
        reloadTransactionsFromRoomImmediately()
        refreshAllScreens()
        updateSlideDrawerHeaderAndFooter()
        // Show the automatic cloud-sync notice only once per installation.
        // Background sync continues normally; repeated successful syncs stay silent.
        if (!prefs.getBoolean(KEY_HAS_SHOWN_FIRST_SYNC_NOTICE, false)) {
            prefs.edit().putBoolean(KEY_HAS_SHOWN_FIRST_SYNC_NOTICE, true).apply()
            Snackbar.make(binding.root, "☁️ $statusMessage", Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun startForegroundAutoSyncLoop() {
        foregroundAutoSyncJob?.cancel()
        if (!RssCoreSyncManager.isAutoSyncEnabled(this)) return
        if (BackupRestoreManager.resolveCurrentUserEmail(this).isBlank()) return
        if (RssCoreSyncManager.baseUrlOverrideForTests == null &&
            android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        ) return

        foregroundAutoSyncJob = lifecycleScope.launch {
            if (RssCoreSyncManager.shouldTriggerResumeSync(this@MainActivity)) {
                RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = true)
            }
            while (true) {
                kotlinx.coroutines.delay(RssCoreSyncManager.getForegroundPollIntervalMs(this@MainActivity))
                if (!RssCoreSyncManager.isAutoSyncEnabled(this@MainActivity)) break
                RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = true)
            }
        }
    }

    override fun onPause() {
        foregroundAutoSyncJob?.cancel()
        foregroundAutoSyncJob = null
        super.onPause()
    }

    private fun openAccountManagerSheet() {
        AccountBooksUiHelper.showAccountManagerSheet(this) {
            CategoryIconHelper.reloadFromPrefs(this)
            loadPersistedState(forceReloadTransactionsFromPrefs = true)
            reloadTransactionsFromRoomImmediately()
            refreshAllScreens()
            updateSlideDrawerHeaderAndFooter()
        }
    }

    private fun openSlideMenuDrawer() {
        updateSlideDrawerHeaderAndFooter()
        binding.homeBrandLogo.animate().cancel()
        binding.homeBrandLogo.animate()
            .alpha(0f)
            .scaleX(0.82f)
            .scaleY(0.82f)
            .setDuration(180L)
            .start()
        binding.mainDrawerLayout.openDrawer(GravityCompat.START)
    }

    private fun setupSlideDrawer() {
        binding.mainDrawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
        binding.mainDrawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                val visibleFactor = (1f - slideOffset).coerceIn(0f, 1f)
                binding.homeBrandLogo.animate().cancel()
                binding.homeBrandLogo.alpha = visibleFactor
                val scale = 0.82f + (0.18f * visibleFactor)
                binding.homeBrandLogo.scaleX = scale
                binding.homeBrandLogo.scaleY = scale
            }

            override fun onDrawerOpened(drawerView: View) {
                binding.homeBrandLogo.animate().cancel()
                binding.homeBrandLogo.animate()
                    .alpha(0f)
                    .scaleX(0.82f)
                    .scaleY(0.82f)
                    .setDuration(140L)
                    .start()
            }

            override fun onDrawerClosed(drawerView: View) {
                binding.homeBrandLogo.animate().cancel()
                binding.homeBrandLogo.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .start()
            }
        })

        binding.slideMenuButton.setOnClickListener { openSlideMenuDrawer() }
        binding.reportsSlideMenuButton.setOnClickListener { openSlideMenuDrawer() }
        binding.accountsSlideMenuButton.setOnClickListener { openSlideMenuDrawer() }
        binding.mineSlideMenuButton.setOnClickListener { openSlideMenuDrawer() }
        binding.slideCloseButton.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
        }
        binding.slideEditProfileButton.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            openAccountManagerSheet()
        }
        binding.slideNavTransactions.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            isCalendarMode = false
            selectedCalendarDayOfMonth = null
            updateHomeViewModeUi()
            selectTab(0)
        }
        binding.slideNavCalendar.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            isCalendarMode = true
            updateHomeViewModeUi()
            selectTab(0)
            renderMonthlyCalendar()
        }
        binding.slideNavCategories.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            showCategoryManager()
        }
        binding.slideNavWallets.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            selectTab(2)
        }
        binding.slideNavBudgets.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            showBudgetManager()
        }
        binding.slideNavReports.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            selectTab(1)
        }
        binding.slideNavBackup.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            showBackupRestoreDialog()
        }
        binding.slideNavSettings.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, RssKitMenuActivity::class.java))
        }
        binding.slideNavLogout.setOnClickListener {
            binding.mainDrawerLayout.closeDrawer(GravityCompat.START)
            confirmSignOut()
        }
        updateSlideDrawerHeaderAndFooter()
    }

    private fun updateSlideDrawerHeaderAndFooter() {
        val authStore = AuthAccountStore(this)
        val displayName = authStore.currentDisplayName().ifBlank { "RSS Money Manager" }
        val email = authStore.currentEmail().ifBlank { "support@rssapps.net" }

        val activeBook = AccountBookManager.getActiveAccount(this)
        val totalAccounts = AccountBookManager.getAllAccounts(this).size
        binding.slideUserName.text = displayName
        binding.slideUserEmail.text = "$email • ${activeBook.icon} ${activeBook.name}"
        binding.homeAccountSwitcherLabel.text = "${activeBook.icon} ${activeBook.name}"
        binding.homeAccountHeaderName.text = if (totalAccounts > 1) {
            "${activeBook.icon} ${activeBook.name} ($totalAccounts) ▾"
        } else {
            "${activeBook.icon} ${activeBook.name} ▾"
        }

        binding.slideBadgeTransactions.text = recentTransactions.size.toString()
        binding.slideBadgeCategories.text = categoryNames().size.toString()
        binding.slideBadgeWallets.text = wallets.size.toString()

        binding.slideFooterBrand.text = "Razeen Smart Solution"
        binding.slideFooterVersion.text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
    }

    /**
     * Restores the transaction-list position captured before the deep fast-scroll
     * gesture, then restores the outer home scroll offset. Both operations are
     * posted so the nested ScrollView and RecyclerView have completed layout.
     */
    private fun restoreDeepScrollCheckpoint() {
        if (!hasSavedScrollCheckpoint) return

        val position = savedDeepScrollPos
        val offset = savedDeepScrollOffset
        val outerY = savedOuterScrollY
        hasSavedScrollCheckpoint = false

        binding.transactionsRecyclerView.post {
            val manager = binding.transactionsRecyclerView.layoutManager as? LinearLayoutManager
            if (position >= 0 && manager != null) {
                manager.scrollToPositionWithOffset(position, offset)
            }
            binding.homeScreen.post {
                binding.homeScreen.scrollTo(0, outerY.coerceAtLeast(0))
            }
        }
    }

    private fun setupTransactionsRecyclerView() {
        transactionAdapter = TransactionAdapter(
            formatAmount = ::formatMinor,
            isAmountHidden = { false },
            onTransactionClick = { transaction ->
                // A normal tap opens the compact details sheet with available actions.
                showTransactionActionSheet(transaction, showActions = true)
            },
            onTransactionLongClick = { transaction ->
                showTransactionActionSheet(transaction, showActions = true)
            }
        )
        transactionDateHeaderDecoration = TransactionDateHeaderDecoration(transactionAdapter, ::formatMinor)
        binding.transactionsRecyclerView.apply {
            // Keep complete transaction cards drawable at the viewport edges. The list is
            // hosted inside StickyBalanceScrollView, so neither parent nor RecyclerView
            // should clip a row while the outer header and inner history hand off scrolling.
            clipChildren = false
            clipToPadding = false
            setPadding(paddingLeft, paddingTop, paddingRight, dp(12))
            availableViewportHeightProvider = {
                val scrollH = binding.homeScreen.height
                val stageW = binding.homeBalanceCardStage.width.takeIf { it > 0 }
                    ?: (binding.homeScreen.width.takeIf { it > 0 }?.minus(dp(20))
                        ?: (resources.displayMetrics.widthPixels - dp(20)))
                val stickyCardH = binding.homeStickyCompactCard.height.takeIf { it > 0 }
                    ?: run {
                        if (stageW > 0) {
                            binding.homeStickyCompactCard.measure(
                                View.MeasureSpec.makeMeasureSpec(stageW, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                            )
                            binding.homeStickyCompactCard.measuredHeight.takeIf { it > 0 }
                        } else null
                    }
                    ?: binding.homeHeroBalanceCard.height
                val topHeaderH = binding.homeTopHeader.height.takeIf { it > 0 }
                    ?: binding.homeTopHeader.measuredHeight.takeIf { it > 0 }
                    ?: dp(46)
                val stickyGroupTopMargin =
                    (binding.homeStickyBalanceGroup.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: dp(6)
                val headerPadBottom = binding.homeUnifiedStickyHeader.paddingBottom
                val scrollPadBottom = (binding.homeScreen.getChildAt(0) as? View)?.paddingBottom ?: dp(8)
                val stickyHeaderH = if (stickyCardH > 0) {
                    topHeaderH + stickyGroupTopMargin + stickyCardH + headerPadBottom
                } else {
                    binding.homeUnifiedStickyHeader.height
                }
                if (scrollH > 0 && stickyHeaderH > 0) {
                    (scrollH - stickyHeaderH - scrollPadBottom).coerceAtLeast(dp(300))
                } else {
                    0
                }
            }
            layoutManager = LinearLayoutManager(this@MainActivity).apply {
                isItemPrefetchEnabled = true
                initialPrefetchItemCount = 12
            }
            addItemDecoration(transactionDateHeaderDecoration)
            adapter = transactionAdapter
            itemAnimator = androidx.recyclerview.widget.DefaultItemAnimator().apply {
                addDuration = 160L
                removeDuration = 150L
                moveDuration = 160L
                changeDuration = 120L
                supportsChangeAnimations = false
            }
            onDeepFastScrollToTop = { savedPos, savedOffsetPx ->
                savedDeepScrollPos = savedPos
                savedDeepScrollOffset = savedOffsetPx
                savedOuterScrollY = binding.homeScreen.scrollY
                hasSavedScrollCheckpoint = true
                scrollToPosition(0)
                binding.homeScreen.smoothScrollTo(0, 0)
            }
            onPullDownAtTop = {
                restoreDeepScrollCheckpoint()
            }
            // MUST be false inside ScrollView with wrap_content height so new items immediately re-measure & appear
            setHasFixedSize(false)
            setItemViewCacheSize(32)
            recycledViewPool.setMaxRecycledViews(0, 32)
            (layoutManager as? LinearLayoutManager)?.apply {
                isItemPrefetchEnabled = true
                initialPrefetchItemCount = 12
            }
        }
        swipeToDeleteCallback = TransactionSwipeCallback(
            context = this,
            onSwipeLeftToEdit = { position ->
                val swiped = transactionAdapter.getTransactionAt(position)
                if (swiped == null) {
                    transactionAdapter.notifyItemChanged(position)
                } else {
                    confirmSwipeEditTransaction(swiped, position)
                }
            },
            onSwipeRightToDelete = { position ->
                val swiped = transactionAdapter.getTransactionAt(position)
                if (swiped == null) {
                    transactionAdapter.notifyItemChanged(position)
                } else {
                    confirmSwipeDeleteTransaction(swiped, position)
                }
            }
        )
        transactionItemTouchHelper = ItemTouchHelper(swipeToDeleteCallback)
        transactionItemTouchHelper.attachToRecyclerView(binding.transactionsRecyclerView)
    }

    private fun saveDeepScrollCheckpoint() {
        val rv = binding.transactionsRecyclerView
        val lm = rv.layoutManager as? LinearLayoutManager
        val firstPos = lm?.findFirstVisibleItemPosition() ?: 0
        val firstChild = lm?.findViewByPosition(firstPos)
        val topOffset = firstChild?.top ?: 0
        savedDeepScrollPos = firstPos
        savedDeepScrollOffset = topOffset
        savedOuterScrollY = binding.homeScreen.scrollY
        hasSavedScrollCheckpoint = true
    }

    private fun showTransactionActionSheet(transaction: Transaction, showActions: Boolean = true) {
        val rootGroup = binding.root as? ViewGroup ?: return
        lateinit var overlayHandle: IconColorPickerHelper.FullScreenOverlayHandle
        val rightIcons = if (showActions && transaction.id > 0L) {
            listOf(
                Triple(R.drawable.ic_action_edit, "Edit") {
                    overlayHandle.dismiss()
                    confirmEditTransaction(transaction)
                },
                Triple(R.drawable.ic_action_delete, "Delete") {
                    overlayHandle.dismiss()
                    confirmDeleteTransactionDirect(transaction)
                }
            )
        } else {
            emptyList()
        }
        overlayHandle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = rootGroup,
            activeOverlays = activeOverlays,
            title = "Transaction",
            screenTag = "transaction_detail_fullscreen",
            rightIconActions = rightIcons,
            elevationDp = 38f
        )
        overlayHandle.content.setPadding(0, 0, 0, dp(28))
        val closeOverlay: () -> Unit = { overlayHandle.dismiss() }

        val label = transaction.description.ifBlank { transaction.category.ifBlank { transaction.type } }
        val amountLabel = formatTransactionAmountInLkr(transaction)
        val badgeKey = if (transaction.type == "Transfer") "Transfer" else transaction.category
        val badge = CategoryIconHelper.badgeForCategory(badgeKey, this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.rss_surface))
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        // Divider under toolbar matching the clean full-screen detail layout
        overlayHandle.content.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.rss_card_border))
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
        })

        // Transaction Summary Header
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) }
        }
        headerRow.addView(TextView(this).apply {
            text = badge.emoji
            textSize = 22f
            gravity = Gravity.CENTER
            background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(14) }
        })
        val headerMeta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        headerMeta.addView(TextView(this).apply {
            text = label
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
        })
        val dateStr = SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault()).format(Date(transaction.date))
        val catLabel = CategoryIconHelper.formatCategoryWithParent(this, transaction.category)
        val walletLabel = WalletSplitHelper.detailedWalletSummary(this, transaction.walletSplitsJson, transaction.wallet, maskAmounts = false)
        headerMeta.addView(TextView(this).apply {
            text = "$catLabel • $walletLabel"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            setPadding(0, dp(2), 0, 0)
        })
        headerRow.addView(headerMeta)
        headerRow.addView(TextView(this).apply {
            val sign = WalletIntegrationHelper.displaySign(transaction.type)
            text = "$sign$amountLabel"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            val colorRes = when (WalletIntegrationHelper.walletMovementSign(transaction.type)) {
                1L -> R.color.rss_income
                -1L -> R.color.rss_expense
                else -> R.color.rss_blue
            }
            setTextColor(ContextCompat.getColor(this@MainActivity, colorRes))
        })
        container.addView(headerRow)

        // Mini transaction screen: each field is presented like a compact form row,
        // rather than a single text dump. This keeps the complete record readable.
        val detailCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        }
        fun addDetailField(title: String, value: String) {
            if (value.isBlank()) return
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11), 0, dp(11))
            }
            row.addView(TextView(this).apply {
                text = title
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                layoutParams = LinearLayout.LayoutParams(dp(112), -2)
            })
            row.addView(TextView(this).apply {
                text = value
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            detailCard.addView(row)
            detailCard.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(1))
                setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.rss_card_border))
            })
        }
        addDetailField("Transaction", transaction.type)
        addDetailField("Category", catLabel)
        addDetailField("Wallet", walletLabel)
        addDetailField("Date & time", dateStr)
        addDetailField("Quantity", if (transaction.count > 1L) transaction.count.toString() else "")
        addDetailField("Unit amount", if (transaction.count > 1L) formatTransactionAmountInLkr(transaction, transaction.unitMinor) else "")
        addDetailField("Recurring", if (transaction.recurring) "Yes" else "")
        addDetailField("Note", WalletSplitHelper.displayableMemo(transaction.memo))
        if (transaction.itemsJson.isNotBlank() && transaction.itemsJson != "[]") {
            val itemLines = runCatching {
                val items = JSONArray(transaction.itemsJson)
                (0 until items.length()).mapNotNull { index ->
                    items.optJSONObject(index)?.let { item ->
                        val name = item.optString("name").trim()
                        val qty = item.optLong("quantity", 1L)
                        name.takeIf { it.isNotBlank() }?.let { "$it  ×  $qty" }
                    }
                }.joinToString("\n")
            }.getOrDefault("")
            addDetailField("Items", itemLines)
        }
        val isPayableExpense = transaction.id >= 0L &&
            transaction.type.equals("Expense", ignoreCase = true) &&
            WalletPolicy.isPayableWallet(this, transaction.wallet)
        val payableState = if (isPayableExpense) {
            PayableManager.getInstance(this).also { it.reloadFromPrefs() }.stateForTransaction(transaction)
        } else null
        if (payableState != null) {
            val txCur = CurrencyManager.findByCode(transaction.currencyCode)
            fun fmtPay(minor: Long): String =
                if (txCur != null) CurrencyManager.formatMinorWithCurrency(this, minor, txCur)
                else formatMinor(minor)
            val histFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
            addDetailField("Pay Later", payableState.status.label)
            addDetailField("Paid Amount", fmtPay(payableState.paidMinor))
            addDetailField("Outstanding", fmtPay(payableState.outstandingMinor))
            if (payableState.payments.isNotEmpty()) {
                val historyLines = payableState.payments.joinToString("\n") { p ->
                    val allocs = p.allocations.joinToString(" + ") { "${it.wallet}: ${fmtPay(it.amountMinor)}" }
                    "${histFmt.format(Date(p.paymentDateMillis))} • ${fmtPay(p.totalPaidMinor)} ($allocs)"
                }
                addDetailField("Payments", historyLines)
            }
        }
        container.addView(detailCard)

        val receiptFile = transaction.photoPath.takeIf { it.isNotBlank() }?.let(::File)
        if (receiptFile != null && receiptFile.isFile) {
            container.addView(TextView(this).apply {
                text = "🧾  View receipt photo"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_blue))
                setPadding(dp(12), dp(12), dp(12), dp(12))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    lateinit var receiptOverlay: IconColorPickerHelper.FullScreenOverlayHandle
                    val image = ImageView(this@MainActivity).apply {
                        adjustViewBounds = true
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(receiptFile.absolutePath, bounds)
                        var sample = 1
                        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        setImageBitmap(BitmapFactory.decodeFile(receiptFile.absolutePath, options))
                        layoutParams = LinearLayout.LayoutParams(-1, -2)
                    }
                    receiptOverlay = IconColorPickerHelper.openFullScreenOverlay(
                        context = this@MainActivity,
                        root = rootGroup,
                        activeOverlays = activeOverlays,
                        title = "Receipt photo",
                        screenTag = "receipt_photo_fullscreen",
                        rightIconActions = listOf(
                            Triple(R.drawable.ic_action_delete, "Delete image") {
                                IconColorPickerHelper.showActionConfirm(
                                    context = this@MainActivity,
                                    icon = "🗑️",
                                    title = "Delete attached image?",
                                    message = "This removes only the receipt image. The transaction remains unchanged.",
                                    confirmLabel = "Delete",
                                    danger = true
                                ) {
                                    receiptOverlay.dismiss()
                                    deleteTransactionAttachment(transaction, receiptFile)
                                }
                            }
                        ),
                        bottomButtonLabel = "Close",
                        onBottomButton = { receiptOverlay.dismiss() },
                        elevationDp = 46f
                    )
                    receiptOverlay.content.addView(image)
                }
            })
        }

        // Keep the action controls visible on the normal transaction view.
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        fun buildActionTile(
            title: String,
            iconRes: Int,
            tintBgHex: String,
            strokeHex: String,
            textColorHex: String,
            keepSheetOpen: Boolean = false,
            onClick: () -> Unit
        ): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = dp(82)
                setPadding(dp(8), dp(12), dp(8), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor(tintBgHex))
                    setStroke(dp(1), Color.parseColor(strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(iconRes)
                    contentDescription = title
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                })
                addView(TextView(this@MainActivity).apply {
                    text = title
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor(textColorHex))
                    setPadding(0, dp(6), 0, 0)
                })
                setOnClickListener {
                    if (!keepSheetOpen) closeOverlay()
                    onClick()
                }
            }
        }

        if (showActions && transaction.id > 0L) {
        val firstActionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val secondActionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        }
        firstActionRow.addView(
            buildActionTile(
                title = "Edit",
                iconRes = R.drawable.ic_action_edit,
                tintBgHex = "#E0F2FE",
                strokeHex = "#7DD3FC",
                textColorHex = "#0369A1"
            ) {
                confirmEditTransaction(transaction)
            }
        )
        firstActionRow.addView(
            buildActionTile(
                title = "Delete",
                iconRes = R.drawable.ic_action_delete,
                tintBgHex = "#FEE2E2",
                strokeHex = "#FCA5A5",
                textColorHex = "#B91C1C"
            ) {
                confirmDeleteTransactionDirect(transaction)
            }
        )
        secondActionRow.addView(
            buildActionTile(
                title = "Duplicate",
                iconRes = R.drawable.ic_action_duplicate,
                tintBgHex = "#DCFCE7",
                strokeHex = "#86EFAC",
                textColorHex = "#047857"
            ) {
                confirmDuplicateTransaction(transaction)
            }
        )
        secondActionRow.addView(
            buildActionTile(
                title = "Template",
                iconRes = R.drawable.ic_action_template,
                tintBgHex = "#EDE9FE",
                strokeHex = "#C4B5FD",
                textColorHex = "#6D28D9"
            ) {
                confirmSaveTransactionAsTemplate(transaction)
            }
        )
        secondActionRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f)
        })
        actionsRow.addView(firstActionRow)
        actionsRow.addView(secondActionRow)
        }
        if (showActions && transaction.id > 0L) {
            if (payableState != null && payableState.outstandingMinor > 0L) {
                val theme = ThemeManager.getColorTheme(this)
                container.addView(TextView(this).apply {
                    text = "💳  Pay Now"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(theme.onAccent)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(theme.accent)
                    }
                    setPadding(dp(16), dp(13), dp(16), dp(13))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        closeOverlay()
                        val rootHost = binding.root as? ViewGroup ?: return@setOnClickListener
                        PayableUiHelper.showPayNowScreen(
                            context = this@MainActivity,
                            root = rootHost,
                            activeOverlays = activeOverlays,
                            payableState = payableState,
                            allAnalyticsTransactions = recentTransactions.map { it.toAnalyticsSnapshot() },
                            formatMinor = ::formatMinor,
                            onPaymentRecorded = {
                                PayableManager.getInstance(this@MainActivity).reloadFromPrefs()
                                reloadTransactionsFromRoomImmediately()
                                refreshAllScreens()
                            }
                        )
                    }
                })
            }
            container.addView(actionsRow)
            val closeButton = TextView(this).apply {
                text = "Close"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(ContextCompat.getColor(this@MainActivity, R.color.rss_surface_soft))
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                setOnClickListener { closeOverlay() }
            }
            container.addView(closeButton)
        }
        overlayHandle.content.addView(container)
    }

    private fun deleteTransactionAttachment(transaction: Transaction, receiptFile: File) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (transaction.id > 0L) transactionRepository.update(transaction.copy(photoPath = ""))
                receiptFile.delete()
            }
            reloadTransactionsFromRoomImmediately()
            Snackbar.make(binding.root, "Receipt image deleted", Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun confirmSaveTransactionAsTemplate(transaction: Transaction) {
        val root = binding.root as? ViewGroup ?: return
        val defaultTitle = transaction.description.ifBlank { transaction.category.ifBlank { transaction.type } }
        val input = IconColorPickerHelper.styledEditText(
            context = this,
            hintText = "Template title",
            initialValue = defaultTitle
        ).apply { setSelection(text.length) }
        lateinit var handle: IconColorPickerHelper.FullScreenOverlayHandle
        handle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Save as Template",
            screenTag = "save_template_fullscreen",
            bottomButtonLabel = "Save Template",
            onBottomButton = {
                val saved = TransactionTemplateManager.saveFromTransaction(
                    context = this,
                    transaction = transaction,
                    customTitle = input.text.toString().trim()
                )
                handle.dismiss()
                Snackbar.make(binding.root, "Saved template \"${saved.title}\"!", Snackbar.LENGTH_SHORT).show()
            },
            elevationDp = 42f
        )
        handle.content.addView(TextView(this).apply {
            text = "Save this transaction as a reusable template for future one-tap entry."
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            setPadding(0, 0, 0, dp(14))
        })
        handle.content.addView(input)
    }

    private fun confirmEditTransaction(transaction: Transaction) {
        val label = transaction.description.ifBlank { transaction.category }
        val amountLabel = formatTransactionAmountInLkr(transaction)
        IconColorPickerHelper.showActionConfirm(
            this, "✏️", "Edit Transaction?",
            "Open “$label” ($amountLabel) with its items and details.",
            "Edit", danger = false
        ) {
            if (transaction.id > 0L) openAddTransactionPage(transaction.id)
        }
    }

    private fun confirmDuplicateTransaction(transaction: Transaction) {
        val label = transaction.description.ifBlank { transaction.category }
        val amountLabel = formatTransactionAmountInLkr(transaction)
        IconColorPickerHelper.showActionConfirm(
            this, "📄", "Duplicate Transaction?",
            "Create a copy of “$label” ($amountLabel) dated today, then open it for editing?",
            "Duplicate", danger = false
        ) {
            duplicateTransactionInDatabase(transaction)
        }
    }

    private fun duplicateTransactionInDatabase(transaction: Transaction) {
        val cleanMemo = WalletSplitHelper.stripPayableRef(transaction.memo)
        val dupMemo = if (transaction.type.equals("Expense", ignoreCase = true) &&
            WalletPolicy.isPayableWallet(applicationContext, transaction.wallet)
        ) {
            WalletSplitHelper.attachPayableRef(cleanMemo, java.util.UUID.randomUUID().toString())
        } else cleanMemo
        val copyEntity = transaction.copy(
            id = 0L,
            date = System.currentTimeMillis(),
            memo = dupMemo
        )
        lifecycleScope.launch {
            val duplicateId = withContext(Dispatchers.IO) {
                val insertedId = transactionRepository.insert(copyEntity)
                WidgetDataHelper.refreshAllWidgetsAsync(this@MainActivity)
                insertedId
            }
            reloadTransactionsFromRoomImmediately()
            if (duplicateId > 0L) {
                // Open the newly created copy directly in the editor so the user
                // can review and adjust it before leaving the duplicate flow.
                openAddTransactionPage(duplicateId)
            } else {
                Snackbar.make(binding.root, "Could not duplicate transaction", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmSwipeEditTransaction(transaction: Transaction, adapterPosition: Int) {
        val label = transaction.description.ifBlank { transaction.category }
        val amountLabel = formatTransactionAmountInLkr(transaction)
        restoreSwipedTransactionRow(adapterPosition)
        IconColorPickerHelper.showActionConfirm(
            this, "✏️", "Edit Transaction?",
            "Open “$label” ($amountLabel) in the full editor to review all fields.",
            "Edit", danger = false
        ) {
            if (transaction.id > 0L) openAddTransactionPage(transaction.id)
        }
    }

    private fun restoreSwipedTransactionRow(adapterPosition: Int) {
        val recycler = binding.transactionsRecyclerView
        // ItemTouchHelper keeps a recovery animation after onSwiped. Detach/reattach it
        // and reset the holder on the next frame so both Cancel and dialog dismissal
        // always return the row to its exact resting position.
        transactionItemTouchHelper.attachToRecyclerView(null)
        transactionItemTouchHelper.attachToRecyclerView(recycler)
        recycler.post {
            if (adapterPosition in 0 until transactionAdapter.itemCount) {
                transactionAdapter.notifyItemChanged(adapterPosition)
            }
            recycler.post {
                recycler.findViewHolderForAdapterPosition(adapterPosition)?.itemView?.let { row ->
                    row.animate().cancel()
                    row.translationX = 0f
                    row.translationY = 0f
                    row.alpha = 1f
                    row.isPressed = false
                }
                recycler.invalidateItemDecorations()
            }
        }
    }

    private fun confirmDeleteTransactionDirect(transaction: Transaction) {
        val label = transaction.description.ifBlank { transaction.category }
        val amountLabel = formatTransactionAmountInLkr(transaction)
        val hasPayments = PayableManager.getInstance(this).getPaymentsForTransaction(transaction).isNotEmpty()
        val msg = if (hasPayments) {
            "Delete “$label” ($amountLabel)? Linked Pay Later payments will also be removed and paying wallet balances restored."
        } else {
            "Delete “$label” ($amountLabel)? You can use Undo after deletion."
        }
        IconColorPickerHelper.showActionConfirm(
            this, "🗑️", "Delete Transaction?",
            msg,
            "Delete", danger = true
        ) {
            deleteTransactionFromDatabase(transaction)
        }
    }

    private fun confirmSwipeDeleteTransaction(transaction: Transaction, adapterPosition: Int) {
        val label = transaction.description.ifBlank { transaction.category }
        val amountLabel = formatTransactionAmountInLkr(transaction)
        restoreSwipedTransactionRow(adapterPosition)
        val hasPayments = PayableManager.getInstance(this).getPaymentsForTransaction(transaction).isNotEmpty()
        val msg = if (hasPayments) {
            "Delete “$label” ($amountLabel)? Linked Pay Later payments will also be removed and paying wallet balances restored."
        } else {
            "Delete “$label” ($amountLabel)? You can use Undo after deletion."
        }
        IconColorPickerHelper.showActionConfirm(
            this, "🗑️", "Delete Transaction?",
            msg,
            "Delete", danger = true
        ) {
            deleteTransactionFromDatabase(transaction)
        }
    }

    private fun deleteTransactionFromDatabase(transaction: Transaction) {
        recentTransactions.removeAll {
            (transaction.id > 0L && it.id == transaction.id) ||
                (it.timestampMillis == transaction.date &&
                    it.description == transaction.description &&
                    it.totalMinor == transaction.amount)
        }
        PayableManager.getInstance(applicationContext).deletePaymentsForTransaction(transaction)
        // Recalculate totals before persisting snapshot, and keep cloud sync off until Room delete finishes.
        refreshAllScreens()
        persistState(triggerSync = false)
        lifecycleScope.launch(Dispatchers.IO) {
            if (transaction.id > 0L) {
                transactionRepository.deleteById(transaction.id)
            } else {
                transactionRepository.delete(transaction)
            }
            WidgetDataHelper.refreshAllWidgetsAsync(this@MainActivity)
            RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
        }
        Snackbar.make(binding.root, "Transaction deleted", Snackbar.LENGTH_LONG)
            .setAction("Undo") {
                lifecycleScope.launch {
                    val restored = withContext(Dispatchers.IO) {
                        transactionRepository.insert(transaction.copy(id = 0L))
                        transactionRepository.getAllSnapshot()
                    }
                    applyRoomTransactions(restored)
                    persistState(triggerSync = false)
                    RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
                }
            }
            .show()
    }

    private fun observeTransactionsFromDatabase() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                transactionRepository.allTransactions.collect { transactions ->
                    if (hasLoadedInitialRoomSnapshot && transactions == dbTransactions) {
                        return@collect
                    }
                    val mapped = withContext(Dispatchers.Default) {
                        transactions.map { it.toUiTransaction() }
                    }
                    applyRoomTransactions(transactions, mapped)
                }
            }
        }
    }

    private fun reloadTransactionsFromRoomImmediately() {
        lifecycleScope.launch {
            val pair = withContext(Dispatchers.IO) {
                runCatching {
                    val latest = transactionRepository.getAllSnapshot()
                    if (hasLoadedInitialRoomSnapshot && latest == dbTransactions) {
                        null
                    } else {
                        latest to latest.map { it.toUiTransaction() }
                    }
                }.getOrNull()
            } ?: return@launch
            applyRoomTransactions(pair.first, pair.second)
        }
    }

    internal fun applySavedTransactionPatchImmediately(
        patch: AddTransactionActivity.Companion.PendingSavedPatch
    ): Boolean {
        if (patch.savedTransactions.any { it.id <= 0L }) return false
        val removedFeeMarker = if (patch.removedTransferParentId > 0L) {
            "[[RSS_TRANSFER_FEE_FOR:${patch.removedTransferParentId}]]"
        } else ""
        val alignedUi = dbTransactions.size == recentTransactions.size
        val mergedDb = ArrayList<Transaction>(dbTransactions.size + patch.savedTransactions.size)
        val mergedUi = if (alignedUi) ArrayList<UiTransaction>(recentTransactions.size + patch.savedTransactions.size) else null

        for (i in dbTransactions.indices) {
            val existing = dbTransactions[i]
            if (existing.id in patch.replacedIds) continue
            if (removedFeeMarker.isNotEmpty() && existing.memo.contains(removedFeeMarker)) continue
            mergedDb.add(existing)
            if (mergedUi != null) {
                mergedUi.add(recentTransactions[i])
            }
        }
        for (saved in patch.savedTransactions) {
            var insertAt = mergedDb.binarySearch(saved, roomSortComparator)
            if (insertAt < 0) insertAt = -(insertAt + 1)
            mergedDb.add(insertAt, saved)
            if (mergedUi != null) {
                mergedUi.add(insertAt, saved.toUiTransaction())
            }
        }

        hasLoadedInitialRoomSnapshot = true
        pendingScrollToNewestOnAdd = !patch.isEdit
        dbTransactions = mergedDb
        recentTransactions.clear()
        if (mergedUi != null) {
            recentTransactions.addAll(mergedUi)
        } else {
            for (i in mergedDb.indices) {
                recentTransactions.add(mergedDb[i].toUiTransaction())
            }
        }
        refreshAllScreens()
        return true
    }

    private fun applyRoomTransactions(
        transactions: List<Transaction>,
        preMapped: List<UiTransaction>? = null
    ) {
        if (hasLoadedInitialRoomSnapshot && transactions == dbTransactions) {
            return
        }
        val wasInitialLoad = !hasLoadedInitialRoomSnapshot
        hasLoadedInitialRoomSnapshot = true
        dbTransactions = transactions
        recentTransactions.clear()
        recentTransactions.addAll(preMapped ?: transactions.map { it.toUiTransaction() })
        refreshAllScreens()
        binding.root.post {
            if (!isFinishing && !isDestroyed) {
                WidgetDataHelper.refreshAllWidgetsAsync(this)
                if (wasInitialLoad) {
                    processOverdueRecurringSchedulesAsync()
                }
            }
        }
    }

    private fun setupCharts() {
        if (chartsInitialized) return
        chartsInitialized = true
        trendChartView = TrendLineChartView(this)
        binding.reportsLineChartHost.addView(trendChartView, FrameLayout.LayoutParams(-1, -1))
        pieChartView = CategoryPieChartView(this)
        binding.reportsPieChartHost.addView(pieChartView, FrameLayout.LayoutParams(-1, -1))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (binding.root.findViewWithTag<View>("rss_fullscreen_color_wheel") != null) {
            return super.dispatchTouchEvent(event)
        }
        return SwipeTabNavigator.dispatchActivityTouchEvent(
            activity = this,
            event = event,
            selectedIndex = currentTab,
            tabCount = 4,
            enabled = !binding.mainDrawerLayout.isDrawerOpen(GravityCompat.START),
            topOverlay = activeOverlays.lastOrNull(),
            superDispatch = { super.dispatchTouchEvent(it) }
        ) { nextTab ->
            if (nextTab != 0) {
                isCalendarMode = false
                selectedCalendarDayOfMonth = null
                updateHomeViewModeUi()
            }
            selectTab(nextTab)
            if (nextTab == 0) renderTransactions()
        }
    }

    private fun setupBottomNavigation() {
        binding.navHome.setOnClickListener {
            MagicNavigation.animateTabSelection(binding.navHome)
            isCalendarMode = false
            selectedCalendarDayOfMonth = null
            updateHomeViewModeUi()
            selectTab(0)
            renderTransactions()
        }
        binding.navReports.setOnClickListener {
            MagicNavigation.animateTabSelection(binding.navReports)
            selectTab(1)
        }
        binding.navAddTab.setOnClickListener {
            MagicNavigation.animateFabPress(binding.navAddCircle)
            openAddTransactionPage()
        }
        binding.navAccounts.setOnClickListener {
            MagicNavigation.animateTabSelection(binding.navAccounts)
            selectTab(2)
        }
        binding.navSettings.setOnClickListener {
            MagicNavigation.animateTabSelection(binding.navSettings)
            startActivity(Intent(this, RssKitMenuActivity::class.java))
        }
        binding.navMore.setOnClickListener {
            MagicNavigation.animateTabSelection(binding.navMore)
            selectTab(3)
        }
        binding.addTransactionFab.setOnClickListener {
            MagicNavigation.animateFabPress(binding.addTransactionFab)
            openAddTransactionPage()
        }
        applyAddButtonLayoutMode()
    }

    private fun applyAddButtonLayoutMode() {
        val floatingEnabled = prefs.getBoolean(RssKitMenuActivity.KEY_FLOATING_ADD_BUTTON, false)
        binding.addTransactionFab.visibility = if (floatingEnabled) View.VISIBLE else View.GONE
        binding.navAddTab.visibility = if (floatingEnabled) View.GONE else View.VISIBLE
    }

    private fun openAddTransactionPage(transactionId: Long = 0L, prefillWallet: String? = null) {
        val intent = Intent(this, AddTransactionActivity::class.java).apply {
            if (transactionId > 0L) {
                putExtra(AddTransactionActivity.EXTRA_TRANSACTION_ID, transactionId)
            }
            if (!prefillWallet.isNullOrBlank()) {
                putExtra("extra_wallet_name", prefillWallet)
            }
        }
        addTransactionLauncher.launch(intent)
    }

    private fun selectTab(index: Int) {
        currentTab = index
        val screens = listOf(binding.homeRedesignedRoot, binding.reportsScreen, binding.accountsScreen, binding.moreScreen)
        val target = screens.getOrElse(index) { binding.homeRedesignedRoot }
        if (index == 0) {
            binding.homeScreen.visibility = View.VISIBLE
        }
        MagicNavigation.showDestination(target, screens)

        updateBottomNavAccent(ThemeManager.getColorTheme(this))

        if (index == 1) renderReports()
        if (index == 2) renderAccounts()
        if (index == 3) updateMineBadge()
    }

    private var scrolledDailyTotalsCacheKey: List<Transaction>? = null
    private var scrolledDailyTotalsMap: HashMap<Int, Pair<Long, Long>> = HashMap()
    private var lastDisplayedStickyDayKey: Int = Int.MIN_VALUE
    private var stickyHeaderAnimator: ValueAnimator? = null
    private var stickyTransitionProgress: Float = 0f
    private var refreshStickyDateCallback: (() -> Unit)? = null
    private val stickyHeaderLoc = IntArray(2)
    private val stickyChildLoc = IntArray(2)
    private val stickyDateCal: Calendar = Calendar.getInstance()
    private val stickyDateFormat: SimpleDateFormat by lazy {
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    }

    /**
     * Distinct Normal Header (tabs + centered balance card) vs Sticky Header (tabs hidden +
     * compact balance/income/expenses card + live scrolled date totals row) with a smooth
     * 260ms animated cross-fade/slide transition and accurate screen-coordinate tracking for
     * both outer ScrollView (<=100 rows) and inner RecyclerView (>100 rows) scrolling.
     */
    private fun setupHomeStickyHeader() {
        val scroll = binding.homeScreen
        val header = binding.homeUnifiedStickyHeader
        val blurTarget = binding.homeScrollBlurTarget
        val viewSwitcher = binding.homeViewSwitcherRow
        val stickyGroup = binding.homeStickyBalanceGroup
        val normalCard = binding.homeHeroBalanceCard
        val stickyCard = binding.homeStickyCompactCard
        val cardStage = binding.homeBalanceCardStage
        val blurSurfaceColor = ContextCompat.getColor(this, R.color.rss_surface_soft)

        header.setupWith(blurTarget)
            .setBlurRadius(8f)
            .setOverlayColor(blurSurfaceColor)
        header.setBackgroundColor(blurSurfaceColor)
        // Keep expensive real-time backdrop blur disabled during fast scroll to preserve 60/120fps.
        header.setBlurEnabled(false)
        header.clipChildren = false
        header.clipToPadding = false
        normalCard.clipChildren = true
        normalCard.clipToPadding = true
        stickyCard.clipChildren = true
        stickyCard.clipToPadding = true
        normalCard.pivotY = 0f
        stickyCard.pivotY = 0f

        // Ensure initial un-scrolled state
        viewSwitcher.visibility = View.VISIBLE
        viewSwitcher.alpha = 1f
        viewSwitcher.translationY = 0f
        stickyGroup.translationY = 0f
        normalCard.visibility = View.VISIBLE
        normalCard.alpha = 1f
        normalCard.translationY = 0f
        normalCard.scaleX = 1f
        normalCard.scaleY = 1f
        stickyCard.visibility = View.GONE
        stickyCard.alpha = 0f
        stickyCard.translationY = dp(10).toFloat()
        stickyCard.scaleX = 0.98f
        stickyCard.scaleY = 0.96f
        stickyTransitionProgress = 0f

        var lastIsSticky = false
        var lastBlurEnabled = false
        var lastOverlayAlpha = -1
        var lastHeaderMeasuredHeight = 0
        var cachedSwitcherShiftPx = dp(48).toFloat()
        val switcherFadeShiftPx = dp(14).toFloat()
        val enterStickyThresholdPx = dp(28)
        val exitStickyThresholdPx = dp(10)
        val slideDistancePx = dp(12).toFloat()
        val interpolator = FastOutSlowInInterpolator()

        fun rebuildDailyTotalsIfNeeded(list: List<Transaction>) {
            if (list === scrolledDailyTotalsCacheKey) return
            val map = HashMap<Int, Pair<Long, Long>>(minOf(list.size, 512))
            for (i in list.indices) {
                val tx = list[i]
                stickyDateCal.timeInMillis = tx.date
                val dayKey = stickyDateCal.get(Calendar.YEAR) * 1000 + stickyDateCal.get(Calendar.DAY_OF_YEAR)
                val cur = map[dayKey]
                val amt = tx.lkrAmountMinor
                val inc = (cur?.first ?: 0L) + if (tx.type == "Income") amt else 0L
                val exp = (cur?.second ?: 0L) + if (tx.type == "Expense") amt else 0L
                map[dayKey] = inc to exp
            }
            scrolledDailyTotalsCacheKey = list
            scrolledDailyTotalsMap = map
            lastDisplayedStickyDayKey = Int.MIN_VALUE
        }

        fun updateScrolledDateSummary(force: Boolean = false) {
            if (!::transactionAdapter.isInitialized) return
            val rv = binding.transactionsRecyclerView
            val list = transactionAdapter.currentList
            if (list.isEmpty()) {
                updateHomeDailySummary()
                return
            }
            rebuildDailyTotalsIfNeeded(list)

            if (rv.visibility != View.VISIBLE || rv.childCount == 0) {
                if (force) updateHomeDailySummary()
                return
            }

            // Use the live bottom edge of whichever balance card is currently visible so date
            // detection stays 100% accurate in both normal and sticky states across all list sizes.
            val anchorView: View = if (stickyCard.visibility == View.VISIBLE && stickyCard.alpha > 0.35f) {
                stickyCard
            } else {
                header
            }
            anchorView.getLocationOnScreen(stickyHeaderLoc)
            val headerBottomScreenY = stickyHeaderLoc[1] + anchorView.height + dp(2)

            var matchedTx: Transaction? = null
            var lastVisibleTx: Transaction? = null
            for (i in 0 until rv.childCount) {
                val child = rv.getChildAt(i) ?: continue
                val pos = rv.getChildAdapterPosition(child)
                if (pos == RecyclerView.NO_POSITION || pos !in list.indices) continue
                val txCandidate = list[pos]
                lastVisibleTx = txCandidate
                child.getLocationOnScreen(stickyChildLoc)
                val childBottomScreenY = stickyChildLoc[1] + child.height
                if (childBottomScreenY > headerBottomScreenY) {
                    matchedTx = txCandidate
                    break
                }
            }
            if (matchedTx == null) {
                matchedTx = lastVisibleTx ?: list.firstOrNull()
            }
            val tx = matchedTx ?: return
            stickyDateCal.timeInMillis = tx.date
            val dayKey = stickyDateCal.get(Calendar.YEAR) * 1000 + stickyDateCal.get(Calendar.DAY_OF_YEAR)
            if (!force && dayKey == lastDisplayedStickyDayKey) return
            val shouldAnimateChange = lastDisplayedStickyDayKey != Int.MIN_VALUE && dayKey != lastDisplayedStickyDayKey
            lastDisplayedStickyDayKey = dayKey

            val (dayIncome, dayExpense) = scrolledDailyTotalsMap[dayKey] ?: (0L to 0L)
            binding.homeDailyDate.text = stickyDateFormat.format(Date(tx.date)).uppercase(Locale.getDefault())
            binding.homeDailyIncome.text = "↗ ${formatStickyCompactAmount(dayIncome)}"
            binding.homeDailyExpense.text = "↙ ${formatStickyCompactAmount(dayExpense)}"

            if (shouldAnimateChange && lastIsSticky) {
                val row = binding.homeDailySummaryRow
                row.animate().cancel()
                row.translationY = 0f
                row.scaleY = 1f
                row.alpha = 0.65f
                row.animate()
                    .alpha(1f)
                    .setDuration(140L)
                    .setInterpolator(interpolator)
                    .start()
            }
        }

        fun applyTransitionProgress(p: Float) {
            val clamped = p.coerceIn(0f, 1f)
            stickyTransitionProgress = clamped

            // Two-phase mutually exclusive swap: ONLY ONE balance card is ever visible at a time
            // and the switcher tabs collapse cleanly when entering sticky mode (zero empty gap).
            stickyGroup.translationY = 0f
            if (clamped < 0.5f) {
                val phase = (clamped / 0.5f).coerceIn(0f, 1f)
                val inv = 1f - phase
                if (viewSwitcher.visibility != View.VISIBLE) viewSwitcher.visibility = View.VISIBLE
                viewSwitcher.alpha = inv
                viewSwitcher.translationY = -switcherFadeShiftPx * phase

                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (stickyCard.visibility != View.GONE) stickyCard.visibility = View.GONE
                normalCard.alpha = inv
                normalCard.translationY = -slideDistancePx * phase
                val normalScale = 1f - 0.03f * phase
                normalCard.scaleX = normalScale
                normalCard.scaleY = normalScale
                stickyCard.alpha = 0f
                stickyCard.translationY = slideDistancePx
                stickyCard.scaleX = 0.97f
                stickyCard.scaleY = 0.97f
            } else {
                val phase = ((clamped - 0.5f) / 0.5f).coerceIn(0f, 1f)
                val inv = 1f - phase
                if (viewSwitcher.visibility != View.GONE) viewSwitcher.visibility = View.GONE
                viewSwitcher.alpha = 0f
                viewSwitcher.translationY = -switcherFadeShiftPx

                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (stickyCard.visibility != View.VISIBLE) stickyCard.visibility = View.VISIBLE
                normalCard.alpha = 0f
                normalCard.translationY = -slideDistancePx
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                stickyCard.alpha = phase
                stickyCard.translationY = slideDistancePx * inv
                val stickyScale = 0.97f + 0.03f * phase
                stickyCard.scaleX = stickyScale
                stickyCard.scaleY = stickyScale
            }
        }

        fun setTransitionLayers(layerType: Int) {
            viewSwitcher.setLayerType(layerType, null)
            stickyGroup.setLayerType(layerType, null)
            normalCard.setLayerType(layerType, null)
            stickyCard.setLayerType(layerType, null)
        }

        fun animateStickyState(toSticky: Boolean) {
            stickyHeaderAnimator?.cancel()
            if (viewSwitcher.height > 0) {
                cachedSwitcherShiftPx = (viewSwitcher.height + dp(8)).toFloat()
            }

            viewSwitcher.visibility = View.VISIBLE
            normalCard.pivotX = (normalCard.width * 0.5f).coerceAtLeast(0f)
            normalCard.pivotY = 0f
            stickyCard.pivotX = (stickyCard.width * 0.5f).coerceAtLeast(0f)
            stickyCard.pivotY = 0f

            // Immediately sync visual position so turning viewSwitcher back VISIBLE never jumps,
            // while keeping only ONE balance card visible at every frame.
            val startP = stickyTransitionProgress
            val endP = if (toSticky) 1f else 0f
            applyTransitionProgress(startP)

            // Promote animated header views to hardware layers during transition for 60/120fps.
            setTransitionLayers(View.LAYER_TYPE_HARDWARE)
            if (toSticky) updateScrolledDateSummary(force = true)

            val animator = ValueAnimator.ofFloat(startP, endP).apply {
                duration = 240L
                this.interpolator = interpolator
                addUpdateListener { anim ->
                    applyTransitionProgress(anim.animatedValue as Float)
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                        setTransitionLayers(View.LAYER_TYPE_NONE)
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        setTransitionLayers(View.LAYER_TYPE_NONE)
                        if (cancelled) return
                        if (toSticky) {
                            viewSwitcher.visibility = View.GONE
                            viewSwitcher.alpha = 0f
                            viewSwitcher.translationY = -switcherFadeShiftPx
                            stickyGroup.translationY = 0f
                            normalCard.visibility = View.GONE
                            normalCard.alpha = 0f
                            normalCard.translationY = 0f
                            normalCard.scaleX = 1f
                            normalCard.scaleY = 1f
                            stickyCard.visibility = View.VISIBLE
                            stickyCard.alpha = 1f
                            stickyCard.translationY = 0f
                            stickyCard.scaleX = 1f
                            stickyCard.scaleY = 1f
                            updateScrolledDateSummary(force = true)
                            binding.transactionsRecyclerView.requestLayout()
                        } else {
                            viewSwitcher.visibility = View.VISIBLE
                            viewSwitcher.alpha = 1f
                            viewSwitcher.translationY = 0f
                            stickyGroup.translationY = 0f
                            normalCard.visibility = View.VISIBLE
                            normalCard.alpha = 1f
                            normalCard.translationY = 0f
                            normalCard.scaleX = 1f
                            normalCard.scaleY = 1f
                            stickyCard.visibility = View.GONE
                            stickyCard.alpha = 0f
                            stickyCard.translationY = 0f
                            stickyCard.scaleX = 1f
                            stickyCard.scaleY = 1f
                            binding.transactionsRecyclerView.requestLayout()
                        }
                        if (cardStage.layoutParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                            val stageLp = cardStage.layoutParams
                            stageLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                            cardStage.layoutParams = stageLp
                        }
                    }
                })
            }
            stickyHeaderAnimator = animator
            animator.start()
        }

        fun applyScrollState(scrollY: Int) {
            // Drive the header morph directly from scroll distance with a single-card swap
            // so the normal and sticky balance cards never overlap on screen.
            val collapseStartPx = dp(4).toFloat()
            val baseCollapseRangePx = dp(64).toFloat().coerceAtLeast(1f)
            val scrollContent = scroll.getChildAt(0)
            val maxScrollPx = if (scrollContent != null && scroll.height > 0 && scrollContent.height > 0) {
                (scrollContent.height - scroll.height).coerceAtLeast(0)
            } else {
                0
            }
            val progress = when {
                isCalendarMode -> 0f
                maxScrollPx in 1 until dp(16) -> 0f
                else -> {
                    val effectiveRangePx = if (maxScrollPx in dp(16)..dp(68)) {
                        (maxScrollPx - collapseStartPx).coerceAtLeast(dp(12).toFloat())
                    } else {
                        baseCollapseRangePx
                    }
                    ((scrollY - collapseStartPx) / effectiveRangePx).coerceIn(0f, 1f)
                }
            }
            val isSticky = progress >= 0.5f

            if (isSticky != lastIsSticky) {
                lastIsSticky = isSticky
                if (isSticky) {
                    updateScrolledDateSummary(force = true)
                } else {
                    updateHomeDailySummary()
                }
            }

            if (progress <= 0.01f) {
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (stickyCard.visibility != View.GONE) stickyCard.visibility = View.GONE
                if (viewSwitcher.visibility != View.VISIBLE) viewSwitcher.visibility = View.VISIBLE
                applyTransitionProgress(0f)
                stickyCard.translationY = 0f
                stickyCard.scaleX = 1f
                stickyCard.scaleY = 1f
            } else if (progress >= 0.99f) {
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (stickyCard.visibility != View.VISIBLE) stickyCard.visibility = View.VISIBLE
                if (viewSwitcher.visibility != View.GONE) viewSwitcher.visibility = View.GONE
                applyTransitionProgress(1f)
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
            } else {
                applyTransitionProgress(progress)
            }

            val elevated = scrollY > 4
            if (elevated != lastBlurEnabled) {
                lastBlurEnabled = elevated
                header.animate().cancel()
                header.animate()
                    .translationZ(if (elevated) dp(2).toFloat() else 0f)
                    .setDuration(140L)
                    .setInterpolator(interpolator)
                    .start()
            }
            val overlayAlpha = 255
            if (overlayAlpha != lastOverlayAlpha) {
                lastOverlayAlpha = overlayAlpha
                header.setOverlayColor(
                    androidx.core.graphics.ColorUtils.setAlphaComponent(blurSurfaceColor, overlayAlpha)
                )
            }

            if (isSticky) {
                updateScrolledDateSummary(force = false)
            }
        }

        refreshStickyDateCallback = {
            if (lastIsSticky) {
                updateScrolledDateSummary(force = true)
            } else {
                updateHomeDailySummary()
            }
        }

        // Track inner RecyclerView scrolling too (critical for >100 transaction lists!)
        binding.transactionsRecyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (lastIsSticky || dy != 0) {
                    updateScrolledDateSummary(force = false)
                }
            }
        })

        // Keep top padding and bounded RecyclerView viewport synced once header lays out.
        fun syncScrollPaddingWithHeader() {
            val h = header.height
            if (h <= 0 || h == lastHeaderMeasuredHeight) return
            // Only adjust initial scroll padding when un-scrolled so scrolling never jumps.
            if (!lastIsSticky && scroll.scrollY <= exitStickyThresholdPx) {
                lastHeaderMeasuredHeight = h
                val scrollContent = scroll.getChildAt(0) as? View
                val netPaddingTop = (h + dp(2)).coerceAtLeast(0)
                scrollContent?.setPadding(
                    scrollContent.paddingLeft,
                    netPaddingTop,
                    scrollContent.paddingRight,
                    scrollContent.paddingBottom
                )
                binding.transactionsRecyclerView.requestLayout()
            }
        }

        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncScrollPaddingWithHeader()
        }
        header.post {
            syncScrollPaddingWithHeader()
            applyScrollState(scroll.scrollY)
        }
        scroll.onDeepFlingUpwards = { fromY ->
            saveDeepScrollCheckpoint()
            scroll.smoothScrollTo(0, 0)
        }
        scroll.onDoublePullDownAtTop = {
            restoreDeepScrollCheckpoint()
            animateStickyState(false)
        }
        scroll.onScrollYChanged = ::applyScrollState
    }

    private fun setupHomeControls() {
        binding.menuButton.setOnClickListener { startActivity(Intent(this, RssKitMenuActivity::class.java)) }
        binding.homeSearchButton.setOnClickListener { openFullSearchScreen() }
        binding.homeDownloadProgressContainer.setOnClickListener {
            if (::appUpdateController.isInitialized) {
                appUpdateController.openDownloadProgressScreen(this)
            }
        }
        binding.homeAppearanceToggle.setOnClickListener {
            if (!ThemeManager.isAppearanceEnabled(this)) return@setOnClickListener
            val nextMode = if (ThemeManager.isDarkActive(this)) {
                ThemeManager.APPEARANCE_LIGHT
            } else {
                ThemeManager.APPEARANCE_DARK
            }
            applyAppearanceChange(nextMode)
        }
        binding.homeVisibilityToggle.setOnClickListener { toggleAmountVisibility() }
        binding.homePeriodSelector.setOnClickListener { showPeriodPicker() }
        binding.homePeriodPrev.setOnClickListener { stepPeriod(-1) }
        binding.homePeriodNext.setOnClickListener { stepPeriod(+1) }
        binding.homeAccountHeaderName.setOnClickListener { openAccountManagerSheet() }
        binding.homeAccountHeaderBox.setOnClickListener { openAccountManagerSheet() }
        binding.homeAccountSwitcher.setOnClickListener { openAccountManagerSheet() }
        binding.homeBudgetsChip.setOnClickListener { showBudgetManager() }
        binding.homeCategoriesButton.setOnClickListener { showCategoryManager() }
        binding.homeAccountsButton.setOnClickListener { selectTab(2) }
        binding.homeDebtsChip.setOnClickListener { showDebtTracker() }
        binding.homeFirstTimeSetupChip.setOnClickListener {
            FirstTimeSetupHelper.showSetupDialog(
                activity = this,
                isInitialLaunch = false,
                onCompleted = {
                    loadPersistedState(forceReloadTransactionsFromPrefs = true)
                    refreshAllScreens()
                    Snackbar.make(binding.root, "Workspace currency, account & start money updated!", Snackbar.LENGTH_SHORT).show()
                }
            )
        }

        binding.homeViewListPill.setOnClickListener {
            isCalendarMode = false
            selectedCalendarDayOfMonth = null
            updateHomeViewModeUi()
            updateBottomNavAccent(ThemeManager.getColorTheme(this))
            renderTransactions()
        }
        binding.homeViewCalendarPill.setOnClickListener {
            isCalendarMode = true
            updateHomeViewModeUi()
            updateBottomNavAccent(ThemeManager.getColorTheme(this))
            renderMonthlyCalendar()
            renderTransactions()
        }
        SwipeTabNavigator.attachOptionBar(
            bar = binding.homeViewSwitcherRow,
            selectedIndexProvider = { if (isCalendarMode) 1 else 0 },
            tabCount = 2
        ) { nextIdx ->
            if (nextIdx == 0) {
                isCalendarMode = false
                selectedCalendarDayOfMonth = null
                updateHomeViewModeUi()
                updateBottomNavAccent(ThemeManager.getColorTheme(this))
                renderTransactions()
            } else {
                isCalendarMode = true
                updateHomeViewModeUi()
                updateBottomNavAccent(ThemeManager.getColorTheme(this))
                renderMonthlyCalendar()
                renderTransactions()
            }
        }
        binding.calendarPrevMonth.setOnClickListener {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, calendarYear)
                set(Calendar.MONTH, calendarMonth)
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, -1)
            }
            calendarYear = cal.get(Calendar.YEAR)
            calendarMonth = cal.get(Calendar.MONTH)
            selectedCalendarDayOfMonth = null
            renderMonthlyCalendar()
            renderTransactions()
        }
        binding.calendarNextMonth.setOnClickListener {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, calendarYear)
                set(Calendar.MONTH, calendarMonth)
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, 1)
            }
            calendarYear = cal.get(Calendar.YEAR)
            calendarMonth = cal.get(Calendar.MONTH)
            selectedCalendarDayOfMonth = null
            renderMonthlyCalendar()
            renderTransactions()
        }
        binding.calendarMonthTitle.setOnClickListener {
            selectedCalendarDayOfMonth = null
            renderMonthlyCalendar()
            renderTransactions()
        }

        binding.transactionsSearchInput.addTextChangedListener(SimpleTextWatcher {
            currentSearchQuery = binding.transactionsSearchInput.text.toString().trim()
            renderTransactions()
        })
        historySortDescending = prefs.getBoolean("transaction_history_sort_newest", true)
        binding.historySortFilter.setOnClickListener {
            historySortDescending = !historySortDescending
            prefs.edit().putBoolean("transaction_history_sort_newest", historySortDescending).apply()
            renderTransactions()
        }
    }

    private fun updateHistorySortControl() {
        binding.historySortFilter.text = if (historySortDescending) "↓ Newest" else "↑ Oldest"
    }

    private fun updateHomeViewModeUi() {
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        if (!isCalendarMode) {
            ThemeManager.applyAccentPill(binding.homeViewListPill)
            binding.homeViewListPill.setTypeface(null, Typeface.BOLD)
            binding.homeViewCalendarPill.setBackgroundResource(R.drawable.soft_pill)
            binding.homeViewCalendarPill.setTextColor(textColor)
            binding.homeViewCalendarPill.setTypeface(null, Typeface.BOLD)
            binding.homeCalendarCard.visibility = View.GONE
            binding.homeBalanceCardStage.visibility = View.VISIBLE
            binding.transactionHistoryHeader.visibility = View.VISIBLE
        } else {
            ThemeManager.applyAccentPill(binding.homeViewCalendarPill)
            binding.homeViewCalendarPill.setTypeface(null, Typeface.BOLD)
            binding.homeViewListPill.setBackgroundResource(R.drawable.soft_pill)
            binding.homeViewListPill.setTextColor(textColor)
            binding.homeViewListPill.setTypeface(null, Typeface.BOLD)
            binding.homeBalanceCardStage.visibility = View.GONE
            binding.transactionHistoryHeader.visibility = View.GONE
            binding.transactionsRecyclerView.visibility = View.GONE
            binding.transactionsEmpty.visibility = View.GONE
            binding.homeCalendarCard.visibility = View.VISIBLE
            binding.homeViewSwitcherRow.visibility = View.VISIBLE
            binding.homeViewSwitcherRow.alpha = 1f
            binding.homeViewSwitcherRow.translationY = 0f
            binding.homeStickyBalanceGroup.translationY = 0f
            binding.homeScreen.scrollTo(0, 0)
            renderMonthlyCalendar()
        }
    }

    private fun renderMonthlyCalendar() {
        val monthCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, calendarYear)
            set(Calendar.MONTH, calendarMonth)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val monthFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())
        binding.calendarMonthTitle.text = monthFormat.format(monthCal.time)

        val source = if (dbTransactions.isNotEmpty() || recentTransactions.isEmpty()) {
            dbTransactions.map { it.toUiTransaction() }
        } else {
            recentTransactions.toList()
        }

        // Index ALL transactions by (year * 10000 + month * 100 + day) so adjacent-month cells show real totals
        val dayKeyCal = Calendar.getInstance()
        val byDayKey = HashMap<Int, MutableList<UiTransaction>>()
        var monthIncomeMinor = 0L
        var monthExpenseMinor = 0L
        for (tx in source) {
            dayKeyCal.timeInMillis = tx.timestampMillis
            val y = dayKeyCal.get(Calendar.YEAR)
            val m = dayKeyCal.get(Calendar.MONTH)
            val d = dayKeyCal.get(Calendar.DAY_OF_MONTH)
            val key = y * 10000 + m * 100 + d
            byDayKey.getOrPut(key) { mutableListOf() }.add(tx)
            if (y == calendarYear && m == calendarMonth) {
                when (tx.type) {
                    "Income" -> monthIncomeMinor += tx.lkrAmountMinor
                    "Expense" -> monthExpenseMinor += tx.lkrAmountMinor
                }
            }
        }
        val monthNetMinor = monthIncomeMinor - monthExpenseMinor

        binding.calendarMonthIncome.text = formatLkrMinor(monthIncomeMinor)
        binding.calendarMonthExpense.text = if (monthExpenseMinor > 0L) {
            "-${formatLkrMinor(monthExpenseMinor)}"
        } else {
            formatLkrMinor(0L)
        }
        binding.calendarMonthTotal.text = if (monthNetMinor < 0L) {
            "-${formatLkrMinor(-monthNetMinor)}"
        } else {
            formatLkrMinor(monthNetMinor)
        }

        val firstDaySetting = prefs.getString("cfg_first_day_week", "Monday") ?: "Monday"
        val startDayOfWeek = when (firstDaySetting) {
            "Sunday" -> Calendar.SUNDAY
            "Saturday" -> Calendar.SATURDAY
            else -> Calendar.MONDAY
        }
        val orderedWeekdays = when (startDayOfWeek) {
            Calendar.SUNDAY -> listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
            Calendar.SATURDAY -> listOf("Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri")
            else -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        }

        val redColor = Color.parseColor("#DC2626")
        val greenColor = Color.parseColor("#16A34A")
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)
        val surfaceColor = ContextCompat.getColor(this, R.color.rss_surface)
        val accent = ThemeManager.getColorTheme(this).accent
        val isDark = ThemeManager.isDarkActive(this)

        binding.calendarWeekdayHeaderRow.removeAllViews()
        orderedWeekdays.forEach { label ->
            binding.calendarWeekdayHeaderRow.addView(TextView(this).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.NORMAL)
                setTextColor(if (label == "Sun") redColor else textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
        }

        val firstDayOfWeekInMonth = monthCal.get(Calendar.DAY_OF_WEEK)
        val leadingEmptyCells = (firstDayOfWeekInMonth - startDayOfWeek + 7) % 7
        val daysInMonth = monthCal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val totalCells = ((leadingEmptyCells + daysInMonth + 6) / 7) * 7

        val todayCal = Calendar.getInstance()
        val todayY = todayCal.get(Calendar.YEAR)
        val todayM = todayCal.get(Calendar.MONTH)
        val todayD = todayCal.get(Calendar.DAY_OF_MONTH)

        val cellCal = monthCal.clone() as Calendar
        cellCal.add(Calendar.DAY_OF_MONTH, -leadingEmptyCells)

        // Size rows so the full month grid looks generous and matches screenshot proportions
        val rowHeightPx = dp(82)
        val dividerPx = 1

        binding.calendarGridContainer.removeAllViews()
        var currentRow: LinearLayout? = null

        for (cellIndex in 0 until totalCells) {
            if (cellIndex % 7 == 0) {
                currentRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, rowHeightPx)
                }
                binding.calendarGridContainer.addView(currentRow)
                // Horizontal hairline divider under each week row
                binding.calendarGridContainer.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, dividerPx)
                    setBackgroundColor(borderColor)
                })
            }

            val cellY = cellCal.get(Calendar.YEAR)
            val cellM = cellCal.get(Calendar.MONTH)
            val cellD = cellCal.get(Calendar.DAY_OF_MONTH)
            val inCurrentMonth = (cellY == calendarYear && cellM == calendarMonth)
            val isToday = (cellY == todayY && cellM == todayM && cellD == todayD)
            val isSundayColumn = orderedWeekdays[cellIndex % 7] == "Sun"
            val cellKey = cellY * 10000 + cellM * 100 + cellD
            val dayTx = byDayKey[cellKey].orEmpty()

            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setPadding(0, 0, dp(3), dp(4))
                setBackgroundColor(surfaceColor)
                alpha = if (inCurrentMonth) 1f else 0.42f
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedCalendarDayOfMonth = cellD
                    if (!inCurrentMonth) {
                        calendarYear = cellY
                        calendarMonth = cellM
                        renderMonthlyCalendar()
                    }
                    showCalendarDaySheet(cellY, cellM, cellD)
                }
            }

            // Day number header (shows "M/1" on the 1st of any month, soft pill band on today)
            val dayLabelText = if (cellD == 1) "${cellM + 1}/1" else cellD.toString()
            val dayHeader = TextView(this).apply {
                text = dayLabelText
                textSize = 11.5f
                maxLines = 1
                setPadding(dp(4), dp(2), dp(4), dp(2))
                setTypeface(typeface, if (isToday) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    when {
                        isSundayColumn -> redColor
                        else -> textColor
                    }
                )
                if (isToday) {
                    setBackgroundColor(
                        Color.argb(if (isDark) 75 else 50, Color.red(accent), Color.green(accent), Color.blue(accent))
                    )
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            cell.addView(dayHeader)

            // Spacer pushes amounts cleanly to the bottom-right corner of the cell
            cell.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
            })

            if (dayTx.isNotEmpty()) {
                var dayInc = 0L
                var dayExp = 0L
                for (tx in dayTx) {
                    when (tx.type) {
                        "Income" -> dayInc += tx.lkrAmountMinor
                        "Expense" -> dayExp += tx.lkrAmountMinor
                    }
                }
                val dayNet = dayInc - dayExp
                cell.addView(TextView(this).apply {
                    text = compactMinorLabel(dayInc)
                    textSize = 9.5f
                    maxLines = 1
                    gravity = Gravity.END
                    setTextColor(greenColor)
                })
                cell.addView(TextView(this).apply {
                    text = if (dayExp > 0L) "- ${compactMinorLabel(dayExp)}" else "0"
                    textSize = 9.5f
                    maxLines = 1
                    gravity = Gravity.END
                    setTextColor(redColor)
                })
                cell.addView(TextView(this).apply {
                    text = if (dayNet < 0L) "- ${compactMinorLabel(-dayNet)}" else compactMinorLabel(dayNet)
                    textSize = 9.5f
                    maxLines = 1
                    gravity = Gravity.END
                    setTypeface(typeface, Typeface.NORMAL)
                    setTextColor(textColor)
                })
            }

            currentRow?.addView(cell)
            if (cellIndex % 7 < 6) {
                currentRow?.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dividerPx, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(borderColor)
                })
            }
            cellCal.add(Calendar.DAY_OF_MONTH, 1)
        }

        binding.calendarSelectedDayBanner.text = ""
        binding.calendarSelectedDayBanner.visibility = View.GONE
    }

    /**
     * Rounded-top daily transaction sheet opened when tapping any calendar cell,
     * matching the reference layout: bold date + daily total header, circular category
     * icons, wallet subtitle, colored amount + time, and `<` | `Add` | `>` footer.
     */
    private fun showCalendarDaySheet(initialYear: Int, initialMonth: Int, initialDay: Int) {
        val rootGroup = binding.root as? ViewGroup ?: return
        var curYear = initialYear
        var curMonth = initialMonth
        var curDay = initialDay

        val surfaceColor = ContextCompat.getColor(this, R.color.rss_surface)
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)
        val greenColor = Color.parseColor("#16A34A")
        val redColor = Color.parseColor("#DC2626")
        val colorTheme = ThemeManager.getColorTheme(this)

        lateinit var overlayHandle: IconColorPickerHelper.FullScreenOverlayHandle
        overlayHandle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = rootGroup,
            activeOverlays = activeOverlays,
            title = "Daily Transactions",
            screenTag = "calendar_day_fullscreen",
            elevationDp = 36f
        )
        overlayHandle.content.setPadding(0, 0, 0, dp(24))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
        }
        val dateTitleView = TextView(this).apply {
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
        }
        val dailyTotalView = TextView(this).apply {
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textColor)
            gravity = Gravity.END
        }
        headerRow.addView(dateTitleView, LinearLayout.LayoutParams(0, -2, 1f))
        headerRow.addView(dailyTotalView, LinearLayout.LayoutParams(-2, -2))
        root.addView(headerRow)

        root.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
            setBackgroundColor(borderColor)
        })

        val listHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        root.addView(listHost)

        root.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
            setBackgroundColor(borderColor)
        })

        // Footer bar: <  [  Add  ]  >
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(14))
        }
        val prevBtn = TextView(this).apply {
            text = "‹"
            textSize = 30f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        val addBtn = TextView(this).apply {
            text = "Add"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(colorTheme.onAccent)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(colorTheme.accent)
            }
            layoutParams = LinearLayout.LayoutParams(dp(116), dp(42))
        }
        val nextBtn = TextView(this).apply {
            text = "›"
            textSize = 30f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        footer.addView(prevBtn)
        footer.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        footer.addView(addBtn)
        footer.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        footer.addView(nextBtn)
        root.addView(footer)

        val dateFmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())

        fun bindDay() {
            val dayCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, curYear)
                set(Calendar.MONTH, curMonth)
                set(Calendar.DAY_OF_MONTH, curDay)
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            dateTitleView.text = dateFmt.format(dayCal.time)

            val allTx = if (dbTransactions.isNotEmpty() || recentTransactions.isEmpty()) {
                dbTransactions
            } else {
                recentTransactions.map { it.toEntity() }
            }
            val tmp = Calendar.getInstance()
            val dayTx = allTx.filter { tx ->
                tmp.timeInMillis = tx.date
                tmp.get(Calendar.YEAR) == curYear &&
                    tmp.get(Calendar.MONTH) == curMonth &&
                    tmp.get(Calendar.DAY_OF_MONTH) == curDay
            }.sortedByDescending { it.date }

            var dayInc = 0L
            var dayExp = 0L
            for (tx in dayTx) {
                when (tx.type) {
                    "Income" -> dayInc += tx.lkrAmountMinor
                    "Expense" -> dayExp += tx.lkrAmountMinor
                }
            }
            val dayNet = dayInc - dayExp
            dailyTotalView.text = if (dayNet < 0L) "-${formatLkrMinor(-dayNet)}" else formatLkrMinor(dayNet)

            listHost.removeAllViews()
            if (dayTx.isEmpty()) {
                listHost.addView(TextView(this).apply {
                    text = "No transactions on this day"
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(mutedColor)
                    setPadding(0, dp(34), 0, dp(34))
                })
            } else {
                dayTx.forEach { tx ->
                    val badgeKey = if (tx.type == "Transfer") "Transfer" else tx.category
                    val badge = CategoryIconHelper.badgeForCategory(badgeKey, this)
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(9), 0, dp(9))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            overlayHandle.dismiss()
                            showTransactionActionSheet(tx)
                        }
                    }
                    row.addView(TextView(this).apply {
                        text = badge.emoji
                        textSize = 17f
                        gravity = Gravity.CENTER
                        background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
                    })

                    val mid = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    mid.addView(TextView(this).apply {
                        text = tx.description.ifBlank { tx.category.ifBlank { tx.type } }
                        textSize = 15f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(textColor)
                    })
                    val walletSubRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val walletName = tx.wallet.ifBlank { "Cash" }
                    walletSubRow.addView(
                        WalletIconHelper.createWalletIconView(
                            context = this,
                            walletName = walletName.substringBefore("→").trim(),
                            sizeDp = 16
                        ).apply {
                            (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(5)
                        }
                    )
                    walletSubRow.addView(TextView(this).apply {
                        text = walletName
                        textSize = 12.5f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(mutedColor)
                    })
                    mid.addView(walletSubRow)

                    val right = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.END
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) }
                    }
                    val sign = WalletIntegrationHelper.displaySign(tx.type)
                    val amountText = when {
                        sign == "-" -> "-${formatLkrMinor(tx.lkrAmountMinor)}"
                        sign == "+" -> "+${formatLkrMinor(tx.lkrAmountMinor)}"
                        else -> formatLkrMinor(tx.lkrAmountMinor)
                    }
                    val amountColor = when (WalletIntegrationHelper.walletMovementSign(tx.type)) {
                        1L -> greenColor
                        -1L -> redColor
                        else -> textColor
                    }
                    right.addView(TextView(this).apply {
                        text = amountText
                        textSize = 15f
                        setTypeface(typeface, Typeface.NORMAL)
                        setTextColor(amountColor)
                        gravity = Gravity.END
                    })
                    right.addView(TextView(this).apply {
                        text = timeFmt.format(Date(tx.date))
                        textSize = 12f
                        setTextColor(mutedColor)
                        gravity = Gravity.END
                    })

                    row.addView(mid)
                    row.addView(right)
                    listHost.addView(row)
                }
            }

        }

        prevBtn.setOnClickListener {
            val c = Calendar.getInstance().apply {
                set(curYear, curMonth, curDay)
                add(Calendar.DAY_OF_MONTH, -1)
            }
            curYear = c.get(Calendar.YEAR)
            curMonth = c.get(Calendar.MONTH)
            curDay = c.get(Calendar.DAY_OF_MONTH)
            if (curYear != calendarYear || curMonth != calendarMonth) {
                calendarYear = curYear
                calendarMonth = curMonth
                renderMonthlyCalendar()
            }
            bindDay()
        }
        nextBtn.setOnClickListener {
            val c = Calendar.getInstance().apply {
                set(curYear, curMonth, curDay)
                add(Calendar.DAY_OF_MONTH, 1)
            }
            curYear = c.get(Calendar.YEAR)
            curMonth = c.get(Calendar.MONTH)
            curDay = c.get(Calendar.DAY_OF_MONTH)
            if (curYear != calendarYear || curMonth != calendarMonth) {
                calendarYear = curYear
                calendarMonth = curMonth
                renderMonthlyCalendar()
            }
            bindDay()
        }
        addBtn.setOnClickListener {
            val now = Calendar.getInstance()
            val selectedCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, curYear)
                set(Calendar.MONTH, curMonth)
                set(Calendar.DAY_OF_MONTH, curDay)
                set(Calendar.HOUR_OF_DAY, now.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, now.get(Calendar.MINUTE))
                set(Calendar.SECOND, now.get(Calendar.SECOND))
                set(Calendar.MILLISECOND, 0)
            }
            overlayHandle.dismiss()
            addTransactionLauncher.launch(
                Intent(this, AddTransactionActivity::class.java).apply {
                    putExtra(AddTransactionActivity.EXTRA_INITIAL_DATE_MILLIS, selectedCal.timeInMillis)
                }
            )
        }

        bindDay()
        overlayHandle.content.addView(root)
    }

    private fun compactMinorLabel(minor: Long): String {
        val value = BigDecimal.valueOf(minor, 2)
        val df = java.text.DecimalFormat("#,##0.##")
        return df.format(value)
    }

    private fun setupReportsControls() {
        binding.reportsPeriodPrev.setOnClickListener { stepPeriod(-1) }
        binding.reportsPeriodNext.setOnClickListener { stepPeriod(+1) }
        binding.reportsPeriodSelector.setOnClickListener { showPeriodPicker() }
        binding.reportsFilterButton.setOnClickListener { showPeriodPicker() }
        binding.reportsTrendToggle.setOnClickListener {
            reportTrendType = if (reportTrendType == "Expense") "Income" else "Expense"
            binding.reportsTrendToggle.text = if (reportTrendType == "Expense") "Expenses ⇄" else "Income ⇄"
            renderReports()
        }
        binding.reportsRankingToggle.setOnClickListener {
            reportRankingType = if (reportRankingType == "Expense") "Income" else "Expense"
            binding.reportsRankingToggle.text = if (reportRankingType == "Expense") "Expenses ⇄" else "Income ⇄"
            renderReports()
        }
        binding.reportsScopePill.setOnClickListener {
            reportRankingByWallet = !reportRankingByWallet
            binding.reportsScopePill.text = if (reportRankingByWallet) "By Wallet ⇄" else "By Category ⇄"
            renderReports()
        }
        binding.reportsVisibilityToggle.setOnClickListener { toggleAmountVisibility() }
        setupReportsStickyHeader()
    }

    /**
     * Single-card Normal <-> Sticky balance header transition on the Statistics tab,
     * matching the Transactions screen with zero card overlap and zero layout flicker.
     */
    private fun setupReportsStickyHeader() {
        val scroll = binding.reportsScroll
        val header = binding.reportsStickyHeader
        val scrollContent = binding.reportsScrollContent
        val normalCard = binding.reportsHeroBalanceCard
        val stickyCard = binding.reportsStickyCompactCard
        val slidePx = dp(10).toFloat()
        val collapseStartPx = dp(4).toFloat()
        val baseCollapseRangePx = dp(64).toFloat().coerceAtLeast(1f)
        val interpolator = FastOutSlowInInterpolator()

        normalCard.pivotY = 0f
        stickyCard.pivotY = 0f
        normalCard.visibility = View.VISIBLE
        normalCard.alpha = 1f
        normalCard.translationY = 0f
        normalCard.scaleX = 1f
        normalCard.scaleY = 1f
        stickyCard.visibility = View.GONE
        stickyCard.alpha = 0f
        stickyCard.translationY = 0f
        stickyCard.scaleX = 1f
        stickyCard.scaleY = 1f

        var isSticky = false
        var lastElevated = false
        var lastHeaderHeight = 0

        fun applyScroll(scrollY: Int) {
            val maxScrollPx = if (scroll.height > 0 && scrollContent.height > 0) {
                (scrollContent.height - scroll.height).coerceAtLeast(0)
            } else {
                0
            }
            val progress = if (maxScrollPx in 1 until dp(16)) {
                0f
            } else {
                val effectiveRangePx = if (maxScrollPx in dp(16)..dp(68)) {
                    (maxScrollPx - collapseStartPx).coerceAtLeast(dp(12).toFloat())
                } else {
                    baseCollapseRangePx
                }
                ((scrollY - collapseStartPx) / effectiveRangePx).coerceIn(0f, 1f)
            }
            isSticky = progress >= 0.5f

            if (progress <= 0.01f) {
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (stickyCard.visibility != View.GONE) stickyCard.visibility = View.GONE
                normalCard.alpha = 1f
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                stickyCard.alpha = 0f
                stickyCard.translationY = 0f
                stickyCard.scaleX = 1f
                stickyCard.scaleY = 1f
            } else if (progress >= 0.99f) {
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (stickyCard.visibility != View.VISIBLE) stickyCard.visibility = View.VISIBLE
                normalCard.alpha = 0f
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                stickyCard.alpha = 1f
                stickyCard.translationY = 0f
                stickyCard.scaleX = 1f
                stickyCard.scaleY = 1f
            } else if (progress < 0.5f) {
                val phase = (progress / 0.5f).coerceIn(0f, 1f)
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (stickyCard.visibility != View.GONE) stickyCard.visibility = View.GONE
                normalCard.alpha = 1f - phase
                normalCard.translationY = -slidePx * phase
                val s = 1f - 0.03f * phase
                normalCard.scaleX = s
                normalCard.scaleY = s
                stickyCard.alpha = 0f
            } else {
                val phase = ((progress - 0.5f) / 0.5f).coerceIn(0f, 1f)
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (stickyCard.visibility != View.VISIBLE) stickyCard.visibility = View.VISIBLE
                stickyCard.alpha = phase
                stickyCard.translationY = slidePx * (1f - phase)
                val s = 0.97f + 0.03f * phase
                stickyCard.scaleX = s
                stickyCard.scaleY = s
                normalCard.alpha = 0f
            }

            val elevated = scrollY > 4
            if (elevated != lastElevated) {
                lastElevated = elevated
                header.animate().cancel()
                header.animate()
                    .translationZ(if (elevated) dp(2).toFloat() else 0f)
                    .setDuration(140L)
                    .setInterpolator(interpolator)
                    .start()
            }
        }

        fun syncPadding() {
            val h = header.height
            if (h <= 0 || h == lastHeaderHeight) return
            if (!isSticky && scroll.scrollY <= dp(12)) {
                lastHeaderHeight = h
                scrollContent.setPadding(
                    scrollContent.paddingLeft,
                    h,
                    scrollContent.paddingRight,
                    scrollContent.paddingBottom
                )
            }
        }

        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncPadding() }
        header.post {
            syncPadding()
            applyScroll(scroll.scrollY)
        }
        scroll.setOnScrollChangeListener { _, _, scrollY, _, _ -> applyScroll(scrollY) }
    }

    private fun setupAccountsControls() {
        walletViewMode = prefs.getString("wallet_view_mode", "grid") ?: "grid"
        binding.accountsVisibilityToggle.setOnClickListener { toggleAmountVisibility() }
        binding.addWalletButton.setOnClickListener { openAddWalletScreen(null) }
        binding.walletsViewGridBtn.setOnClickListener { setWalletViewMode("grid") }
        binding.walletsViewListBtn.setOnClickListener { setWalletViewMode("tree") }
        binding.walletsViewListLabel.text = "TREE"
        if (walletViewMode == "list") {
            walletViewMode = "tree"
            prefs.edit().putString("wallet_view_mode", "tree").apply()
        }
        binding.walletsViewIconBtn.setOnClickListener { setWalletViewMode("icon") }
        walletDensityMode = prefs.getString("wallet_density_mode", "full") ?: "full"
        val switcher = binding.walletsViewGridBtn.parent as? ViewGroup
        if (switcher != null) {
            val walletModes = listOf("grid", "tree", "icon")
            SwipeTabNavigator.attachOptionBar(
                bar = switcher,
                selectedIndexProvider = { walletModes.indexOf(walletViewMode).coerceAtLeast(0) },
                tabCount = walletModes.size
            ) { nextIdx ->
                setWalletViewMode(walletModes[nextIdx])
            }
        }
        val header = switcher?.parent as? ViewGroup
        walletsDensityToggle = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            isClickable = true
            isFocusable = true
            contentDescription = "Change wallet display density"
            setOnClickListener {
                walletDensityMode = if (walletDensityMode == "full") "compact" else "full"
                prefs.edit().putString("wallet_density_mode", walletDensityMode).apply()
                updateWalletDensityToggle()
                renderAccounts()
            }
        }
        if (header != null && switcher != null) {
            val index = header.indexOfChild(switcher)
            header.addView(walletsDensityToggle, index + 1)
        }
        updateWalletDensityToggle()
        setupWalletBalanceCardCollapse()
        updateWalletViewModeButtons()
    }

    /**
     * Flicker-proof pinned header overlay for the Wallets screen: dynamically syncs
     * ScrollView content top padding from the un-scrolled header height and performs
     * a smooth two-phase single-card swap between normal and sticky cards so ScrollView
     * bounds never oscillate and both cards never appear together.
     */
    private fun setupWalletBalanceCardCollapse() {
        val scroll = binding.accountsWalletScroll
        val header = binding.accountsStickyHeader
        val scrollContent = binding.accountsWalletScrollContent
        val normalCard = binding.accountsBalanceCard
        val stickyCard = binding.accountsStickyCompactCard
        val slidePx = dp(10).toFloat()
        val collapseStartPx = dp(4).toFloat()
        val baseCollapseRangePx = dp(64).toFloat().coerceAtLeast(1f)
        val interpolator = androidx.interpolator.view.animation.FastOutSlowInInterpolator()

        normalCard.pivotY = 0f
        stickyCard.pivotY = 0f
        normalCard.visibility = View.VISIBLE
        normalCard.alpha = 1f
        normalCard.translationY = 0f
        normalCard.scaleX = 1f
        normalCard.scaleY = 1f
        stickyCard.visibility = View.GONE
        stickyCard.alpha = 0f
        stickyCard.translationY = 0f
        stickyCard.scaleX = 1f
        stickyCard.scaleY = 1f

        var isSticky = false
        var lastElevated = false
        var lastHeaderHeight = 0

        fun applyScroll(scrollY: Int) {
            val maxScrollPx = if (scroll.height > 0 && scrollContent.height > 0) {
                (scrollContent.height - scroll.height).coerceAtLeast(0)
            } else {
                0
            }
            val progress = if (maxScrollPx in 1 until dp(16)) {
                0f
            } else {
                val effectiveRangePx = if (maxScrollPx in dp(16)..dp(68)) {
                    (maxScrollPx - collapseStartPx).coerceAtLeast(dp(12).toFloat())
                } else {
                    baseCollapseRangePx
                }
                ((scrollY - collapseStartPx) / effectiveRangePx).coerceIn(0f, 1f)
            }
            isSticky = progress >= 0.5f

            if (progress <= 0.01f) {
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (stickyCard.visibility != View.GONE) stickyCard.visibility = View.GONE
                normalCard.alpha = 1f
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                stickyCard.alpha = 0f
                stickyCard.translationY = 0f
                stickyCard.scaleX = 1f
                stickyCard.scaleY = 1f
            } else if (progress >= 0.99f) {
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (stickyCard.visibility != View.VISIBLE) stickyCard.visibility = View.VISIBLE
                normalCard.alpha = 0f
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                stickyCard.alpha = 1f
                stickyCard.translationY = 0f
                stickyCard.scaleX = 1f
                stickyCard.scaleY = 1f
            } else if (progress < 0.5f) {
                val phase = (progress / 0.5f).coerceIn(0f, 1f)
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (stickyCard.visibility != View.GONE) stickyCard.visibility = View.GONE
                normalCard.alpha = 1f - phase
                normalCard.translationY = -slidePx * phase
                val s = 1f - 0.03f * phase
                normalCard.scaleX = s
                normalCard.scaleY = s
                stickyCard.alpha = 0f
            } else {
                val phase = ((progress - 0.5f) / 0.5f).coerceIn(0f, 1f)
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (stickyCard.visibility != View.VISIBLE) stickyCard.visibility = View.VISIBLE
                stickyCard.alpha = phase
                stickyCard.translationY = slidePx * (1f - phase)
                val s = 0.97f + 0.03f * phase
                stickyCard.scaleX = s
                stickyCard.scaleY = s
                normalCard.alpha = 0f
            }

            val elevated = scrollY > 4
            if (elevated != lastElevated) {
                lastElevated = elevated
                header.animate().cancel()
                header.animate()
                    .translationZ(if (elevated) dp(2).toFloat() else 0f)
                    .setDuration(140L)
                    .setInterpolator(interpolator)
                    .start()
            }
        }

        fun syncPadding() {
            val h = header.height
            if (h <= 0 || h == lastHeaderHeight) return
            if (!isSticky && scroll.scrollY <= dp(12)) {
                lastHeaderHeight = h
                scrollContent.setPadding(
                    scrollContent.paddingLeft,
                    h,
                    scrollContent.paddingRight,
                    scrollContent.paddingBottom
                )
            }
        }

        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncPadding() }
        header.post {
            syncPadding()
            applyScroll(scroll.scrollY)
        }
        scroll.setOnScrollChangeListener { _, _, scrollY, _, _ -> applyScroll(scrollY) }
    }

    private fun openAddWalletScreen(existing: Wallet?) {
        val intent = Intent(this, AddWalletActivity::class.java).apply {
            if (existing != null) {
                putExtra(AddWalletActivity.EXTRA_WALLET_NAME, existing.name)
            }
        }
        addWalletLauncher.launch(intent)
    }

    private fun setWalletViewMode(mode: String) {
        walletViewMode = mode
        prefs.edit().putString("wallet_view_mode", mode).apply()
        updateWalletViewModeButtons()
        renderAccounts()
    }

    private fun updateWalletDensityToggle() {
        if (!::walletsDensityToggle.isInitialized) return
        walletsDensityToggle.text = if (walletDensityMode == "compact") "Compact" else "Full"
        walletsDensityToggle.setTextColor(ContextCompat.getColor(this, R.color.rss_text))
        val accent = ThemeManager.getColorTheme(this).accent
        walletsDensityToggle.background = GradientDrawable().apply {
            cornerRadius = dp(11).toFloat()
            setColor(CategoryIconHelper.softTintFromAccent(accent))
            setStroke(dp(1), Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
    }

    private fun updateWalletViewModeButtons() {
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val buttons = listOf(
            Triple(binding.walletsViewGridBtn, binding.walletsViewGridLabel, walletViewMode == "grid") to Color.parseColor("#0D8BFF"),
            Triple(binding.walletsViewListBtn, binding.walletsViewListLabel, walletViewMode == "tree") to Color.parseColor("#10B981"),
            Triple(binding.walletsViewIconBtn, binding.walletsViewIconLabel, walletViewMode == "icon") to Color.parseColor("#8B5CF6")
        )
        buttons.forEach { (entry, accent) ->
            val (btn, label, active) = entry
            btn.background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (active) CategoryIconHelper.softTintFromAccent(accent) else Color.argb(18, Color.red(accent), Color.green(accent), Color.blue(accent)))
                setStroke(dp(if (active) 2 else 1), Color.argb(if (active) 210 else 85, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            label.setTextColor(if (active) accent else mutedColor)
            label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun setupMineControls() {
        binding.appearanceEnabledSwitch.setOnCheckedChangeListener { _, enabled ->
            if (isUpdatingAppearanceUi) return@setOnCheckedChangeListener
            binding.root.post {
                if (!isFinishing && !isDestroyed &&
                    ThemeManager.isAppearanceEnabled(this) != enabled
                ) {
                    ThemeManager.setAppearanceEnabled(this, enabled)
                    updateAppearanceControls()
                }
            }
        }
        binding.appearanceLightPill.setOnClickListener { applyAppearanceChange(ThemeManager.APPEARANCE_LIGHT) }
        binding.appearanceDarkPill.setOnClickListener { applyAppearanceChange(ThemeManager.APPEARANCE_DARK) }
        binding.appearanceSystemPill.setOnClickListener { applyAppearanceChange(ThemeManager.APPEARANCE_SYSTEM) }

        binding.budgetsButton.setOnClickListener { showBudgetManager() }
        binding.savingsGoalsButton.setOnClickListener { showSavingsGoalManager() }
        binding.debtTrackingButton.setOnClickListener { showDebtTracker() }
        binding.recurringButton.setOnClickListener { showRecurringManager() }
        binding.moreCategoriesButton.setOnClickListener { showCategoryManager() }
        binding.smartMemoryButton.setOnClickListener { showSmartMemoryDialog() }
        binding.exportBackupButton.setOnClickListener { showBackupRestoreDialog() }
        binding.securityLockButton.setOnClickListener { showSecurityDialog() }
        binding.moreSettingsButton.setOnClickListener { startActivity(Intent(this, RssKitMenuActivity::class.java)) }
        binding.signOutButton.setOnClickListener { confirmSignOut() }
    }

    private fun confirmSignOut() {
        IconColorPickerHelper.showActionConfirm(
            context = this,
            icon = "🚪",
            title = "Sign Out",
            message = "Sign out of your account? Any pending changes will sync to RSS Core and remain safely saved.",
            confirmLabel = "Sign Out",
            danger = true
        ) {
            lifecycleScope.launch {
                if (RssCoreSyncManager.isAutoSyncEnabled(this@MainActivity) &&
                    RssCoreSyncManager.hasPendingLocalChanges(this@MainActivity)
                ) {
                    runCatching {
                        RssCoreSyncManager.syncWithRssCore(applicationContext, preferRemoteOnEmpty = false)
                    }
                }
                AuthAccountStore(this@MainActivity).signOut()
                startActivity(Intent(this@MainActivity, AuthActivity::class.java).apply {
                    putExtra(AuthActivity.EXTRA_INITIAL_MODE, AuthActivity.MODE_LOGIN)
                })
                finish()
            }
        }
    }

    private fun applyAppearanceChange(mode: String) {
        if (!ThemeManager.isAppearanceEnabled(this)) return
        if (ThemeManager.getAppearanceMode(this) == mode) {
            ThemeManager.applySavedAppearance(this)
            updateAppearanceControls()
            return
        }
        binding.root.post {
            if (!isFinishing && !isDestroyed && ThemeManager.isAppearanceEnabled(this) &&
                ThemeManager.getAppearanceMode(this) != mode
            ) {
                SecurityManager.markInternalRecreate()
                ThemeManager.setAppearanceMode(this, mode)
            }
        }
    }

    private fun applyActiveColorTheme() {
        val colorTheme = ThemeManager.getColorTheme(this)
        ThemeManager.applyFabTheme(binding.addTransactionFab, binding.addTransactionFabIcon)
        // Both Add Transaction entry points follow the selected app accent theme.
        binding.navAddCircle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colorTheme.accent)
        }
        ImageViewCompat.setImageTintList(binding.navAddIcon, ColorStateList.valueOf(colorTheme.onAccent))
        ThemeManager.applyAccentPill(binding.homeBudgetsChip)
        ThemeManager.applyAccentPill(binding.reportsTrendToggle)
        ThemeManager.applyAccentPill(binding.reportsRankingToggle)
        ThemeManager.applyAccentPill(binding.reportsScopePill)

        applyAddButtonLayoutMode()
        updateAppearanceControls()
        updateHomeViewModeUi()
        renderThemeSwatches()
        updateBottomNavAccent(colorTheme)
        if (chartsInitialized) {
            trendChartView.invalidate()
            pieChartView.invalidate()
        }
    }

    private fun updateBottomNavAccent(colorTheme: AppColorTheme) {
        val activeText = ContextCompat.getColor(this, R.color.rss_text)
        val mutedText = ContextCompat.getColor(this, R.color.rss_muted)

        val entries = listOf(
            Triple(binding.navHomeIcon, binding.navHomeLabel, currentTab == 0),
            Triple(binding.navReportsIcon, binding.navReportsLabel, currentTab == 1),
            Triple(binding.navAccountsIcon, binding.navAccountsLabel, currentTab == 2),
            Triple(binding.navSettingsIcon, binding.navSettingsLabel, false),
            Triple(binding.navMoreIcon, binding.navMoreLabel, currentTab == 3)
        )
        entries.forEach { (icon, label, active) ->
            // Preserve multi-color vector icons instead of overwriting with flat monochrome tint
            ImageViewCompat.setImageTintList(icon, null)
            icon.alpha = if (active) 1f else 0.78f
            icon.background = if (active) {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(46, Color.red(colorTheme.accent), Color.green(colorTheme.accent), Color.blue(colorTheme.accent)))
                    setStroke(dp(1), colorTheme.accent)
                }
            } else null
            icon.setPadding(dp(if (active) 3 else 1), dp(if (active) 3 else 1), dp(if (active) 3 else 1), dp(if (active) 3 else 1))
            label.setTextColor(if (active) activeText else mutedText)
            label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun updateAppearanceControls() {
        val enabled = ThemeManager.isAppearanceEnabled(this)
        val isDark = ThemeManager.isDarkActive(this)
        val mode = ThemeManager.getAppearanceMode(this)
        val colorTheme = ThemeManager.getColorTheme(this)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)

        isUpdatingAppearanceUi = true
        binding.appearanceEnabledSwitch.isChecked = enabled
        binding.appearanceEnabledSwitch.thumbTintList = ColorStateList.valueOf(
            if (enabled) colorTheme.accent else ContextCompat.getColor(this, R.color.rss_surface)
        )
        binding.appearanceEnabledSwitch.trackTintList = ColorStateList.valueOf(
            if (enabled) colorTheme.accentSoft(isDark) else ContextCompat.getColor(this, R.color.rss_card_border)
        )
        isUpdatingAppearanceUi = false

        binding.appearanceModeLabel.text = if (enabled) "Appearance On" else "Appearance Off"
        binding.appearanceModeOptions.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.appearanceModeDivider.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.homeAppearanceToggle.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.homeAppearanceToggle.text = if (isDark) "☀" else "☾"
        binding.homeAppearanceToggle.setTextColor(colorTheme.onAccent)
        binding.homeAppearanceToggle.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(colorTheme.accent)
        }
        binding.homeAppearanceToggle.contentDescription = if (isDark) {
            "Switch to light appearance"
        } else {
            "Switch to dark appearance"
        }

        val pills = listOf(
            ThemeManager.APPEARANCE_LIGHT to binding.appearanceLightPill,
            ThemeManager.APPEARANCE_DARK to binding.appearanceDarkPill,
            ThemeManager.APPEARANCE_SYSTEM to binding.appearanceSystemPill
        )
        pills.forEach { (key, pill) ->
            val selected = key == mode
            if (selected) {
                ThemeManager.applyAccentPill(pill)
                pill.setTypeface(null, Typeface.BOLD)
            } else {
                pill.setBackgroundResource(R.drawable.soft_pill)
                pill.setTextColor(mutedColor)
                pill.setTypeface(null, Typeface.NORMAL)
            }
        }
    }

    private fun renderThemeSwatches() {
        val currentTheme = ThemeManager.getColorTheme(this)
        binding.mineThemeLabel.text = currentTheme.displayName
        binding.mineThemeSwatches.removeAllViews()

        ThemeManager.AVAILABLE_THEMES.forEach { theme ->
            val selected = theme.id == currentTheme.id
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                isFocusable = true
                contentDescription = "${theme.displayName} theme"
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) }
                setOnClickListener {
                    ThemeManager.setColorTheme(this@MainActivity, theme.id)
                    applyActiveColorTheme()
                    updateMineBadge()
                    renderThemeSwatches()
                    Snackbar.make(binding.root, "Theme: ${theme.displayName}", Snackbar.LENGTH_SHORT).show()
                }
            }
            val swatch = TextView(this).apply {
                text = if (selected) "✓" else ""
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(theme.onAccent)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(theme.accent)
                    if (selected) {
                        setStroke(dp(3), ContextCompat.getColor(this@MainActivity, R.color.rss_text))
                    }
                }
            }
            val nameLabel = TextView(this).apply {
                text = theme.displayName.substringBefore(" ")
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, if (selected) R.color.rss_text else R.color.rss_muted))
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(0, dp(4), 0, 0)
            }
            col.addView(swatch)
            col.addView(nameLabel)
            binding.mineThemeSwatches.addView(col)
        }

        // Custom user-created palettes from Color Wheel or Theme Studio
        val customThemes = ThemeManager.getSavedCustomThemes(this)
        binding.mineCustomThemeSwatches.removeAllViews()
        if (customThemes.isNotEmpty()) {
            binding.mineCustomThemesScroll.visibility = View.VISIBLE
            customThemes.forEach { theme ->
                val selected = theme.id == currentTheme.id
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true
                    isFocusable = true
                    contentDescription = "${theme.displayName} theme"
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) }
                    setOnClickListener {
                        ThemeManager.setColorTheme(this@MainActivity, theme.id)
                        applyActiveColorTheme()
                        updateMineBadge()
                        renderThemeSwatches()
                        Snackbar.make(binding.root, "Theme: ${theme.displayName}", Snackbar.LENGTH_SHORT).show()
                    }
                    setOnLongClickListener {
                        IconColorPickerHelper.showActionConfirm(
                            context = this@MainActivity,
                            icon = "🎨",
                            title = theme.displayName,
                            message = "Delete or manage this custom theme palette?",
                            confirmLabel = "Delete",
                            danger = true
                        ) {
                            ThemeManager.deleteCustomTheme(this@MainActivity, theme.id)
                            if (currentTheme.id == theme.id) {
                                ThemeManager.setColorTheme(this@MainActivity, ThemeManager.AVAILABLE_THEMES.first().id)
                                applyActiveColorTheme()
                                updateMineBadge()
                            }
                            renderThemeSwatches()
                        }
                        true
                    }
                }
                val swatch = TextView(this).apply {
                    text = if (selected) "✓" else ""
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(theme.onAccent)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(theme.accent)
                        if (selected) {
                            setStroke(dp(3), ContextCompat.getColor(this@MainActivity, R.color.rss_text))
                        }
                    }
                }
                val nameLabel = TextView(this).apply {
                    text = theme.displayName.take(8)
                    textSize = 11f
                    setTextColor(ContextCompat.getColor(this@MainActivity, if (selected) R.color.rss_text else R.color.rss_muted))
                    setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setPadding(0, dp(4), 0, 0)
                }
                col.addView(swatch)
                col.addView(nameLabel)
                binding.mineCustomThemeSwatches.addView(col)
            }
        } else {
            binding.mineCustomThemesScroll.visibility = View.GONE
        }
    }

    private fun toggleAmountVisibility() {
        hideAmounts = !hideAmounts
        val iconRes = if (hideAmounts) R.drawable.ic_eye_off else R.drawable.ic_eye
        binding.homeVisibilityToggle.setImageResource(iconRes)
        binding.reportsVisibilityToggle.setImageResource(iconRes)
        binding.accountsVisibilityToggle.setImageResource(iconRes)
        renderDashboard()
        renderMonthlyCalendar()
        renderAccounts()
        renderReports()
        transactionAdapter.refreshFormatting()
    }

    private fun showPeriodPicker() {
        PeriodPickerBottomSheet.show(this, periodFilterState) { next ->
            periodFilterState = next
            updatePeriodHeaderLabels()
            renderDashboard()
            renderTransactions()
            renderReports()
        }
    }

    private fun stepPeriod(delta: Int) {
        if (periodFilterState.mode == PeriodMode.ALL || periodFilterState.mode == PeriodMode.CUSTOM) {
            showPeriodPicker()
            return
        }
        periodFilterState = periodFilterState.copy(offset = periodFilterState.offset + delta)
        updatePeriodHeaderLabels()
        renderDashboard()
        renderTransactions()
        renderReports()
    }

    private fun updatePeriodHeaderLabels() {
        val title = periodFilterState.displayTitle()
        val canStep = periodFilterState.mode != PeriodMode.ALL && periodFilterState.mode != PeriodMode.CUSTOM
        binding.homePeriodSelector.text = "$title ▾"
        binding.reportsPeriodSelector.text = "$title ▾"
        binding.reportsFilterButton.text = periodFilterState.mode.badgeText
        binding.homePeriodPrev.visibility = if (canStep) View.VISIBLE else View.GONE
        binding.homePeriodNext.visibility = if (canStep) View.VISIBLE else View.GONE
        binding.reportsPeriodPrev.alpha = if (canStep) 1f else 0.35f
        binding.reportsPeriodNext.alpha = if (canStep) 1f else 0.35f
    }

    private fun openFullSearchScreen() {
        val root = binding.root as? ViewGroup ?: return
        MainAnalyticsAndDetailHelper.showSearchOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            transactions = recentTransactions.map { it.toAnalyticsSnapshot() },
            categories = categoryNames(),
            wallets = walletNames(),
            initialPeriod = periodFilterState,
            hideAmounts = hideAmounts,
            formatMinor = ::formatMinor,
            onTransactionClick = { snap ->
                val match = recentTransactions.firstOrNull {
                    (snap.id > 0L && it.id == snap.id) ||
                        (it.timestampMillis == snap.timestampMillis && it.totalMinor == snap.totalMinor && it.description == snap.description)
                }?.toEntity() ?: Transaction(
                    id = snap.id,
                    amount = snap.totalMinor,
                    description = snap.description,
                    category = snap.category,
                    date = snap.timestampMillis,
                    type = snap.type,
                    count = 1L,
                    unitMinor = snap.totalMinor,
                    wallet = snap.wallet,
                    memo = snap.memo,
                    recurring = snap.recurring,
                    walletSplitsJson = snap.walletSplitsJson
                )
                showTransactionActionSheet(match)
            }
        )
    }

    private fun inSelectedPeriod(t: UiTransaction): Boolean = inSelectedPeriodMillis(t.timestampMillis)

    private fun refreshAllScreens() {
        recalculateFinancialState()
        // Avoid rebuilding hidden Reports, Accounts and More screens during every
        // foreground refresh. selectTab() renders each screen when it becomes visible.
        when (currentTab) {
            0 -> {
                renderDashboard()
                if (isCalendarMode) renderMonthlyCalendar()
                renderTransactions()
            }
            1 -> renderReports()
            2 -> renderAccounts()
            3 -> updateMineBadge()
        }
        updateSlideDrawerHeaderAndFooter()
    }

    private fun updateMineBadge() {
        val authStore = AuthAccountStore(this)
        val displayName = authStore.currentDisplayName()
        val email = authStore.currentEmail()
        binding.mineProfileTitle.text = displayName.ifBlank { "RSS Money Manager" }
        val cur = CurrencyManager.getSelectedCurrency(this)
        val themeName = ThemeManager.getColorTheme(this).displayName
        val appearance = ThemeManager.getAppearanceLabel(this)
        val emailPrefix = if (email.isNotBlank()) "$email\n" else ""
        binding.mineCurrencyBadge.text = "$emailPrefix${cur.code} (${cur.symbol}) • $themeName • $appearance"
    }

    private fun createPinRecoveryPage(title: String, subtitle: String): Pair<FrameLayout, LinearLayout> {
        val page = FrameLayout(this).apply {
            tag = "pin_recovery_fullscreen"
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(12, 22, 42), Color.rgb(31, 42, 78), Color.rgb(22, 31, 54))
            )
            isClickable = true
            isFocusable = true
            elevation = 90f
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(36), dp(24), dp(32))
        }
        content.addView(TextView(this).apply {
            text = "🔐"
            textSize = 42f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, dp(12), 0, dp(12))
        })
        content.addView(TextView(this).apply {
            text = title
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        })
        content.addView(TextView(this).apply {
            text = subtitle
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(211, 220, 239))
            setPadding(0, dp(10), 0, dp(24))
        })
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        (binding.root as? ViewGroup)?.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
        return page to content
    }

    private fun addRecoveryCard(content: LinearLayout, child: View) {
        val card = com.google.android.material.card.MaterialCardView(this).apply {
            radius = dp(18).toFloat()
            cardElevation = dp(2).toFloat()
            strokeWidth = dp(1)
            strokeColor = Color.rgb(78, 105, 155)
            setCardBackgroundColor(Color.rgb(248, 250, 255))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(16)
            }
        }
        card.addView(child)
        content.addView(card)
    }

    private fun recoveryButton(text: String, color: Int, action: (com.google.android.material.button.MaterialButton) -> Unit): com.google.android.material.button.MaterialButton =
        com.google.android.material.button.MaterialButton(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            cornerRadius = dp(15)
            backgroundTintList = ColorStateList.valueOf(color)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply {
                topMargin = dp(8)
                bottomMargin = dp(12)
            }
            setOnClickListener { action(this) }
        }

    private fun closePinRecoveryPage(page: View) {
        activeOverlays.remove(page)
        (binding.root as? ViewGroup)?.removeView(page)
    }

    private fun startForgotPinRecovery() {
        val account = AuthAccountStore(this)
        val (page, content) = createPinRecoveryPage(
            "Recover Your PIN",
            "Enter your registered email address to receive a verification code."
        )
        val emailCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        emailCard.addView(TextView(this).apply {
            text = "EMAIL ADDRESS"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(95, 112, 140))
        })
        val emailInput = EditText(this).apply {
            hint = "Enter your registered email"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine(true)
            textSize = 16f
            setTextColor(Color.rgb(25, 42, 72))
            setPadding(0, dp(8), 0, dp(4))
            tag = "forgot_pin_email_input"
        }
        emailCard.addView(emailInput, LinearLayout.LayoutParams(-1, dp(52)))
        addRecoveryCard(content, emailCard)
        content.addView(recoveryButton("SEND VERIFICATION CODE", Color.rgb(37, 99, 235)) { button ->
            val recoveryEmail = emailInput.text.toString().trim().lowercase(Locale.US)
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(recoveryEmail).matches()) {
                emailInput.error = "Enter a valid registered email address."
                return@recoveryButton
            }
            val registeredDeviceEmail = account.currentEmail().trim().lowercase(Locale.US)
            if (registeredDeviceEmail.isBlank() || recoveryEmail != registeredDeviceEmail) {
                emailInput.error = "Enter the email registered to this device."
                return@recoveryButton
            }
            button.isEnabled = false
            button.text = "SENDING CODE..."
            lifecycleScope.launch {
                val client = RssKitAccountClient(this@MainActivity)
                val result = withContext(Dispatchers.IO) {
                    client.requestOtp(recoveryEmail, account.currentDisplayName(), "reset_pin")
                }
                if (result.ok) {
                    closePinRecoveryPage(page)
                    showPinRecoveryOtpScreen(client, recoveryEmail)
                } else {
                    button.isEnabled = true
                    button.text = "SEND VERIFICATION CODE"
                    Snackbar.make(binding.root, result.message, Snackbar.LENGTH_LONG).show()
                }
            }
        })
        content.addView(recoveryButton("CANCEL", Color.rgb(91, 103, 124)) {
            closePinRecoveryPage(page)
        })
    }

    private fun showPinRecoveryOtpScreen(client: RssKitAccountClient, email: String) {
        val (page, content) = createPinRecoveryPage(
            "Verify Your Email",
            "Enter the six-digit security code sent to $email. The code expires in 10 minutes."
        )
        val otpInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "6-digit verification code"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(25, 42, 72))
            setHintTextColor(Color.rgb(130, 143, 164))
            filters = arrayOf(android.text.InputFilter.LengthFilter(6))
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        addRecoveryCard(content, otpInput)
        content.addView(recoveryButton("VERIFY CODE", Color.rgb(16, 160, 125)) { button ->
            val otp = otpInput.text.toString().trim()
            if (!otp.matches(Regex("\\d{6}"))) {
                otpInput.error = "Enter all 6 digits"
                return@recoveryButton
            }
            button.isEnabled = false
            button.text = "VERIFYING..."
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    client.verifyOtp(email, otp, "reset_pin")
                }
                if (!result.ok || result.resetToken.isBlank()) {
                    button.isEnabled = true
                    button.text = "VERIFY CODE"
                    Snackbar.make(binding.root, result.message.ifBlank { "Verification failed. Try again." }, Snackbar.LENGTH_LONG).show()
                } else {
                    closePinRecoveryPage(page)
                    showNewRecoveredPinScreen()
                }
            }
        })
        content.addView(recoveryButton("CANCEL", Color.rgb(91, 103, 124)) {
            closePinRecoveryPage(page)
        })
    }

    private fun showNewRecoveredPinScreen() {
        val security = SecurityManager.getInstance(this)
        val requiredLength = security.getPinLength()
        val (page, content) = createPinRecoveryPage(
            "Create a New PIN",
            "Email verified. Enter and confirm your new $requiredLength-digit PIN."
        )
        fun pinField(hint: String) = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            this.hint = hint
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(25, 42, 72))
            setHintTextColor(Color.rgb(130, 143, 164))
            filters = arrayOf(android.text.InputFilter.LengthFilter(requiredLength))
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        val first = pinField("New $requiredLength-digit PIN")
        val confirm = pinField("Confirm new PIN")
        addRecoveryCard(content, first)
        addRecoveryCard(content, confirm)
        content.addView(recoveryButton("SAVE NEW PIN", Color.rgb(124, 58, 237)) {
            val pin = first.text.toString()
            if (!pin.matches(Regex("\\d{$requiredLength}"))) {
                first.error = "PIN must contain exactly $requiredLength digits"
                return@recoveryButton
            }
            if (confirm.text.toString() != pin) {
                confirm.error = "PIN entries do not match"
                return@recoveryButton
            }
            if (!security.setPin(pin, requiredLength)) {
                Snackbar.make(binding.root, "Unable to save the new PIN. Please try again.", Snackbar.LENGTH_LONG).show()
                return@recoveryButton
            }
            isSessionUnlocked = true
            security.clearMinimized()
            security.clearBackgroundTimestamp()
            val lockRoot = binding.root as? ViewGroup
            lockRoot?.findViewWithTag<View>("pin_lock_overlay_root")?.let { lockOverlay ->
                activeOverlays.remove(lockOverlay)
                lockRoot.removeView(lockOverlay)
            }
            closePinRecoveryPage(page)
            Snackbar.make(binding.root, "PIN recovered and updated successfully.", Snackbar.LENGTH_LONG).show()
        })
        content.addView(recoveryButton("CANCEL", Color.rgb(91, 103, 124)) {
            closePinRecoveryPage(page)
        })
    }

    private fun checkPinProtection() {
        val security = SecurityManager.getInstance(this)
        if (!security.isPinEnabled()) return
        if (!security.hasUnlockedSession()) {
            isSessionUnlocked = false
        }

        if (security.shouldRequireUnlockOnResume(isSessionUnlocked)) {
            val root = binding.root as? ViewGroup ?: return
            // onStart / onResume can run more than once while a PIN/biometric prompt is
            // already visible. Reuse the existing lock surface instead of
            // stacking another non-dismissible overlay above it.
            val existingOverlay = root.findViewWithTag<View>("pin_lock_overlay_root")
            if (existingOverlay != null) {
                existingOverlay.bringToFront()
                return
            }
            isSessionUnlocked = false
            SecurityManager.processSessionUnlocked = false
            PinLockOverlay.show(
                context = this,
                root = root,
                titleText = "Enter Password",
                subtitleText = "",
                cancellable = false,
                allowBiometric = security.isBiometricEnabled(),
                onBiometricAuthenticated = {
                    isSessionUnlocked = true
                    security.markSessionUnlocked()
                    security.clearMinimized()
                    security.clearBackgroundTimestamp()
                },
                onForgotPin = { startForgotPinRecovery() },
                onPinEntered = { pin, dismiss, showError ->
                if (security.verifyPin(pin)) {
                    isSessionUnlocked = true
                    security.markSessionUnlocked()
                    security.clearMinimized()
                    security.clearBackgroundTimestamp()
                    dismiss()
                } else {
                    showError("Incorrect PIN. Please try again.")
                }
            }
            )
        } else if (isSessionUnlocked) {
            // A configured delay elapsed only while the app was backgrounded; reset
            // the timer once the user returns before the selected interval expires.
            security.clearMinimized()
        }
    }

    private fun renderDashboard() {
        updatePeriodHeaderLabels()
        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        val carryOver = prefs.getBoolean(RssKitMenuActivity.KEY_CARRY_OVER, false)
        val nowMs = System.currentTimeMillis()
        val range = periodFilterState.dateRangeMillis()
        val endMs = range?.second ?: nowMs

        val (includedAllWallets, includedNormalWallets, payableExclusionsLower) = includedWalletSets()
        var periodIncome = 0L
        var periodExpense = 0L
        var upToNormalMovementLkr = 0L

        for (tx in recentTransactions) {
            if (ignoreFuture && tx.timestampMillis > nowMs) continue
            val ts = tx.timestampMillis
            val inPeriod = range == null || ts in range.first..range.second
            val inUpToEnd = carryOver && periodFilterState.mode != PeriodMode.ALL && ts <= endMs
            if (!inPeriod && !inUpToEnd) continue

            when {
                tx.type.equals("Income", ignoreCase = true) || tx.type.equals("Expense", ignoreCase = true) -> {
                    val isIncome = tx.type.equals("Income", ignoreCase = true)
                    val (eligibleLkr, normalLkr) = eligibleLkrForTx(tx, includedAllWallets, includedNormalWallets)
                    if (inPeriod && eligibleLkr != 0L) {
                        if (isIncome) periodIncome = Math.addExact(periodIncome, eligibleLkr)
                        else periodExpense = Math.addExact(periodExpense, eligibleLkr)
                    }
                    if (inUpToEnd && normalLkr != 0L) {
                        upToNormalMovementLkr = Math.addExact(upToNormalMovementLkr, if (isIncome) normalLkr else -normalLkr)
                    }
                }
                tx.type.equals("Transfer", ignoreCase = true) -> {
                    if (inUpToEnd) {
                        val delta = eligibleTransferNormalLkr(tx, includedNormalWallets)
                        if (delta != 0L) {
                            upToNormalMovementLkr = Math.addExact(upToNormalMovementLkr, delta)
                        }
                    }
                }
                WalletIntegrationHelper.isDebtTransactionType(tx.type) -> {
                    // Debt movements affect carry-over wallet balances but NOT ordinary Income/Expense totals.
                    if (inUpToEnd) {
                        val (_, normalLkr) = eligibleLkrForTx(tx, includedAllWallets, includedNormalWallets)
                        if (normalLkr != 0L) {
                            val sign = WalletIntegrationHelper.walletMovementSign(tx.type)
                            upToNormalMovementLkr = Math.addExact(upToNormalMovementLkr, sign * normalLkr)
                        }
                    }
                }
            }
        }

        val netBalance = when {
            periodFilterState.mode == PeriodMode.ALL -> balanceMinor
            carryOver -> {
                val includedOpening = wallets
                    .filter { !it.excluded && !it.payLaterEnabled }
                    .sumOf { walletOpeningBalanceLkr(it) }
                val payableManager = PayableManager.getInstance(this).also { it.reloadFromPrefs() }
                val needsPayables = payableExclusionsLower.isNotEmpty() || payableManager.getAllPayments().isNotEmpty()
                val upToEntities = if (needsPayables) {
                    recentTransactions
                        .filter { !(ignoreFuture && it.timestampMillis > nowMs) && it.timestampMillis <= endMs }
                        .map { it.toEntity() }
                } else emptyList()
                val paidFromNormalLkr = if (needsPayables) {
                    payableManager.paidFromIncludedNormalWalletsLkr(includedNormalWallets, upToEntities)
                } else 0L
                val outstandingPayablesLkr = if (payableExclusionsLower.isNotEmpty()) {
                    payableManager.totalOutstandingLiabilityLkr(payableExclusionsLower, upToEntities)
                } else 0L
                includedOpening + upToNormalMovementLkr - paidFromNormalLkr - outstandingPayablesLkr
            }
            else -> periodIncome - periodExpense
        }

        val balDisplay = displayLkrMinor(netBalance)
        val balColor = ContextCompat.getColor(this, if (netBalance < 0L) R.color.rss_expense else R.color.rss_navy)
        val incDisplay = formatLkrMinor(periodIncome)
        val expDisplay = formatLkrMinor(periodExpense)
        val incomeExpensePalette = when (prefs.getString("cfg_income_expense_colors", "Green/Red")) {
            "Blue/Orange" -> "#2563EB" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }
        val incColor = Color.parseColor(incomeExpensePalette.first)
        val expColor = Color.parseColor(incomeExpensePalette.second)

        binding.balanceText.text = balDisplay
        binding.balanceText.setTextColor(balColor)
        binding.incomeText.text = incDisplay
        binding.expenseText.text = expDisplay
        binding.incomeText.setTextColor(incColor)
        binding.expenseText.setTextColor(expColor)

        // Keep dedicated Sticky Header Card synchronized
        binding.stickyBalanceText.text = balDisplay
        binding.stickyBalanceText.setTextColor(balColor)
        binding.stickyIncomeText.text = incDisplay
        binding.stickyExpenseText.text = expDisplay
        binding.stickyIncomeText.setTextColor(incColor)
        binding.stickyExpenseText.setTextColor(expColor)
        binding.homeDailyIncome.setTextColor(incColor)
        binding.homeDailyExpense.setTextColor(expColor)

        lastDisplayedStickyDayKey = Int.MIN_VALUE
        refreshStickyDateCallback?.invoke() ?: updateHomeDailySummary()
    }

    private fun formatStickyCompactAmount(minor: Long): String {
        if (hideAmounts) return "••••••"
        val exactAmount = BigDecimal.valueOf(kotlin.math.abs(minor), 2)
        val symbols = java.text.DecimalFormatSymbols(Locale.US)
        return java.text.DecimalFormat("#,##0.00", symbols).format(exactAmount)
    }

    private fun updateHomeDailySummary() {
        val visibleList = if (::transactionAdapter.isInitialized) transactionAdapter.currentList else emptyList()
        val day = Calendar.getInstance().apply {
            if (isCalendarMode && selectedCalendarDayOfMonth != null) {
                set(Calendar.YEAR, calendarYear)
                set(Calendar.MONTH, calendarMonth)
                set(Calendar.DAY_OF_MONTH, selectedCalendarDayOfMonth!!)
            } else {
                // Default to most recent visible transaction date if present
                val firstTx = visibleList.firstOrNull()
                if (firstTx != null) {
                    timeInMillis = firstTx.date
                }
            }
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMillis = day.timeInMillis
        day.add(Calendar.DAY_OF_MONTH, 1)
        val endMillis = day.timeInMillis - 1L

        var dailyIncome = 0L
        var dailyExpense = 0L
        if (!isCalendarMode && visibleList.isNotEmpty()) {
            visibleList.forEach { tx ->
                if (tx.date !in startMillis..endMillis) return@forEach
                when (tx.type) {
                    "Income" -> dailyIncome += tx.lkrAmountMinor
                    "Expense" -> dailyExpense += tx.lkrAmountMinor
                }
            }
        } else {
            recentTransactions.forEach { tx ->
                if (tx.timestampMillis !in startMillis..endMillis) return@forEach
                when (tx.type) {
                    "Income" -> dailyIncome += tx.lkrAmountMinor
                    "Expense" -> dailyExpense += tx.lkrAmountMinor
                }
            }
        }

        binding.homeDailyDate.text = stickyDateFormat.format(Date(startMillis)).uppercase(Locale.getDefault())
        binding.homeDailyIncome.text = "↗ ${formatStickyCompactAmount(dailyIncome)}"
        binding.homeDailyExpense.text = "↙ ${formatStickyCompactAmount(dailyExpense)}"
    }

    private fun computeActiveRenderDateRange(): Pair<Long, Long>? {
        if (!isCalendarMode) return periodFilterState.dateRangeMillis()
        val cal = Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, calendarYear)
            set(Calendar.MONTH, calendarMonth)
            set(Calendar.DAY_OF_MONTH, selectedCalendarDayOfMonth ?: 1)
        }
        val start = cal.timeInMillis
        if (selectedCalendarDayOfMonth != null) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        } else {
            cal.add(Calendar.MONTH, 1)
        }
        return start to (cal.timeInMillis - 1L)
    }

    private fun filterAndSortTransactions(
        source: List<Transaction>,
        range: Pair<Long, Long>?,
        query: String,
        descending: Boolean
    ): List<Transaction> {
        val hasQuery = query.isNotEmpty()
        val filtered = ArrayList<Transaction>(source.size)
        for (t in source) {
            if (range != null && t.date !in range.first..range.second) continue
            if (hasQuery) {
                val matchesQuery = t.description.contains(query, ignoreCase = true) ||
                    t.category.contains(query, ignoreCase = true) ||
                    t.wallet.contains(query, ignoreCase = true) ||
                    t.walletSplitsJson.contains(query, ignoreCase = true) ||
                    t.memo.contains(query, ignoreCase = true) ||
                    t.itemsJson.contains(query, ignoreCase = true)
                if (!matchesQuery) continue
            }
            filtered.add(t)
        }
        filtered.sortWith { left, right ->
            val dateOrder = if (descending) right.date.compareTo(left.date) else left.date.compareTo(right.date)
            if (dateOrder != 0) dateOrder else {
                val leftIsFee = WalletSplitHelper.isLinkedTransferFeeMemo(left.memo)
                val rightIsFee = WalletSplitHelper.isLinkedTransferFeeMemo(right.memo)
                when {
                    leftIsFee && !rightIsFee -> 1
                    !leftIsFee && rightIsFee -> -1
                    else -> left.id.compareTo(right.id)
                }
            }
        }
        return filtered
    }

    private fun applyRenderedTransactionsList(sorted: List<Transaction>) {
        binding.transactionCount.text = "${sorted.size} TRANSACTION${if (sorted.size == 1) "" else "S"}"
        binding.transactionsEmpty.visibility = if (!isCalendarMode && sorted.isEmpty()) View.VISIBLE else View.GONE
        binding.transactionsRecyclerView.visibility = if (!isCalendarMode && sorted.isNotEmpty()) View.VISIBLE else View.GONE
        updateHistorySortControl()
        lastDisplayedStickyDayKey = Int.MIN_VALUE
        scrolledDailyTotalsCacheKey = null
        transactionAdapter.submitList(ArrayList(sorted)) {
            binding.transactionsRecyclerView.invalidateItemDecorations()
            binding.transactionsRecyclerView.requestLayout()
            (binding.transactionsRecyclerView.parent as? View)?.requestLayout()
            if (pendingScrollToNewestOnAdd) {
                pendingScrollToNewestOnAdd = false
                binding.transactionsRecyclerView.scrollToPosition(0)
                binding.homeScreen.scrollTo(0, 0)
            }
            binding.transactionsRecyclerView.post {
                refreshStickyDateCallback?.invoke() ?: updateHomeDailySummary()
            }
        }
    }

    private fun renderTransactions() {
        updateHomeDailySummary()
        val query = currentSearchQuery.trim()
        val persistedSource = if (dbTransactions.isNotEmpty() || recentTransactions.isEmpty()) {
            dbTransactions
        } else {
            recentTransactions.map { it.toEntity() }
        }
        // Upcoming recurring rows are virtual previews only: they are not saved to Room,
        // do not affect balances/reports, and use negative IDs to prevent edit/delete actions.
        val nowMillis = System.currentTimeMillis()
        val schedules = RecurringTransactionManager.getInstance(this).getAll()
        val upcomingPreviews = if (schedules.isEmpty()) {
            emptyList()
        } else {
            schedules.flatMap { schedule -> RecurringSchedulePreview.build(schedule, nowMillis) }
        }
        val source = if (upcomingPreviews.isEmpty()) persistedSource else persistedSource + upcomingPreviews
        val activeRange = computeActiveRenderDateRange()
        val descending = historySortDescending
        val generation = ++renderTransactionsGeneration

        if (activeRange == null && query.isEmpty() && descending && upcomingPreviews.isEmpty() && dbTransactions.isNotEmpty()) {
            applyRenderedTransactionsList(persistedSource)
            return
        }

        if (source.size <= 150) {
            val sorted = filterAndSortTransactions(source, activeRange, query, descending)
            applyRenderedTransactionsList(sorted)
            return
        }

        lifecycleScope.launch {
            val sorted = withContext(Dispatchers.Default) {
                filterAndSortTransactions(source, activeRange, query, descending)
            }
            if (!isFinishing && !isDestroyed && generation == renderTransactionsGeneration) {
                applyRenderedTransactionsList(sorted)
            }
        }
    }

    private fun inSelectedPeriodMillis(timestampMillis: Long): Boolean =
        periodFilterState.matches(timestampMillis)

    private fun renderReports() {
        setupCharts()
        updatePeriodHeaderLabels()
        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        val nowMs = System.currentTimeMillis()
        val range = periodFilterState.dateRangeMillis()
        val rangeStart = range?.first

        val (includedAllWallets, includedNormalWallets, _) = includedWalletSets()
        var priorFlow = 0L
        var periodIncome = 0L
        var periodExpense = 0L
        val periodTx = ArrayList<UiTransaction>(recentTransactions.size.coerceAtMost(256))

        for (tx in recentTransactions) {
            if (ignoreFuture && tx.timestampMillis > nowMs) continue
            val ts = tx.timestampMillis
            val inPrior = rangeStart != null && ts < rangeStart
            val inPeriod = range == null || ts in range.first..range.second
            if (inPeriod) {
                periodTx.add(tx)
            }
            if (!inPrior && !inPeriod) continue
            when {
                tx.type.equals("Income", ignoreCase = true) || tx.type.equals("Expense", ignoreCase = true) -> {
                    val isIncome = tx.type.equals("Income", ignoreCase = true)
                    val (eligibleLkr, _) = eligibleLkrForTx(tx, includedAllWallets, includedNormalWallets)
                    if (inPrior && eligibleLkr != 0L) {
                        priorFlow = Math.addExact(priorFlow, if (isIncome) eligibleLkr else -eligibleLkr)
                    }
                    if (inPeriod && eligibleLkr != 0L) {
                        if (isIncome) periodIncome = Math.addExact(periodIncome, eligibleLkr)
                        else periodExpense = Math.addExact(periodExpense, eligibleLkr)
                    }
                }
                tx.type.equals("Transfer", ignoreCase = true) -> {
                    if (inPrior) {
                        val delta = eligibleTransferNormalLkr(tx, includedNormalWallets)
                        if (delta != 0L) {
                            priorFlow = Math.addExact(priorFlow, delta)
                        }
                    }
                }
                WalletIntegrationHelper.isDebtTransactionType(tx.type) -> {
                    // Debt movements affect prior wallet balance without inflating Income/Expense reports.
                    if (inPrior) {
                        val (eligibleLkr, _) = eligibleLkrForTx(tx, includedAllWallets, includedNormalWallets)
                        if (eligibleLkr != 0L) {
                            val sign = WalletIntegrationHelper.walletMovementSign(tx.type)
                            priorFlow = Math.addExact(priorFlow, sign * eligibleLkr)
                        }
                    }
                }
            }
        }

        val balanceSnapshot = computeWalletBalancesSnapshot(ignoreFuture, nowMs)
        // Statistic Tab Balance / Overview / Expense Structure Preview Cards (Screenshot 003248)
        val walletSnapshots = wallets.map { w ->
            val fallback = if (w.payLaterEnabled) 0L else w.openingMinor
            WalletSnapshot(
                name = w.name,
                type = w.type,
                openingMinor = w.openingMinor,
                excluded = w.excluded,
                currencyCode = w.currencyCode,
                icon = w.icon,
                color = w.color,
                currentBalanceMinor = balanceSnapshot.balanceFor(w.name) ?: fallback,
                bankLogoId = w.bankLogoId,
                payLaterEnabled = w.payLaterEnabled
            )
        }
        val includedOpening = wallets.filter { !it.excluded && !it.payLaterEnabled }.sumOf { walletOpeningBalanceLkr(it) }
        val openingPeriodMinor = includedOpening + priorFlow
        val endingPeriodMinor = openingPeriodMinor + periodIncome - periodExpense
        val netFlow = periodIncome - periodExpense

        val repPalette = when (prefs.getString("cfg_income_expense_colors", "Green/Red")) {
            "Blue/Orange" -> "#2563EB" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }
        val repIncColor = Color.parseColor(repPalette.first)
        val repExpColor = Color.parseColor(repPalette.second)
        val repBalColor = ContextCompat.getColor(
            this,
            if (endingPeriodMinor < 0L) R.color.rss_expense else R.color.rss_navy
        )
        val repBalDisplay = if (hideAmounts) "••••••" else formatMinor(endingPeriodMinor)
        val repIncDisplay = if (hideAmounts) "••••••" else formatMinor(periodIncome)
        val repExpDisplay = if (hideAmounts) "••••••" else formatMinor(periodExpense)
        val repOpeningDisplay = if (hideAmounts) "••••••" else formatMinor(openingPeriodMinor)
        val repNetPrefix = if (netFlow >= 0L) "+" else "-"
        val repNetDisplay = if (hideAmounts) "••••••" else formatMinor(kotlin.math.abs(netFlow))

        binding.reportsBalanceText.text = repBalDisplay
        binding.reportsBalanceText.setTextColor(repBalColor)
        binding.reportsIncomeText.text = repIncDisplay
        binding.reportsIncomeText.setTextColor(repIncColor)
        binding.reportsExpenseText.text = repExpDisplay
        binding.reportsExpenseText.setTextColor(repExpColor)
        binding.reportsOpeningText.text = "Opening: $repOpeningDisplay"

        binding.reportsStickyBalanceText.text = repBalDisplay
        binding.reportsStickyBalanceText.setTextColor(repBalColor)
        binding.reportsStickyIncomeText.text = repIncDisplay
        binding.reportsStickyIncomeText.setTextColor(repIncColor)
        binding.reportsStickyExpenseText.text = repExpDisplay
        binding.reportsStickyExpenseText.setTextColor(repExpColor)
        binding.reportsStickyNetText.text = "Net: $repNetPrefix$repNetDisplay"
        binding.reportsStickyNetText.setTextColor(if (netFlow >= 0L) repIncColor else repExpColor)

        MainAnalyticsAndDetailHelper.populateStatisticSummaryCards(
            context = this,
            container = binding.reportsStatisticCardsContainer,
            wallets = walletSnapshots,
            periodTx = periodTx.map { it.toAnalyticsSnapshot() },
            openingTotalMinor = openingPeriodMinor,
            endingTotalMinor = endingPeriodMinor,
            hideAmounts = hideAmounts,
            formatMinor = ::formatMinor,
            onOpenStructure = { openStructureScreen(initialWallet = null) },
            onCategoryClick = { catName ->
                openReportCategoryDetails(
                    categoryOrWalletName = catName,
                    isWallet = false,
                    txType = "Expense"
                )
            }
        )

        // 1. Trend Line Chart Card
        val trendTx = periodTx.filter { it.type == reportTrendType }
        val trendSummary = ReportAggregation.dailyTrendLkr(
            transactionType = reportTrendType,
            transactions = trendTx.map { tx ->
                ReportTransaction(
                    type = tx.type,
                    amountMinor = tx.totalMinor,
                    timestampMillis = tx.timestampMillis,
                    category = tx.category,
                    wallet = tx.wallet,
                    walletSplitsJson = tx.walletSplitsJson,
                    lkrAmountMinor = tx.lkrAmountMinor,
                    currencyCode = tx.currencyCode
                )
            }
        )
        val totalTrendMinor = trendSummary.totalMinor
        val groupedByDay = trendSummary.points.map { (day, amountMinor) ->
            day to BigDecimal.valueOf(amountMinor, 2).toDouble()
        }
        val avgMinor = trendSummary.averageDailyMinor
        val trendPrefix = if (reportTrendType == "Expense") "Expenses" else "Income"
        val lkrCurrency = CurrencyManager.findByCode("LKR")
        val formatLkr: (Long) -> String = { amount ->
            lkrCurrency?.let { CurrencyManager.formatMinorWithCurrency(this, amount, it) } ?: formatMinor(amount)
        }
        binding.reportsTrendTotal.text = "$trendPrefix (LKR): ${formatLkr(totalTrendMinor)}"
        binding.reportsTrendAvg.text = "Average (LKR): ${formatLkr(avgMinor)}"
        trendChartView.setData(groupedByDay, BigDecimal.valueOf(avgMinor, 2).toDouble())

        // 2. Category / Wallet Ranking + Pie Chart Card
        val rankTx = periodTx.filter { it.type == reportRankingType }
        val rankTotalMinor = rankTx.fold(0L) { total, tx -> Math.addExact(total, tx.lkrAmountMinor) }
        val grouped = if (reportRankingByWallet) {
            ReportAggregation.byWalletLkr(
                transactions = rankTx.map { tx ->
                    ReportTransaction(
                        type = tx.type,
                        amountMinor = tx.totalMinor,
                        timestampMillis = tx.timestampMillis,
                        category = tx.category,
                        wallet = tx.wallet,
                        walletSplitsJson = tx.walletSplitsJson,
                        lkrAmountMinor = tx.lkrAmountMinor,
                        currencyCode = tx.currencyCode
                    )
                },
                walletNames = walletNames()
            ).map { Triple(it.label, it.amountMinor, it.transactionCount) }
        } else {
            ReportAggregation.byCategory(
                transactions = rankTx.map { tx ->
                    ReportTransaction(
                        type = tx.type,
                        amountMinor = tx.totalMinor,
                        timestampMillis = tx.timestampMillis,
                        category = tx.category,
                        wallet = tx.wallet,
                        walletSplitsJson = tx.walletSplitsJson,
                        lkrAmountMinor = tx.lkrAmountMinor,
                        currencyCode = tx.currencyCode
                    )
                },
                transactionType = reportRankingType,
                useLkr = true
            ).map { Triple(it.label, it.amountMinor, it.transactionCount) }
        }

        val walletMetaMap = WalletIconHelper.loadSavedWalletMap(this)
        val slices = grouped.mapIndexed { idx, (label, minor, _) ->
            val badge = if (reportRankingByWallet) {
                WalletIconHelper.resolveBadge(this, label, walletMetaMap)
            } else {
                CategoryIconHelper.badgeForCategory(label, this)
            }
            CategoryPieChartView.Slice(
                label = label,
                value = BigDecimal.valueOf(minor, 2).toDouble(),
                color = badge.accentColor
            )
        }
        pieChartView.onSliceClick = { clickedLabel ->
            openReportCategoryDetails(
                categoryOrWalletName = clickedLabel,
                isWallet = reportRankingByWallet,
                txType = reportRankingType
            )
        }
        pieChartView.setSlices(slices)

        binding.reportsRankingContainer.removeAllViews()
        if (grouped.isEmpty()) {
            binding.reportsRankingContainer.addView(TextView(this).apply {
                text = "No ${reportRankingType.lowercase()} records for $selectedPeriod."
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(16), dp(12), dp(12))
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            })
            return
        }

        grouped.forEachIndexed { idx, (label, minor, count) ->
            val pct = if (rankTotalMinor > 0L) (minor.toDouble() / rankTotalMinor.toDouble()) * 100.0 else 0.0
            val badge = if (reportRankingByWallet) {
                WalletIconHelper.resolveBadge(this, label, walletMetaMap)
            } else {
                CategoryIconHelper.badgeForCategory(label, this)
            }
            val barColor = badge.accentColor

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    openReportCategoryDetails(
                        categoryOrWalletName = label,
                        isWallet = reportRankingByWallet,
                        txType = reportRankingType
                    )
                }
            }
            val iconCircle: View = if (reportRankingByWallet) {
                val meta = walletMetaMap[label.lowercase(Locale.ROOT)]
                WalletIconHelper.createWalletIconView(
                    context = this,
                    walletName = label,
                    walletType = meta?.type.orEmpty(),
                    icon = badge.emoji,
                    color = badge.accentColor,
                    bankLogoId = meta?.bankLogoId.orEmpty(),
                    sizeDp = 44,
                    metaMap = walletMetaMap
                ).apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(12)
                }
            } else {
                TextView(this).apply {
                    text = badge.emoji
                    textSize = 20f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
                    background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                }
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val topLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            topLine.addView(TextView(this).apply {
                text = "${idx + 1} $label"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            val sign = if (reportRankingType == "Expense") "-" else "+"
            topLine.addView(TextView(this).apply {
                text = if (hideAmounts) "••••" else "$sign${formatMinor(minor)}"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
            })
            body.addView(topLine)

            val subLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(2), 0, dp(5))
            }
            subLine.addView(TextView(this).apply {
                text = String.format(Locale.US, "%.1f%%", pct)
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            subLine.addView(TextView(this).apply {
                text = "$count bill${if (count == 1) "" else "s"}"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            })
            body.addView(subLine)

            val track = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(5))
                background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(ContextCompat.getColor(this@MainActivity, R.color.rss_pill_bg))
                }
            }
            val fill = View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(barColor)
                }
            }
            track.addView(fill, FrameLayout.LayoutParams(0, -1))
            track.post {
                val w = (track.width * (pct / 100.0)).toInt().coerceAtLeast(dp(6))
                fill.layoutParams = FrameLayout.LayoutParams(w, -1)
            }
            body.addView(track)

            row.addView(iconCircle)
            row.addView(body)
            binding.reportsRankingContainer.addView(row)
        }
    }

    private fun openAnalyticsTxActionSheet(snap: AnalyticsTxSnapshot) {
        val match = recentTransactions.firstOrNull {
            (snap.id > 0L && it.id == snap.id) ||
                (it.timestampMillis == snap.timestampMillis && it.totalMinor == snap.totalMinor && it.description == snap.description)
        }?.toEntity() ?: Transaction(
            id = snap.id,
            amount = snap.totalMinor,
            description = snap.description,
            category = snap.category,
            date = snap.timestampMillis,
            type = snap.type,
            count = 1L,
            unitMinor = snap.totalMinor,
            wallet = snap.wallet,
            memo = snap.memo,
            recurring = snap.recurring,
            walletSplitsJson = snap.walletSplitsJson
        )
        showTransactionActionSheet(match, showActions = true)
    }

    private fun openReportCategoryDetails(
        categoryOrWalletName: String,
        isWallet: Boolean,
        txType: String
    ) {
        val root = binding.root as? ViewGroup ?: return
        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        MainAnalyticsAndDetailHelper.showCategoryDetailOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            categoryOrWalletName = categoryOrWalletName,
            isWalletMode = isWallet,
            transactionType = txType,
            initialPeriod = periodFilterState,
            walletFilter = null,
            transactions = recentTransactions.map { it.toAnalyticsSnapshot() },
            ignoreFuture = ignoreFuture,
            hideAmounts = hideAmounts,
            formatMinor = ::formatMinor,
            onTransactionClick = ::openAnalyticsTxActionSheet
        )
    }

    private fun openStructureScreen(initialWallet: String?) {
        val root = binding.root as? ViewGroup ?: return
        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        MainAnalyticsAndDetailHelper.showStructureFullScreen(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            transactions = recentTransactions.map { it.toAnalyticsSnapshot() },
            wallets = walletNames(),
            initialPeriod = periodFilterState,
            initialWalletFilter = initialWallet,
            hideAmounts = hideAmounts,
            formatMinor = ::formatMinor,
            ignoreFuture = ignoreFuture,
            onTransactionClick = ::openAnalyticsTxActionSheet
        )
    }

    private fun formatWalletDisplayMinor(wallet: Wallet, minor: Long): String {
        if (hideAmounts) return "••••••"
        val cur = CurrencyManager.findByCode(wallet.currencyCode)
        return if (cur != null) CurrencyManager.formatMinorWithCurrency(this, minor, cur) else formatMinor(minor)
    }

    private fun walletIconView(
        wallet: Wallet,
        badge: CategoryBadge,
        sizeDp: Int,
        forceWhiteCircle: Boolean = false
    ): View = WalletIconHelper.createWalletIconView(
        context = this,
        walletName = wallet.name,
        walletType = wallet.type,
        icon = badge.emoji,
        color = badge.accentColor,
        bankLogoId = wallet.bankLogoId,
        sizeDp = sizeDp,
        forceWhiteCircle = forceWhiteCircle
    )

    private fun renderAccounts() {
        binding.accountsContainer.removeAllViews()
        updateWalletViewModeButtons()

        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        val nowMs = System.currentTimeMillis()
        val payableManager = PayableManager.getInstance(this).also { it.reloadFromPrefs() }
        val eligibleEntities = recentTransactions
            .filter { !(ignoreFuture && it.timestampMillis > nowMs) }
            .map { it.toEntity() }
        val balanceSnapshot = computeWalletBalancesSnapshot(ignoreFuture, nowMs)
        val balances = wallets.map { w ->
            val fallback = if (w.payLaterEnabled) 0L else w.openingMinor
            w to (balanceSnapshot.balanceFor(w.name) ?: fallback)
        }
        val includedWallets = balances.filter { !it.first.excluded }
        val summaryCurrencyCodes = includedWallets.map {
            effectiveWalletCurrencyCode(it.first)
        }.toSet()
        val singleSummaryCurrency = summaryCurrencyCodes.singleOrNull()
        fun aggregateBalanceMinor(rawBalance: Long, wallet: Wallet): Long {
            return if (singleSummaryCurrency != null) {
                rawBalance
            } else {
                WalletBalanceHelper.convertSignedMinorToLkr(
                    context = this,
                    signedMinor = rawBalance,
                    currencyCode = effectiveWalletCurrencyCode(wallet),
                    transactions = eligibleEntities
                )
            }
        }
        fun formatSummaryAmount(minor: Long): String = formatSingleOrLkrMinor(minor, singleSummaryCurrency)

        val includedNormalBalances = includedWallets.filter { !it.first.payLaterEnabled }
        val includedPayableBalances = includedWallets.filter { it.first.payLaterEnabled }
        val assetsMinor = includedNormalBalances.sumOf { (wallet, bal) ->
            val converted = aggregateBalanceMinor(bal, wallet)
            if (converted >= 0L) converted else 0L
        }
        val negativeWalletMinor = includedNormalBalances.sumOf { (wallet, bal) ->
            val converted = aggregateBalanceMinor(bal, wallet)
            if (converted < 0L) -converted else 0L
        }
        val payablesLiabilityMinor = includedPayableBalances.sumOf { (wallet, bal) ->
            val converted = aggregateBalanceMinor(bal, wallet)
            if (converted > 0L) converted else 0L
        }
        val borrowedDebtsMinor = DebtManager.getInstance(this).getTotalBorrowedMinor()
        val totalDebtsMinor = negativeWalletMinor + borrowedDebtsMinor + payablesLiabilityMinor
        val netAssetsMinor = assetsMinor - totalDebtsMinor

        binding.netAssetsText.text = formatSummaryAmount(netAssetsMinor)
        binding.netAssetsText.setTextColor(ContextCompat.getColor(this, if (netAssetsMinor < 0L) R.color.rss_expense else R.color.rss_text))
        binding.accountsBalanceSubtitle.text = if (payablesLiabilityMinor > 0L) {
            "${wallets.size} accounts connected • Payables: ${formatSummaryAmount(payablesLiabilityMinor)}"
        } else {
            "${wallets.size} accounts connected"
        }

        // Keep the AI Studio balance metrics in the sticky Wallet header consistent with Home.
        val (includedAllWallets, includedNormalWallets, _) = includedWalletSets()
        var allIncomeMinor = 0L
        var allExpenseMinor = 0L
        val walletIncomeMap = HashMap<String, Long>()
        val walletExpenseMap = HashMap<String, Long>()
        for (tx in recentTransactions) {
            if (ignoreFuture && tx.timestampMillis > nowMs) continue
            val isIncome = tx.type.equals("Income", ignoreCase = true)
            val isExpense = tx.type.equals("Expense", ignoreCase = true)
            if (!isIncome && !isExpense) continue
            val (eligibleLkr, _) = eligibleLkrForTx(tx, includedAllWallets, includedNormalWallets)
            if (eligibleLkr != 0L) {
                if (isIncome) allIncomeMinor = Math.addExact(allIncomeMinor, eligibleLkr)
                else allExpenseMinor = Math.addExact(allExpenseMinor, eligibleLkr)
            }
            val splits = WalletSplitHelper.parseSplits(tx.walletSplitsJson, tx.wallet, tx.totalMinor)
            for (split in splits) {
                val splitKey = split.wallet.trim().lowercase(Locale.ROOT)
                if (splitKey.isEmpty()) continue
                if (isIncome) {
                    walletIncomeMap[splitKey] = (walletIncomeMap[splitKey] ?: 0L) + split.amountMinor
                } else {
                    walletExpenseMap[splitKey] = (walletExpenseMap[splitKey] ?: 0L) + split.amountMinor
                }
            }
        }
        binding.accountsIncomeText.text = displayLkrMinor(allIncomeMinor)
        binding.accountsExpenseText.text = displayLkrMinor(allExpenseMinor)

        binding.assetsTotalText.text = formatSummaryAmount(assetsMinor)
        binding.debtsTotalText.text = if (totalDebtsMinor > 0L) "-${formatSummaryAmount(totalDebtsMinor)}" else formatSummaryAmount(0L)

        // Sync sticky compact card with identical wallet balance metrics
        binding.accountsStickyNetText.text = formatSummaryAmount(netAssetsMinor)
        binding.accountsStickyNetText.setTextColor(ContextCompat.getColor(this, if (netAssetsMinor < 0L) R.color.rss_expense else R.color.rss_text))
        binding.accountsStickyAssetsDebts.text = "Assets: ${formatSummaryAmount(assetsMinor)} • Debts: ${if (totalDebtsMinor > 0L) "-${formatSummaryAmount(totalDebtsMinor)}" else formatSummaryAmount(0L)}"
        binding.accountsStickyIncomeExpense.text = "↗ ${displayLkrMinor(allIncomeMinor)} • ↙ ${displayLkrMinor(allExpenseMinor)}"

        val surfaceColor = ContextCompat.getColor(this, R.color.rss_surface)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val expenseColor = ContextCompat.getColor(this, R.color.rss_expense)
        val greenTextColor = Color.parseColor("#16A34A")
        val redTextColor = Color.parseColor("#DC2626")

        when (walletViewMode) {
            "tree", "list" -> {
                val grouped = balances.groupBy { it.first.type.ifBlank { "Accounts" } }
                grouped.forEach { (groupType, groupBalances) ->
                    val groupCurrencies = groupBalances.map { effectiveWalletCurrencyCode(it.first) }.toSet()
                    val singleGroupCurrency = groupCurrencies.singleOrNull()
                    val groupTotal = if (singleGroupCurrency != null) {
                        groupBalances.sumOf { it.second }
                    } else {
                        groupBalances.sumOf { (w, bal) ->
                            WalletBalanceHelper.convertSignedMinorToLkr(
                                context = this,
                                signedMinor = bal,
                                currencyCode = effectiveWalletCurrencyCode(w),
                                transactions = eligibleEntities
                            )
                        }
                    }
                    val groupAccent = CategoryIconHelper.badgeForWallet(
                        groupType,
                        groupBalances.firstOrNull()?.first?.icon.orEmpty(),
                        groupBalances.firstOrNull()?.first?.color ?: 0
                    ).accentColor
                    val groupHeader = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = GradientDrawable().apply {
                            cornerRadius = dp(12).toFloat()
                            setColor(androidx.core.graphics.ColorUtils.blendARGB(surfaceColor, groupAccent, 0.08f))
                            setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(groupAccent, 65))
                        }
                        setPadding(dp(12), dp(7), dp(12), dp(7))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                            topMargin = dp(8)
                            bottomMargin = dp(4)
                        }
                    }
                    groupHeader.addView(View(this).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(groupAccent)
                        }
                        layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) }
                    })
                    groupHeader.addView(TextView(this).apply {
                        text = groupType.uppercase()
                        textSize = 11.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(textColor)
                        letterSpacing = 0.07f
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    groupHeader.addView(TextView(this).apply {
                        text = "${groupBalances.size} • ${formatSingleOrLkrMinor(groupTotal, singleGroupCurrency)}"
                        textSize = 11f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (groupTotal < 0L) expenseColor else textColor)
                        setPadding(dp(8), dp(2), dp(8), dp(2))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(999).toFloat()
                            setColor(surfaceColor)
                        }
                    })
                    binding.accountsContainer.addView(groupHeader)

                    groupBalances.forEach { (wallet, bal) ->
                        val badge = CategoryIconHelper.badgeForWallet(
                            wallet.name.ifBlank { wallet.type },
                            wallet.icon,
                            wallet.color
                        )
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = GradientDrawable().apply {
                                cornerRadius = dp(14).toFloat()
                                setColor(surfaceColor)
                                setStroke(dp(1), borderColor)
                            }
                            elevation = dp(1).toFloat()
                            setPadding(dp(10), dp(if (walletDensityMode == "compact") 6 else 8), dp(8), dp(if (walletDensityMode == "compact") 6 else 8))
                            isClickable = true
                            isFocusable = true
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                                marginStart = dp(10)
                                bottomMargin = dp(4)
                            }
                            setOnClickListener { showAccountHistory(wallet) }
                            setOnLongClickListener { v ->
                                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                startWalletReorderDrag(v, wallet)
                                true
                            }
                            setOnDragListener { v, event -> handleWalletReorderDrop(event, wallet.name, v) }
                        }
                        // Colored tree stem accent bar
                        card.addView(View(this).apply {
                            background = GradientDrawable().apply {
                                cornerRadius = dp(3).toFloat()
                                setColor(badge.accentColor)
                            }
                            layoutParams = LinearLayout.LayoutParams(dp(3), dp(26)).apply { marginEnd = dp(8) }
                        })
                        val listIconSize = if (walletDensityMode == "compact") 32 else 36
                        card.addView(walletIconView(wallet, badge, listIconSize, forceWhiteCircle = true).apply {
                            elevation = dp(1).toFloat()
                            layoutParams = LinearLayout.LayoutParams(dp(listIconSize), dp(listIconSize)).apply { marginEnd = dp(10) }
                        })
                        val info = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        }
                        info.addView(TextView(this).apply {
                            text = if (wallet.payLaterEnabled) "${wallet.name} • Pay Later" else wallet.name
                            textSize = 13.5f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(textColor)
                        })
                        if (wallet.payLaterEnabled) {
                            val summary = payableManager.totalSummaryForWallet(wallet.name, eligibleEntities)
                            info.addView(TextView(this).apply {
                                text = "Billed ${formatWalletDisplayMinor(wallet, summary.first)} • Paid ${formatWalletDisplayMinor(wallet, summary.second)}${if (wallet.excluded) " • Excl" else ""}"
                                textSize = 9.5f
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                setTextColor(mutedColor)
                            })
                        } else {
                            val wKey = wallet.name.trim().lowercase(Locale.ROOT)
                            val inc = walletIncomeMap[wKey] ?: 0L
                            val exp = walletExpenseMap[wKey] ?: 0L
                            val metricsRow = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                            }
                            metricsRow.addView(TextView(this).apply {
                                text = "↗${formatWalletDisplayMinor(wallet, inc)}"
                                textSize = 9.5f
                                maxLines = 1
                                setTextColor(greenTextColor)
                            })
                            metricsRow.addView(TextView(this).apply {
                                text = "  ↙${formatWalletDisplayMinor(wallet, exp)}${if (wallet.excluded) " • Excl" else ""}"
                                textSize = 9.5f
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                setTextColor(redTextColor)
                            })
                            info.addView(metricsRow)
                        }
                        card.addView(info)
                        card.addView(TextView(this).apply {
                            text = if (wallet.payLaterEnabled && bal > 0L) "Due ${formatWalletDisplayMinor(wallet, bal)}"
                                else formatWalletDisplayMinor(wallet, bal)
                            textSize = 13.5f
                            maxLines = 1
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(if (wallet.payLaterEnabled && bal > 0L) expenseColor else if (bal < 0L) expenseColor else textColor)
                            setPadding(dp(6), 0, dp(4), 0)
                        })
                        card.addView(walletDragHandle(wallet))
                        binding.accountsContainer.addView(card)
                    }
                }
            }
            "icon" -> {
                balances.chunked(3).forEach { rowWallets ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
                    }
                    rowWallets.forEachIndexed { colIdx, (wallet, bal) ->
                        val badge = CategoryIconHelper.badgeForWallet(
                            wallet.name.ifBlank { wallet.type },
                            wallet.icon,
                            wallet.color
                        )
                        val tile = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            background = GradientDrawable().apply {
                                cornerRadius = dp(16).toFloat()
                                setColor(androidx.core.graphics.ColorUtils.blendARGB(surfaceColor, badge.accentColor, 0.06f))
                                setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(badge.accentColor, 70))
                            }
                            elevation = dp(1).toFloat()
                            isClickable = true
                            isFocusable = true
                            setPadding(dp(6), dp(if (walletDensityMode == "compact") 6 else 8), dp(6), dp(if (walletDensityMode == "compact") 7 else 9))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                                if (colIdx > 0) marginStart = dp(7)
                            }
                            setOnClickListener { showAccountHistory(wallet) }
                            setOnLongClickListener { v ->
                                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                startWalletReorderDrag(v, wallet)
                                true
                            }
                            setOnDragListener { v, event -> handleWalletReorderDrop(event, wallet.name, v) }
                        }
                        val topBar = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.END
                            layoutParams = LinearLayout.LayoutParams(-1, dp(14))
                        }
                        topBar.addView(walletDragHandle(wallet, sizeSp = 15f).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(18), dp(14))
                        })
                        tile.addView(topBar)
                        val walletIconSize = if (walletDensityMode == "compact") 36 else 40
                        val iconRing = FrameLayout(this).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(Color.WHITE)
                                setStroke(dp(2), androidx.core.graphics.ColorUtils.setAlphaComponent(badge.accentColor, 180))
                            }
                            elevation = dp(1).toFloat()
                            layoutParams = LinearLayout.LayoutParams(dp(walletIconSize), dp(walletIconSize))
                        }
                        iconRing.addView(walletIconView(wallet, badge, walletIconSize - 4, forceWhiteCircle = true).apply {
                            layoutParams = FrameLayout.LayoutParams(dp(walletIconSize - 4), dp(walletIconSize - 4), Gravity.CENTER)
                        })
                        tile.addView(iconRing)
                        tile.addView(TextView(this).apply {
                            text = wallet.name
                            textSize = 11.5f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(textColor)
                            setPadding(0, dp(5), 0, 0)
                        })
                        tile.addView(TextView(this).apply {
                            text = if (wallet.payLaterEnabled && bal > 0L) "Due ${formatWalletDisplayMinor(wallet, bal)}"
                                else formatWalletDisplayMinor(wallet, bal)
                            textSize = 10.5f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(if (bal < 0L || (wallet.payLaterEnabled && bal > 0L)) expenseColor else badge.accentColor)
                            setPadding(0, dp(1), 0, 0)
                        })
                        if (wallet.payLaterEnabled) {
                            tile.addView(TextView(this).apply {
                                text = "⏳ Pay Later"
                                textSize = 8f
                                maxLines = 1
                                gravity = Gravity.CENTER
                                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_orange))
                                setPadding(0, dp(2), 0, 0)
                            })
                        } else {
                            val wKey = wallet.name.trim().lowercase(Locale.ROOT)
                            val inc = walletIncomeMap[wKey] ?: 0L
                            val exp = walletExpenseMap[wKey] ?: 0L
                            tile.addView(TextView(this).apply {
                                text = "↗${formatWalletDisplayMinor(wallet, inc)} ↙${formatWalletDisplayMinor(wallet, exp)}"
                                textSize = 8f
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                gravity = Gravity.CENTER
                                setTextColor(mutedColor)
                                setPadding(0, dp(2), 0, 0)
                            })
                        }
                        row.addView(tile)
                    }
                    repeat(3 - rowWallets.size) {
                        row.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(7) }
                        })
                    }
                    binding.accountsContainer.addView(row)
                }
            }
            else -> {
                // Default: Elevated Solid Color 2-Column Grid Cards with subtle inner highlight,
                // haloed white circle icon badge, and translucent Income | Expense footer pill.
                val gridItems: List<Pair<Wallet, Long>?> = balances.map<Pair<Wallet, Long>, Pair<Wallet, Long>?> { it } + listOf(null)
                val cardHeightDp = if (walletDensityMode == "compact") 132 else 142
                gridItems.chunked(2).forEach { pairRow ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(-1, dp(cardHeightDp)).apply { bottomMargin = dp(9) }
                    }
                    pairRow.forEachIndexed { colIdx, item ->
                        if (item == null) {
                            val addCard = LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                isClickable = true
                                isFocusable = true
                                setPadding(dp(10), dp(10), dp(10), dp(10))
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.RECTANGLE
                                    cornerRadius = dp(20).toFloat()
                                    setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ThemeManager.getColorTheme(this@MainActivity).accent, 14))
                                    setStroke(dp(1), ThemeManager.getColorTheme(this@MainActivity).accent, dp(6).toFloat(), dp(4).toFloat())
                                }
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                                    if (colIdx > 0) marginStart = dp(9)
                                }
                                setOnClickListener { openAddWalletScreen(null) }
                            }
                            addCard.addView(TextView(this).apply {
                                text = "+"
                                textSize = 26f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(ThemeManager.getColorTheme(this@MainActivity).accent)
                            })
                            addCard.addView(TextView(this).apply {
                                text = "Add Wallet"
                                textSize = 12f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(ThemeManager.getColorTheme(this@MainActivity).accent)
                            })
                            row.addView(addCard)
                        } else {
                            val (wallet, bal) = item
                            val badge = CategoryIconHelper.badgeForWallet(
                                wallet.name.ifBlank { wallet.type },
                                wallet.icon,
                                wallet.color
                            )
                            val lighterAccent = androidx.core.graphics.ColorUtils.blendARGB(badge.accentColor, Color.WHITE, 0.08f)
                            val darkerAccent = androidx.core.graphics.ColorUtils.blendARGB(badge.accentColor, Color.BLACK, 0.18f)
                            val card = LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL
                                isClickable = true
                                isFocusable = true
                                elevation = dp(3).toFloat()
                                setPadding(dp(10), dp(7), dp(10), dp(8))
                                background = GradientDrawable(
                                    GradientDrawable.Orientation.TL_BR,
                                    intArrayOf(lighterAccent, badge.accentColor, darkerAccent)
                                ).apply {
                                    shape = GradientDrawable.RECTANGLE
                                    cornerRadius = dp(20).toFloat()
                                    setStroke(dp(1), Color.argb(65, 255, 255, 255))
                                }
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                                    if (colIdx > 0) marginStart = dp(9)
                                }
                                setOnClickListener { showAccountHistory(wallet) }
                                setOnLongClickListener { v ->
                                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    startWalletReorderDrag(v, wallet)
                                    true
                                }
                                setOnDragListener { v, event -> handleWalletReorderDrop(event, wallet.name, v) }
                            }

                            val topLine = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(-1, dp(18))
                            }
                            topLine.addView(walletDragHandle(wallet, iconColor = Color.argb(200, 255, 255, 255), sizeSp = 17f).apply {
                                layoutParams = LinearLayout.LayoutParams(dp(20), dp(18))
                            })
                            topLine.addView(View(this).apply {
                                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                            })
                            if (!WalletPolicy.isPrimaryCashWallet(wallets.map { it.name to it.type }, wallet.name)) {
                                topLine.addView(TextView(this).apply {
                                    text = "−"
                                    textSize = 13f
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(Color.WHITE)
                                    gravity = Gravity.CENTER
                                    isClickable = true
                                    isFocusable = true
                                    contentDescription = "Delete or manage ${wallet.name}"
                                    background = GradientDrawable().apply {
                                        shape = GradientDrawable.OVAL
                                        setColor(Color.argb(68, 0, 0, 0))
                                    }
                                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                                    setOnClickListener { confirmDeleteWallet(wallet) }
                                })
                            }
                            card.addView(topLine)

                            // Top center wallet icon inside a crisp WHITE circle with subtle halo ring
                            val iconSize = if (walletDensityMode == "compact") 38 else 42
                            val iconHalo = FrameLayout(this).apply {
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.OVAL
                                    setColor(Color.argb(58, 255, 255, 255))
                                }
                                layoutParams = LinearLayout.LayoutParams(dp(iconSize + 6), dp(iconSize + 6)).apply {
                                    gravity = Gravity.CENTER_HORIZONTAL
                                }
                            }
                            iconHalo.addView(walletIconView(wallet, badge, iconSize, forceWhiteCircle = true).apply {
                                elevation = dp(2).toFloat()
                                layoutParams = FrameLayout.LayoutParams(dp(iconSize), dp(iconSize), Gravity.CENTER)
                            })
                            card.addView(iconHalo)

                            // Middle wallet name
                            card.addView(TextView(this).apply {
                                text = if (wallet.payLaterEnabled) "${wallet.name} (Pay Later)" else wallet.name
                                textSize = 12f
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                gravity = Gravity.CENTER
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(Color.argb(240, 255, 255, 255))
                                setPadding(0, dp(4), 0, 0)
                            })

                            // Below name: Amount balance (or Outstanding Payables due)
                            card.addView(TextView(this).apply {
                                text = if (wallet.payLaterEnabled && bal > 0L) "Due ${formatWalletDisplayMinor(wallet, bal)}"
                                    else formatWalletDisplayMinor(wallet, bal)
                                textSize = 14f
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                                gravity = Gravity.CENTER
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(Color.WHITE)
                            })

                            card.addView(View(this).apply {
                                layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
                            })

                            // Bottom translucent rounded footer pill: Income | Expenses OR Pay Later summary
                            val bottomPill = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(7), dp(4), dp(7), dp(4))
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.RECTANGLE
                                    cornerRadius = dp(10).toFloat()
                                    setColor(Color.argb(46, 0, 0, 0))
                                }
                                layoutParams = LinearLayout.LayoutParams(-1, -2)
                            }
                            if (wallet.payLaterEnabled) {
                                val summary = payableManager.totalSummaryForWallet(wallet.name, eligibleEntities)
                                bottomPill.addView(TextView(this).apply {
                                    text = "Bill ${formatWalletDisplayMinor(wallet, summary.first)}"
                                    textSize = 8.8f
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(Color.parseColor("#FDE68A"))
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                }, LinearLayout.LayoutParams(0, -2, 1f))
                                bottomPill.addView(View(this).apply {
                                    setBackgroundColor(Color.argb(55, 255, 255, 255))
                                    layoutParams = LinearLayout.LayoutParams(dp(1), dp(11)).apply {
                                        marginStart = dp(4)
                                        marginEnd = dp(4)
                                    }
                                })
                                bottomPill.addView(TextView(this).apply {
                                    text = "Paid ${formatWalletDisplayMinor(wallet, summary.second)}"
                                    textSize = 8.8f
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(Color.parseColor("#D1FAE5"))
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                    gravity = Gravity.END
                                }, LinearLayout.LayoutParams(0, -2, 1f))
                            } else {
                                val wKey = wallet.name.trim().lowercase(Locale.ROOT)
                                val incBal = walletIncomeMap[wKey] ?: 0L
                                val expBal = walletExpenseMap[wKey] ?: 0L
                                bottomPill.addView(TextView(this).apply {
                                    text = "↗ ${formatWalletDisplayMinor(wallet, incBal)}"
                                    textSize = 8.8f
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(Color.parseColor("#D1FAE5"))
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                }, LinearLayout.LayoutParams(0, -2, 1f))
                                bottomPill.addView(View(this).apply {
                                    setBackgroundColor(Color.argb(55, 255, 255, 255))
                                    layoutParams = LinearLayout.LayoutParams(dp(1), dp(11)).apply {
                                        marginStart = dp(4)
                                        marginEnd = dp(4)
                                    }
                                })
                                bottomPill.addView(TextView(this).apply {
                                    text = "↙ ${formatWalletDisplayMinor(wallet, expBal)}"
                                    textSize = 8.8f
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(Color.parseColor("#FEE2E2"))
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                    gravity = Gravity.END
                                }, LinearLayout.LayoutParams(0, -2, 1f))
                            }
                            card.addView(bottomPill)

                            row.addView(card)
                        }
                    }
                    if (pairRow.size == 1) {
                        row.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(8) }
                        })
                    }
                    binding.accountsContainer.addView(row)
                }
            }
        }

        renderWalletHubExtras()
    }

    private fun renderWalletHubExtras() {
        val host = binding.accountsHubExtrasContainer
        host.removeAllViews()
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val accent = ThemeManager.getColorTheme(this).accent

        fun sectionHeader(title: String, action: String, onClick: () -> Unit) = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(12), dp(2), dp(8))
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(TextView(this@MainActivity).apply {
                text = action; textSize = 13f; setTextColor(accent); isClickable = true
                setOnClickListener { onClick() }
            })
        }

        val goals = savingsGoals.filter { !it.isAchieved() }
        host.addView(sectionHeader("GOAL", "Manage(${goals.size})") { showSavingsGoalManager() })
        if (goals.isEmpty()) {
            host.addView(TextView(this@MainActivity).apply {
                text = "＋  Add Goal"; textSize = 15f; setTypeface(null, Typeface.BOLD)
                setTextColor(textColor); setPadding(dp(12), dp(16), dp(12), dp(16))
                isClickable = true; setOnClickListener { showSavingsGoalManager() }
            })
        } else goals.take(3).forEach { goal ->
            val percent = if (goal.targetMinor > 0L) ((goal.currentMinor.toDouble() / goal.targetMinor) * 100.0).toInt().coerceIn(0, 100) else 0
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(12), dp(2), dp(12)); isClickable = true
                setOnClickListener { showSavingsGoalManager() }
            }
            val meta = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            meta.addView(TextView(this@MainActivity).apply {
                text = goal.name; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(textColor)
            })
            val currency = CurrencyManager.findByCode(goal.currencyCode)
            val saved = if (hideAmounts) "••••" else if (currency != null) CurrencyManager.formatMinorWithCurrency(this, goal.currentMinor, currency) else formatMinor(goal.currentMinor)
            val target = if (hideAmounts) "••••" else if (currency != null) CurrencyManager.formatMinorWithCurrency(this, goal.targetMinor, currency) else formatMinor(goal.targetMinor)
            meta.addView(TextView(this@MainActivity).apply {
                text = "$saved out of $target"; textSize = 13f; setTextColor(mutedColor); setPadding(0, dp(4), 0, 0)
            })
            row.addView(meta)
            row.addView(CircularPercentRingView(this@MainActivity).apply {
                setPercent(percent, if (goal.color != 0) goal.color else accent)
                layoutParams = LinearLayout.LayoutParams(dp(76), dp(76)).apply { marginStart = dp(12) }
            })
            host.addView(row)
        }
        if (goals.isNotEmpty()) host.addView(TextView(this@MainActivity).apply {
            text = "＋  Add Goal"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(accent)
            setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true
            setOnClickListener { showSavingsGoalManager() }
        })

        val debtManager = DebtManager.getInstance(this)
        val debts = debtManager.getAllDebts().filterNot { it.isSettled }
        host.addView(sectionHeader("DEBT", "Manage") { showDebtTracker() })
        if (debts.isEmpty()) {
            host.addView(TextView(this@MainActivity).apply {
                text = "＋  Add Debt"; textSize = 15f; setTypeface(null, Typeface.BOLD)
                setTextColor(textColor); gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat(); setColor(Color.TRANSPARENT)
                    setStroke(dp(1), Color.LTGRAY, dp(5).toFloat(), dp(4).toFloat())
                }
                setPadding(dp(20), dp(16), dp(20), dp(16))
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(18); bottomMargin = dp(18)
                }
                isClickable = true; setOnClickListener { showDebtTracker() }
            })
        } else debts.take(3).forEach { debt ->
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(10), dp(2), dp(10)); isClickable = true
                setOnClickListener { showDebtTracker() }
            }
            row.addView(TextView(this@MainActivity).apply {
                text = debt.icon.ifBlank { if (debt.type.equals("Lent", true)) "🤝" else "💸" }
                textSize = 22f; gravity = Gravity.CENTER
                background = IconColorPickerHelper.badgeDrawable(if (debt.color != 0) debt.color else if (debt.type.equals("Lent", true)) Color.parseColor("#10B981") else Color.parseColor("#EF4444"))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) }
            })
            row.addView(TextView(this@MainActivity).apply {
                text = debt.personName; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(this@MainActivity).apply {
                text = if (hideAmounts) "••••" else displayMinor(debt.remainingMinor); textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, if (debt.type.equals("Lent", true)) R.color.rss_income else R.color.rss_expense))
            })
            host.addView(row)
        }

        val recurring = RecurringTransactionManager.getInstance(this).getAll().filter { it.isActive }
        host.addView(sectionHeader("RECURRING", "Manage(${recurring.size})") { showRecurringManager() })
        if (recurring.isEmpty()) host.addView(TextView(this@MainActivity).apply {
            text = "No recurring transactions. Tap Manage to add one."; textSize = 13f
            setTextColor(mutedColor); setPadding(dp(12), dp(14), dp(12), dp(14))
            isClickable = true; setOnClickListener { showRecurringManager() }
        }) else {
            val dateFormat = SimpleDateFormat("EEEE, MMM d, yyyy", Locale.getDefault())
            recurring.take(3).forEach { schedule ->
                val badge = CategoryIconHelper.badgeForCategory(schedule.category, this, schedule.type)
                val icon = schedule.icon.ifBlank { badge.emoji }
                val color = if (schedule.color != 0) schedule.color else badge.accentColor
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(2), dp(14), dp(2), dp(14)); isClickable = true
                    setOnClickListener { showRecurringManager() }
                }
                row.addView(TextView(this@MainActivity).apply {
                    text = icon; textSize = 23f; gravity = Gravity.CENTER
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) }
                })
                val meta = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                meta.addView(TextView(this@MainActivity).apply {
                    text = schedule.description.ifBlank { schedule.category }; textSize = 15f
                    setTypeface(null, Typeface.BOLD); setTextColor(textColor)
                })
                meta.addView(TextView(this@MainActivity).apply {
                    text = "Next occurrence:\n${dateFormat.format(Date(schedule.nextDueDateMillis))}"
                    textSize = 12.5f; setTextColor(mutedColor); setPadding(0, dp(3), 0, 0)
                })
                row.addView(meta)
                row.addView(TextView(this@MainActivity).apply {
                    val income = schedule.type.equals("Income", true)
                    text = if (hideAmounts) "••••" else (if (income) "+" else "-") + displayMinor(schedule.totalMinor)
                    textSize = 14f; setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MainActivity, if (income) R.color.rss_income else R.color.rss_expense))
                })
                host.addView(row)
            }
        }
    }

    private fun showAccountHistory(wallet: Wallet) {
        val root = binding.root as? ViewGroup ?: return
        val currentBal = walletBalance(wallet)
        val walletSnap = WalletSnapshot(
            name = wallet.name,
            type = wallet.type,
            openingMinor = wallet.openingMinor,
            excluded = wallet.excluded,
            currencyCode = wallet.currencyCode,
            icon = wallet.icon,
            color = wallet.color,
            currentBalanceMinor = currentBal,
            initialAmountHistory = wallet.initialAmountHistory.toList(),
            bankLogoId = wallet.bankLogoId,
            payLaterEnabled = wallet.payLaterEnabled
        )
        MainAnalyticsAndDetailHelper.showWalletDetailScreen(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            wallet = walletSnap,
            allTransactions = recentTransactions.map { it.toAnalyticsSnapshot() },
            allWallets = walletNames(),
            hideAmounts = hideAmounts,
            formatMinor = ::formatMinor,
            parseMinor = ::parseMinor,
            onEditWallet = { openAddWalletScreen(wallet) },
            onAdjustBalance = { targetMinor -> showBalanceAdjustmentMethodDialog(wallet, targetMinor, currentBal) },
            onTransactionClick = { snap ->
                val match = recentTransactions.firstOrNull {
                    (snap.id > 0L && it.id == snap.id) ||
                        (it.timestampMillis == snap.timestampMillis && it.totalMinor == snap.totalMinor && it.description == snap.description)
                }?.toEntity() ?: Transaction(
                    id = snap.id,
                    amount = snap.totalMinor,
                    description = snap.description,
                    category = snap.category,
                    date = snap.timestampMillis,
                    type = snap.type,
                    count = 1L,
                    unitMinor = snap.totalMinor,
                    wallet = snap.wallet,
                    memo = snap.memo,
                    recurring = snap.recurring,
                    walletSplitsJson = snap.walletSplitsJson,
                    currencyCode = snap.currencyCode,
                    lkrAmountMinor = snap.lkrAmountMinor,
                    exchangeRateToLkrScaled = snap.exchangeRateToLkrScaled
                )
                showTransactionActionSheet(match)
            },
            onAddTransactionForWallet = { wName -> openAddTransactionPage(prefillWallet = wName) },
            onPayableUpdated = {
                PayableManager.getInstance(this).reloadFromPrefs()
                recalculateFinancialState()
                refreshAllScreens()
                transactionAdapter.refreshFormatting()
                wallets.firstOrNull { it.name.equals(wallet.name, ignoreCase = true) }?.let { freshWallet ->
                    showAccountHistory(freshWallet)
                }
            }
        )
    }

    private fun showWalletAdjustmentCategoryPicker(type: String, onSelected: (String) -> Unit) {
        val root = binding.root as? ViewGroup ?: return
        val categoriesForType = CategoryIconHelper.loadOrderedCategories(this, type).toMutableList()
        val options = categoriesForType + "＋ Create category"
        IconColorPickerHelper.openSingleChoiceOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "$type adjustment category",
            items = options,
            onSelected = { which ->
                if (which < categoriesForType.size) {
                    onSelected(categoriesForType[which])
                } else {
                    val input = IconColorPickerHelper.styledEditText(
                        context = this,
                        hintText = "Category name"
                    )
                    lateinit var createHandle: IconColorPickerHelper.FullScreenOverlayHandle
                    createHandle = IconColorPickerHelper.openFullScreenOverlay(
                        context = this,
                        root = root,
                        activeOverlays = activeOverlays,
                        title = "Create $type category",
                        screenTag = "create_adjustment_category_fullscreen",
                        bottomButtonLabel = "Save",
                        onBottomButton = {
                            val name = input.text.toString().trim()
                            val latest = CategoryIconHelper.loadOrderedCategories(this, type).toMutableList()
                            if (name.isBlank()) {
                                input.error = "Enter a category name"
                            } else if (latest.any { it.trim().equals(name, ignoreCase = true) }) {
                                input.error = "This $type category already exists"
                            } else {
                                latest.add(name)
                                CategoryIconHelper.saveOrderedCategories(this, latest, type)
                                CategoryIconHelper.setCategoryType(this, name, type, type)
                                RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
                                createHandle.dismiss()
                                onSelected(name)
                            }
                        },
                        elevationDp = 46f
                    )
                    createHandle.content.addView(input)
                }
            }
        )
    }

    private fun showBalanceAdjustmentMethodDialog(wallet: Wallet, targetMinor: Long, currentBalanceMinor: Long) {
        val root = binding.root as? ViewGroup ?: return
        val choices = android.widget.RadioGroup(this).apply {
            orientation = android.widget.RadioGroup.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(12))
        }
        fun makeChoice(title: String, caption: String): android.widget.RadioButton {
            val label = android.text.SpannableString("$title\n$caption")
            label.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, title.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            label.setSpan(android.text.style.RelativeSizeSpan(0.82f), title.length + 1, label.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            label.setSpan(android.text.style.ForegroundColorSpan(ContextCompat.getColor(this, R.color.rss_muted)), title.length + 1, label.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return android.widget.RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
                textSize = 14f
                setPadding(dp(4), dp(12), dp(4), dp(12))
            }
        }
        val transactionChoice = makeChoice(
            "Adjust by Transaction",
            "Creates a dated income or expense record. The opening amount stays unchanged, and the adjustment appears in history and reports."
        )
        val openingChoice = makeChoice(
            "Change Initial Amount",
            "Changes only this wallet's opening amount. Existing transactions stay untouched and no new transaction is created."
        )
        choices.addView(transactionChoice)
        choices.addView(openingChoice)
        choices.check(transactionChoice.id)

        var selectedAdjustmentCategory = "Adjustment"
        lateinit var categoryButton: TextView
        categoryButton = TextView(this).apply {
            text = "Category: $selectedAdjustmentCategory  ▾"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundResource(R.drawable.surface_card)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val type = if (choices.checkedRadioButtonId == transactionChoice.id) {
                    if (targetMinor >= currentBalanceMinor) "Income" else "Expense"
                } else {
                    "Expense"
                }
                showWalletAdjustmentCategoryPicker(type) { picked ->
                    selectedAdjustmentCategory = picked
                    categoryButton.text = "Category: $selectedAdjustmentCategory  ▾"
                }
            }
        }

        lateinit var handle: IconColorPickerHelper.FullScreenOverlayHandle
        handle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Adjust Balance",
            screenTag = "balance_adjustment_method_fullscreen",
            bottomButtonLabel = "Continue",
            onBottomButton = {
                if (choices.checkedRadioButtonId == openingChoice.id) {
                    val transactionMovement = currentBalanceMinor - wallet.openingMinor
                    val updatedInitial = targetMinor - transactionMovement
                    if (updatedInitial != wallet.openingMinor) {
                        wallet.initialAmountHistory.add(
                            WalletInitialAmountChange(wallet.openingMinor, updatedInitial, System.currentTimeMillis())
                        )
                        wallet.openingMinor = updatedInitial
                    }
                    refreshAllScreens()
                    persistState()
                    Snackbar.make(binding.root, "Initial amount updated. Existing transactions were preserved.", Snackbar.LENGTH_LONG).show()
                } else {
                    val diff = targetMinor - currentBalanceMinor
                    if (diff != 0L) {
                        val adjAmt = kotlin.math.abs(diff)
                        val walletCurrency = effectiveWalletCurrencyCode(wallet)
                        val rateScaled = WalletBalanceHelper.resolveRateToLkrScaled(
                            context = this@MainActivity,
                            currencyCode = walletCurrency,
                            transactions = recentTransactions.map { it.toEntity() }
                        ).let { if (it > 0L) it else HistoricalCurrencyConversion.RATE_SCALE }
                        val adjLkrAmt = if (walletCurrency == "LKR") adjAmt else runCatching {
                            HistoricalCurrencyConversion.convertMinorToLkr(adjAmt, walletCurrency, rateScaled)
                        }.getOrDefault(adjAmt)
                        val adjTx = UiTransaction(
                            type = if (diff > 0L) "Income" else "Expense",
                            count = 1L,
                            unitMinor = adjAmt,
                            totalMinor = adjAmt,
                            description = "Balance Adjustment",
                            category = selectedAdjustmentCategory,
                            wallet = wallet.name,
                            memo = "Manual wallet balance adjustment",
                            items = emptyList(),
                            recurring = false,
                            timestampMillis = System.currentTimeMillis(),
                            currencyCode = walletCurrency,
                            lkrAmountMinor = adjLkrAmt,
                            exchangeRateToLkrScaled = rateScaled
                        )
                        recentTransactions.add(0, adjTx)
                        lifecycleScope.launch(Dispatchers.IO) { transactionRepository.insert(adjTx.toEntity()) }
                        refreshAllScreens()
                        persistState()
                        Snackbar.make(binding.root, "Updated ${wallet.name} balance with a transaction.", Snackbar.LENGTH_SHORT).show()
                    }
                }
                handle.dismiss()
            },
            elevationDp = 42f
        )
        handle.content.addView(TextView(this).apply {
            text = "How should the balance be adjusted?"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
            setPadding(dp(8), 0, dp(8), dp(8))
        })
        handle.content.addView(choices)
        handle.content.addView(categoryButton)
    }

    private fun showBudgetManager() {
        val root = binding.root as? ViewGroup ?: return
        SmartBudgetsOverlay.show(
            context = this,
            root = root,
            budgets = budgets,
            categoryNames = categoryNames(),
            expenseForCategory = { cat ->
                recentTransactions
                    .filter { it.type == "Expense" && (cat.equals("Overall", true) || it.category.equals(cat, true)) }
                    .sumOf { it.totalMinor }
            },
            monthlyExpenses = {
                val cal = Calendar.getInstance()
                val fmt = SimpleDateFormat("MMM", Locale.getDefault())
                (5 downTo 0).map { offset ->
                    val target = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -offset) }
                    val y = target.get(Calendar.YEAR)
                    val m = target.get(Calendar.MONTH)
                    val total = recentTransactions.filter { tx ->
                        if (tx.type != "Expense") return@filter false
                        val tc = Calendar.getInstance().apply { timeInMillis = tx.timestampMillis }
                        tc.get(Calendar.YEAR) == y && tc.get(Calendar.MONTH) == m
                    }.sumOf { it.totalMinor }
                    fmt.format(target.time) to BigDecimal.valueOf(total, 2).toDouble()
                }
            },
            onBudgetsChanged = {
                persistState()
            },
            activeOverlays = activeOverlays
        )
    }

    private fun showSecurityDialog() {
        val root = binding.root as? ViewGroup ?: return
        val security = SecurityManager.getInstance(this)
        AppLockSettingsScreen.show(
            activity = this,
            root = root,
            overlays = activeOverlays,
            security = security,
            onChoosePin = { requestedLength, onComplete ->
                if (security.hasPin()) {
                    showChangePinFlow(security, root, onComplete, targetPinLength = requestedLength)
                } else {
                    showChoosePinFlow(security, root, onComplete, targetPinLength = requestedLength)
                }
            },
            onChangePin = { onComplete ->
                showChangePinFlow(security, root, onComplete)
            },
            onPinLengthChange = { requestedLength, onComplete ->
                showChangePinFlow(security, root, onComplete, targetPinLength = requestedLength)
            }
        )
    }

    private fun showChoosePinFlow(
        security: SecurityManager,
        root: ViewGroup,
        onComplete: () -> Unit,
        targetPinLength: Int = security.getPinLength()
    ) {
        var firstPin: String? = null
        lateinit var pinOverlay: View
        pinOverlay = PinLockOverlay.show(
            context = this,
            root = root,
            titleText = "Choose PIN",
            subtitleText = "Enter a new $targetPinLength-digit PIN",
            cancellable = true,
            pinLength = targetPinLength,
            onPinEntered = { _, _, _ -> },
            onPinEnteredWithPrompt = { pin, dismiss, _, showPrompt ->
                val first = firstPin
                if (first == null) {
                    firstPin = pin
                    showPrompt("Confirm your new $targetPinLength-digit PIN")
                } else if (first == pin) {
                    security.setPin(pin, targetPinLength)
                    security.setPinLockEnabled(true)
                    isSessionUnlocked = true
                    security.clearMinimized()
                    security.clearBackgroundTimestamp()
                    dismiss()
                    activeOverlays.remove(pinOverlay)
                    onComplete()
                    Snackbar.make(binding.root, "PIN created successfully.", Snackbar.LENGTH_LONG).show()
                } else {
                    firstPin = null
                    showPrompt("PINs do not match. Enter a new $targetPinLength-digit PIN.")
                }
            }
        )
        activeOverlays.add(pinOverlay)
    }

    private fun showChangePinFlow(
        security: SecurityManager,
        root: ViewGroup,
        onComplete: () -> Unit,
        targetPinLength: Int = security.getPinLength()
    ) {
        lateinit var currentPinOverlay: View
        currentPinOverlay = PinLockOverlay.show(
            context = this,
            root = root,
            titleText = "Change PIN",
            subtitleText = "Enter your current ${security.getPinLength()}-digit PIN",
            cancellable = true,
            pinLength = security.getPinLength(),
            onPinEntered = { _, _, _ -> },
            onPinEnteredWithPrompt = { pin, dismiss, showError, _ ->
                if (security.verifyPin(pin)) {
                    dismiss()
                    activeOverlays.remove(currentPinOverlay)
                    showChoosePinFlow(security, root, onComplete, targetPinLength)
                } else {
                    showError("Incorrect current PIN. Try again.")
                }
            }
        )
        activeOverlays.add(currentPinOverlay)
    }

    private fun showLockIntervalDialog() {
        val root = binding.root as? ViewGroup ?: return
        val sec = SecurityManager.getInstance(this)
        val labels = SecurityManager.LOCK_INTERVAL_OPTIONS.map { it.label }
        val currentIdx = SecurityManager.LOCK_INTERVAL_OPTIONS
            .indexOfFirst { it.millis == sec.getLockIntervalMillis() }
            .coerceAtLeast(0)
        IconColorPickerHelper.openSingleChoiceOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Auto-Lock Interval",
            items = labels,
            selectedIndex = currentIdx,
            onSelected = { which ->
                val chosen = SecurityManager.LOCK_INTERVAL_OPTIONS[which]
                sec.setLockIntervalMillis(chosen.millis)
                Snackbar.make(binding.root, "Lock interval set to ${chosen.label}", Snackbar.LENGTH_SHORT).show()
            }
        )
    }

    private fun showDebtTracker() {
        val root = binding.root as? ViewGroup ?: return
        FeatureScreensOverlay.showDebtTrackingScreen(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            formatMinor = ::formatMinor,
            parseMinor = ::parseMinor,
            onDebtsChanged = {
                reloadTransactionsFromRoomImmediately()
                refreshAllScreens()
                WidgetDataHelper.refreshAllWidgetsAsync(this)
            }
        )
    }

    private fun showRecurringManager() {
        val root = binding.root as? ViewGroup ?: return
        FeatureScreensOverlay.showRecurringSchedulesScreen(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            categoryNames = categoryNames(),
            walletNames = WalletIntegrationHelper.configuredWalletNames(this),
            formatMinor = ::formatMinor,
            parseMinor = ::parseMinor,
            onExecuteSchedule = { s, onComplete ->
                WalletIntegrationHelper.promptWalletSelection(
                    context = this,
                    root = root,
                    activeOverlays = activeOverlays,
                    assignedWallet = s.wallet,
                    title = "Select Wallet for \"${s.description}\"",
                    onSelected = { resolvedWallet ->
                        lifecycleScope.launch {
                            val result = withContext(Dispatchers.IO) {
                                WalletIntegrationHelper.executeRecurringOccurrence(
                                    context = applicationContext,
                                    dao = AppDatabase.getInstance(applicationContext).transactionDao(),
                                    recManager = RecurringTransactionManager.getInstance(applicationContext),
                                    schedule = s,
                                    walletOverride = resolvedWallet,
                                    occurrenceDueMillis = s.nextDueDateMillis,
                                    transactionDateMillis = System.currentTimeMillis(),
                                    ignoreActiveCheck = true
                                )
                            }
                            when (result.status) {
                                WalletIntegrationHelper.RecurringExecStatus.CREATED -> {
                                    reloadTransactionsFromRoomImmediately()
                                    refreshAllScreens()
                                    WidgetDataHelper.refreshAllWidgetsAsync(this@MainActivity)
                                    Snackbar.make(binding.root, "Recurring transaction created!", Snackbar.LENGTH_SHORT).show()
                                }
                                WalletIntegrationHelper.RecurringExecStatus.ALREADY_EXECUTED -> {
                                    refreshAllScreens()
                                    Snackbar.make(binding.root, "This occurrence was already recorded.", Snackbar.LENGTH_SHORT).show()
                                }
                                WalletIntegrationHelper.RecurringExecStatus.MISSING_WALLET -> {
                                    Snackbar.make(binding.root, "Please select a valid wallet first.", Snackbar.LENGTH_SHORT).show()
                                }
                                WalletIntegrationHelper.RecurringExecStatus.INACTIVE_OR_ENDED -> {
                                    Snackbar.make(binding.root, "This schedule has ended.", Snackbar.LENGTH_SHORT).show()
                                }
                            }
                            onComplete()
                        }
                    },
                    onCanceled = { onComplete() }
                )
            },
            onScheduleChanged = { refreshAllScreens() }
        )
    }

    private fun showSmartMemoryDialog() {
        val root = binding.root as? ViewGroup ?: return
        val page = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.rss_surface_soft))
            elevation = 28f
            isClickable = true
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(28)) }

        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, dp(48)) }
        val back = TextView(this).apply { text = "‹"; textSize = 32f; setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text)); setPadding(dp(4), 0, dp(14), dp(4)); isClickable = true }
        val title = TextView(this).apply { text = "Smart Memory"; textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        val clearBtn = TextView(this).apply { text = "Clear All"; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense)); isClickable = true }
        toolbar.addView(back); toolbar.addView(title); toolbar.addView(clearBtn)
        content.addView(toolbar)

        val sm = SmartMemoryManager.getInstance(this)
        content.addView(TextView(this).apply {
            text = "Smart Memory learns Description → Category & last unit amount locally on your device."
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            setPadding(dp(4), dp(6), dp(4), dp(14))
        })

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listContainer)

        fun refresh() {
            listContainer.removeAllViews()
            val mappings = sm.getAll()
            if (mappings.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "No learned associations yet. Enter transactions and Smart Memory will learn automatically."
                    setBackgroundResource(R.drawable.surface_card)
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(26), dp(16), dp(26))
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                })
            } else {
                mappings.forEach { entry ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                    }
                    val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
                    details.addView(TextView(this).apply { text = "\"${entry.sampleDescription}\" → ${entry.category}"; textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text)) })
                    val amountPart = if (entry.lastUnitAmountMinor > 0L) {
                        " • Auto amount: ${CurrencyManager.formatMinor(this@MainActivity, entry.lastUnitAmountMinor)}"
                    } else ""
                    details.addView(TextView(this).apply { text = "Used ${entry.usageCount} time(s)$amountPart"; textSize = 12f; setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted)) })
                    row.addView(details)
                    row.addView(TextView(this).apply {
                        text = "Remove"; textSize = 12f; setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense)); isClickable = true
                        setOnClickListener { sm.remove(entry.normalizedKey); refresh() }
                    })
                    listContainer.addView(row)
                }
            }
        }

        clearBtn.setOnClickListener {
            IconColorPickerHelper.showActionConfirm(
                context = this,
                icon = "🗑️",
                title = "Reset Smart Memory",
                message = "Delete all learned category mappings?",
                confirmLabel = "Reset",
                danger = true
            ) {
                sm.clear()
                refresh()
            }
        }

        refresh()
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
        back.setOnClickListener {
            activeOverlays.remove(page)
            root.removeView(page)
        }
    }

    private fun showBackupRestoreDialog() {
        val root = binding.root as? ViewGroup ?: return
        val connectedEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this)
        val driveStatus = if (connectedEmail.isNotBlank()) "Signed in (" + connectedEmail + ")" else "Not signed in"
        val page = FrameLayout(this).apply {
            tag = "backup_restore_export_fullscreen"
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.rss_surface_soft))
            elevation = 40f
            isClickable = true
            isFocusable = true
        }
        fun closePage() {
            activeOverlays.remove(page)
            root.removeView(page)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(24))
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(54))
        }
        toolbar.addView(TextView(this).apply {
            text = "‹"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(44), -1)
            setOnClickListener { closePage() }
        })
        toolbar.addView(TextView(this).apply {
            text = "Backup, Restore & Export"
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
        })
        content.addView(toolbar)

        val options = listOf(
            Triple("☁️  Google Drive Backup / Restore", driveStatus, "Cloud backup and restore your account data."),
            Triple("💾  SD Card / Local Backups", "Device storage, SD card or USB", "Create or restore a local backup."),
            Triple("📥  Import Backup File", ".db, .rmm or .csv", "Choose an existing backup or supported import file."),
            Triple("📤  Export Encrypted Backup", ".rmm", "Create a complete encrypted RSS Money Manager backup."),
            Triple("📊  Export Reports", "Record, Report, Category or Wallet", "Choose wallets, dates and an export format.")
        )
        options.forEachIndexed { index, option ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(ContextCompat.getColor(this@MainActivity, R.color.rss_surface))
                    setStroke(dp(1), ContextCompat.getColor(this@MainActivity, R.color.rss_card_border))
                }
                setPadding(dp(15), dp(13), dp(14), dp(13))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                setOnClickListener {
                    closePage()
                    when (index) {
                        0 -> BackupScreensHelper.showGoogleDriveBackupScreen(
                            activity = this@MainActivity,
                            root = root,
                            activeOverlays = activeOverlays,
                            lifecycleScope = lifecycleScope,
                            onSignInRequested = {
                                driveSignInLauncher.launch(GoogleDriveSyncManager.getSignInIntent(this@MainActivity))
                            },
                            onRestored = { refreshAfterRestore() }
                        )
                        1 -> BackupScreensHelper.showSdCardBackupScreen(
                            activity = this@MainActivity,
                            root = root,
                            activeOverlays = activeOverlays,
                            lifecycleScope = lifecycleScope,
                            onPickExternalBackupFile = {
                                pendingCsvRecoveryUris.clear()
                                launchImportBackupFilePicker()
                            },
                            onExportRmmExternal = {
                                if (BackupRestoreManager.resolveCurrentUserEmail(this@MainActivity).isBlank()) {
                                    Snackbar.make(binding.root, "Sign in before exporting an encrypted .rmm backup.", Snackbar.LENGTH_LONG).show()
                                } else {
                                    RssMoneyManagerApplication.externalDocumentPickerActive = true
                                    runCatching { exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName()) }
                                        .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
                                }
                            },
                            onRestored = {
                                loadPersistedState(forceReloadTransactionsFromPrefs = true)
                                refreshAllScreens()
                            },
                            onPickBackupFolder = {
                                launchImportBackupFolderPicker()
                            }
                        )
                        2 -> {
                            pendingCsvRecoveryUris.clear()
                            launchImportBackupFilePicker()
                        }
                        3 -> {
                            if (BackupRestoreManager.resolveCurrentUserEmail(this@MainActivity).isBlank()) {
                                Snackbar.make(binding.root, "Sign in before exporting an encrypted .rmm backup.", Snackbar.LENGTH_LONG).show()
                            } else {
                                RssMoneyManagerApplication.externalDocumentPickerActive = true
                                runCatching { exportRmmLauncher.launch(BackupRestoreManager.defaultRmmFileName()) }
                                    .onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false }
                            }
                        }
                        4 -> showExportReportsScreen()
                    }
                }
            }
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            labels.addView(TextView(this).apply {
                text = option.first
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
            })
            labels.addView(TextView(this).apply {
                text = option.second + " • " + option.third
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(labels)
            row.addView(TextView(this).apply {
                text = "›"
                textSize = 24f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            })
            content.addView(row)
        }
        page.addView(ScrollView(this).apply { isFillViewport = true; addView(content) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
    }

    private fun showExportReportsScreen() {
        val root = binding.root as? ViewGroup ?: return
        ReportExportScreen.show(
            activity = this,
            root = root,
            overlays = activeOverlays,
            walletNames = WalletSplitHelper.realWalletNames(wallets.map { it.name }),
            onExport = { selection, onReady, onError ->
                lifecycleScope.launch {
                    try {
                        val transactions = withContext(Dispatchers.IO) {
                            AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                        }
                        val payload = withContext(Dispatchers.IO) {
                            ReportExportManager.create(this@MainActivity, transactions, selection)
                        }
                        onReady(payload)
                    } catch (error: Exception) {
                        onError(error.localizedMessage ?: "Unable to create this export.")
                    }
                }
            }
        )
    }

    internal fun shareReportPayload(payload: ReportExportManager.ExportPayload) {
        try {
            val directory = File(cacheDir, "exports")
            if (!directory.exists()) directory.mkdirs()
            val file = File(directory, payload.fileName)
            file.writeBytes(payload.bytes)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = payload.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, payload.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share RSS Money Manager export"))
        } catch (error: Exception) {
            Snackbar.make(binding.root, error.localizedMessage ?: "Unable to open sharing options.", Snackbar.LENGTH_LONG).show()
        }
    }

    internal fun saveReportPayload(payload: ReportExportManager.ExportPayload) {
        pendingReportPayload = payload
        RssMoneyManagerApplication.externalDocumentPickerActive = true
        runCatching { saveReportLauncher.launch(payload.fileName) }.onFailure {
            RssMoneyManagerApplication.externalDocumentPickerActive = false
            pendingReportPayload = null
            Snackbar.make(binding.root, it.localizedMessage ?: "Unable to open save location.", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun writePendingReport(uri: Uri) {
        val payload = pendingReportPayload ?: return
        pendingReportPayload = null
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(payload.bytes)
                        output.flush()
                    } ?: error("Could not open the selected save location.")
                }
            }
            val message = if (result.isSuccess) {
                "Export saved: " + payload.fileName
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Could not save export."
            }
            Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun performGoogleDriveBackup() {
        val connectedEmail = GoogleDriveSyncManager.getConnectedAccountEmail(this)
        lifecycleScope.launch {
            val result = GoogleDriveSyncManager.uploadEncryptedBackupToDrive(this@MainActivity)
            val msg = result.getOrElse { "Sync error: ${it.localizedMessage ?: "Failed"}" }
            val bar = Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG)
            if (connectedEmail.isBlank()) {
                bar.setAction("Sign In") {
                    driveSignInLauncher.launch(GoogleDriveSyncManager.getSignInIntent(this@MainActivity))
                }
            }
            bar.show()
        }
    }

    private fun performGoogleDriveRestore() {
        lifecycleScope.launch {
            val result = GoogleDriveSyncManager.downloadAndRestoreFromDrive(this@MainActivity)
            result.fold(
                onSuccess = { validation ->
                    loadPersistedState(forceReloadTransactionsFromPrefs = true)
                    refreshAllScreens()
                    Snackbar.make(binding.root, validation.message, Snackbar.LENGTH_LONG).show()
                },
                onFailure = { err ->
                    IconColorPickerHelper.showActionInfo(
                        context = this@MainActivity,
                        icon = "⚠️",
                        title = "Backup Cannot Be Restored",
                        message = err.localizedMessage ?: "Google Drive restore failed."
                    )
                }
            )
        }
    }

    private fun exportCsv() {
        val root = binding.root as? ViewGroup ?: return
        val csv = BackupRestoreManager.exportTransactionsToCsv(this)
        lateinit var handle: IconColorPickerHelper.FullScreenOverlayHandle
        handle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "CSV Export",
            screenTag = "csv_export_fullscreen",
            bottomButtonLabel = "Copy CSV",
            onBottomButton = {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("RSS Money Manager CSV", csv))
                Snackbar.make(binding.root, "CSV copied!", Snackbar.LENGTH_SHORT).show()
                handle.dismiss()
            },
            elevationDp = 42f,
            toolbarActions = listOf(
                "↗" to {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        putExtra(Intent.EXTRA_TEXT, csv)
                        type = "text/plain"
                    }, "Share CSV"))
                }
            )
        )
        handle.content.addView(EditText(this).apply {
            setText(csv)
            textSize = 11.5f
            isFocusable = false
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.rss_surface))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        })
    }

    private fun showCategoryManager() {
        val intent = Intent(this, CategoryManagerActivity::class.java).apply {
            putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, false)
        }
        categoryManagerLauncher.launch(intent)
    }

    /** Dedicated grip: drag starts on movement, without a long-press delay. */
    private fun walletDragHandle(
        wallet: Wallet,
        iconColor: Int = ContextCompat.getColor(this@MainActivity, R.color.rss_muted),
        sizeSp: Float = 20f
    ): TextView {
        return TextView(this).apply {
            text = "⠿"
            textSize = sizeSp
            gravity = Gravity.CENTER
            setTextColor(iconColor)
            contentDescription = "Drag to reorder " + wallet.name
            isClickable = true
            isFocusable = true
            val touchSlop = android.view.ViewConfiguration.get(this@MainActivity).scaledTouchSlop
            var downX = 0f
            var downY = 0f
            var dragging = false
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        dragging = false
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (!dragging && (kotlin.math.abs(event.rawX - downX) > touchSlop || kotlin.math.abs(event.rawY - downY) > touchSlop)) {
                            dragging = true
                            startWalletReorderDrag(view, wallet)
                        }
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        dragging = false
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                true
            }
        }
    }

    private fun startWalletReorderDrag(view: View, wallet: Wallet) {
        val clip = ClipData.newPlainText("rss-wallet", wallet.name)
        view.startDragAndDrop(clip, View.DragShadowBuilder(view), wallet.name, 0)
    }

    private fun handleWalletReorderDrop(
        event: android.view.DragEvent,
        targetName: String,
        targetView: View? = null
    ): Boolean {
        when (event.action) {
            android.view.DragEvent.ACTION_DRAG_STARTED -> return event.clipDescription?.label == "rss-wallet"
            android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                targetView?.animate()?.scaleX(0.96f)?.scaleY(0.96f)?.alpha(0.85f)?.setDuration(100L)?.start()
                return true
            }
            android.view.DragEvent.ACTION_DRAG_EXITED, android.view.DragEvent.ACTION_DRAG_ENDED -> {
                targetView?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(100L)?.start()
                return true
            }
            android.view.DragEvent.ACTION_DROP -> {
                targetView?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(80L)?.start()
                val sourceName = event.localState as? String ?: return false
                val from = wallets.indexOfFirst { it.name.equals(sourceName, true) }
                val to = wallets.indexOfFirst { it.name.equals(targetName, true) }
                if (from >= 0 && to >= 0 && from != to) {
                    val moved = wallets.removeAt(from)
                    wallets.add(to, moved)
                    refreshAllScreens()
                    persistState()
                }
                return true
            }
        }
        return true
    }

    private fun showWalletDialog(existing: Wallet?) {
        val rootGroup = binding.root as? ViewGroup ?: return
        val name = IconColorPickerHelper.styledEditText(this, "Wallet name", existing?.name ?: "", InputType.TYPE_CLASS_TEXT)
        val walletTypes = listOf("Cash", "Bank", "Card", "Savings", "Credit", "Investment", "Other")
        var selectedType = existing?.type?.takeIf { it.isNotBlank() } ?: "Bank"
        val opening = IconColorPickerHelper.styledEditText(
            this,
            "Opening balance",
            if (existing?.payLaterEnabled == true) "0.00" else existing?.openingMinor?.let { BigDecimal.valueOf(it, 2).toPlainString() } ?: "0.00",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply {
            if (existing?.payLaterEnabled == true) {
                isEnabled = false
            }
        }
        lateinit var overlayHandle: IconColorPickerHelper.FullScreenOverlayHandle
        overlayHandle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = rootGroup,
            activeOverlays = activeOverlays,
            title = if (existing == null) "Add Wallet" else "Edit Wallet",
            screenTag = "wallet_editor_fullscreen",
            bottomButtonLabel = if (existing == null) "Add Wallet" else "Save Wallet",
            onBottomButton = {
                val newName = name.text.toString().trim()
                val newType = selectedType.trim().ifEmpty { "Other" }
                val newOpening = if (existing?.payLaterEnabled == true) 0L else parseMinor(opening.text.toString())
                if (newName.isEmpty()) {
                    Snackbar.make(binding.root, "Enter a wallet name", Snackbar.LENGTH_SHORT).show()
                } else if (wallets.any { it.name.equals(newName, true) && it !== existing }) {
                    Snackbar.make(binding.root, "Wallet name already exists", Snackbar.LENGTH_SHORT).show()
                } else {
                    if (existing == null) {
                        wallets.add(Wallet(newName, newType, newOpening))
                    } else {
                        val oldName = existing.name
                        if (!existing.payLaterEnabled && existing.openingMinor != newOpening) {
                            existing.initialAmountHistory.add(
                                WalletInitialAmountChange(existing.openingMinor, newOpening, System.currentTimeMillis())
                            )
                        }
                        existing.name = newName; existing.type = newType; existing.openingMinor = newOpening
                        recentTransactions.forEach { tx ->
                            if (tx.type == "Transfer") {
                                tx.wallet = tx.wallet.replace("$oldName → ", "$newName → ").replace(" → $oldName", " → $newName")
                            } else {
                                val updatedSplits = WalletSplitHelper.renameWalletInSplitsJson(tx.walletSplitsJson, oldName, newName)
                                if (updatedSplits != tx.walletSplitsJson) {
                                    tx.walletSplitsJson = updatedSplits
                                    tx.wallet = WalletSplitHelper.displayWalletLabel(WalletSplitHelper.parseExplicitSplits(updatedSplits), tx.wallet)
                                } else if (tx.wallet.equals(oldName, true)) {
                                    tx.wallet = newName
                                }
                            }
                        }
                        if (!oldName.equals(newName, ignoreCase = true)) {
                            PayableManager.getInstance(this@MainActivity).renameWallet(oldName, newName)
                        }
                        syncTransactionsToDatabase()
                    }
                    refreshAllScreens()
                    persistState()
                    overlayHandle.dismiss()
                }
            },
            elevationDp = 42f
        )

        val typeValue = TextView(this).apply {
            text = "$selectedType ▾"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_text))
        }
        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.keypad_key_bg)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
            isClickable = true
            isFocusable = true
            addView(TextView(this@MainActivity).apply {
                text = "Account type"
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(typeValue)
            setOnClickListener {
                IconColorPickerHelper.openSingleChoiceOverlay(
                    context = this@MainActivity,
                    root = rootGroup,
                    activeOverlays = activeOverlays,
                    title = "Account type",
                    items = walletTypes,
                    selectedIndex = walletTypes.indexOfFirst { it.equals(selectedType, true) }.coerceAtLeast(0),
                    onSelected = { idx ->
                        selectedType = walletTypes[idx]
                        typeValue.text = "$selectedType ▾"
                    }
                )
            }
        }

        overlayHandle.content.addView(IconColorPickerHelper.sectionLabel(this, "Wallet Name"))
        overlayHandle.content.addView(name)
        overlayHandle.content.addView(IconColorPickerHelper.sectionLabel(this, "Account Type"))
        overlayHandle.content.addView(typeRow)
        overlayHandle.content.addView(IconColorPickerHelper.sectionLabel(this, "Opening Balance"))
        overlayHandle.content.addView(opening)
    }

    private fun confirmDeleteWallet(wallet: Wallet) {
        if (WalletPolicy.isPrimaryCashWallet(wallets.map { it.name to it.type }, wallet.name)) {
            Snackbar.make(binding.root, "The default Cash wallet cannot be deleted.", Snackbar.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            val inUse = withContext(Dispatchers.IO) {
                val roomTransactions = runCatching {
                    AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                }.getOrDefault(emptyList())
                val preferenceTransactions = runCatching {
                    val array = JSONArray(prefs.getString("transactions", null) ?: "[]")
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let { obj ->
                            Triple(obj.optString("type"), obj.optString("wallet"), obj.optString("walletSplitsJson"))
                        }
                    }
                }.getOrDefault(emptyList())
                val hasPayablePayments = PayableManager.getInstance(applicationContext).hasPaymentsForWallet(wallet.name)
                hasPayablePayments || roomTransactions.any { tx ->
                    WalletSplitHelper.matchesWallet(tx.type, wallet.name, tx.wallet, tx.walletSplitsJson)
                } || preferenceTransactions.any { tx ->
                    WalletSplitHelper.matchesWallet(tx.first, wallet.name, tx.second, tx.third)
                }
            }
            if (inUse) {
                IconColorPickerHelper.showActionInfo(
                    context = this@MainActivity,
                    icon = "🔒",
                    title = "Wallet is in use",
                    message = "${wallet.name} has transaction history, a split allocation, or a transfer reference. Move or remove those transactions before deleting this wallet."
                )
                return@launch
            }
            IconColorPickerHelper.showActionConfirm(
                context = this@MainActivity,
                icon = "🗑️",
                title = "Delete Wallet",
                message = "Delete ${wallet.name}? This wallet has no linked transactions.",
                confirmLabel = "Delete",
                danger = true
            ) {
                wallets.remove(wallet)
                if (wallets.isEmpty()) wallets.add(Wallet("Cash", "Cash", 0L))
                persistState()
                refreshAllScreens()
            }
        }
    }

    private fun showSavingsGoalManager() {
        val root = binding.root as? ViewGroup ?: return
        FeatureScreensOverlay.showSavingsGoalsScreen(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            goals = savingsGoals,
            formatMinor = ::formatMinor,
            parseMinor = ::parseMinor,
            onGoalsChanged = {
                persistState()
                reloadTransactionsFromRoomImmediately()
                refreshAllScreens()
                WidgetDataHelper.refreshAllWidgetsAsync(this)
            }
        )
    }

    private fun walletDefinitions(): List<WalletBalanceHelper.WalletDefinition> = wallets.map { w ->
        WalletBalanceHelper.WalletDefinition(
            name = w.name,
            type = w.type,
            openingMinor = if (w.payLaterEnabled) 0L else w.openingMinor,
            icon = w.icon,
            color = w.color,
            excluded = w.excluded,
            currencyCode = w.currencyCode,
            bankLogoId = w.bankLogoId,
            payLaterEnabled = w.payLaterEnabled
        )
    }

    private fun effectiveWalletCurrencyCode(wallet: Wallet): String {
        val configured = wallet.currencyCode.trim()
        if (configured.isNotEmpty()) return configured.uppercase(Locale.ROOT)
        return CurrencyManager.getSelectedCurrency(this).code.uppercase(Locale.ROOT)
    }

    private fun formatSingleOrLkrMinor(minor: Long, singleCurrencyCode: String?): String {
        if (hideAmounts) return "••••••"
        val code = singleCurrencyCode?.trim()?.uppercase(Locale.ROOT)
        if (!code.isNullOrEmpty()) {
            val cur = CurrencyManager.findByCode(code)
            if (cur != null) return CurrencyManager.formatMinorWithCurrency(this, minor, cur)
        }
        return formatLkrMinor(minor)
    }

    private fun includedWalletSets(): Triple<HashSet<String>, HashSet<String>, HashMap<String, Boolean>> {
        val includedNormalWallets = HashSet<String>(wallets.size * 2)
        val includedAllWallets = HashSet<String>(wallets.size * 2)
        val payableExclusionsLower = HashMap<String, Boolean>()
        for (i in wallets.indices) {
            val w = wallets[i]
            val key = w.name.trim().lowercase(Locale.ROOT)
            if (key.isEmpty()) continue
            if (!w.excluded) {
                includedAllWallets.add(key)
                if (!w.payLaterEnabled) includedNormalWallets.add(key)
            }
            if (w.payLaterEnabled) {
                payableExclusionsLower[key] = w.excluded
            }
        }
        return Triple(includedAllWallets, includedNormalWallets, payableExclusionsLower)
    }

    private fun txMinorToLkr(amountMinor: Long, tx: UiTransaction): Long {
        if (amountMinor == 0L) return 0L
        val code = tx.currencyCode.trim().uppercase(Locale.ROOT).ifBlank { "LKR" }
        if (code == "LKR") return amountMinor
        val rate = tx.exchangeRateToLkrScaled.takeIf { it > 0L }
            ?: OnlineExchangeRateManager.cachedRateToLkr(this, code, allowStale = true).takeIf { it > 0L }
            ?: 0L
        if (rate <= 0L) return amountMinor
        return runCatching {
            HistoricalCurrencyConversion.convertMinorToLkr(amountMinor, code, rate)
        }.getOrDefault(amountMinor)
    }

    private fun eligibleLkrForTx(
        tx: UiTransaction,
        includedAllWallets: Set<String>,
        includedNormalWallets: Set<String>
    ): Pair<Long, Long> {
        val splitsRaw = tx.walletSplitsJson
        if (splitsRaw.isEmpty() || splitsRaw == "[]") {
            val wKey = tx.wallet.trim().lowercase(Locale.ROOT)
            if (wKey !in includedAllWallets) return 0L to 0L
            val lkrAmt = txMinorToLkr(tx.totalMinor, tx)
            val normalAmt = if (wKey in includedNormalWallets) lkrAmt else 0L
            return lkrAmt to normalAmt
        }
        val explicit = WalletSplitHelper.parseExplicitSplits(splitsRaw)
        if (explicit.isEmpty()) {
            val wKey = tx.wallet.trim().lowercase(Locale.ROOT)
            if (wKey !in includedAllWallets) return 0L to 0L
            val lkrAmt = txMinorToLkr(tx.totalMinor, tx)
            val normalAmt = if (wKey in includedNormalWallets) lkrAmt else 0L
            return lkrAmt to normalAmt
        }
        var totalEligibleLkr = 0L
        var normalEligibleLkr = 0L
        for (j in explicit.indices) {
            val split = explicit[j]
            val sKey = split.wallet.trim().lowercase(Locale.ROOT)
            if (sKey in includedAllWallets) {
                val lkrAmt = txMinorToLkr(split.amountMinor, tx)
                totalEligibleLkr = Math.addExact(totalEligibleLkr, lkrAmt)
                if (sKey in includedNormalWallets) {
                    normalEligibleLkr = Math.addExact(normalEligibleLkr, lkrAmt)
                }
            }
        }
        return totalEligibleLkr to normalEligibleLkr
    }

    private fun eligibleTransferNormalLkr(tx: UiTransaction, includedNormalWallets: Set<String>): Long {
        val arrowIdx = tx.wallet.indexOf('→')
        if (arrowIdx <= 0 || tx.wallet.indexOf('→', arrowIdx + 1) >= 0) return 0L
        val sourceName = tx.wallet.substring(0, arrowIdx).trim().lowercase(Locale.ROOT)
        val targetName = tx.wallet.substring(arrowIdx + 1).trim().lowercase(Locale.ROOT)
        if (sourceName == targetName) return 0L
        val sourceIncluded = sourceName in includedNormalWallets
        val targetIncluded = targetName in includedNormalWallets
        if (!sourceIncluded && !targetIncluded) return 0L
        val splitsRaw = tx.walletSplitsJson
        val details = if (splitsRaw.isEmpty() || splitsRaw == "[]") null
            else WalletSplitHelper.parseTransferCurrencyDetails(splitsRaw)
        var delta = 0L
        if (sourceIncluded) {
            val source = txMinorToLkr(tx.totalMinor, tx)
            delta = Math.addExact(delta, -source)
        }
        if (targetIncluded) {
            val targetAmount = details?.targetAmountMinor ?: tx.totalMinor
            val targetCurrency = (details?.targetCurrencyCode ?: tx.currencyCode).trim().uppercase(Locale.ROOT).ifBlank { "LKR" }
            val targetRate = (details?.targetExchangeRateToLkrScaled ?: tx.exchangeRateToLkrScaled).takeIf { it > 0L }
                ?: OnlineExchangeRateManager.cachedRateToLkr(this, targetCurrency, allowStale = true).takeIf { it > 0L }
                ?: 0L
            val target = if (targetCurrency == "LKR" || targetRate <= 0L) {
                targetAmount
            } else {
                runCatching {
                    HistoricalCurrencyConversion.convertMinorToLkr(targetAmount, targetCurrency, targetRate)
                }.getOrDefault(targetAmount)
            }
            delta = Math.addExact(delta, target)
        }
        return delta
    }

    private fun computeWalletBalancesSnapshot(
        ignoreFuture: Boolean = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false),
        nowMs: Long = System.currentTimeMillis()
    ): WalletBalanceHelper.WalletBalanceSnapshot = WalletBalanceHelper.computeWalletBalancesSnapshot(
        context = this,
        transactions = recentTransactions.map { it.toEntity() },
        definitions = walletDefinitions(),
        ignoreFuture = ignoreFuture,
        nowMs = nowMs
    )

    private fun computeAllWalletBalances(ignoreFuture: Boolean, nowMs: Long): Map<String, Long> =
        computeWalletBalancesSnapshot(ignoreFuture, nowMs).byExactName

    private fun walletBalance(wallet: Wallet): Long {
        val fallback = if (wallet.payLaterEnabled) 0L else wallet.openingMinor
        return computeWalletBalancesSnapshot().balanceFor(wallet.name) ?: fallback
    }

    private fun walletOpeningBalanceLkr(wallet: Wallet): Long {
        val code = effectiveWalletCurrencyCode(wallet)
        val rate = if (code.equals("LKR", true)) HistoricalCurrencyConversion.RATE_SCALE else {
            OnlineExchangeRateManager.cachedRateToLkr(this, code, allowStale = true).takeIf { it > 0L }
                ?: recentTransactions.firstOrNull { it.currencyCode.equals(code, true) && it.exchangeRateToLkrScaled > 0L }
                    ?.exchangeRateToLkrScaled
                ?: recentTransactions.asSequence()
                    .mapNotNull { WalletSplitHelper.parseTransferCurrencyDetails(it.walletSplitsJson) }
                    .firstOrNull { it.targetCurrencyCode.equals(code, true) && it.targetExchangeRateToLkrScaled > 0L }
                    ?.targetExchangeRateToLkrScaled
                ?: 0L
        }
        if (rate <= 0L) return 0L
        if (wallet.openingMinor == 0L) return 0L
        val absOpening = if (wallet.openingMinor == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(wallet.openingMinor)
        val absLkr = runCatching {
            HistoricalCurrencyConversion.convertMinorToLkr(absOpening, code, rate)
        }.getOrDefault(0L)
        return if (wallet.openingMinor < 0L) -absLkr else absLkr
    }

    private fun refreshOnlineExchangeRates() {
        val codes = (wallets.map { it.currencyCode } + recentTransactions.map { it.currencyCode })
            .filter { it.isNotBlank() && !it.equals("LKR", true) }
            .toSet()
        if (codes.isEmpty()) return
        lifecycleScope.launch {
            OnlineExchangeRateManager.refreshRates(this@MainActivity, codes)
            recalculateFinancialState()
            refreshAllScreens()
        }
    }

    private fun recalculateFinancialState() {
        val ignoreFuture = prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)
        val nowMs = System.currentTimeMillis()
        val entities = recentTransactions.map { it.toEntity() }
        val definitions = walletDefinitions()
        val snapshot = WalletBalanceHelper.computeWalletBalancesSnapshot(
            context = this,
            transactions = entities,
            definitions = definitions,
            ignoreFuture = ignoreFuture,
            nowMs = nowMs
        )

        // Home balance now uses the exact same per-wallet snapshot as Accounts and widgets.
        // This removes the former second, separately-maintained balance calculation.
        balanceMinor = WalletBalanceHelper.computeNetBalanceLkr(
            context = this,
            snapshot = snapshot,
            definitions = definitions,
            transactions = entities.filter { !(ignoreFuture && it.date > nowMs) }
        )

        val (includedAllWallets, _, _) = includedWalletSets()
        var incomeTotal = 0L
        var expenseTotal = 0L
        for (tx in recentTransactions) {
            if (ignoreFuture && tx.timestampMillis > nowMs) continue
            if (!tx.type.equals("Income", ignoreCase = true) &&
                !tx.type.equals("Expense", ignoreCase = true)
            ) continue

            val (eligibleLkr, _) = eligibleLkrForTx(
                tx = tx,
                includedAllWallets = includedAllWallets,
                includedNormalWallets = emptySet()
            )
            if (eligibleLkr == 0L) continue
            if (tx.type.equals("Income", ignoreCase = true)) {
                incomeTotal = Math.addExact(incomeTotal, eligibleLkr)
            } else {
                expenseTotal = Math.addExact(expenseTotal, eligibleLkr)
            }
        }
        incomeMinor = incomeTotal
        expenseMinor = expenseTotal
    }

    private fun persistState(triggerSync: Boolean = true) {
        val transactionsJson = JSONArray()
        recentTransactions.forEach { t ->
            transactionsJson.put(JSONObject().apply {
                put("type", t.type)
                put("count", t.count)
                put("unitMinor", t.unitMinor)
                put("totalMinor", t.totalMinor)
                put("description", t.description)
                put("category", t.category)
                put("wallet", t.wallet)
                put("memo", t.memo)
                put("recurring", t.recurring)
                put("timestampMillis", t.timestampMillis)
                put("currencyCode", t.currencyCode)
                put("lkrAmountMinor", t.lkrAmountMinor)
                put("exchangeRateToLkrScaled", t.exchangeRateToLkrScaled)
                if (t.walletSplitsJson.isNotBlank()) put("walletSplitsJson", t.walletSplitsJson)
                val items = JSONArray()
                t.items.forEach { item ->
                    items.put(JSONObject().apply {
                        put("name", item.name)
                        put("quantity", item.quantity)
                        put("unitMinor", item.unitMinor)
                        put("totalMinor", item.totalMinor)
                    })
                }
                put("items", items)
            })
        }
        val persistedWalletsJson = JSONArray().apply {
            wallets.forEach { w ->
                put(JSONObject().apply {
                    put("name", w.name)
                    put("type", w.type)
                    put("openingMinor", if (w.payLaterEnabled) 0L else w.openingMinor)
                    put("excluded", w.excluded)
                    put("payLaterEnabled", w.payLaterEnabled)
                    if (w.currencyCode.isNotBlank()) put("currencyCode", w.currencyCode)
                    if (w.icon.isNotBlank()) put("icon", w.icon)
                    if (w.bankLogoId.isNotBlank()) put("bankLogoId", w.bankLogoId)
                    if (w.color != 0) put("color", w.color)
                    put("initialAmountHistory", JSONArray().apply {
                        w.initialAmountHistory.forEach { change ->
                            put(JSONObject().apply {
                                put("previousMinor", change.previousMinor)
                                put("newMinor", change.newMinor)
                                put("timestampMillis", change.timestampMillis)
                            })
                        }
                    })
                })
            }
        }.toString()
        prefs.edit()
            .putString("budgets", BudgetRecord.toJsonArray(budgets).toString())
            .putString("savingsGoals", SavingsGoalRecord.toJsonArray(savingsGoals).toString())
            .putLong("balanceMinor", balanceMinor)
            .putLong("incomeMinor", incomeMinor)
            .putLong("expenseMinor", expenseMinor)
            .putString("transactions", transactionsJson.toString())
            .putString("categories", JSONArray(categories).toString())
            .putString("wallets", persistedWalletsJson)
            .putString("wallets_json", persistedWalletsJson)
            .apply()
        WidgetDataHelper.refreshAllWidgetsAsync(this)
        if (triggerSync) {
            RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
        }
    }

    private fun syncTransactionsToDatabase() {
        val snapshot = recentTransactions.map { it.toEntity() }
        lifecycleScope.launch(Dispatchers.IO) {
            transactionRepository.replaceAll(snapshot)
        }
    }

    private fun refreshAfterRestore() {
        // Restore can contain 10k+ historical rows. Do not parse the serialized
        // SharedPreferences transaction snapshot on the UI thread; Room is authoritative.
        periodFilterState = PeriodFilterState(PeriodMode.ALL)
        currentSearchQuery = ""
        isCalendarMode = false
        selectedCalendarDayOfMonth = null
        PayableManager.getInstance(this).reloadFromPrefs()
        loadPersistedState(forceReloadTransactionsFromPrefs = false)
        reloadTransactionsFromRoomImmediately()
    }

    private fun loadPersistedState(forceReloadTransactionsFromPrefs: Boolean = false) {
        budgets.clear()
        prefs.getString("budgets", null)?.let { raw ->
            budgets.addAll(BudgetRecord.fromJsonArray(raw))
        }
        savingsGoals.clear()
        prefs.getString("savingsGoals", null)?.let { raw ->
            savingsGoals.addAll(SavingsGoalRecord.fromJsonArray(raw))
        }
        balanceMinor = prefs.getLong("balanceMinor", 0L)
        incomeMinor = prefs.getLong("incomeMinor", 0L)
        expenseMinor = prefs.getLong("expenseMinor", 0L)

        categories.clear()
        categories.addAll(CategoryIconHelper.loadOrderedCategories(this))
        if (categories.isEmpty()) categories.addAll(defaultCategories)

        wallets.clear()
        val rawWallets = WalletBalanceHelper.loadWalletsRawJson(this)
        rawWallets?.let { raw ->
            try {
                val a = JSONArray(raw)
                for (i in 0 until a.length()) {
                    val obj = a.getJSONObject(i)
                    val payLater = obj.optBoolean("payLaterEnabled", false)
                    wallets.add(
                        Wallet(
                            name = obj.optString("name"),
                            type = obj.optString("type", "Other"),
                            openingMinor = if (payLater) 0L else obj.optLong("openingMinor", 0L),
                            icon = obj.optString("icon", ""),
                            color = obj.optInt("color", 0),
                            excluded = obj.optBoolean("excluded", false),
                            currencyCode = obj.optString("currencyCode", ""),
                            bankLogoId = obj.optString("bankLogoId", ""),
                            initialAmountHistory = mutableListOf<WalletInitialAmountChange>().apply {
                                val history = obj.optJSONArray("initialAmountHistory") ?: JSONArray()
                                for (historyIndex in 0 until history.length()) {
                                    val item = history.optJSONObject(historyIndex) ?: continue
                                    add(WalletInitialAmountChange(
                                        previousMinor = item.optLong("previousMinor", 0L),
                                        newMinor = item.optLong("newMinor", 0L),
                                        timestampMillis = item.optLong("timestampMillis", 0L)
                                    ))
                                }
                            },
                            payLaterEnabled = payLater
                        )
                    )
                }
            } catch (_: Exception) { wallets.clear() }
        }

        if (forceReloadTransactionsFromPrefs) {
            recentTransactions.clear()
            val raw = prefs.getString("transactions", null)
            if (raw != null) {
                try {
                    val a = JSONArray(raw)
                    for (i in 0 until a.length()) {
                        val obj = a.getJSONObject(i)
                        val itemsJson = obj.optJSONArray("items") ?: JSONArray()
                        val items = buildList {
                            for (j in 0 until itemsJson.length()) {
                                val item = itemsJson.getJSONObject(j)
                                add(TransactionItem(item.optString("name"), item.optLong("quantity", 1L), item.optLong("unitMinor", 0L), item.optLong("totalMinor", 0L)))
                            }
                        }
                        recentTransactions.add(
                            UiTransaction(
                                type = obj.optString("type"),
                                count = obj.optLong("count", 1L),
                                unitMinor = obj.optLong("unitMinor", 0L),
                                totalMinor = obj.optLong("totalMinor", 0L),
                                description = obj.optString("description"),
                                category = obj.optString("category"),
                                wallet = obj.optString("wallet"),
                                memo = obj.optString("memo"),
                                items = items,
                                recurring = obj.optBoolean("recurring", false),
                                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                                walletSplitsJson = obj.optString("walletSplitsJson", ""),
                                currencyCode = obj.optString("currencyCode", "LKR"),
                                lkrAmountMinor = obj.optLong("lkrAmountMinor", obj.optLong("totalMinor", 0L)),
                                exchangeRateToLkrScaled = obj.optLong("exchangeRateToLkrScaled", 100_000_000L)
                            )
                        )
                    }
                } catch (_: Exception) {
                    recentTransactions.clear()
                }
            }
        }
        recalculateFinancialState()
    }

    private fun categoryNames(): List<String> = (
        categories +
            CategoryIconHelper.loadOrderedCategories(this, "Income") +
            CategoryIconHelper.loadOrderedCategories(this, "Expense") +
            defaultCategories
        ).filter { it.isNotBlank() }.distinctBy { it.trim().lowercase() }
    private fun walletNames(): List<String> =
        WalletSplitHelper.realWalletNames(wallets.map { it.name }).ifEmpty { listOf("Cash") }

    private fun field(hint: String, value: String, inputType: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        this.inputType = inputType
        textSize = 15f
        setSingleLine(true)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun dropdownField(hint: String, values: List<String>, value: String): AutoCompleteTextView = AutoCompleteTextView(this).apply {
        this.hint = hint
        setText(value, false)
        setAdapter(ArrayAdapter(this@MainActivity, android.R.layout.simple_dropdown_item_1line, values))
        inputType = InputType.TYPE_CLASS_TEXT
        textSize = 15f
        setSingleLine(true)
        setOnClickListener { showDropDown() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun parseMinor(value: String): Long = CurrencyManager.parseMinor(value)
    private fun formatMinor(value: Long): String = CurrencyManager.formatMinor(this, value)
    private fun formatLkrMinor(value: Long): String =
        CurrencyManager.formatMinor(value, CurrencyManager.findByCode("LKR")!!)
    private fun displayLkrMinor(value: Long): String = if (hideAmounts) "••••••" else formatLkrMinor(value)
    private fun formatTransactionAmountInLkr(transaction: Transaction, amountMinor: Long = transaction.amount): String {
        val localCurrency = CurrencyManager.findByCode("LKR")!!
        val localMinor = if (amountMinor == transaction.amount) {
            transaction.lkrAmountMinor
        } else {
            HistoricalCurrencyConversion.convertMinorToLkr(
                amountMinor, transaction.currencyCode, transaction.exchangeRateToLkrScaled
            )
        }
        return CurrencyManager.formatMinor(localMinor, localCurrency)
    }
    private fun displayMinor(value: Long): String = if (hideAmounts) "••••••" else formatMinor(value)
    private fun formatDateTime(millis: Long): String = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(millis))
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    @Deprecated("Activity Result API migration will be handled with attachment persistence")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PHOTO_REQUEST && resultCode == RESULT_OK) data?.data?.let { uri ->
            photoUriHolder = uri
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    override fun onDestroy() {
        stickyHeaderAnimator?.cancel()
        stickyHeaderAnimator = null
        refreshStickyDateCallback = null
        if (::appUpdateController.isInitialized) {
            appUpdateController.stopListening()
        }
        _binding = null
        super.onDestroy()
    }

    private fun Transaction.toUiTransaction(): UiTransaction {
        val parsedItems = if (itemsJson.isBlank() || itemsJson == "[]") {
            emptyList()
        } else {
            runCatching {
                val arr = JSONArray(itemsJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            TransactionItem(
                                name = obj.optString("name"),
                                quantity = obj.optLong("quantity", 1L),
                                unitMinor = obj.optLong("unitMinor", 0L),
                                totalMinor = obj.optLong("totalMinor", 0L)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        return UiTransaction(
            id = id,
            type = type,
            count = count,
            unitMinor = unitMinor,
            totalMinor = amount,
            description = description,
            category = category,
            wallet = wallet,
            memo = memo,
            items = parsedItems,
            recurring = recurring,
            timestampMillis = date,
            walletSplitsJson = walletSplitsJson,
            currencyCode = currencyCode,
            lkrAmountMinor = lkrAmountMinor,
            exchangeRateToLkrScaled = exchangeRateToLkrScaled
        )
    }

    private fun UiTransaction.toEntity(): Transaction {
        val itemsArray = JSONArray()
        items.forEach { item ->
            itemsArray.put(JSONObject().apply {
                put("name", item.name)
                put("quantity", item.quantity)
                put("unitMinor", item.unitMinor)
                put("totalMinor", item.totalMinor)
            })
        }
        return Transaction(
            id = id,
            amount = totalMinor,
            description = description,
            category = category,
            date = timestampMillis,
            type = type,
            count = count,
            unitMinor = unitMinor,
            wallet = wallet,
            memo = memo,
            recurring = recurring,
            itemsJson = itemsArray.toString(),
            walletSplitsJson = walletSplitsJson,
            currencyCode = currencyCode,
            lkrAmountMinor = lkrAmountMinor,
            exchangeRateToLkrScaled = exchangeRateToLkrScaled
        )
    }

    private fun UiTransaction.toAnalyticsSnapshot(): AnalyticsTxSnapshot = AnalyticsTxSnapshot(
        id = id,
        type = type,
        totalMinor = totalMinor,
        description = description,
        category = category,
        wallet = wallet,
        memo = memo,
        recurring = recurring,
        timestampMillis = timestampMillis,
        walletSplitsJson = walletSplitsJson,
        currencyCode = currencyCode,
        lkrAmountMinor = lkrAmountMinor,
        exchangeRateToLkrScaled = exchangeRateToLkrScaled
    )

    private data class UiTransaction(
        val id: Long = 0L,
        val type: String,
        val count: Long,
        val unitMinor: Long,
        val totalMinor: Long,
        val description: String,
        var category: String,
        var wallet: String,
        val memo: String,
        val items: List<TransactionItem>,
        val recurring: Boolean,
        val timestampMillis: Long = System.currentTimeMillis(),
        var walletSplitsJson: String = "",
        val currencyCode: String = "LKR",
        val lkrAmountMinor: Long = totalMinor,
        val exchangeRateToLkrScaled: Long = 100_000_000L
    )

    private data class Wallet(
        var name: String,
        var type: String,
        var openingMinor: Long,
        var icon: String = "",
        var color: Int = 0,
        var excluded: Boolean = false,
        var currencyCode: String = "",
        var bankLogoId: String = "",
        var initialAmountHistory: MutableList<WalletInitialAmountChange> = mutableListOf(),
        var payLaterEnabled: Boolean = false
    )
    private data class TransactionItem(val name: String, val quantity: Long, val unitMinor: Long, val totalMinor: Long)

    private class SimpleTextWatcher(private val callback: () -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = callback()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    companion object {
        private const val KEY_HAS_SHOWN_FIRST_SYNC_NOTICE = "has_shown_first_sync_notice"
        private const val PHOTO_REQUEST = 7001
        private const val KEY_CURRENT_TAB = "current_tab"
        private const val KEY_SESSION_UNLOCKED = "session_unlocked"
    }
}