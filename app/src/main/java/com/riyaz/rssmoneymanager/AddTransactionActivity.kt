package com.riyaz.rssmoneymanager

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.ClipData
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityAddTransactionBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.io.File
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Dedicated full-page Add / Edit Transaction Activity matching the Expense / Income / Transfer
 * reference screenshots while preserving the mandatory 1–10 entry sequence:
 * 1. Date / Time / Recurring
 * 2. Count (default 1)
 * 3. Amount (unit price)
 * 4. Total (read-only Count × Amount)
 * 5. Description + Smart Memory suggestion
 * 6. Optional Line Items (hidden when empty)
 * 7. Category (Select Category dropdown + quick icon grid)
 * 8. Wallet (with live balance display + Transfer From/To + Fee toggle)
 * 9. Separator
 * 10. Memo + Photo Picker attachment
 */
class AddTransactionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddTransactionBinding
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }
    private val transactionRepository: TransactionRepository by lazy {
        TransactionRepository(AppDatabase.getInstance(applicationContext).transactionDao())
    }
    private val smartMemory by lazy { SmartMemoryManager.getInstance(this) }

    private val defaultCategories = listOf(
        "Dining", "Beverages", "Transport", "House Expenses",
        "Bills", "Shopping", "Groceries", "Health",
        "Sports", "Digital", "Salary", "Other"
    )

    private var editTransactionId: Long = 0L
    private var isStandaloneEntry: Boolean = false
    private var hasPublishedPatchInSession: Boolean = false
    private var selectedType: String = "Expense"
    private var selectedCategory: String = ""
    private var selectedWallet: String = ""
    private var selectedFromWallet: String = ""
    private var selectedToWallet: String = ""
    private var selectedTimestampMillis: Long = System.currentTimeMillis()
    private var rateFetchInProgress: Boolean = false
    private var isRecurring: Boolean = false
    private var recurringSpec: RecurringSpec = RecurringSpec(frequency = "None")
    private var attachedPhotoPath: String = ""
    private var walletBalancesMinor: Map<String, Long> = emptyMap()
    private var walletBalancesByLower: Map<String, Long> = emptyMap()
    private var cachedWalletDefs: List<WalletBalanceHelper.WalletDefinition> = emptyList()
    private var hasCompletedInitialResume: Boolean = false
    private var selectedFeeCategory: String = "Transfer Fee"
    private var existingPayableRefId: String = ""
    private var loadedExistingTx: Transaction? = null

    private data class LineItemDraft(val name: String, val quantity: Long, val unitMinor: Long) {
        val lineTotalMinor: Long
            get() = try { Math.multiplyExact(quantity, unitMinor) } catch (_: ArithmeticException) { 0L }
    }

    private data class SplitRowDraft(var wallet: String, var amountText: String)

    private val lineItems = mutableListOf<LineItemDraft>()
    private val splitDrafts = mutableListOf<SplitRowDraft>()
    private var isSplitWalletMode: Boolean = false
    private var isSyncingSplitAmount: Boolean = false
    private var editingLineItemIndex: Int = -1
    private var isDivideMode: Boolean = false
    private var pendingCalcOp: Char? = null
    private var pendingCalcFirst: BigDecimal? = null
    private var keypadTarget: EditText? = null
    private var isApplyingSmartAmount: Boolean = false
    private var isApplyingSmartDescription: Boolean = false
    private var isAmountManuallyEdited: Boolean = false
    private var lastAutoFilledAmountText: String? = null
    private var isApplyingItemSmartAmount: Boolean = false
    private var isItemPriceManuallyEdited: Boolean = false
    private var lastAutoFilledItemPriceText: String? = null
    private var isCategoryDropdownExpanded: Boolean = false
    private var isWalletDropdownExpanded: Boolean = false
    private val activeOverlays = mutableListOf<View>()

    private var categoryViewMode: String = "GRID"
    private var walletViewMode: String = "GRID"
    private val photoPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            RssMoneyManagerApplication.externalDocumentPickerActive = false
            if (uri != null) {
                binding.entryPhotoStatus.text = "Saving receipt photo…"
                binding.entryPhotoStatus.visibility = View.VISIBLE
                lifecycleScope.launch {
                    val savedPath = runCatching {
                        withContext(Dispatchers.IO) { persistReceiptPhoto(uri) }
                    }.getOrElse { error ->
                        Snackbar.make(
                            binding.root,
                            error.localizedMessage ?: "Could not save receipt photo.",
                            Snackbar.LENGTH_LONG
                        ).show()
                        ""
                    }
                    if (savedPath.isNotBlank()) {
                        attachedPhotoPath = savedPath
                        updateReceiptPhotoStatus()
                    }
                }
            }
        }

    private val categoryPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            CategoryIconHelper.reloadFromPrefs(this)
            if (result.resultCode == RESULT_OK) {
                val picked = result.data?.getStringExtra(CategoryManagerActivity.RESULT_CATEGORY_NAME)
                if (!picked.isNullOrBlank()) {
                    selectedCategory = picked
                }
            }
            renderCategoryGrid()
            updateDropdownLabels()
        }

    private var walletPickerTarget: String = "main"
    private val walletPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val normalWallets = loadNormalWallets()
            val allWallets = loadWallets()
            if (result.resultCode == RESULT_OK) {
                val picked = result.data?.getStringExtra(AddWalletActivity.RESULT_WALLET_NAME).orEmpty()
                if (picked.isNotBlank()) {
                    when (walletPickerTarget) {
                        "from" -> selectedFromWallet = picked
                        "to" -> selectedToWallet = picked
                        "split" -> {
                            val existing = splitDrafts.firstOrNull()
                            if (existing != null) existing.wallet = picked
                            else splitDrafts.add(SplitRowDraft(picked, ""))
                        }
                        else -> {
                            selectedWallet = picked
                            isSplitWalletMode = false
                            updateSplitModeUi()
                        }
                    }
                }
            }
            if (selectedWallet.isBlank() || allWallets.none { it.equals(selectedWallet, true) }) {
                selectedWallet = normalWallets.firstOrNull() ?: allWallets.firstOrNull().orEmpty()
            }
            loadWalletBalancesFromDb()
            updateDropdownLabels()
            renderWalletChips()
            renderWalletGrid()
            if (isSplitWalletMode) renderSplitWalletRows()
        }

    override fun onResume() {
        super.onResume()
        if (!hasCompletedInitialResume) {
            hasCompletedInitialResume = true
            return
        }
        if (!isFinishing && !isDestroyed) {
            loadWalletBalancesFromDb()
        }
    }

    private fun launchWalletManager(target: String) {
        walletPickerTarget = target
        walletPickerLauncher.launch(Intent(this, AddWalletActivity::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityAddTransactionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val rootContent = findViewById<android.view.ViewGroup>(android.R.id.content)
                if (binding.entryKeypadContainer.visibility == View.VISIBLE) {
                    hideNumberKeypad(clearFocus = true)
                    return
                }
                if (activeOverlays.isNotEmpty()) {
                    val top = activeOverlays.removeAt(activeOverlays.lastIndex)
                    rootContent?.removeView(top)
                } else {
                    finish()
                }
            }
        })

        CategoryIconHelper.init(this)

        editTransactionId = intent.getLongExtra(EXTRA_TRANSACTION_ID, 0L)
        isStandaloneEntry = intent.getBooleanExtra(EXTRA_STANDALONE_ENTRY, false) && editTransactionId == 0L
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(isStandaloneEntry)
            setTurnScreenOn(isStandaloneEntry)
        } else if (isStandaloneEntry) {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        intent.getStringExtra(EXTRA_INITIAL_TYPE)?.takeIf { it in listOf("Income", "Expense", "Transfer") }?.let {
            selectedType = it
        }
        if (editTransactionId == 0L) {
            val initialDateMillis = intent.getLongExtra(EXTRA_INITIAL_DATE_MILLIS, 0L)
            if (initialDateMillis > 0L) {
                selectedTimestampMillis = initialDateMillis
            }
        }
        val cur = CurrencyManager.getSelectedCurrency(this)
        binding.entryCurrencyPrefix.text = cur.symbol
        binding.entryFeeSummaryText.text = "${cur.symbol} 0"

        selectedCategory = ""
        val wallets = loadWallets()
        val normalWallets = loadNormalWallets()
        val prefilledWallet = intent.getStringExtra("extra_wallet_name")?.trim().orEmpty()
        selectedWallet = wallets.firstOrNull { it.equals(prefilledWallet, true) }
            ?: if (selectedType == "Expense") {
                normalWallets.firstOrNull() ?: wallets.firstOrNull().orEmpty()
            } else {
                normalWallets.firstOrNull().orEmpty()
            }
        selectedFromWallet = normalWallets.firstOrNull() ?: wallets.firstOrNull().orEmpty()
        selectedToWallet = normalWallets.firstOrNull { !it.equals(selectedFromWallet, true) }
            ?: selectedFromWallet
        if (selectedType != "Expense" && WalletPolicy.isPayableWallet(this, selectedWallet)) {
            selectedWallet = normalWallets.firstOrNull().orEmpty()
        }

        setupHeaderAndTabs()
        setupDateAndRecurring()
        setupCalculationListeners()
        setupSmartMemory()
        setupLineItemComposer()
        setupCategoryAndWalletDropdowns()
        setupSplitWalletSection()
        setupTransferFeeSwitch()
        setupPhotoPicker()
        setupCalculatorKeypad()
        applyThemeAccents()

        refreshAutoTransferFeeCategory()
        renderCategoryGrid()
        renderWalletChips()
        renderLineItems()
        updateTypeUi()
        recalculateTotal()
        loadWalletBalancesFromDb()

        if (editTransactionId > 0L) {
            loadExistingTransaction(editTransactionId)
        } else {
            focusDescriptionFieldOnStartup()
        }
    }

    private fun focusDescriptionFieldOnStartup() {
        binding.entryAmountInput.clearFocus()
        binding.entryCountInput.clearFocus()
        binding.entryKeypadContainer.visibility = View.GONE
        binding.entryDescriptionInput.requestFocus()
        binding.entryDescriptionInput.selectAll()
        binding.entryDescriptionInput.post {
            if (isFinishing || isDestroyed) return@post
            if (!binding.entryDescriptionInput.hasFocus()) {
                binding.entryDescriptionInput.requestFocus()
                binding.entryDescriptionInput.selectAll()
            }
            val inputMethod = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            inputMethod?.showSoftInput(binding.entryDescriptionInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun loadWalletBalancesFromDb() {
        lifecycleScope.launch {
            val allTx = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
            }
            smartMemory.backfillAmountsFromTransactionsOnce(allTx)
            val definitions = WalletBalanceHelper.loadWalletDefinitions(applicationContext)
            val snapshot = WalletBalanceHelper.computeWalletBalancesSnapshot(
                context = applicationContext,
                transactions = allTx,
                definitions = definitions
            )
            cachedWalletDefs = definitions
            walletBalancesMinor = snapshot.byExactName
            walletBalancesByLower = snapshot.byLowerName
            updateDropdownLabels()
            updatePayableHelperUi()
            if (isWalletDropdownExpanded) renderWalletGrid()
            if (isSplitWalletMode) renderSplitWalletRows()
        }
    }

    private fun lookupWalletBalanceMinor(walletName: String): Long {
        val key = walletName.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return 0L
        return walletBalancesByLower[key]
            ?: walletBalancesMinor[walletName]
            ?: cachedWalletDefs.firstOrNull { it.name.equals(walletName.trim(), true) }?.openingMinor
            ?: 0L
    }

    private fun formatWalletCurrencyAmount(walletName: String, minor: Long): String {
        val defs = cachedWalletDefs.ifEmpty { WalletBalanceHelper.loadWalletDefinitions(this) }
        return WalletBalanceHelper.formatWalletBalance(this, walletName, minor, defs)
    }

    private fun formatWalletWithBalance(walletName: String): String {
        val bal = lookupWalletBalanceMinor(walletName)
        val formatted = formatWalletCurrencyAmount(walletName, bal)
        return if (WalletPolicy.isPayableWallet(this, walletName)) {
            "$walletName • Due $formatted"
        } else {
            "$walletName • $formatted"
        }
    }

    private fun updateDropdownLabels() {
        if (selectedCategory.isBlank()) {
            binding.entryCategorySelectedText.text = "Select Category"
            binding.entryCategorySelectedText.setTextColor(ContextCompat.getColor(this, R.color.rss_muted))
        } else {
            val badge = CategoryIconHelper.badgeForCategory(selectedCategory, this, selectedType)
            binding.entryCategorySelectedText.text =
                "${badge.emoji}  ${CategoryIconHelper.formatCategoryWithParent(this, selectedCategory, selectedType)}"
            binding.entryCategorySelectedText.setTextColor(ContextCompat.getColor(this, R.color.rss_text))
        }
        binding.entryWalletCaret.text = if (isWalletDropdownExpanded && !isSplitWalletMode) "▴" else "▾"
        val walletMetaMap = WalletIconHelper.loadSavedWalletMap(this)
        if (isSplitWalletMode && splitDrafts.isNotEmpty()) {
            binding.entryWalletIconLogo.visibility = View.GONE
            binding.entryWalletIconEmoji.visibility = View.GONE
            binding.entryWalletSelectedText.text = splitDrafts.joinToString(" + ") { it.wallet }
        } else {
            WalletIconHelper.bindSmallWalletBadge(
                this,
                binding.entryWalletIconLogo,
                binding.entryWalletIconEmoji,
                selectedWallet,
                walletMetaMap
            )
            binding.entryWalletSelectedText.text = formatWalletWithBalance(selectedWallet)
        }
        WalletIconHelper.bindSmallWalletBadge(
            this,
            binding.entryFromWalletIconLogo,
            binding.entryFromWalletIconEmoji,
            selectedFromWallet,
            walletMetaMap
        )
        binding.entryFromWalletSelectedText.text = formatWalletWithBalance(selectedFromWallet)
        WalletIconHelper.bindSmallWalletBadge(
            this,
            binding.entryToWalletIconLogo,
            binding.entryToWalletIconEmoji,
            selectedToWallet,
            walletMetaMap
        )
        binding.entryToWalletSelectedText.text = formatWalletWithBalance(selectedToWallet)
        binding.entryFeeCategoryText.text = CategoryIconHelper.formatCategoryWithParent(this, selectedFeeCategory)
        val amountCurrencyCode = if (selectedType == "Transfer") walletCurrencyCode(selectedFromWallet)
            else walletCurrencyCode(selectedWallet)
        val amountCurrency = CurrencyManager.findByCode(amountCurrencyCode)
            ?: CurrencyManager.getSelectedCurrency(this)
        binding.entryCurrencyPrefix.text = amountCurrency.symbol
        binding.entryFeeInput.hint = "${amountCurrency.symbol} 0.00"
    }

    /** Swipe between Income, Expense and Transfer without disrupting form controls. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (::binding.isInitialized && event.actionMasked == MotionEvent.ACTION_DOWN && binding.entryKeypadContainer.visibility == View.VISIBLE) {
            val bounds = android.graphics.Rect()
            if (binding.entryKeypadContainer.getGlobalVisibleRect(bounds) && !bounds.contains(event.rawX.toInt(), event.rawY.toInt())) hideNumberKeypad()
        }
        val types = listOf("Income", "Expense", "Transfer")
        return SwipeTabNavigator.dispatchActivityTouchEvent(
            activity = this,
            event = event,
            selectedIndex = types.indexOf(selectedType).coerceAtLeast(0),
            tabCount = types.size,
            enabled = activeOverlays.isEmpty(),
            topOverlay = activeOverlays.lastOrNull(),
            superDispatch = { super.dispatchTouchEvent(it) }
        ) { nextIndex ->
            selectTransactionType(types[nextIndex], animate = true)
        }
    }

    private fun setupHeaderAndTabs() {
        binding.entrySlideMenuButton.setOnClickListener {
            GlobalSlideMenuHelper.showSlideMenu(this, activeScreenKey = "add_transaction")
        }
        binding.entryBackButton.setOnClickListener { finish() }
        binding.entrySaveButton.setOnClickListener { saveTransaction() }
        binding.entryDuplicateButton.setOnClickListener { confirmDuplicateExisting() }
        binding.entryDeleteButton.setOnClickListener { confirmDeleteExisting() }
        binding.entryTemplatesFab.setOnClickListener { showTemplatesSheet() }
        binding.entryCalcOperatorButton.setOnClickListener {
            isDivideMode = !isDivideMode
            updateOperatorUi()
            recalculateTotal()
        }
        updateOperatorUi()

        binding.tabIncome.setOnClickListener { selectTransactionType("Income") }
        binding.tabExpense.setOnClickListener { selectTransactionType("Expense") }
        binding.tabTransfer.setOnClickListener { selectTransactionType("Transfer") }
    }

    private fun setupCategoryAndWalletDropdowns() {
        binding.entryCategoryDropdown.setOnClickListener {
            val overlayRoot = findViewById<ViewGroup>(android.R.id.content) ?: return@setOnClickListener
            CategoryWalletPickerHelper.showCategoryPicker(
                this, overlayRoot, activeOverlays, selectedType, selectedCategory,
                anchor = binding.entryCategoryDropdown,
                onTypeChanged = { nextType -> selectTransactionType(nextType) }
            ) { picked ->
                selectedCategory = picked
                isCategoryDropdownExpanded = false
                updateDropdownLabels()
                renderCategoryGrid()
            }
        }
        binding.entryWalletDropdown.setOnClickListener {
            val overlayRoot = findViewById<ViewGroup>(android.R.id.content) ?: return@setOnClickListener
            val isExpense = selectedType == "Expense"
            CategoryWalletPickerHelper.showWalletPicker(
                this, overlayRoot, activeOverlays, selectedWallet,
                walletLabel = { formatWalletWithBalance(it) },
                excludePayLater = !isExpense,
                onSplitMode = if (isExpense && !WalletPolicy.isPayableWallet(this, selectedWallet)) {
                    { enableSplitWalletMode() }
                } else if (!isExpense) {
                    { enableSplitWalletMode() }
                } else null,
                onManageWallet = { launchWalletManager("main") },
                anchor = binding.entryWalletDropdown
            ) { picked ->
                selectedWallet = picked
                isWalletDropdownExpanded = false
                updatePayableHelperUi()
                updateDropdownLabels()
                renderWalletChips()
                renderWalletGrid()
            }
        }
        binding.entryFromWalletDropdown.setOnClickListener {
            val overlayRoot = findViewById<ViewGroup>(android.R.id.content) ?: return@setOnClickListener
            CategoryWalletPickerHelper.showWalletPicker(
                this, overlayRoot, activeOverlays, selectedFromWallet,
                walletLabel = { formatWalletWithBalance(it) },
                excludePayLater = true,
                onManageWallet = { launchWalletManager("from") },
                anchor = binding.entryFromWalletDropdown
            ) { picked ->
                selectedFromWallet = picked
                isWalletDropdownExpanded = false
                refreshAutoTransferFeeCategory()
                updateDropdownLabels()
                renderWalletChips()
            }
        }
        binding.entrySwapWalletsButton.setOnClickListener {
            val previousFromWallet = selectedFromWallet
            selectedFromWallet = selectedToWallet
            selectedToWallet = previousFromWallet
            refreshAutoTransferFeeCategory()
            updateDropdownLabels()
            renderWalletChips()
        }
        binding.entryToWalletDropdown.setOnClickListener {
            val overlayRoot = findViewById<ViewGroup>(android.R.id.content) ?: return@setOnClickListener
            CategoryWalletPickerHelper.showWalletPicker(
                this, overlayRoot, activeOverlays, selectedToWallet,
                walletLabel = { formatWalletWithBalance(it) },
                excludePayLater = true,
                onManageWallet = { launchWalletManager("to") },
                anchor = binding.entryToWalletDropdown
            ) { picked ->
                selectedToWallet = picked
                isWalletDropdownExpanded = false
                updateDropdownLabels()
                renderWalletChips()
            }
        }
    }

    private fun setupSplitWalletSection() {
        binding.entrySplitWalletToggle.setOnClickListener {
            if (isSplitWalletMode) {
                isSplitWalletMode = false
                updateSplitModeUi()
                updateDropdownLabels()
            } else {
                enableSplitWalletMode()
            }
        }
        binding.entrySplitCancelBtn.setOnClickListener {
            splitDrafts.clear()
            isSplitWalletMode = false
            isWalletDropdownExpanded = false
            updateSplitModeUi()
            updateDropdownLabels()
            renderWalletGrid()
        }
        binding.entrySplitFillRemainingBtn.setOnClickListener {
            fillRemainingSplitAmount()
        }
        binding.entrySplitAddRowBtn.setOnClickListener {
            val wallets = loadNormalWallets()
            val used = splitDrafts.map { it.wallet.lowercase() }.toSet()
            val nextWallet = wallets.firstOrNull { !used.contains(it.lowercase()) }
                ?: wallets.firstOrNull()
                ?: ""
            val totalMinor = calculateCurrentTotalMinor()
            val currentSum = splitDrafts.sumOf { CurrencyManager.parseMinor(it.amountText) }
            val remaining = (totalMinor - currentSum).coerceAtLeast(0L)
            splitDrafts.add(
                SplitRowDraft(
                    wallet = nextWallet,
                    amountText = if (remaining > 0L) formatMinorAsInput(remaining) else ""
                )
            )
            renderSplitWalletRows()
            updateSplitSummary()
        }
        updateSplitModeUi()
    }

    private fun enableSplitWalletMode() {
        val wallets = loadNormalWallets()
        if (wallets.isEmpty()) {
            Snackbar.make(binding.root, "Create a normal wallet before using split-wallet entries", Snackbar.LENGTH_SHORT).show()
            return
        }
        if (splitDrafts.size < 2) {
            splitDrafts.clear()
            val primary = selectedWallet.takeIf { !WalletPolicy.isPayableWallet(this, it) }
                ?.ifBlank { wallets.first() }
                ?: wallets.first()
            val secondary = wallets.firstOrNull { !it.equals(primary, ignoreCase = true) } ?: primary
            val existingMinor = calculateCurrentTotalMinor()
            splitDrafts.add(
                SplitRowDraft(
                    wallet = primary,
                    amountText = if (existingMinor > 0L) formatMinorAsInput(existingMinor) else ""
                )
            )
            splitDrafts.add(SplitRowDraft(wallet = secondary, amountText = ""))
        }
        isSplitWalletMode = true
        updateSplitModeUi()
        renderSplitWalletRows()
        updateSplitSummary()
        updateDropdownLabels()
    }

    private fun updateSplitModeUi() {
        val isPayableSelected = selectedType == "Expense" && WalletPolicy.isPayableWallet(this, selectedWallet)
        val showSplit = isSplitWalletMode && selectedType != "Transfer" && !isPayableSelected
        binding.entryWalletDropdown.visibility = if (showSplit) View.GONE else View.VISIBLE
        if (showSplit) binding.entryWalletGrid.visibility = View.GONE
        binding.entrySplitWalletsContainer.visibility = if (showSplit) View.VISIBLE else View.GONE
        binding.entrySplitWalletToggle.visibility = if (isPayableSelected && !showSplit) View.GONE else View.VISIBLE
        binding.entrySplitWalletToggle.text = if (showSplit) "Single Wallet" else "Split Wallets"
        binding.entrySplitWalletToggle.background = null
        binding.entrySplitWalletToggle.setTextColor(ContextCompat.getColor(this, R.color.rss_blue))
        updatePayableHelperUi()
    }

    private fun updatePayableHelperUi() {
        val box = binding.entrySingleWalletBox
        val existingBanner = box.findViewWithTag<TextView>("entry_pay_later_banner")
        val showBanner = selectedType == "Expense" && !isSplitWalletMode && WalletPolicy.isPayableWallet(this, selectedWallet)
        if (!showBanner) {
            existingBanner?.visibility = View.GONE
            return
        }
        val banner = existingBanner ?: TextView(this).apply {
            tag = "entry_pay_later_banner"
            textSize = 12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_orange))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(24, 245, 158, 11))
                setStroke(dp(1), Color.argb(90, 245, 158, 11))
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            val dropdownIndex = box.indexOfChild(binding.entryWalletDropdown)
            box.addView(this, if (dropdownIndex >= 0) dropdownIndex + 1 else box.childCount)
        }
        val dueMinor = lookupWalletBalanceMinor(selectedWallet)
        banner.text = "⏳ Pay Later Account — Records an obligation without deducting Cash or Bank wallets (Current due: ${formatWalletCurrencyAmount(selectedWallet, dueMinor)})."
        banner.visibility = View.VISIBLE
    }

    private fun renderSplitWalletRows() {
        val host = binding.entrySplitRowsHost
        host.removeAllViews()
        val wallets = loadWallets()
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)

        val walletMetaMap = WalletIconHelper.loadSavedWalletMap(this)

        splitDrafts.forEachIndexed { idx, draft ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    if (idx > 0) topMargin = dp(8)
                }
            }

            val openSplitWalletPicker = {
                val overlayRoot = window.decorView as? ViewGroup
                    ?: binding.root.rootView as? ViewGroup
                    ?: binding.root
                CategoryWalletPickerHelper.showWalletPicker(
                    this@AddTransactionActivity, overlayRoot, activeOverlays,
                    draft.wallet, walletLabel = { formatWalletWithBalance(it) },
                    excludePayLater = true, anchor = row
                ) { picked ->
                    draft.wallet = picked
                    renderSplitWalletRows()
                    updateDropdownLabels()
                    updateSplitSummary()
                }
            }

            val walletPill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.15f).apply { marginEnd = dp(8) }
                setOnClickListener { openSplitWalletPicker() }
            }
            walletPill.addView(
                WalletIconHelper.createWalletIconView(
                    context = this,
                    walletName = draft.wallet,
                    sizeDp = 24,
                    metaMap = walletMetaMap
                ).apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(8)
                }
            )
            val walletBtn = TextView(this).apply {
                tag = "split_wallet_picker_${idx}"
                contentDescription = "Choose wallet for split row ${idx + 1}"
                text = "${draft.wallet} ▾"
                textSize = 14f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                setOnClickListener { openSplitWalletPicker() }
            }
            walletPill.addView(walletBtn)

            val amtInput = EditText(this).apply {
                tag = "split_amount_input"
                hint = "0.00"
                setText(draft.amountText)
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                textSize = 15f
                setTextColor(textColor)
                setHintTextColor(mutedColor)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(10), dp(8), dp(12), dp(8))
                isSingleLine = true
                attachNumberKeypad(this)
                layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        draft.amountText = s?.toString().orEmpty()
                        if (!isSyncingSplitAmount) {
                            // A wallet row is an allocation of the transaction total, not
                            // the source of that total. Editing one split must never rewrite
                            // the main amount field or silently change the transaction total.
                            updateSplitSummary()
                        }
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }

            row.addView(walletPill)
            row.addView(amtInput)

            if (splitDrafts.size > 2) {
                row.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_action_delete)
                    contentDescription = "Remove wallet split ${draft.wallet}"
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (idx in splitDrafts.indices) {
                            splitDrafts.removeAt(idx)
                            renderSplitWalletRows()
                            updateSplitSummary()
                            updateDropdownLabels()
                        }
                    }
                })
            }
            host.addView(row)
        }
    }

    private fun fillRemainingSplitAmount() {
        if (splitDrafts.isEmpty()) return
        val totalMinor = calculateCurrentTotalMinor()
        if (totalMinor <= 0L) {
            Snackbar.make(
                binding.root,
                "Enter the transaction total before filling the remaining wallet amount",
                Snackbar.LENGTH_SHORT
            ).show()
            return
        }
        val targetIndex = splitDrafts.indexOfFirst { CurrencyManager.parseMinor(it.amountText) <= 0L }
            .takeIf { it >= 0 } ?: splitDrafts.lastIndex
        val otherSum = splitDrafts.mapIndexed { i, d ->
            if (i == targetIndex) 0L else CurrencyManager.parseMinor(d.amountText)
        }.sum()
        val remaining = (totalMinor - otherSum).coerceAtLeast(0L)
        splitDrafts[targetIndex].amountText = if (remaining > 0L) formatMinorAsInput(remaining) else "0"
        renderSplitWalletRows()
        updateSplitSummary()
    }

    private fun updateSplitSummary() {
        if (!isSplitWalletMode || selectedType == "Transfer") return
        val splitSum = splitDrafts.sumOf { CurrencyManager.parseMinor(it.amountText) }
        val totalMinor = calculateCurrentTotalMinor()
        val diff = totalMinor - splitSum
        val summaryView = binding.entrySplitSummaryText
        when {
            totalMinor <= 0L && splitSum > 0L -> {
                summaryView.text = "Split total: ${CurrencyManager.formatMinor(this, splitSum)}"
                summaryView.setTextColor(ContextCompat.getColor(this, R.color.rss_text))
            }
            diff == 0L && splitSum > 0L -> {
                summaryView.text = "✓ Split matched: ${CurrencyManager.formatMinor(this, splitSum)}"
                summaryView.setTextColor(ContextCompat.getColor(this, R.color.rss_income))
            }
            diff > 0L -> {
                summaryView.text = "Allocated ${CurrencyManager.formatMinor(this, splitSum)} • Remaining: ${CurrencyManager.formatMinor(this, diff)}"
                summaryView.setTextColor(Color.parseColor("#D97706"))
            }
            else -> {
                summaryView.text = "Split total exceeds Total by ${CurrencyManager.formatMinor(this, -diff)}"
                summaryView.setTextColor(ContextCompat.getColor(this, R.color.rss_expense))
            }
        }
    }

    private fun refreshAutoTransferFeeCategory() {
        selectedFeeCategory = "Bank Commission"
        CategoryIconHelper.setCategoryType(this, selectedFeeCategory, "Expense")
        val expenseCategories = CategoryIconHelper.loadOrderedCategories(this, "Expense")
        if (expenseCategories.none { it.equals(selectedFeeCategory, true) }) {
            CategoryIconHelper.saveOrderedCategories(this, expenseCategories + selectedFeeCategory, "Expense")
        }
        val categories = loadCategories()
        if (categories.none { it.equals(selectedFeeCategory, true) }) {
            val prefs = getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            val merged = JSONArray().apply {
                categories.forEach { put(it) }
                put(selectedFeeCategory)
            }
            prefs.edit().putString("categories", merged.toString())
                .putString("categories_json", merged.toString()).apply()
        }
        val expenseCategoriesWithBank = CategoryIconHelper.loadOrderedCategories(this, "Expense").toMutableList()
        if (expenseCategoriesWithBank.none { it.equals("Bank", true) }) {
            expenseCategoriesWithBank.add("Bank")
        }
        if (expenseCategoriesWithBank.none { it.equals(selectedFeeCategory, true) }) {
            expenseCategoriesWithBank.add(selectedFeeCategory)
        }
        CategoryIconHelper.saveOrderedCategories(this, expenseCategoriesWithBank, "Expense")
        val allCategories = loadCategories().toMutableList()
        if (allCategories.none { it.equals("Bank", true) }) allCategories.add("Bank")
        if (allCategories.none { it.equals(selectedFeeCategory, true) }) allCategories.add(selectedFeeCategory)
        val prefs = getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val merged = JSONArray().apply { allCategories.forEach { put(it) } }
        prefs.edit().putString("categories", merged.toString())
            .putString("categories_json", merged.toString()).apply()
        CategoryIconHelper.setCategoryType(this, "Bank", "Expense")
        CategoryIconHelper.setParentCategory(this, selectedFeeCategory, "Bank")
        binding.entryFeeCategoryText.text = CategoryIconHelper.formatCategoryWithParent(this, selectedFeeCategory)
    }

    private fun setupTransferFeeSwitch() {
        // Keep the fee amount on the same horizontal line as "Fee Rs.0.00 [switch]".
        val feeRow = binding.entryFeeSwitch.parent as? LinearLayout
        val feeParent = binding.entryFeeInput.parent as? LinearLayout
        if (feeRow != null && feeParent != null && binding.entryFeeInput.parent !== feeRow) {
            feeParent.removeView(binding.entryFeeInput)
            feeRow.addView(binding.entryFeeInput, feeRow.indexOfChild(binding.entryFeeSwitch), LinearLayout.LayoutParams(dp(116), dp(40)).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            })
        }
        binding.entryFeeInput.hint = "Rs 0.00"
        binding.entryFeeSummaryText.text = CurrencyManager.formatMinor(this, 0L)
        binding.entryFeeSwitch.setOnCheckedChangeListener { _, isChecked ->
            binding.entryFeeInput.visibility = if (isChecked) View.VISIBLE else View.GONE
            binding.entryFeeSummaryText.visibility = View.VISIBLE
            binding.entryFeeCategoryRow.visibility = if (isChecked) View.VISIBLE else View.GONE
            if (isChecked) {
                binding.entryFeeSummaryText.text = "${CurrencyManager.findByCode(walletCurrencyCode(selectedFromWallet))?.symbol ?: CurrencyManager.getSelectedCurrency(this).symbol} 0"
                if (binding.entryFeeInput.text.isNullOrBlank()) binding.entryFeeInput.setText("0.00")
                refreshAutoTransferFeeCategory()
            } else {
                binding.entryFeeInput.setText("")
                binding.entryFeeSummaryText.text = CurrencyManager.formatMinor(this, 0L)
            }
        }
        binding.entryFeeCategoryDropdown.isClickable = false
        binding.entryFeeCategoryDropdown.isFocusable = false
        binding.entryFeeInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val feeMinor = CurrencyManager.parseMinor(s?.toString().orEmpty())
                val feeCurrency = CurrencyManager.findByCode(walletCurrencyCode(selectedFromWallet)) ?: CurrencyManager.getSelectedCurrency(this@AddTransactionActivity)
                binding.entryFeeSummaryText.text = if (binding.entryFeeSwitch.isChecked) CurrencyManager.formatMinor(feeMinor, feeCurrency) else CurrencyManager.formatMinor(this@AddTransactionActivity, feeMinor)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupDateAndRecurring() {
        updateDateTimeChip()
        updateRecurringChip()

        binding.entryDatePickerButton.setOnClickListener {
            val cal = Calendar.getInstance().apply { timeInMillis = selectedTimestampMillis }
            DatePickerDialog(this, { _, year, month, day ->
                cal.set(Calendar.YEAR, year)
                cal.set(Calendar.MONTH, month)
                cal.set(Calendar.DAY_OF_MONTH, day)
                TimePickerDialog(this, { _, hour, minute ->
                    cal.set(Calendar.HOUR_OF_DAY, hour)
                    cal.set(Calendar.MINUTE, minute)
                    selectedTimestampMillis = cal.timeInMillis
                    updateDateTimeChip()
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        binding.entryTimePickerButton.setOnClickListener {
            val cal = Calendar.getInstance().apply { timeInMillis = selectedTimestampMillis }
            TimePickerDialog(this, { _, hour, minute ->
                cal.set(Calendar.HOUR_OF_DAY, hour)
                cal.set(Calendar.MINUTE, minute)
                selectedTimestampMillis = cal.timeInMillis
                updateDateTimeChip()
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
        }

        val openRecSheet = View.OnClickListener {
            RecurringPickerBottomSheet.show(this, recurringSpec) { spec ->
                recurringSpec = spec
                isRecurring = spec.frequency != "None"
                updateRecurringChip()
            }
        }
        binding.entryRecurringChip.setOnClickListener(openRecSheet)
        binding.entryRecurringRuleSummary.setOnClickListener(openRecSheet)
    }

    private fun setupCalculationListeners() {
        binding.entryCountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = recalculateTotal()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.entryAmountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!isApplyingSmartAmount) {
                    val current = s?.toString()?.trim().orEmpty()
                    if (current.isEmpty()) {
                        isAmountManuallyEdited = false
                        lastAutoFilledAmountText = null
                    } else if (current != lastAutoFilledAmountText) {
                        isAmountManuallyEdited = true
                    }
                }
                recalculateTotal()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun formatMinorAsInput(minor: Long): String =
        BigDecimal.valueOf(minor, 2).stripTrailingZeros().toPlainString()

    private fun applyAutoFilledAmount(unitMinor: Long) {
        if (unitMinor <= 0L) return
        val formatted = formatMinorAsInput(unitMinor)
        if (binding.entryAmountInput.text.toString() == formatted) {
            lastAutoFilledAmountText = formatted
            return
        }
        isApplyingSmartAmount = true
        lastAutoFilledAmountText = formatted
        binding.entryAmountInput.setText(formatted)
        binding.entryAmountInput.setSelection(formatted.length)
        isApplyingSmartAmount = false
        recalculateTotal()
    }

    private fun setupSmartMemory() {
        binding.entryDescriptionInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                if (isApplyingSmartDescription) return
                if (query.length >= 2 && selectedType != "Transfer") {
                    val amountMatch = if (editTransactionId == 0L && lineItems.isEmpty()) {
                        smartMemory.suggestAmountEntry(query)
                    } else null
                    val currentAmountText = binding.entryAmountInput.text.toString().trim()
                    val canAutoFillAmount = !isAmountManuallyEdited ||
                        currentAmountText.isEmpty() ||
                        currentAmountText == lastAutoFilledAmountText
                    var didAutoFillAmount = false
                    if (amountMatch != null && amountMatch.lastUnitAmountMinor > 0L && canAutoFillAmount) {
                        applyAutoFilledAmount(amountMatch.lastUnitAmountMinor)
                        didAutoFillAmount = true
                    }

                    val match = amountMatch ?: smartMemory.suggest(query)

                    // Smart Memory completes the saved description as well as its price.
                    // Only complete a true prefix, so typing a word from the middle of a
                    // description never unexpectedly replaces the user's text.
                    val normalizedQuery = query.lowercase()
                        .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), "")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    val rememberedDescription = match?.sampleDescription?.trim().orEmpty()
                    val normalizedRemembered = rememberedDescription.lowercase()
                        .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), "")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    if (normalizedQuery.length >= 3 &&
                        rememberedDescription.isNotBlank() &&
                        normalizedRemembered.startsWith(normalizedQuery) &&
                        !query.equals(rememberedDescription, ignoreCase = true)
                    ) {
                        isApplyingSmartDescription = true
                        binding.entryDescriptionInput.setText(rememberedDescription)
                        binding.entryDescriptionInput.setSelection(rememberedDescription.length)
                        isApplyingSmartDescription = false
                    }

                    if (match != null) {
                        val effectiveType = match.transactionType.ifBlank { selectedType }
                        val resolvedParent = match.parentCategory.ifBlank {
                            CategoryIconHelper.getParentCategory(this@AddTransactionActivity, match.category, effectiveType)
                        }
                        val catDisplay = when {
                            resolvedParent.isNotBlank() && match.category.isNotBlank() -> "$resolvedParent/${match.category}"
                            match.category.isNotBlank() -> match.category
                            else -> ""
                        }
                        val rememberedAmount = match.lastUnitAmountMinor.takeIf { it > 0L } ?: match.lastTotalAmountMinor
                        val amountHint = if (rememberedAmount > 0L) {
                            " • ${CurrencyManager.formatMinor(this@AddTransactionActivity, rememberedAmount)}"
                        } else ""
                        val descHint = match.sampleDescription.ifBlank { query }
                        val detailHint = listOfNotNull(
                            catDisplay.takeIf { it.isNotBlank() },
                            match.wallet.takeIf { it.isNotBlank() },
                            match.memo.takeIf { it.isNotBlank() }?.let { "memo" },
                            match.itemsJson.takeIf { it != "[]" }?.let { "items" },
                            match.walletSplitsJson.takeIf { it.isNotBlank() }?.let { "split" }
                        ).distinct().joinToString(" · ")
                        binding.entrySmartMemoryChip.text = "💡 Saved memory: $descHint$amountHint" +
                            if (detailHint.isNotBlank()) " · $detailHint" else ""
                        ThemeManager.applyAccentPill(binding.entrySmartMemoryChip)
                        binding.entrySmartMemoryChip.visibility = View.VISIBLE
                        binding.entrySmartMemoryChip.setOnClickListener {
                            applySmartMemoryProfile(match)
                            binding.entrySmartMemoryChip.visibility = View.GONE
                        }
                    } else if (didAutoFillAmount && amountMatch != null && amountMatch.lastUnitAmountMinor > 0L) {
                        binding.entrySmartMemoryChip.text = "💡 Auto-filled ${CurrencyManager.formatMinor(this@AddTransactionActivity, amountMatch.lastUnitAmountMinor)} from Smart Memory (editable)"
                        ThemeManager.applyAccentPill(binding.entrySmartMemoryChip)
                        binding.entrySmartMemoryChip.visibility = View.VISIBLE
                        binding.entrySmartMemoryChip.setOnClickListener {
                            binding.entryAmountInput.requestFocus()
                            binding.entryAmountInput.selectAll()
                        }
                    } else {
                        binding.entrySmartMemoryChip.visibility = View.GONE
                    }
                } else {
                    binding.entrySmartMemoryChip.visibility = View.GONE
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun applySmartMemoryProfile(entry: SmartMemoryEntry) {
        if (entry.transactionType in listOf("Income", "Expense", "Transfer") &&
            entry.transactionType != selectedType
        ) {
            selectTransactionType(entry.transactionType, animate = false)
        }
        if (entry.sampleDescription.isNotBlank()) {
            isApplyingSmartDescription = true
            binding.entryDescriptionInput.setText(entry.sampleDescription)
            binding.entryDescriptionInput.setSelection(entry.sampleDescription.length)
            isApplyingSmartDescription = false
        }
        if (entry.category.isNotBlank()) {
            val rawCat = entry.category.trim()
            val slashIdx = rawCat.indexOf('/')
            val angleIdx = rawCat.indexOf('›')
            val sepIdx = when {
                slashIdx > 0 -> slashIdx
                angleIdx > 0 -> angleIdx
                else -> -1
            }
            val parsedParent = if (sepIdx > 0 && sepIdx < rawCat.lastIndex) {
                rawCat.substring(0, sepIdx).trim()
            } else {
                entry.parentCategory.trim()
            }
            val parsedChild = if (sepIdx > 0 && sepIdx < rawCat.lastIndex) {
                rawCat.substring(sepIdx + 1).trim()
            } else {
                rawCat
            }

            val categories = loadCategories().toMutableList()
            val matchingChild = categories.firstOrNull { it.equals(parsedChild, true) }
            val resolvedCat = matchingChild ?: parsedChild
            if (matchingChild == null && resolvedCat.isNotBlank()) {
                if (parsedParent.isNotBlank() && categories.none { it.equals(parsedParent, true) }) {
                    categories.add(parsedParent)
                }
                categories.add(resolvedCat)
                CategoryIconHelper.saveOrderedCategories(this, categories, selectedType)
                CategoryIconHelper.setCategoryType(this, resolvedCat, selectedType, selectedType)
            }
            if (parsedParent.isNotBlank() && !parsedParent.equals(resolvedCat, true)) {
                val canonicalParent = categories.firstOrNull { it.equals(parsedParent, true) } ?: parsedParent
                CategoryIconHelper.setParentCategory(this, resolvedCat, canonicalParent, selectedType)
            }
            selectedCategory = resolvedCat
            updateDropdownLabels()
            renderCategoryGrid()
        }
        if (entry.lastCount > 0L && (entry.transactionType.isNotBlank() || entry.lastCount > 1L)) {
            binding.entryCountInput.setText(entry.lastCount.toString())
        }
        val fillMinor = entry.lastUnitAmountMinor.takeIf { it > 0L } ?: entry.lastTotalAmountMinor
        if (fillMinor > 0L && selectedType != "Transfer") {
            isAmountManuallyEdited = false
            lastAutoFilledAmountText = null
            applyAutoFilledAmount(fillMinor)
        }
        if (entry.transactionType.isNotBlank()) {
            binding.entryMemoInput.setText(entry.memo)
            lineItems.clear()
            runCatching {
                val savedItems = JSONArray(entry.itemsJson)
                for (index in 0 until savedItems.length()) {
                    val item = savedItems.optJSONObject(index) ?: continue
                    val name = item.optString("name").trim()
                    val quantity = item.optLong("quantity", 1L).coerceAtLeast(1L)
                    val unitMinor = item.optLong("unitMinor", 0L)
                    if (name.isNotBlank() && unitMinor > 0L) {
                        lineItems.add(LineItemDraft(name, quantity, unitMinor))
                    }
                }
            }
            renderLineItems()
        }
        if (entry.wallet.isNotBlank()) {
            if (selectedType == "Transfer") {
                val separatorIndex = entry.wallet.indexOf("→")
                val parts = if (separatorIndex >= 0) listOf(
                    entry.wallet.substring(0, separatorIndex).trim(),
                    entry.wallet.substring(separatorIndex + 1).trim()
                ) else emptyList()
                if (parts.size == 2 && loadWallets().any { it.equals(parts[0], true) } &&
                    loadWallets().any { it.equals(parts[1], true) }
                ) {
                    selectedFromWallet = parts[0]
                    selectedToWallet = parts[1]
                }
            } else {
                val splits = WalletSplitHelper.parseExplicitSplits(entry.walletSplitsJson)
                if (splits.size > 1 && splits.all { split ->
                    loadWallets().any { it.equals(split.wallet, true) }
                }) {
                    splitDrafts.clear()
                    splits.forEach { split -> splitDrafts.add(SplitRowDraft(split.wallet, formatMinorAsInput(split.amountMinor))) }
                    isSplitWalletMode = true
                    updateSplitModeUi()
                    renderSplitWalletRows()
                    updateSplitSummary()
                } else if (loadWallets().any { it.equals(entry.wallet, true) }) {
                    isSplitWalletMode = false
                    selectedWallet = entry.wallet
                    updateSplitModeUi()
                }
            }
        }
        if (entry.transactionType.isNotBlank()) {
            isRecurring = entry.recurring
            if (entry.recurring && recurringSpec.frequency == "None") {
                recurringSpec = RecurringSpec(frequency = "Monthly")
            } else if (!entry.recurring) {
                recurringSpec = RecurringSpec(frequency = "None")
            }
            updateRecurringChip()
        }
        updateDropdownLabels()
        renderCategoryGrid()
        renderWalletChips()
        renderWalletGrid()
        recalculateTotal()
    }

    private fun setupLineItemComposer() {
        binding.itemPriceInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!isApplyingItemSmartAmount) {
                    val current = s?.toString()?.trim().orEmpty()
                    if (current.isEmpty()) {
                        isItemPriceManuallyEdited = false
                        lastAutoFilledItemPriceText = null
                    } else if (current != lastAutoFilledItemPriceText) {
                        isItemPriceManuallyEdited = true
                    }
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.itemNameInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val nameQuery = s?.toString()?.trim().orEmpty()
                if (nameQuery.length >= 2) {
                    val suggestedMinor = smartMemory.suggestAmountMinor(nameQuery)
                    val curPrice = binding.itemPriceInput.text.toString().trim()
                    val canAutoFill = !isItemPriceManuallyEdited || curPrice.isEmpty() || curPrice == lastAutoFilledItemPriceText
                    if (suggestedMinor != null && suggestedMinor > 0L && canAutoFill) {
                        val formatted = formatMinorAsInput(suggestedMinor)
                        isApplyingItemSmartAmount = true
                        lastAutoFilledItemPriceText = formatted
                        binding.itemPriceInput.setText(formatted)
                        binding.itemPriceInput.setSelection(formatted.length)
                        isApplyingItemSmartAmount = false
                    }
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.entryAddItemToggle.setOnClickListener {
            val showing = binding.entryItemComposer.visibility == View.VISIBLE
            if (showing && editingLineItemIndex != -1) {
                clearItemComposer()
            }
            binding.entryItemComposer.visibility = if (showing) View.GONE else View.VISIBLE
            if (!showing) {
                binding.itemNameInput.requestFocus()
            }
        }
        binding.itemCancelButton.setOnClickListener {
            clearItemComposer()
            binding.entryItemComposer.visibility = View.GONE
        }
        binding.itemConfirmButton.setOnClickListener {
            val name = binding.itemNameInput.text.toString().trim()
            val qty = binding.itemQtyInput.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val unitMinor = CurrencyManager.parseMinor(binding.itemPriceInput.text.toString())
            if (name.isEmpty() || unitMinor <= 0L) {
                Snackbar.make(binding.root, "Enter product name and valid unit price", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val draft = LineItemDraft(name, qty, unitMinor)
            if (editingLineItemIndex in lineItems.indices) {
                lineItems[editingLineItemIndex] = draft
            } else {
                lineItems.add(draft)
            }
            smartMemory.learn(name, selectedCategory.ifBlank { "Other" }, unitMinor)
            clearItemComposer()
            binding.entryItemComposer.visibility = View.GONE
            syncAmountFromLineItems()
            renderLineItems()
        }
    }

    private fun startEditingLineItem(index: Int) {
        val item = lineItems.getOrNull(index) ?: return
        editingLineItemIndex = index
        isItemPriceManuallyEdited = true
        lastAutoFilledItemPriceText = null
        binding.entryItemComposer.visibility = View.VISIBLE
        binding.itemNameInput.setText(item.name)
        binding.itemQtyInput.setText(item.quantity.toString())
        binding.itemPriceInput.setText(formatMinorAsInput(item.unitMinor))
        binding.itemConfirmButton.text = "Update Item"
        binding.itemNameInput.setSelection(binding.itemNameInput.text.length)
        binding.itemNameInput.requestFocus()
    }

    private fun clearItemComposer() {
        editingLineItemIndex = -1
        isItemPriceManuallyEdited = false
        lastAutoFilledItemPriceText = null
        binding.itemConfirmButton.text = "Add Item"
        binding.itemNameInput.setText("")
        binding.itemQtyInput.setText("1")
        binding.itemPriceInput.setText("")
    }

    private fun syncAmountFromLineItems() {
        if (lineItems.isEmpty()) return
        val itemsSum = lineItems.sumOf { it.lineTotalMinor }
        if (itemsSum > 0L) {
            isDivideMode = false
            updateOperatorUi()
            isAmountManuallyEdited = true
            binding.entryCountInput.setText("1")
            binding.entryAmountInput.setText(formatMinorAsInput(itemsSum))
            recalculateTotal()
        }
    }

    private fun renderLineItems() {
        binding.entryItemsSection.removeAllViews()
        if (lineItems.isEmpty() || selectedType == "Transfer") {
            binding.entryItemsSection.visibility = View.GONE
            return
        }
        binding.entryItemsSection.visibility = View.VISIBLE
        binding.entryItemsSection.addView(TextView(this).apply {
            text = "Line Items (${lineItems.size}) • Tap item or pencil to edit"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_muted))
            setPadding(0, 0, 0, dp(6))
        })
        lineItems.forEachIndexed { idx, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                isClickable = true
                isFocusable = true
                setOnClickListener { startEditingLineItem(idx) }
            }
            val itemBadge = CategoryIconHelper.badgeForItem(item.name)
            row.addView(TextView(this).apply {
                text = itemBadge.emoji
                textSize = 15f
                gravity = Gravity.CENTER
                background = CategoryIconHelper.colorfulBadgeDrawable(itemBadge, solidVibrant = true)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(8) }
            })
            row.addView(TextView(this).apply {
                text = "${item.name} • ${CurrencyManager.formatMinor(this@AddTransactionActivity, item.unitMinor)} × ${item.quantity}"
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(this).apply {
                text = CurrencyManager.formatMinor(this@AddTransactionActivity, item.lineTotalMinor)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
                setPadding(dp(6), 0, dp(8), 0)
            })
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_action_edit)
                contentDescription = "Edit ${item.name}"
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ThemeManager.getColorTheme(this@AddTransactionActivity).accentSoft(ThemeManager.isDarkActive(this@AddTransactionActivity)))
                }
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) }
                isClickable = true
                isFocusable = true
                setOnClickListener { startEditingLineItem(idx) }
            })
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_action_delete)
                contentDescription = "Remove ${item.name}"
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#FEE2E2"))
                }
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    IconColorPickerHelper.showActionConfirm(
                        context = this@AddTransactionActivity,
                        icon = "🗑️",
                        title = "Remove Line Item",
                        message = "Remove \"${item.name}\" (${CurrencyManager.formatMinor(this@AddTransactionActivity, item.lineTotalMinor)})?",
                        confirmLabel = "Remove",
                        danger = true
                    ) {
                        if (idx in lineItems.indices) {
                            lineItems.removeAt(idx)
                            if (editingLineItemIndex == idx) {
                                clearItemComposer()
                                binding.entryItemComposer.visibility = View.GONE
                            } else if (editingLineItemIndex > idx) {
                                editingLineItemIndex--
                            }
                            if (lineItems.isNotEmpty()) syncAmountFromLineItems()
                            renderLineItems()
                        }
                    }
                }
            })
            binding.entryItemsSection.addView(row)
        }
    }

    private fun setupPhotoPicker() {
        val openImagePicker = { RssMoneyManagerApplication.externalDocumentPickerActive = true; runCatching { photoPickerLauncher.launch(arrayOf("image/*")) }.onFailure { RssMoneyManagerApplication.externalDocumentPickerActive = false } }
        binding.entryPhotoButton.setOnClickListener { openImagePicker() }
        binding.entryAttachPhotoCard.setOnClickListener { openImagePicker() }
    }

    private fun persistReceiptPhoto(uri: Uri): String {
        val directory = File(filesDir, "receipt_photos")
        check(directory.exists() || directory.mkdirs()) { "Could not create receipt photo storage." }
        val extension = when (contentResolver.getType(uri)?.lowercase(Locale.US)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val destination = File(directory, "receipt_${UUID.randomUUID()}.$extension")
        try {
            val input = contentResolver.openInputStream(uri)
                ?: error("The selected receipt photo could not be opened.")
            input.use { source ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(8192)
                    var totalBytes = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        require(totalBytes <= 5L * 1024L * 1024L) {
                            "Receipt photos must be 5 MB or smaller."
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            return destination.absolutePath
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
    }

    private fun updateReceiptPhotoStatus() {
        val available = attachedPhotoPath.isNotBlank() && File(attachedPhotoPath).isFile
        binding.entryPhotoStatus.text = if (available) {
            "✓ Receipt photo saved with this transaction"
        } else if (attachedPhotoPath.isNotBlank()) {
            "Receipt photo is unavailable on this device"
        } else {
            "No receipt photo attached"
        }
        binding.entryPhotoStatus.visibility = View.VISIBLE
        binding.entryPhotoPreview.visibility = if (available) View.VISIBLE else View.GONE
        if (available) {
            binding.entryPhotoPreview.setImageURI(Uri.fromFile(File(attachedPhotoPath)))
            binding.entryPhotoPreview.contentDescription = "Attached receipt photo preview"
            binding.entryPhotoPreview.setOnLongClickListener {
                IconColorPickerHelper.showActionConfirm(
                    context = this,
                    icon = "🗑️",
                    title = "Delete attached image?",
                    message = "Remove this receipt image from the transaction?",
                    confirmLabel = "Delete",
                    danger = true
                ) {
                    val oldPath = attachedPhotoPath
                    attachedPhotoPath = ""
                    // Keep the old file until the edit is saved; cancelling must preserve the original receipt.
                    updateReceiptPhotoStatus()
                }
                true
            }
        } else {
            binding.entryPhotoPreview.setOnLongClickListener(null)
            binding.entryPhotoPreview.setImageDrawable(null)
        }
        binding.entryPhotoStatusBadge.text = if (available) "✓ Saved" else "No Photo"
        binding.entryPhotoStatusBadge.setTextColor(
            ContextCompat.getColor(this, if (available) R.color.rss_income else R.color.rss_muted)
        )
    }

    /**
     * All numeric inputs in the transaction editor use the RMM keypad.
     * Text inputs deliberately keep the platform IME.
     */
    private fun attachNumberKeypad(field: EditText) {
        field.showSoftInputOnFocus = false
        field.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) showNumberKeypad(view as EditText)
        }
        field.setOnClickListener { showNumberKeypad(field) }
    }

    private fun showNumberKeypad(field: EditText) {
        keypadTarget = field
        field.showSoftInputOnFocus = false
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(field.windowToken, 0)
        if (!field.hasFocus()) field.requestFocus()
        val panel = binding.entryKeypadContainer
        panel.animate().cancel()
        if (panel.visibility != View.VISIBLE) {
            panel.visibility = View.VISIBLE
            panel.alpha = 0f
            panel.translationY = dp(12).toFloat()
        }
        panel.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(190L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.7f))
            .start()
    }

    private fun hideNumberKeypad(clearFocus: Boolean = false) {
        val panel = binding.entryKeypadContainer
        panel.animate().cancel()
        if (panel.visibility == View.VISIBLE) {
            panel.animate()
                .alpha(0f)
                .translationY(dp(10).toFloat())
                .setDuration(135L)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction {
                    panel.visibility = View.GONE
                    panel.alpha = 1f
                    panel.translationY = 0f
                }
                .start()
        }
        if (clearFocus) keypadTarget?.clearFocus()
    }

    private fun setupCalculatorKeypad() {
        attachNumberKeypad(binding.entryAmountInput)
        attachNumberKeypad(binding.entryCountInput)
        attachNumberKeypad(binding.entryFeeInput)

        // The keypad launcher always targets Amount, even when a text field currently
        // has focus. Text fields continue to use the Android system keyboard.
        binding.entryToggleKeypadButton.setOnClickListener {
            showNumberKeypad(binding.entryAmountInput)
        }

        // Compact, number-first RMM keypad: no calculator operators competing with digit entry.
        val keypadRows = listOf(
            listOf("7", "8", "9"),
            listOf("4", "5", "6"),
            listOf("1", "2", "3"),
            listOf(".", "0", "⌫")
        )
        binding.entryKeypadContainer.removeAllViews()
        val activeTheme = ThemeManager.getColorTheme(this)
        val darkAppearance = ThemeManager.isDarkActive(this)
        binding.entryToggleKeypadButton.setCardBackgroundColor(activeTheme.accent)
        val panel = binding.entryKeypadContainer
        panel.setPadding(dp(7), dp(7), dp(7), dp(5))
        panel.background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(if (darkAppearance) Color.rgb(31, 36, 47) else Color.rgb(242, 246, 252))
            setStroke(dp(1), Color.argb(45, Color.red(activeTheme.accent), Color.green(activeTheme.accent), Color.blue(activeTheme.accent)))
        }

        val calculationPreview = TextView(this).apply {
            text = "AMOUNT  •  0"
            textSize = 12.5f
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_muted))
            setPadding(dp(8), 0, dp(8), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val switchTargetButton = TextView(this).apply {
            text = "Tab: Qty"
            textSize = 12f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(activeTheme.accent)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(activeTheme.accentSoft(darkAppearance))
            }
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(-2, dp(32)).apply {
                marginStart = dp(8)
            }
            isClickable = true
            isFocusable = true
            contentDescription = "Switch between quantity and amount"
        }
        val keypadHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply {
                bottomMargin = dp(5)
            }
            addView(calculationPreview)
            addView(switchTargetButton)
        }
        panel.addView(keypadHeader)

        fun refreshKeypadValue() {
            val field = keypadTarget ?: binding.entryAmountInput
            val fieldLabel = when (field.id) {
                R.id.entry_count_input -> "QUANTITY"
                R.id.entry_fee_input -> "FEE"
                else -> "AMOUNT"
            }
            val value = field.text?.toString()?.ifBlank { "0" } ?: "0"
            calculationPreview.text = "$fieldLabel  •  $value"
            switchTargetButton.text =
                if (field.id == R.id.entry_count_input) "Tab: Amount" else "Tab: Qty"
        }

        switchTargetButton.setOnClickListener {
            switchTargetButton.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val nextTarget = if (keypadTarget?.id == R.id.entry_count_input) {
                binding.entryAmountInput
            } else {
                binding.entryCountInput
            }
            showNumberKeypad(nextTarget)
            refreshKeypadValue()
        }

        keypadRows.forEach { keys ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, dp(46)).apply {
                    bottomMargin = dp(5)
                }
            }
            keys.forEachIndexed { index, key ->
                val isDelete = key == "⌫"
                val button = TextView(this).apply {
                    text = key
                    textSize = if (isDelete) 21f else 20f
                    setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
                    gravity = Gravity.CENTER
                    setTextColor(
                        if (isDelete) activeTheme.accent
                        else ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text)
                    )
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(
                            when {
                                isDelete -> activeTheme.accentSoft(darkAppearance)
                                darkAppearance -> Color.rgb(45, 51, 64)
                                else -> Color.WHITE
                            }
                        )
                        setStroke(
                            dp(1),
                            Color.argb(28, Color.red(activeTheme.accent), Color.green(activeTheme.accent), Color.blue(activeTheme.accent))
                        )
                    }
                    isClickable = true
                    isFocusable = true
                    contentDescription = if (isDelete) "Delete last digit" else if (key == ".") "Decimal point" else key
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                        if (index > 0) marginStart = dp(7)
                    }
                    setOnClickListener {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        animate().cancel()
                        scaleX = 0.96f
                        scaleY = 0.96f
                        animate().scaleX(1f).scaleY(1f).setDuration(105L).start()
                        applyKeypadKey(key)
                        refreshKeypadValue()
                    }
                }
                row.addView(button)
            }
            panel.addView(row)
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(40))
        }
        val clearButton = TextView(this).apply {
            text = "Clear"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(activeTheme.accent)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(activeTheme.accentSoft(darkAppearance))
            }
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(7) }
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                applyKeypadKey("AC")
                refreshKeypadValue()
            }
        }
        val doneButton = TextView(this).apply {
            text = "Done"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(activeTheme.onAccent)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(activeTheme.accent)
            }
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                applyKeypadKey("DONE")
            }
        }
        actions.addView(clearButton)
        actions.addView(doneButton)
        panel.addView(actions)
        refreshKeypadValue()
    }

    private fun applyKeypadKey(key: String) {
        val target = keypadTarget ?: (currentFocus as? EditText) ?: binding.entryAmountInput
        keypadTarget = target
        val cur = target.text.toString()
        when (key) {
            "DONE" -> {
                hideNumberKeypad(clearFocus = true)
                binding.entryDescriptionInput.requestFocus()
                binding.entryDescriptionInput.post {
                    val inputMethod = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    inputMethod.showSoftInput(binding.entryDescriptionInput, InputMethodManager.SHOW_IMPLICIT)
                }
                return
            }
            "AC" -> target.setText("")
            "⌫" -> if (cur.isNotEmpty()) target.setText(cur.dropLast(1))
            "+", "-", "−", "×", "÷" -> {
                pendingCalcFirst = cur.toBigDecimalOrNull() ?: BigDecimal.ZERO
                pendingCalcOp = if (key == "−") '-' else key[0]
                target.setText("")
            }
            "=" -> {
                if (pendingCalcOp != null && pendingCalcFirst != null && cur.isNotEmpty()) {
                    val second = cur.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val result = when (pendingCalcOp) {
                        '+' -> pendingCalcFirst!! + second
                        '-' -> pendingCalcFirst!! - second
                        '×' -> pendingCalcFirst!! * second
                        '÷' -> if (second.compareTo(BigDecimal.ZERO) != 0) {
                            pendingCalcFirst!!.divide(second, 2, RoundingMode.HALF_UP)
                        } else BigDecimal.ZERO
                        else -> second
                    }
                    target.setText(result.stripTrailingZeros().toPlainString())
                    pendingCalcOp = null
                    pendingCalcFirst = null
                }
            }
            "." -> if (!cur.contains(".")) target.setText(if (cur.isEmpty()) "0." else "$cur.")
            else -> target.setText(if (cur == "0") key else cur + key)
        }
        target.setSelection(target.text.length)
        recalculateTotal()
    }

    private fun loadExistingTransaction(id: Long) {
        binding.entrySaveButton.text = "Update Transaction"
        binding.entryDuplicateButton.visibility = View.VISIBLE
        binding.entryDeleteButton.visibility = View.VISIBLE
        lifecycleScope.launch {
            val tx = withContext(Dispatchers.IO) { transactionRepository.getById(id) } ?: return@launch
            loadedExistingTx = tx
            existingPayableRefId = WalletSplitHelper.extractPayableRef(tx.memo)
            selectedType = tx.type
            selectedCategory = tx.category.ifBlank { selectedCategory }
            selectedTimestampMillis = tx.date
            isRecurring = tx.recurring
            if (tx.type == "Transfer" && tx.wallet.contains("→")) {
                val parts = tx.wallet.split("→").map { it.trim() }
                selectedFromWallet = parts.getOrNull(0).orEmpty().ifBlank { selectedFromWallet }
                selectedToWallet = parts.getOrNull(1).orEmpty().ifBlank { selectedToWallet }
                isSplitWalletMode = false
                refreshAutoTransferFeeCategory()
            } else {
                val existingSplits = WalletSplitHelper.parseExplicitSplits(tx.walletSplitsJson)
                if (existingSplits.size > 1) {
                    isSplitWalletMode = true
                    splitDrafts.clear()
                    existingSplits.forEach { sp ->
                        splitDrafts.add(SplitRowDraft(sp.wallet, formatMinorAsInput(sp.amountMinor)))
                    }
                    selectedWallet = existingSplits.first().wallet
                } else {
                    isSplitWalletMode = false
                    selectedWallet = tx.wallet.ifBlank { selectedWallet }
                }
            }

            isDivideMode = tx.type != "Transfer" && tx.count > 1L && tx.unitMinor > tx.amount
            isAmountManuallyEdited = true
            binding.entryCountInput.setText(tx.count.coerceAtLeast(1L).toString())
            val unitValue = if (tx.unitMinor > 0L) tx.unitMinor else tx.amount
            binding.entryAmountInput.setText(formatMinorAsInput(unitValue))
            binding.entryDescriptionInput.setText(tx.description)
            binding.entryMemoInput.setText(WalletSplitHelper.displayableMemo(tx.memo))
            attachedPhotoPath = tx.photoPath
            if (attachedPhotoPath.isNotBlank()) updateReceiptPhotoStatus()

            lineItems.clear()
            runCatching {
                val arr = JSONArray(tx.itemsJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    lineItems.add(
                        LineItemDraft(
                            name = obj.optString("name"),
                            quantity = obj.optLong("quantity", 1L).coerceAtLeast(1L),
                            unitMinor = obj.optLong("unitMinor", 0L)
                        )
                    )
                }
            }

            updateOperatorUi()
            updateDateTimeChip()
            updateRecurringChip()
            updateTypeUi()
            if (isSplitWalletMode) {
                renderSplitWalletRows()
                updateSplitSummary()
            }
            renderCategoryGrid()
            renderWalletChips()
            renderLineItems()
            recalculateTotal()
        }
    }

    private fun renderCategoryGrid() {
        binding.entryCategoryGrid.removeAllViews()
        binding.entryCategoryCaret.text = if (isCategoryDropdownExpanded) "▴" else "▾"
        updateDropdownLabels()
        if (!isCategoryDropdownExpanded) {
            binding.entryCategoryGrid.visibility = View.GONE
            return
        }
        binding.entryCategoryGrid.visibility = View.VISIBLE

        val categories = loadCategories()
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)

        fun selectCategoryAndCollapse(catName: String) {
            selectedCategory = catName
            isCategoryDropdownExpanded = false
            updateDropdownLabels()
            renderCategoryGrid()
        }

        if (categoryViewMode == "TREE") {
            val childrenByParent = linkedMapOf<String, MutableList<String>>()
            val topLevel = mutableListOf<String>()

            categories.forEach { cat ->
                val parent = CategoryIconHelper.getParentCategory(this, cat, selectedType)
                if (parent.isNotBlank()) {
                    val canonicalParent = categories.firstOrNull { it.equals(parent, true) } ?: parent
                    childrenByParent.getOrPut(canonicalParent) { mutableListOf() }.add(cat)
                } else {
                    topLevel.add(cat)
                }
            }

            topLevel.forEach { parentCat ->
                val children = childrenByParent[parentCat].orEmpty()
                binding.entryCategoryGrid.addView(buildDropdownTreeRow(parentCat, isSubCategory = false, isLastChild = false) { selectCategoryAndCollapse(parentCat) })
                children.forEachIndexed { idx, childCat ->
                    binding.entryCategoryGrid.addView(
                        buildDropdownTreeRow(childCat, isSubCategory = true, isLastChild = idx == children.lastIndex) { selectCategoryAndCollapse(childCat) }
                    )
                }
                binding.entryCategoryGrid.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(4); bottomMargin = dp(4) }
                    setBackgroundColor(borderColor)
                })
            }
        } else {
            // Default 3-column colorful Grid view in Category dropdown
            categories.chunked(3).forEach { rowCats ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    weightSum = 3f
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        rowCats.firstOrNull()?.let { selectCategoryAndCollapse(it) }
                    }
                }
                for (col in 0 until 3) {
                    val catName = rowCats.getOrNull(col)
                    if (catName == null) {
                        row.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                        })
                        continue
                    }
                    val selected = catName.equals(selectedCategory, true)
                    val badge = CategoryIconHelper.badgeForCategory(catName, this, selectedType)
                    val parentCat = CategoryIconHelper.getParentCategory(this, catName, selectedType)
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        minimumHeight = dp(82)
                        setPadding(dp(6), dp(8), dp(6), dp(8))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (col > 0) marginStart = dp(6)
                        }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(12).toFloat()
                            if (selected) {
                                setColor(badge.softBgColor)
                                setStroke(dp(2), badge.accentColor)
                            } else {
                                setColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_surface_soft))
                            }
                        }
                        setOnClickListener { selectCategoryAndCollapse(catName) }
                        setOnLongClickListener { startCategoryReorderDrag(it, catName); true }
                        setOnDragListener { _, event -> handleCategoryReorderDrop(event, catName) }
                    }
                    cell.addView(TextView(this).apply {
                        text = badge.emoji
                        textSize = 18f
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                        background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                    })
                    cell.addView(TextView(this).apply {
                        text = catName
                        textSize = 12f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextColor(textColor)
                        setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                        setPadding(0, dp(5), 0, 0)
                    })
                    if (parentCat.isNotBlank()) {
                        cell.addView(TextView(this).apply {
                            text = parentCat
                            textSize = 10f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            setTextColor(mutedColor)
                        })
                    }
                    row.addView(cell)
                }
                binding.entryCategoryGrid.addView(row)
            }
        }

        // Bottom View Mode Toggle Row (Grid vs Tree) + "🌲 Browse Tree & Subcategories" + "+ Add / Manage Category"
        binding.entryCategoryGrid.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(4); bottomMargin = dp(4) }
            setBackgroundColor(borderColor)
        })
        val toggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(4) }
        }
        val gridTab = TextView(this).apply {
            text = "⊞ Grid View"
            textSize = 13f
            setTypeface(null, if (categoryViewMode == "GRID") Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (categoryViewMode == "GRID") ThemeManager.getColorTheme(this@AddTransactionActivity).accent else mutedColor)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(if (categoryViewMode == "GRID") ThemeManager.getColorTheme(this@AddTransactionActivity).accentSoft(ThemeManager.isDarkActive(this@AddTransactionActivity)) else Color.TRANSPARENT)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                categoryViewMode = "GRID"
                renderCategoryGrid()
            }
        }
        val treeTab = TextView(this).apply {
            text = "🌲 Tree View"
            textSize = 13f
            setTypeface(null, if (categoryViewMode == "TREE") Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (categoryViewMode == "TREE") ThemeManager.getColorTheme(this@AddTransactionActivity).accent else mutedColor)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(if (categoryViewMode == "TREE") ThemeManager.getColorTheme(this@AddTransactionActivity).accentSoft(ThemeManager.isDarkActive(this@AddTransactionActivity)) else Color.TRANSPARENT)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                categoryViewMode = "TREE"
                renderCategoryGrid()
            }
        }
        toggleRow.addView(gridTab)
        toggleRow.addView(treeTab)
        binding.entryCategoryGrid.addView(toggleRow)
        val browseTreeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(48)
            setPadding(dp(10), dp(8), dp(12), dp(8))
            setOnClickListener {
                isCategoryDropdownExpanded = false
                renderCategoryGrid()
                val intent = Intent(this@AddTransactionActivity, CategoryManagerActivity::class.java).apply {
                    putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, true)
                    putExtra(CategoryManagerActivity.EXTRA_SELECTED_CATEGORY, selectedCategory)
                    putExtra(CategoryManagerActivity.EXTRA_INITIAL_TYPE, selectedType)
                }
                categoryPickerLauncher.launch(intent)
            }
        }
        browseTreeRow.addView(TextView(this).apply {
            text = "🌲"
            textSize = 18f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.getColorTheme(this@AddTransactionActivity).accentSoft(ThemeManager.isDarkActive(this@AddTransactionActivity)))
            }
        })
        browseTreeRow.addView(TextView(this).apply {
            text = "Browse Tree & Subcategories"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        browseTreeRow.addView(TextView(this).apply {
            text = "›"
            textSize = 18f
            setTextColor(mutedColor)
        })
        binding.entryCategoryGrid.addView(browseTreeRow)

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(48)
            setPadding(dp(10), dp(8), dp(12), dp(8))
            setOnClickListener {
                isCategoryDropdownExpanded = false
                renderCategoryGrid()
                val intent = Intent(this@AddTransactionActivity, CategoryManagerActivity::class.java).apply {
                    putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, true)
                    putExtra(CategoryManagerActivity.EXTRA_INITIAL_TYPE, selectedType)
                    putExtra(CategoryManagerActivity.EXTRA_OPEN_CREATE, true)
                }
                categoryPickerLauncher.launch(intent)
            }
        }
        addRow.addView(TextView(this).apply {
            text = "＋"
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.getColorTheme(this@AddTransactionActivity).accent)
            }
        })
        addRow.addView(TextView(this).apply {
            text = "Add / Manage Category"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ThemeManager.getColorTheme(this@AddTransactionActivity).accent)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        addRow.addView(TextView(this).apply {
            text = "›"
            textSize = 18f
            setTextColor(mutedColor)
        })
        binding.entryCategoryGrid.addView(addRow)
    }


    /** Inline wallet picker with the same Grid/Tree layout and selected states as Category. */
    private fun renderWalletGrid(target: String = "main") {
        val host = when (target) { "from" -> binding.entryFromWalletGrid; "to" -> binding.entryToWalletGrid; else -> binding.entryWalletGrid }
        binding.entryWalletGrid.visibility = View.GONE
        binding.entryFromWalletGrid.visibility = View.GONE
        binding.entryToWalletGrid.visibility = View.GONE
        val selectedName = when (target) { "from" -> selectedFromWallet; "to" -> selectedToWallet; else -> selectedWallet }
        host.removeAllViews()
        if (target == "main") binding.entryWalletCaret.text = if (isWalletDropdownExpanded && !isSplitWalletMode) "▴" else "▾"
        if (!isWalletDropdownExpanded || isSplitWalletMode || (target == "main" && selectedType == "Transfer")) {
            host.visibility = View.GONE
            return
        }
        host.visibility = View.VISIBLE
        val walletMetaMap = WalletIconHelper.loadSavedWalletMap(this)
        val wallets = if (target == "main" && selectedType == "Expense") loadWallets() else loadNormalWallets()
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)
        val theme = ThemeManager.getColorTheme(this)
        fun choose(name: String) {
            when (target) { "from" -> { selectedFromWallet = name; refreshAutoTransferFeeCategory() }; "to" -> selectedToWallet = name; else -> selectedWallet = name }
            isWalletDropdownExpanded = false
            updateSplitModeUi()
            updateDropdownLabels()
            renderWalletChips()
            renderWalletGrid(target)
        }
        if (walletViewMode == "GRID") {
            wallets.chunked(3).forEach { names ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) } }
                for (col in 0..2) {
                    val name = names.getOrNull(col)
                    if (name == null) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)); continue }
                    val badge = WalletIconHelper.resolveBadge(this, name, walletMetaMap)
                    val meta = walletMetaMap[name.lowercase()]
                    val chosen = name.equals(selectedName, true)
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = dp(82)
                        setPadding(dp(6), dp(8), dp(6), dp(8))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { if (col > 0) marginStart = dp(6) }
                        background = GradientDrawable().apply {
                            cornerRadius = dp(12).toFloat()
                            if (chosen) { setColor(badge.softBgColor); setStroke(dp(2), badge.accentColor) }
                            else setColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_surface_soft))
                        }
                        isClickable = true; isFocusable = true; setOnClickListener { choose(name) }
                    }
                    cell.addView(
                        WalletIconHelper.createWalletIconView(
                            context = this,
                            walletName = name,
                            walletType = meta?.type.orEmpty(),
                            icon = badge.emoji,
                            color = badge.accentColor,
                            bankLogoId = meta?.bankLogoId.orEmpty(),
                            sizeDp = 38,
                            metaMap = walletMetaMap
                        )
                    )
                    val balMinor = lookupWalletBalanceMinor(name)
                    val isPayLater = WalletPolicy.isPayableWallet(this, name)
                    val formattedBal = formatWalletCurrencyAmount(name, balMinor)
                    cell.addView(TextView(this).apply {
                        text = name; textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER; setTextColor(textColor)
                        setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL); setPadding(0, dp(4), 0, 0)
                    })
                    cell.addView(TextView(this).apply {
                        text = if (isPayLater) "Due $formattedBal" else formattedBal
                        textSize = 10f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextColor(
                            if (balMinor < 0L || (isPayLater && balMinor > 0L)) {
                                ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_expense)
                            } else {
                                mutedColor
                            }
                        )
                        setPadding(0, dp(2), 0, 0)
                    })
                    row.addView(cell)
                }
                host.addView(row)
            }
        } else {
            wallets.forEach { name ->
                val badge = WalletIconHelper.resolveBadge(this, name, walletMetaMap)
                val meta = walletMetaMap[name.lowercase()]
                val chosen = name.equals(selectedName, true)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(52); setPadding(dp(10), dp(6), dp(12), dp(6))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (chosen) theme.accentSoft(ThemeManager.isDarkActive(this@AddTransactionActivity)) else Color.TRANSPARENT)
                        if (chosen) setStroke(dp(2), theme.accent)
                    }
                    isClickable = true; isFocusable = true; setOnClickListener { choose(name) }
                }
                row.addView(
                    WalletIconHelper.createWalletIconView(
                        context = this,
                        walletName = name,
                        walletType = meta?.type.orEmpty(),
                        icon = badge.emoji,
                        color = badge.accentColor,
                        bankLogoId = meta?.bankLogoId.orEmpty(),
                        sizeDp = 38,
                        metaMap = walletMetaMap
                    ).apply {
                        (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(10)
                    }
                )
                row.addView(TextView(this).apply {
                    text = formatWalletWithBalance(name); textSize = 14f; setTextColor(textColor)
                    setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                row.addView(TextView(this).apply { text = if (chosen) "✓" else "○"; textSize = 18f; setTextColor(theme.accent) })
                host.addView(row)
            }
        }
        host.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(4); bottomMargin = dp(4) }; setBackgroundColor(borderColor) })
        val toggle = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("GRID" to "⊞ Grid View", "TREE" to "🌲 Tree View").forEach { (mode, label) ->
            toggle.addView(TextView(this).apply {
                text = label; textSize = 13f; gravity = Gravity.CENTER
                setTypeface(null, if (walletViewMode == mode) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (walletViewMode == mode) theme.accent else mutedColor)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(if (walletViewMode == mode) theme.accentSoft(ThemeManager.isDarkActive(this@AddTransactionActivity)) else Color.TRANSPARENT) }
                isClickable = true; isFocusable = true; setOnClickListener { walletViewMode = mode; renderWalletGrid(target) }
            })
        }
        host.addView(toggle)
        host.addView(TextView(this).apply {
            text = "＋  Add / Manage Wallet"; textSize = 14f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.accent); setPadding(dp(14), dp(16), dp(14), dp(16))
            isClickable = true; isFocusable = true
            setOnClickListener { isWalletDropdownExpanded = false; renderWalletGrid(target); launchWalletManager(target) }
        })
    }

    private fun showTemplatesSheet() {
        val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
        lateinit var refreshTemplatesList: () -> Unit

        val handle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Transaction Templates",
            screenTag = "templates_fullscreen",
            slideMenuKey = "add_transaction",
            rightActionLabel = "+ New",
            rightActionTag = "templates_add_button",
            onRightAction = { showTemplateEditorDialog(null, isNew = true) { refreshTemplatesList() } }
        )

        // Quick action pills: Save Current as Template | + New Template
        val topActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        }
        val saveCurrentBtn = TextView(this).apply {
            text = "★ Save Current Entry"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#6D28D9"))
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#EDE9FE"))
                setStroke(dp(1), Color.parseColor("#C4B5FD"))
            }
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
        }
        val addNewBtn = TextView(this).apply {
            text = "+ New Template"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            ThemeManager.applyAccentPill(this)
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        topActions.addView(saveCurrentBtn)
        topActions.addView(addNewBtn)
        handle.content.addView(topActions)

        val listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        handle.content.addView(listHost)

        refreshTemplatesList = {
            listHost.removeAllViews()
            val templates = TransactionTemplateManager.getAll(this)
            if (templates.isEmpty()) {
                listHost.addView(TextView(this).apply {
                    text = "No templates yet.\nTap \"Save Current Entry\" or \"+ New Template\" to save reusable transactions!"
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.surface_card)
                    setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_muted))
                    setPadding(dp(18), dp(32), dp(18), dp(32))
                })
            } else {
                templates.forEach { tpl ->
                    val badgeKey = if (tpl.type == "Transfer") "Transfer" else tpl.category
                    val fallbackBadge = CategoryIconHelper.badgeForCategory(badgeKey, this)
                    val (emoji, accent) = IconColorPickerHelper.resolveIconAndColor(
                        tpl.icon, tpl.color, fallbackBadge.emoji, fallbackBadge.accentColor
                    )
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(12), dp(12), dp(10), dp(12))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                        setOnClickListener {
                            applyTemplateToForm(tpl)
                            handle.dismiss()
                            Snackbar.make(binding.root, "Applied template \"${tpl.title}\"", Snackbar.LENGTH_SHORT).show()
                        }
                    }
                    card.addView(TextView(this).apply {
                        text = emoji
                        textSize = 19f
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
                        background = IconColorPickerHelper.badgeDrawable(accent)
                    })
                    val meta = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    meta.addView(TextView(this).apply {
                        text = tpl.title
                        textSize = 15f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
                    })
                    val walletLabel = if (tpl.type == "Transfer" && tpl.toWallet.isNotBlank()) {
                        "${tpl.wallet} → ${tpl.toWallet}"
                    } else tpl.wallet
                    meta.addView(TextView(this).apply {
                        text = "${tpl.type} • ${tpl.category} • $walletLabel • ${CurrencyManager.formatMinor(this@AddTransactionActivity, tpl.amountMinor)}"
                        textSize = 12f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_muted))
                        setPadding(0, dp(2), 0, 0)
                    })
                    card.addView(meta)

                    card.addView(ImageView(this).apply {
                        setImageResource(R.drawable.ic_action_edit)
                        contentDescription = "Edit template ${tpl.title}"
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) }
                        setOnClickListener {
                            showTemplateEditorDialog(tpl, isNew = false) { refreshTemplatesList() }
                        }
                    })
                    card.addView(ImageView(this).apply {
                        setImageResource(R.drawable.ic_action_delete)
                        contentDescription = "Delete template ${tpl.title}"
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                        setOnClickListener {
                            IconColorPickerHelper.showActionConfirm(
                                context = this@AddTransactionActivity,
                                icon = "🗑️",
                                title = "Delete Template",
                                message = "Delete template \"${tpl.title}\"?",
                                confirmLabel = "Delete",
                                danger = true
                            ) {
                                TransactionTemplateManager.delete(this@AddTransactionActivity, tpl.id)
                                refreshTemplatesList()
                            }
                        }
                    })
                    listHost.addView(card)
                }
            }
        }

        saveCurrentBtn.setOnClickListener {
            val draft = buildTemplateFromCurrentForm()
            showTemplateEditorDialog(draft, isNew = true) { refreshTemplatesList() }
        }
        addNewBtn.setOnClickListener {
            showTemplateEditorDialog(null, isNew = true) { refreshTemplatesList() }
        }

        refreshTemplatesList()
    }

    private fun buildTemplateFromCurrentForm(): TransactionTemplate {
        val desc = binding.entryDescriptionInput.text.toString().trim()
        val unitMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
        val qty = binding.entryCountInput.text.toString().trim().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
        val itemsArr = JSONArray()
        lineItems.forEach { item ->
            itemsArr.put(JSONObject().apply {
                put("name", item.name)
                put("quantity", item.quantity)
                put("unitMinor", item.unitMinor)
                put("totalMinor", item.lineTotalMinor)
            })
        }
        val badge = CategoryIconHelper.badgeForCategory(selectedCategory, this, selectedType)
        return TransactionTemplate(
            title = desc.ifBlank { selectedCategory },
            type = selectedType,
            amountMinor = unitMinor,
            count = qty,
            isDivideMode = isDivideMode,
            category = selectedCategory,
            wallet = if (selectedType == "Transfer") selectedFromWallet else selectedWallet,
            toWallet = if (selectedType == "Transfer") selectedToWallet else "",
            description = desc,
            memo = binding.entryMemoInput.text.toString().trim(),
            itemsJson = itemsArr.toString(),
            icon = badge.emoji,
            color = badge.accentColor
        )
    }

    private fun showTemplateEditorDialog(
        existing: TransactionTemplate?,
        isNew: Boolean = existing == null,
        onSaved: () -> Unit
    ) {
        val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
        val types = listOf("Expense", "Income", "Transfer")
        val categories = loadCategories()
        val wallets = loadWallets()

        var chosenType = existing?.type?.takeIf { it in types } ?: "Expense"
        var chosenCategory = existing?.category?.takeIf { it.isNotBlank() } ?: categories.firstOrNull().orEmpty()
        var chosenWallet = existing?.wallet?.takeIf { it.isNotBlank() } ?: wallets.firstOrNull().orEmpty()

        val defaultBadge = CategoryIconHelper.badgeForCategory(chosenCategory.ifBlank { "Dining" }, this, selectedType)
        var chosenIcon = existing?.icon?.ifBlank { defaultBadge.emoji } ?: defaultBadge.emoji
        var chosenColor = existing?.color?.takeIf { it != 0 } ?: defaultBadge.accentColor

        lateinit var submitTemplate: () -> Unit

        val editor = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = if (isNew) "New Template" else "Edit Template",
            screenTag = "template_editor_fullscreen",
            slideMenuKey = "add_transaction",
            rightActionLabel = if (!isNew && existing != null) "Delete" else null,
            rightActionTag = "template_editor_delete_button",
            onRightAction = {
                if (!isNew && existing != null) {
                    TransactionTemplateManager.delete(this, existing.id)
                    onSaved()
                }
                if (activeOverlays.isNotEmpty()) {
                    val top = activeOverlays.removeAt(activeOverlays.lastIndex)
                    root.removeView(top)
                }
            },
            bottomButtonLabel = if (isNew) "Save Template" else "Update Template",
            bottomButtonTag = "template_editor_save_button",
            onBottomButton = { submitTemplate() },
            elevationDp = 36f
        )

        val formCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        lateinit var refreshPreview: () -> Unit

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Template Title"))
        val titleInput = IconColorPickerHelper.styledEditText(
            this, "e.g., Morning Tea, Bus Fare", existing?.title ?: ""
        )
        formCard.addView(titleInput)

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Transaction Type"))
        formCard.addView(
            IconColorPickerHelper.buildOptionChips(
                context = this,
                options = types.map { it to it },
                initialValue = chosenType
            ) { selected ->
                chosenType = selected
                refreshPreview()
            }
        )

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Amount"))
        val amountInput = IconColorPickerHelper.styledEditText(
            this,
            "0.00",
            existing?.amountMinor?.takeIf { it > 0L }?.let { formatMinorAsInput(it) } ?: "",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        )
        attachNumberKeypad(amountInput)
        formCard.addView(amountInput)

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Quantity (default 1)"))
        val qtyInput = IconColorPickerHelper.styledEditText(
            this, "1", (existing?.count ?: 1L).toString(), InputType.TYPE_CLASS_NUMBER
        )
        attachNumberKeypad(qtyInput)
        formCard.addView(qtyInput)

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Category"))
        val catPicker = TextView(this).apply {
            text = "$chosenCategory ▾"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.keypad_key_bg)
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
            isClickable = true
            setOnClickListener {
                val idx = categories.indexOfFirst { it.equals(chosenCategory, true) }.coerceAtLeast(0)
                val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return@setOnClickListener
                IconColorPickerHelper.openSingleChoiceOverlay(
                    context = this@AddTransactionActivity,
                    root = root,
                    activeOverlays = activeOverlays,
                    title = "Category",
                    items = categories,
                    selectedIndex = idx,
                    onSelected = { which ->
                        chosenCategory = categories[which]
                        text = "$chosenCategory ▾"
                        refreshPreview()
                    }
                )
            }
        }
        formCard.addView(catPicker)

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Wallet"))
        val walletPicker = TextView(this).apply {
            text = "$chosenWallet ▾"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.keypad_key_bg)
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
            isClickable = true
            setOnClickListener {
                val idx = wallets.indexOfFirst { it.equals(chosenWallet, true) }.coerceAtLeast(0)
                val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return@setOnClickListener
                IconColorPickerHelper.openSingleChoiceOverlay(
                    context = this@AddTransactionActivity,
                    root = root,
                    activeOverlays = activeOverlays,
                    title = "Wallet",
                    items = wallets,
                    selectedIndex = idx,
                    onSelected = { which ->
                        chosenWallet = wallets[which]
                        text = "$chosenWallet ▾"
                        refreshPreview()
                    }
                )
            }
        }
        formCard.addView(walletPicker)

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Description"))
        val descInput = IconColorPickerHelper.styledEditText(
            this, "Short description", existing?.description ?: ""
        )
        formCard.addView(descInput)

        formCard.addView(IconColorPickerHelper.sectionLabel(this, "Memo (optional)"))
        val memoInput = IconColorPickerHelper.styledEditText(
            this, "Optional note", existing?.memo ?: ""
        )
        formCard.addView(memoInput)

        editor.content.addView(formCard)

        val updatePreview = IconColorPickerHelper.attachLivePreviewAndPickers(
            context = this,
            parent = editor.content,
            starterIcons = IconColorPickerHelper.TEMPLATE_ICONS,
            initialIcon = chosenIcon,
            initialColor = chosenColor,
            initialTitle = existing?.title?.ifBlank { "New Template" } ?: "New Template",
            initialSubtitle = "$chosenType • $chosenCategory • $chosenWallet",
            initialRightBadge = CurrencyManager.formatMinor(this, existing?.amountMinor ?: 0L),
            onSelectionChanged = { icon, color ->
                chosenIcon = icon
                chosenColor = color
            }
        )

        refreshPreview = {
            val t = titleInput.text.toString().trim().ifEmpty { descInput.text.toString().trim().ifEmpty { chosenCategory } }
            val amt = CurrencyManager.parseMinor(amountInput.text.toString())
            updatePreview(t, "$chosenType • $chosenCategory • $chosenWallet", CurrencyManager.formatMinor(this, amt))
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshPreview()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        titleInput.addTextChangedListener(watcher)
        amountInput.addTextChangedListener(watcher)
        descInput.addTextChangedListener(watcher)

        submitTemplate = {
            val title = titleInput.text.toString().trim()
            val amountMinor = CurrencyManager.parseMinor(amountInput.text.toString())
            val qty = qtyInput.text.toString().trim().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val desc = descInput.text.toString().trim()
            val memo = memoInput.text.toString().trim()
            val model = TransactionTemplate(
                id = if (isNew) java.util.UUID.randomUUID().toString() else existing!!.id,
                title = title.ifBlank { desc.ifBlank { chosenCategory } },
                type = chosenType,
                amountMinor = amountMinor,
                count = qty,
                isDivideMode = existing?.isDivideMode ?: false,
                category = chosenCategory,
                wallet = chosenWallet,
                toWallet = existing?.toWallet ?: "",
                description = desc,
                memo = memo,
                itemsJson = existing?.itemsJson ?: "[]",
                icon = chosenIcon,
                color = chosenColor
            )
            if (isNew) {
                TransactionTemplateManager.add(this, model)
            } else {
                TransactionTemplateManager.update(this, model)
            }
            onSaved()
            editor.dismiss()
            Snackbar.make(binding.root, "Saved template \"${model.title}\"!", Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun applyTemplateToForm(tpl: TransactionTemplate) {
        selectedType = tpl.type.takeIf { it in listOf("Income", "Expense", "Transfer") } ?: "Expense"
        if (tpl.category.isNotBlank()) selectedCategory = tpl.category
        if (selectedType == "Transfer") {
            if (tpl.wallet.isNotBlank()) selectedFromWallet = tpl.wallet
            if (tpl.toWallet.isNotBlank()) selectedToWallet = tpl.toWallet
            refreshAutoTransferFeeCategory()
        } else if (tpl.wallet.isNotBlank()) {
            selectedWallet = tpl.wallet
        }
        isSplitWalletMode = false
        splitDrafts.clear()
        isDivideMode = tpl.isDivideMode
        isAmountManuallyEdited = true
        binding.entryCountInput.setText(tpl.count.coerceAtLeast(1L).toString())
        binding.entryAmountInput.setText(if (tpl.amountMinor > 0L) formatMinorAsInput(tpl.amountMinor) else "")
        binding.entryDescriptionInput.setText(tpl.description.ifBlank { tpl.title })
        binding.entryMemoInput.setText(tpl.memo)

        lineItems.clear()
        runCatching {
            val arr = JSONArray(tpl.itemsJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                lineItems.add(
                    LineItemDraft(
                        name = obj.optString("name"),
                        quantity = obj.optLong("quantity", 1L).coerceAtLeast(1L),
                        unitMinor = obj.optLong("unitMinor", 0L)
                    )
                )
            }
        }
        isCategoryDropdownExpanded = false
        updateOperatorUi()
        updateTypeUi()
        renderCategoryGrid()
        renderWalletChips()
        renderLineItems()
        recalculateTotal()
    }

    private fun renderWalletChips() {
        updateDropdownLabels()
    }

    /**
     * Switches type without recreating the form, preserving all entered values and
     * draft selections while animating the existing form container.
     */
    private fun selectTransactionType(type: String, animate: Boolean = true) {
        val types = listOf("Income", "Expense", "Transfer")
        if (type !in types || type == selectedType) return

        val previousIndex = types.indexOf(selectedType).coerceAtLeast(0)
        val nextIndex = types.indexOf(type)
        val direction = if (nextIndex > previousIndex) 1f else -1f
        selectedType = type
        if (selectedType != "Expense" && WalletPolicy.isPayableWallet(this, selectedWallet)) {
            selectedWallet = loadNormalWallets().firstOrNull().orEmpty()
        }
        if (selectedCategory.isNotBlank() && loadCategories().none { it.equals(selectedCategory, true) }) {
            selectedCategory = ""
        }

        val form = binding.entryFormScrollView
        form.animate().cancel()
        form.translationX = 0f
        form.alpha = 1f
        if (!animate || !form.isLaidOut || form.width == 0) {
            form.translationX = 0f
            form.alpha = 1f
            updateTypeUi()
            return
        }

        val travel = (form.width * 0.08f).coerceAtLeast(dp(24).toFloat())
        form.animate()
            .translationX(-direction * travel)
            .alpha(0.72f)
            .setDuration(100L)
            .withEndAction {
                updateTypeUi()
                form.translationX = direction * travel
                form.animate()
                    .translationX(0f)
                    .alpha(1f)
                    .setDuration(190L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            }
            .start()
    }

    private fun updateTypeUi() {
        val normalText = ContextCompat.getColor(this, R.color.rss_text)
        val surfaceBg = ContextCompat.getColor(this, R.color.rss_surface)

        val isIncome = selectedType == "Income"
        val isExpense = selectedType == "Expense"
        val isTransfer = selectedType == "Transfer"

        binding.entryPageTitle.text = when {
            editTransactionId > 0L -> "Edit $selectedType"
            else -> selectedType
        }

        // Segmented Header Colors matching Screenshots 3 & 4:
        // Income active = Emerald Green (#129A5A), Expense active = Vibrant Red (#F5003D), Transfer active = Slate (#66757F)
        binding.tabIncome.setBackgroundColor(if (isIncome) Color.parseColor("#129A5A") else surfaceBg)
        binding.tabIncomeLabel.setTextColor(if (isIncome) Color.WHITE else normalText)

        binding.tabExpense.setBackgroundColor(if (isExpense) Color.parseColor("#F5003D") else surfaceBg)
        binding.tabExpenseLabel.setTextColor(if (isExpense) Color.WHITE else normalText)

        binding.tabTransfer.setBackgroundColor(if (isTransfer) Color.parseColor("#66757F") else surfaceBg)
        binding.tabTransferLabel.setTextColor(if (isTransfer) Color.WHITE else normalText)

        binding.entryOperatorContainer.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryCountContainer.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryTotalBanner.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryRecurringChip.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryAddItemToggle.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryItemComposer.visibility = View.GONE
        binding.entryItemsSection.visibility = if (isTransfer || lineItems.isEmpty()) View.GONE else View.VISIBLE
        binding.entryCategorySection.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entrySingleWalletBox.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryTransferWalletsBox.visibility = if (isTransfer) View.VISIBLE else View.GONE
        if (isTransfer) {
            refreshAutoTransferFeeCategory()
            val feeOn = binding.entryFeeSwitch.isChecked
            binding.entryFeeInput.visibility = if (feeOn) View.VISIBLE else View.GONE
            binding.entryFeeCategoryRow.visibility = if (feeOn) View.VISIBLE else View.GONE
        } else {
            updateSplitModeUi()
        }
        updatePayableHelperUi()
        updateDropdownLabels()
        if (!isTransfer) {
            renderCategoryGrid()
            renderWalletGrid()
        } else {
            isWalletDropdownExpanded = false
            binding.entryWalletGrid.visibility = View.GONE
        }
    }

    private fun updateOperatorUi() {
        val bgColor = if (isDivideMode) ThemeManager.getColorTheme(this).accent else Color.parseColor("#6366F1")
        binding.entryCalcOperatorButton.text = if (isDivideMode) "÷" else "×"
        binding.entryCalcOperatorButton.setTextColor(Color.WHITE)
        binding.entryCalcOperatorButton.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * resources.displayMetrics.density
            setColor(bgColor)
        }
        binding.entryCalcOperatorButton.contentDescription =
            if (isDivideMode) "Divide mode — tap to switch to Multiply" else "Multiply mode — tap to switch to Divide"
        binding.entryOperatorLabel.text = if (isDivideMode) "Divide" else "Multiply"
        binding.entryOperatorLabel.setTextColor(bgColor)
        binding.entryTotalLabel.text = "Total"
    }

    private fun updateDateTimeChip() {
        val date = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date(selectedTimestampMillis))
        val time = SimpleDateFormat("h:mm a", Locale.US).format(Date(selectedTimestampMillis))
        binding.entryDatePickerButton.text = date
        binding.entryTimePickerButton.text = time
    }

    private fun updateRecurringChip() {
        val activeFreq = if (isRecurring && recurringSpec.frequency == "None") "Monthly" else recurringSpec.frequency
        if (isRecurring && recurringSpec.frequency == "None") {
            recurringSpec = recurringSpec.copy(frequency = activeFreq)
        }
        binding.entryRecurringChip.text = if (isRecurring) "🔁 ✓" else "🔁"
        val iconColor = ContextCompat.getColor(this, if (isRecurring) R.color.rss_income else R.color.rss_muted)
        binding.entryRecurringChip.setTextColor(iconColor)
        binding.entryRecurringChip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(
                if (isRecurring) Color.argb(28, 16, 185, 129)
                else ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_surface_soft)
            )
            if (isRecurring) {
                setStroke(dp(1), iconColor)
            }
        }
        binding.entryRecurringChip.setTypeface(null, if (isRecurring) Typeface.BOLD else Typeface.NORMAL)
        binding.entryRecurringOptionsBox.visibility = if (isRecurring && selectedType != "Transfer") View.VISIBLE else View.GONE
        if (isRecurring) {
            binding.entryRecurringRuleSummary.text = "🔁 ${recurringSpec.summaryLabel()} (Tap to change)"
        }
    }

    private fun applyThemeAccents() {
        ThemeManager.applyAccentPill(binding.entrySaveButton)
        ThemeManager.applyAccentPill(binding.itemConfirmButton)
    }

    internal fun isDivideOperatorActive(): Boolean = isDivideMode

    internal fun calculateCurrentTotalMinor(): Long {
        val count = binding.entryCountInput.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
        val unitMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
        if (unitMinor <= 0L) return 0L
        return if (isDivideMode) {
            BigDecimal.valueOf(unitMinor)
                .divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP)
                .toLong()
        } else {
            try {
                Math.multiplyExact(count, unitMinor)
            } catch (_: ArithmeticException) {
                Long.MAX_VALUE
            }
        }
    }

    private fun activeAmountCurrency(): CurrencyInfo {
        val code = if (selectedType == "Transfer") walletCurrencyCode(selectedFromWallet)
        else walletCurrencyCode(selectedWallet)
        return CurrencyManager.findByCode(code) ?: CurrencyManager.getSelectedCurrency(this)
    }

    private fun recalculateTotal() {
        val total = calculateCurrentTotalMinor()
        binding.entryTotalValue.text = if (total == Long.MAX_VALUE) "—" else {
            CurrencyManager.formatMinorWithCurrency(this, total, activeAmountCurrency())
        }
        updateSplitSummary()
    }

    private fun walletCurrencyCode(walletName: String): String =
        WalletBalanceHelper.walletCurrencyCode(this, walletName)

    private fun currencyRatePreferenceKey(code: String, timestamp: Long): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(timestamp))
        return "fx_rate_to_lkr_${code.uppercase(Locale.ROOT)}_$day"
    }

    private fun savedRateToLkr(code: String, timestamp: Long): Long {
        if (code.equals("LKR", true)) return HistoricalCurrencyConversion.RATE_SCALE
        return prefs.getLong(currencyRatePreferenceKey(code, timestamp), 0L)
    }

    private fun ensureHistoricalRate(code: String, onReady: () -> Unit) {
        if (code.equals("LKR", true) || savedRateToLkr(code, selectedTimestampMillis) > 0L) {
            onReady()
            return
        }
        if (rateFetchInProgress) return
        rateFetchInProgress = true
        Snackbar.make(binding.root, "Getting the latest " + code + " exchange rate online…", Snackbar.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val rate = OnlineExchangeRateManager.rateToLkr(this@AddTransactionActivity, code)
            rateFetchInProgress = false
            if (rate == null || rate <= 0L) {
                Snackbar.make(
                    binding.root,
                    "Could not retrieve an exchange rate for " + code + ". Check your internet connection and try again.",
                    Snackbar.LENGTH_LONG
                ).show()
                return@launch
            }
            prefs.edit().putLong(currencyRatePreferenceKey(code, selectedTimestampMillis), rate).apply()
            val displayRate = BigDecimal.valueOf(rate, 8).stripTrailingZeros().toPlainString()
            Snackbar.make(
                binding.root,
                "Rate loaded automatically: 1 " + code + " = " + displayRate + " LKR",
                Snackbar.LENGTH_LONG
            ).show()
            onReady()
        }
    }

    private fun saveTransaction() {
        val descInput = binding.entryDescriptionInput.text.toString().trim()
        val feeMinor = if (selectedType == "Transfer" && binding.entryFeeSwitch.isChecked) {
            CurrencyManager.parseMinor(binding.entryFeeInput.text.toString())
        } else 0L
        val feeCategory = if (feeMinor > 0L) selectedFeeCategory else ""

        // Transfer commission is stored as its own linked Expense transaction.
        // Remove legacy fee fragments written by older versions when an existing transfer is edited.
        val enteredMemo = binding.entryMemoInput.text.toString().trim()
        val memo = if (selectedType == "Transfer") {
            enteredMemo
                .replace(
                    Regex("""(?i)(?:\s*[•·]\s*)?Fee:\s*(?:(?:[A-Z]{3}|Rs\.?)\s*)?[\d,]+(?:\.\d{1,2})?"""),
                    ""
                )
                .trim()
                .trim('•', '·')
                .trim()
        } else enteredMemo

        val transactionWalletForCurrency = if (selectedType == "Transfer") selectedFromWallet else selectedWallet
        val transactionCurrencyCode = walletCurrencyCode(transactionWalletForCurrency)
        val targetCurrencyCode = if (selectedType == "Transfer") walletCurrencyCode(selectedToWallet) else transactionCurrencyCode
        if (isSplitWalletMode) {
            val splitCurrencies = splitDrafts.map { walletCurrencyCode(it.wallet) }.distinct()
            if (splitCurrencies.size > 1) {
                Snackbar.make(binding.root, "A split transaction must use wallets with the same currency.", Snackbar.LENGTH_LONG).show()
                return
            }
        }
        val rateScaled = savedRateToLkr(transactionCurrencyCode, selectedTimestampMillis)
        if (!transactionCurrencyCode.equals("LKR", true) && rateScaled <= 0L) {
            ensureHistoricalRate(transactionCurrencyCode) { saveTransaction() }
            return
        }
        val targetRateScaled = if (targetCurrencyCode.equals(transactionCurrencyCode, true)) {
            rateScaled
        } else {
            savedRateToLkr(targetCurrencyCode, selectedTimestampMillis)
        }
        if (selectedType == "Transfer" && !targetCurrencyCode.equals("LKR", true) && targetRateScaled <= 0L) {
            ensureHistoricalRate(targetCurrencyCode) { saveTransaction() }
            return
        }
        val entity: Transaction
        if (selectedType == "Transfer") {
            val amountMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
            if (amountMinor <= 0L || selectedFromWallet.isBlank() || selectedToWallet.isBlank() || selectedFromWallet == selectedToWallet || loadWallets().none { it.equals(selectedFromWallet, true) } || loadWallets().none { it.equals(selectedToWallet, true) }) {
                Snackbar.make(binding.root, "Enter a valid amount and two different wallets", Snackbar.LENGTH_SHORT).show()
                return
            }
            if (feeMinor > 0L && !isBankWallet(selectedFromWallet)) {
                Snackbar.make(binding.root, "Bank - Commission is available only for transfers between bank wallets", Snackbar.LENGTH_LONG).show()
                return
            }
            if (WalletPolicy.isPayableWallet(this, selectedFromWallet) || WalletPolicy.isPayableWallet(this, selectedToWallet)) {
                Snackbar.make(binding.root, "Payable wallets cannot be used as Transfer sources or destinations", Snackbar.LENGTH_LONG).show()
                return
            }
            if (loadedExistingTx != null && PayableManager.getInstance(this).getPaymentsForTransaction(loadedExistingTx!!).isNotEmpty()) {
                Snackbar.make(binding.root, "Cannot convert a payable bill with recorded payments to Transfer", Snackbar.LENGTH_LONG).show()
                return
            }
            entity = Transaction(
                id = editTransactionId,
                amount = amountMinor,
                description = descInput.ifEmpty { "Transfer" },
                category = "Transfer",
                date = selectedTimestampMillis,
                type = "Transfer",
                count = 1L,
                unitMinor = amountMinor,
                wallet = "$selectedFromWallet → $selectedToWallet",
                walletSplitsJson = if (transactionCurrencyCode.equals(targetCurrencyCode, true)) "" else {
                    WalletSplitHelper.encodeTransferCurrencyDetails(
                        targetAmountMinor = HistoricalCurrencyConversion.convertMinorBetweenCurrencies(
                            amountMinor, transactionCurrencyCode, rateScaled,
                            targetCurrencyCode, targetRateScaled
                        ),
                        targetCurrencyCode = targetCurrencyCode,
                        targetExchangeRateToLkrScaled = targetRateScaled
                    )
                },
                memo = memo,
                recurring = false,
                itemsJson = "[]",
                currencyCode = transactionCurrencyCode,
                lkrAmountMinor = HistoricalCurrencyConversion.convertMinorToLkr(amountMinor, transactionCurrencyCode, rateScaled),
                exchangeRateToLkrScaled = if (transactionCurrencyCode.equals("LKR", true)) HistoricalCurrencyConversion.RATE_SCALE else rateScaled
            )
        } else {
            val savedWallets = loadWallets()
            if (!isSplitWalletMode && (selectedWallet.isBlank() || savedWallets.none { it.equals(selectedWallet, true) })) {
                Snackbar.make(binding.root, "Select an existing wallet before saving this transaction", Snackbar.LENGTH_SHORT).show()
                return
            }
            if (selectedType == "Income" && WalletPolicy.isPayableWallet(this, selectedWallet)) {
                Snackbar.make(binding.root, "Use Pay Now inside the Payable Wallet to settle bills instead of Income", Snackbar.LENGTH_LONG).show()
                return
            }
            val normalizedSplits = if (isSplitWalletMode) {
                WalletSplitHelper.normalizeSplits(
                    splitDrafts.map { WalletSplit(it.wallet, CurrencyManager.parseMinor(it.amountText)) }
                )
            } else emptyList()

            if (isSplitWalletMode && normalizedSplits.any { split -> savedWallets.none { it.equals(split.wallet, true) } }) {
                Snackbar.make(binding.root, "Choose valid saved wallets for every split row", Snackbar.LENGTH_SHORT).show()
                return
            }

            if (isSplitWalletMode && normalizedSplits.any { split -> WalletPolicy.isPayableWallet(this, split.wallet) }) {
                Snackbar.make(binding.root, "Payable wallets cannot be mixed into Cash/Bank split transactions", Snackbar.LENGTH_LONG).show()
                return
            }

            if (isSplitWalletMode && normalizedSplits.size < 2) {
                Snackbar.make(binding.root, "Enter valid amounts for at least 2 wallets (or switch to Single Wallet)", Snackbar.LENGTH_SHORT).show()
                return
            }

            val count = binding.entryCountInput.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val unitMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
            val totalMinor = calculateCurrentTotalMinor()
            if (unitMinor <= 0L || totalMinor <= 0L || totalMinor == Long.MAX_VALUE) {
                Snackbar.make(binding.root, "Enter a valid amount", Snackbar.LENGTH_SHORT).show()
                return
            }

            val isPayableTarget = selectedType == "Expense" && !isSplitWalletMode && WalletPolicy.isPayableWallet(this, selectedWallet)
            val prevExisting = loadedExistingTx
            if (prevExisting != null) {
                val existingPaid = PayableManager.getInstance(this).getPaymentsForTransaction(prevExisting).sumOf { it.totalPaidMinor }
                if (existingPaid > 0L) {
                    if (!isPayableTarget || !selectedWallet.equals(prevExisting.wallet, ignoreCase = true)) {
                        Snackbar.make(binding.root, "Cannot change wallet or type while this payable has recorded payments", Snackbar.LENGTH_LONG).show()
                        return
                    }
                    if (totalMinor < existingPaid) {
                        Snackbar.make(
                            binding.root,
                            "Total cannot be less than already paid (${CurrencyManager.formatMinor(this, existingPaid)})",
                            Snackbar.LENGTH_LONG
                        ).show()
                        return
                    }
                }
            }

            if (isSplitWalletMode) {
                val splitsSum = normalizedSplits.sumOf { it.amountMinor }
                if (splitsSum != totalMinor) {
                    Snackbar.make(
                        binding.root,
                        "Split amounts (${CurrencyManager.formatMinor(this, splitsSum)}) must equal Total (${CurrencyManager.formatMinor(this, totalMinor)})",
                        Snackbar.LENGTH_LONG
                    ).show()
                    return
                }
            }

            val walletLabel = if (isSplitWalletMode) {
                WalletSplitHelper.displayWalletLabel(normalizedSplits, selectedWallet)
            } else {
                selectedWallet
            }
            val walletSplitsJson = if (isSplitWalletMode) {
                WalletSplitHelper.encodeSplits(normalizedSplits)
            } else ""

            if (selectedCategory.isBlank() || loadCategories().none { it.equals(selectedCategory, true) }) {
                Snackbar.make(binding.root, "Select a category for this transaction type", Snackbar.LENGTH_SHORT).show()
                return
            }
            val category = selectedCategory
            val description = descInput.ifEmpty { category }
            val itemsArray = JSONArray()
            lineItems.forEach { item ->
                itemsArray.put(JSONObject().apply {
                    put("name", item.name)
                    put("quantity", item.quantity)
                    put("unitMinor", item.unitMinor)
                    put("totalMinor", item.lineTotalMinor)
                })
            }
            val storedMemo = if (isPayableTarget) {
                val refId = existingPayableRefId.ifBlank { UUID.randomUUID().toString() }
                WalletSplitHelper.attachPayableRef(memo, refId)
            } else {
                WalletSplitHelper.stripPayableRef(memo)
            }
            entity = Transaction(
                id = editTransactionId,
                amount = totalMinor,
                description = description,
                category = category,
                date = selectedTimestampMillis,
                type = if (selectedType == "Income") "Income" else "Expense",
                count = count,
                unitMinor = unitMinor,
                wallet = walletLabel,
                walletSplitsJson = walletSplitsJson,
                memo = storedMemo,
                recurring = isRecurring,
                itemsJson = itemsArray.toString(),
                currencyCode = transactionCurrencyCode,
                lkrAmountMinor = HistoricalCurrencyConversion.convertMinorToLkr(totalMinor, transactionCurrencyCode, rateScaled),
                exchangeRateToLkrScaled = if (transactionCurrencyCode.equals("LKR", true)) HistoricalCurrencyConversion.RATE_SCALE else rateScaled
            )
            val parentCategory = CategoryIconHelper.getParentCategory(this, category, selectedType)
            smartMemory.learn(description, category, if (isDivideMode) totalMinor else unitMinor, parentCategory)
            lineItems.forEach { item ->
                smartMemory.learn(item.name, category, item.unitMinor, parentCategory)
            }
        }

        if (editTransactionId > 0L) {
            val formatted = CurrencyManager.formatMinor(this, entity.amount)
            IconColorPickerHelper.showActionConfirm(
                context = this,
                icon = "✏️",
                title = "Confirm Edit",
                message = "Save changes to \"${entity.description}\" ($formatted)?",
                confirmLabel = "Update",
                danger = false
            ) {
                commitSaveTransaction(entity.copy(photoPath = attachedPhotoPath), isDuplicate = false, transferFeeMinor = feeMinor, transferFeeCategory = feeCategory, rawDesc = descInput)
            }
        } else {
            commitSaveTransaction(entity.copy(photoPath = attachedPhotoPath), isDuplicate = false, transferFeeMinor = feeMinor, transferFeeCategory = feeCategory, rawDesc = descInput)
        }
    }

    private fun commitSaveTransaction(
        entity: Transaction,
        isDuplicate: Boolean,
        transferFeeMinor: Long = 0L,
        transferFeeCategory: String = "",
        rawDesc: String = ""
    ) {
        binding.entrySaveButton.isEnabled = false
        lifecycleScope.launch {
            val isEditOperation = editTransactionId > 0L && !isDuplicate
            val patch = withContext(Dispatchers.IO) {
                val savedEntity = if (isEditOperation) {
                    val updated = entity.copy(id = editTransactionId)
                    transactionRepository.update(updated)
                    updated
                } else {
                    val insertedId = transactionRepository.insert(entity.copy(id = 0L))
                    entity.copy(id = insertedId)
                }
                val savedTransferId = savedEntity.id

                val linkedFee = if (entity.type == "Transfer") {
                    val feeDescription = if (rawDesc.isNotBlank()) "$rawDesc (Transfer Fee)" else "Bank transfer commission"
                    transactionRepository.syncLinkedTransferFee(
                        transferId = savedTransferId,
                        amountMinor = transferFeeMinor,
                        date = entity.date,
                        sourceWallet = selectedFromWallet,
                        targetWallet = selectedToWallet,
                        description = feeDescription,
                        feeCategory = transferFeeCategory,
                        currencyCode = entity.currencyCode,
                        exchangeRateToLkrScaled = entity.exchangeRateToLkrScaled
                    )
                } else {
                    if (isEditOperation) {
                        transactionRepository.deleteLinkedTransferFee(editTransactionId)
                    }
                    null
                }

                if (entity.recurring && entity.type != "Transfer" && (editTransactionId == 0L || isDuplicate)) {
                    val freq = if (recurringSpec.frequency == "None") "Monthly" else recurringSpec.frequency
                    val recMgr = RecurringTransactionManager.getInstance(applicationContext)
                    val isActiveSchedule = binding.entryFutureRecurringSwitch.isChecked
                    recMgr.add(
                        RecurringSchedule(
                            description = entity.description,
                            type = entity.type,
                            count = entity.count,
                            unitMinor = entity.unitMinor,
                            totalMinor = entity.amount,
                            category = entity.category,
                            wallet = entity.wallet,
                            frequency = freq,
                            nextDueDateMillis = recMgr.calculateNextDate(entity.date, freq, recurringSpec.interval),
                            isActive = isActiveSchedule,
                            interval = recurringSpec.interval,
                            weeklyDaysCsv = recurringSpec.weeklyDays.sorted().joinToString(","),
                            monthlyMode = recurringSpec.monthlyMode,
                            endType = recurringSpec.endType,
                            untilMillis = recurringSpec.untilMillis,
                            timesCount = recurringSpec.timesCount
                        )
                    )
                }

                val savedList = if (linkedFee != null) listOf(savedEntity, linkedFee) else listOf(savedEntity)
                val replacedIds = buildSet {
                    if (isEditOperation) add(editTransactionId)
                    if (linkedFee != null && linkedFee.id > 0L) add(linkedFee.id)
                }
                val patchResult = PendingSavedPatch(
                    replacedIds = replacedIds,
                    savedTransactions = savedList,
                    isEdit = isEditOperation,
                    removedTransferParentId = if (isEditOperation && linkedFee == null) editTransactionId else 0L
                )

                val appContext = applicationContext
                RssMoneyManagerApplication.applicationScope.launch(Dispatchers.IO) {
                    if (entity.type != "Transfer") {
                        smartMemory.learnTransaction(savedEntity)
                    }
                    val snapshot = WidgetDataHelper.computeLiveSnapshot(appContext)
                    RssMoneyWidgetProvider.updateWithSnapshot(appContext, snapshot)
                    QuickAddWidgetProvider.updateWithSnapshot(appContext, snapshot)
                    QuickEntryWidgetProvider.updateAll(appContext)
                    MonthlySummaryWidgetProvider.updateWithSnapshot(appContext, snapshot)
                    WalletsWidgetProvider.updateWithSnapshot(appContext, snapshot)
                    RssCoreSyncManager.markLocalDataChanged(appContext, triggerPush = true)
                }
                patchResult
            }
            if (hasPublishedPatchInSession && !isEditOperation) {
                appendPendingSavedPatch(patch)
            } else {
                publishPendingSavedPatch(patch)
                hasPublishedPatchInSession = !isEditOperation
            }
            setResult(RESULT_OK)
            if (isEditOperation) {
                finish()
            } else {
                android.widget.Toast.makeText(
                    this@AddTransactionActivity,
                    "Transaction saved!",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                resetFormForNextEntry()
            }
        }
    }

    private fun resetFormForNextEntry() {
        hideNumberKeypad(clearFocus = true)
        editTransactionId = 0L
        loadedExistingTx = null
        existingPayableRefId = ""
        selectedCategory = ""
        lineItems.clear()
        clearItemComposer()
        isSplitWalletMode = false
        splitDrafts.clear()
        isDivideMode = false
        pendingCalcOp = null
        pendingCalcFirst = null
        isRecurring = false
        recurringSpec = RecurringSpec(frequency = "None")
        attachedPhotoPath = ""

        isApplyingSmartAmount = true
        isApplyingSmartDescription = true
        try {
            binding.entryCountInput.setText("1")
            binding.entryAmountInput.setText("")
            binding.entryDescriptionInput.setText("")
            binding.entryMemoInput.setText("")
            binding.entryFeeSwitch.isChecked = false
            binding.entryFeeInput.setText("")
            binding.entryFutureRecurringSwitch.isChecked = false
        } finally {
            isApplyingSmartAmount = false
            isApplyingSmartDescription = false
        }
        isAmountManuallyEdited = false
        lastAutoFilledAmountText = null
        binding.entrySmartMemoryChip.visibility = View.GONE

        refreshAutoTransferFeeCategory()
        renderCategoryGrid()
        renderWalletChips()
        renderLineItems()
        updateOperatorUi()
        updateRecurringChip()
        updateReceiptPhotoStatus()
        updateSplitModeUi()
        updateDropdownLabels()
        updateTypeUi()
        recalculateTotal()
        loadWalletBalancesFromDb()

        binding.entrySaveButton.isEnabled = true
        binding.entryFormScrollView.post {
            if (!isFinishing && !isDestroyed) {
                binding.entryFormScrollView.scrollTo(0, 0)
            }
        }
        focusDescriptionFieldOnStartup()
    }

    private fun confirmDuplicateExisting() {
        if (editTransactionId <= 0L) return
        val desc = binding.entryDescriptionInput.text.toString().trim().ifEmpty { selectedCategory }
        val total = if (selectedType == "Transfer") {
            CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
        } else {
            calculateCurrentTotalMinor()
        }
        val formatted = CurrencyManager.formatMinor(this, total)
        IconColorPickerHelper.showActionConfirm(
            context = this,
            icon = "📋",
            title = "Duplicate Transaction",
            message = "Create a duplicate copy of \"$desc\" ($formatted) with today's date?",
            confirmLabel = "Duplicate",
            danger = false
        ) {
            lifecycleScope.launch {
                val insertedCopy = withContext(Dispatchers.IO) {
                    val original = transactionRepository.getById(editTransactionId)
                    if (original != null) {
                        val cleanMemo = WalletSplitHelper.stripPayableRef(original.memo)
                        val dupMemo = if (original.type == "Expense" && WalletPolicy.isPayableWallet(applicationContext, original.wallet)) {
                            WalletSplitHelper.attachPayableRef(cleanMemo, UUID.randomUUID().toString())
                        } else cleanMemo
                        val copyUnsaved = original.copy(
                            id = 0L,
                            date = System.currentTimeMillis(),
                            memo = dupMemo
                        )
                        val newId = transactionRepository.insert(copyUnsaved)
                        val appContext = applicationContext
                        RssMoneyManagerApplication.applicationScope.launch(Dispatchers.IO) {
                            val snapshot = WidgetDataHelper.computeLiveSnapshot(appContext)
                            RssMoneyWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            QuickAddWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            QuickEntryWidgetProvider.updateAll(appContext)
                            MonthlySummaryWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            WalletsWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            RssCoreSyncManager.markLocalDataChanged(appContext, triggerPush = true)
                        }
                        copyUnsaved.copy(id = newId)
                    } else {
                        null
                    }
                }
                if (insertedCopy != null) {
                    publishPendingSavedPatch(
                        PendingSavedPatch(
                            replacedIds = emptySet(),
                            savedTransactions = listOf(insertedCopy),
                            isEdit = false
                        )
                    )
                }
                setResult(RESULT_OK)
                finish()
            }
        }
    }

    private fun confirmDeleteExisting() {
        if (editTransactionId <= 0L) return
        val existingTx = loadedExistingTx
        val existingPaymentsCount = existingTx?.let {
            PayableManager.getInstance(applicationContext).getPaymentsForTransaction(it).size
        } ?: 0
        val confirmMessage = if (existingPaymentsCount > 0) {
            "This payable transaction has $existingPaymentsCount recorded payment(s). Deleting it will also remove those payment records and restore wallet balances. Delete?"
        } else {
            "Are you sure you want to delete this transaction?"
        }
        IconColorPickerHelper.showActionConfirm(
            context = this,
            icon = "🗑️",
            title = "Delete Transaction",
            message = confirmMessage,
            confirmLabel = "Delete",
            danger = true
        ) {
                lifecycleScope.launch {
                    val deletedId = editTransactionId
                    withContext(Dispatchers.IO) {
                        val toDelete = existingTx ?: transactionRepository.getById(deletedId)
                        if (toDelete != null) {
                            PayableManager.getInstance(applicationContext).deletePaymentsForTransaction(toDelete)
                        }
                        transactionRepository.deleteById(deletedId)
                        val appContext = applicationContext
                        RssMoneyManagerApplication.applicationScope.launch(Dispatchers.IO) {
                            val snapshot = WidgetDataHelper.computeLiveSnapshot(appContext)
                            RssMoneyWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            QuickAddWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            QuickEntryWidgetProvider.updateAll(appContext)
                            MonthlySummaryWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            WalletsWidgetProvider.updateWithSnapshot(appContext, snapshot)
                            RssCoreSyncManager.markLocalDataChanged(appContext, triggerPush = true)
                        }
                    }
                    publishPendingSavedPatch(
                        PendingSavedPatch(
                            replacedIds = setOf(deletedId),
                            savedTransactions = emptyList(),
                            isEdit = true,
                            removedTransferParentId = deletedId
                        )
                    )
                    setResult(RESULT_OK)
                    finish()
                }
            }
            .show()
    }

    private fun startCategoryReorderDrag(view: View, categoryName: String) {
        val clip = ClipData.newPlainText("rss-category", categoryName)
        view.startDragAndDrop(clip, View.DragShadowBuilder(view), categoryName, 0)
    }

    private fun handleCategoryReorderDrop(event: android.view.DragEvent, targetName: String): Boolean {
        when (event.action) {
            android.view.DragEvent.ACTION_DRAG_STARTED -> return event.clipDescription?.label == "rss-category"
            android.view.DragEvent.ACTION_DROP -> {
                val sourceName = event.localState as? String ?: return false
                val ordered = loadCategories().toMutableList()
                val from = ordered.indexOfFirst { it.equals(sourceName, true) }
                val to = ordered.indexOfFirst { it.equals(targetName, true) }
                if (from >= 0 && to >= 0 && from != to) {
                    val moved = ordered.removeAt(from)
                    ordered.add(to, moved)
                    CategoryIconHelper.saveOrderedCategories(this, ordered, selectedType)
                    renderCategoryGrid()
                }
                return true
            }
            android.view.DragEvent.ACTION_DRAG_ENDED -> return true
        }
        return true
    }

    private fun loadCategories(): List<String> = CategoryIconHelper.loadOrderedCategories(this, selectedType)

    private fun isBankWallet(walletName: String): Boolean =
        WalletBalanceHelper.loadWalletDefinitions(this)
            .any { it.name.equals(walletName, ignoreCase = true) && it.type.equals("Bank", ignoreCase = true) }

    private fun loadNormalWallets(): List<String> =
        WalletPolicy.filterNormalWalletNames(this, loadWallets())

    private fun loadWallets(): List<String> =
        WalletBalanceHelper.loadWalletDefinitions(this).map { it.name }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildDropdownTreeRow(catName: String, isSubCategory: Boolean, isLastChild: Boolean, onClick: () -> Unit): View {
        val badge = CategoryIconHelper.badgeForCategory(catName, this, selectedType)
        val isSelected = catName.equals(selectedCategory, true)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(if (isSubCategory) 8 else 4), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, dp(48))
            setOnClickListener { onClick() }
        }

        if (isSubCategory) {
            row.addView(TreeBranchConnectorView(this, isLastChild).apply {
                layoutParams = LinearLayout.LayoutParams(dp(32), -1)
            })
        }

        val badgeSize = if (isSubCategory) dp(32) else dp(38)
        val iconCircle = TextView(this).apply {
            text = badge.emoji
            textSize = if (isSubCategory) 15f else 18f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(badgeSize, badgeSize).apply { marginEnd = dp(10) }
            background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
        }
        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        nameCol.addView(TextView(this).apply {
            text = catName
            textSize = if (isSubCategory) 13.5f else 14.5f
            setTypeface(null, if (isSubCategory) Typeface.NORMAL else Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
        })

        val trailing = TextView(this).apply {
            text = if (isSelected) "●" else "○"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(if (isSelected) ThemeManager.getColorTheme(this@AddTransactionActivity).accent else ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_muted))
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { onClick() }
        }

        row.addView(iconCircle)
        row.addView(nameCol)
        row.addView(trailing)
        return row
    }

    private class TreeBranchConnectorView(
        context: android.content.Context,
        private val isLastChild: Boolean
    ) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 3f
            style = android.graphics.Paint.Style.STROKE
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 6f), 0f)
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.45f
            val cy = height * 0.5f
            val bottom = if (isLastChild) cy else height.toFloat()
            val vPath = android.graphics.Path().apply {
                moveTo(cx, 0f)
                lineTo(cx, bottom)
            }
            canvas.drawPath(vPath, paint)
            val hPath = android.graphics.Path().apply {
                moveTo(cx, cy)
                lineTo(width.toFloat(), cy)
            }
            canvas.drawPath(hPath, paint)
        }
    }

    companion object {
        const val EXTRA_TRANSACTION_ID = "extra_transaction_id"
        const val EXTRA_INITIAL_TYPE = "extra_initial_type"
        const val EXTRA_STANDALONE_ENTRY = "extra_standalone_entry"
        const val EXTRA_INITIAL_DATE_MILLIS = "extra_initial_date_millis"

        data class PendingSavedPatch(
            val replacedIds: Set<Long>,
            val savedTransactions: List<Transaction>,
            val isEdit: Boolean,
            val removedTransferParentId: Long = 0L
        )

        @Volatile
        private var pendingSavedPatch: PendingSavedPatch? = null

        fun publishPendingSavedPatch(patch: PendingSavedPatch) {
            pendingSavedPatch = patch
        }

        fun appendPendingSavedPatch(patch: PendingSavedPatch) {
            val current = pendingSavedPatch
            pendingSavedPatch = if (current == null || current.isEdit || patch.isEdit) {
                patch
            } else {
                PendingSavedPatch(
                    replacedIds = current.replacedIds + patch.replacedIds,
                    savedTransactions = current.savedTransactions + patch.savedTransactions,
                    isEdit = false,
                    removedTransferParentId = patch.removedTransferParentId.takeIf { it > 0L } ?: current.removedTransferParentId
                )
            }
        }

        fun consumePendingSavedPatch(): PendingSavedPatch? {
            val current = pendingSavedPatch
            pendingSavedPatch = null
            return current
        }
    }
}
