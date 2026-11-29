package com.riyaz.rssmoneymanager

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityAddTransactionBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
    private val defaultWallets = listOf("Cash", "Bank card", "Savings", "Credit card", "Other")

    private var editTransactionId: Long = 0L
    private var selectedType: String = "Expense"
    private var selectedCategory: String = "Dining"
    private var selectedWallet: String = "Cash"
    private var selectedFromWallet: String = "Cash"
    private var selectedToWallet: String = "Bank card"
    private var selectedTimestampMillis: Long = System.currentTimeMillis()
    private var isRecurring: Boolean = false
    private var attachedPhotoUri: Uri? = null
    private var walletBalancesMinor: Map<String, Long> = emptyMap()

    private data class LineItemDraft(val name: String, val quantity: Long, val unitMinor: Long) {
        val lineTotalMinor: Long
            get() = try { Math.multiplyExact(quantity, unitMinor) } catch (_: ArithmeticException) { 0L }
    }

    private val lineItems = mutableListOf<LineItemDraft>()
    private var pendingCalcOp: Char? = null
    private var pendingCalcFirst: BigDecimal? = null

    private val photoPickerLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                attachedPhotoUri = uri
                binding.entryPhotoStatus.text = "✓ Receipt photo attached"
                binding.entryPhotoStatus.visibility = View.VISIBLE
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityAddTransactionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        editTransactionId = intent.getLongExtra(EXTRA_TRANSACTION_ID, 0L)
        val cur = CurrencyManager.getSelectedCurrency(this)
        binding.entryCurrencyPrefix.text = cur.symbol
        binding.entryFeeSummaryText.text = "${cur.symbol} 0"

        selectedCategory = loadCategories().firstOrNull() ?: "Dining"
        val wallets = loadWallets()
        selectedWallet = wallets.firstOrNull() ?: "Cash"
        selectedFromWallet = wallets.firstOrNull() ?: "Cash"
        selectedToWallet = wallets.getOrNull(1) ?: selectedFromWallet

        setupHeaderAndTabs()
        setupDateAndRecurring()
        setupCalculationListeners()
        setupSmartMemory()
        setupLineItemComposer()
        setupCategoryAndWalletDropdowns()
        setupTransferFeeSwitch()
        setupPhotoPicker()
        setupCalculatorKeypad()
        applyThemeAccents()

        renderCategoryGrid()
        renderWalletChips()
        renderLineItems()
        updateTypeUi()
        recalculateTotal()
        loadWalletBalancesFromDb()

        if (editTransactionId > 0L) {
            loadExistingTransaction(editTransactionId)
        }
    }

    private fun loadWalletBalancesFromDb() {
        lifecycleScope.launch {
            val allTx = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
            }
            val map = mutableMapOf<String, Long>()
            loadWallets().forEach { map[it] = 0L }
            allTx.forEach { tx ->
                when (tx.type) {
                    "Income" -> map[tx.wallet] = (map[tx.wallet] ?: 0L) + tx.amount
                    "Expense" -> map[tx.wallet] = (map[tx.wallet] ?: 0L) - tx.amount
                    "Transfer" -> {
                        if (tx.wallet.contains("→")) {
                            val parts = tx.wallet.split("→").map { it.trim() }
                            val from = parts.getOrNull(0).orEmpty()
                            val to = parts.getOrNull(1).orEmpty()
                            if (from.isNotEmpty()) map[from] = (map[from] ?: 0L) - tx.amount
                            if (to.isNotEmpty()) map[to] = (map[to] ?: 0L) + tx.amount
                        }
                    }
                }
            }
            walletBalancesMinor = map
            updateDropdownLabels()
        }
    }

    private fun formatWalletWithBalance(walletName: String): String {
        val bal = walletBalancesMinor[walletName] ?: 0L
        return "$walletName • ${CurrencyManager.formatMinor(this, bal)}"
    }

    private fun updateDropdownLabels() {
        val badge = CategoryIconHelper.badgeForCategory(selectedCategory)
        binding.entryCategorySelectedText.text = "${badge.emoji}  $selectedCategory"
        binding.entryWalletSelectedText.text = formatWalletWithBalance(selectedWallet)
        binding.entryFromWalletSelectedText.text = formatWalletWithBalance(selectedFromWallet)
        binding.entryToWalletSelectedText.text = formatWalletWithBalance(selectedToWallet)
    }

    private fun setupHeaderAndTabs() {
        binding.entryBackButton.setOnClickListener { finish() }
        binding.entryTopSaveButton.setOnClickListener { saveTransaction() }
        binding.entrySaveButton.setOnClickListener { saveTransaction() }
        binding.entryDeleteButton.setOnClickListener { confirmDeleteExisting() }

        binding.tabIncome.setOnClickListener {
            selectedType = "Income"
            updateTypeUi()
        }
        binding.tabExpense.setOnClickListener {
            selectedType = "Expense"
            updateTypeUi()
        }
        binding.tabTransfer.setOnClickListener {
            selectedType = "Transfer"
            updateTypeUi()
        }
    }

    private fun setupCategoryAndWalletDropdowns() {
        binding.entryCategoryDropdown.setOnClickListener {
            val cats = loadCategories().toTypedArray()
            val currentIdx = cats.indexOfFirst { it.equals(selectedCategory, true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Select Category")
                .setSingleChoiceItems(cats, currentIdx) { dialog, which ->
                    selectedCategory = cats[which]
                    updateDropdownLabels()
                    renderCategoryGrid()
                    dialog.dismiss()
                }
                .setNeutralButton("Show Icon Grid") { _, _ ->
                    val visible = binding.entryCategoryGrid.visibility == View.VISIBLE
                    binding.entryCategoryGrid.visibility = if (visible) View.GONE else View.VISIBLE
                }
                .show()
        }

        binding.entryWalletDropdown.setOnClickListener {
            val wallets = loadWallets()
            val labels = wallets.map { formatWalletWithBalance(it) }.toTypedArray()
            val currentIdx = wallets.indexOfFirst { it.equals(selectedWallet, true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Select Wallet")
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    selectedWallet = wallets[which]
                    updateDropdownLabels()
                    renderWalletChips()
                    dialog.dismiss()
                }
                .show()
        }

        binding.entryFromWalletDropdown.setOnClickListener {
            val wallets = loadWallets()
            val labels = wallets.map { formatWalletWithBalance(it) }.toTypedArray()
            val currentIdx = wallets.indexOfFirst { it.equals(selectedFromWallet, true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("From Wallet")
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    selectedFromWallet = wallets[which]
                    updateDropdownLabels()
                    renderWalletChips()
                    dialog.dismiss()
                }
                .show()
        }

        binding.entryToWalletDropdown.setOnClickListener {
            val wallets = loadWallets()
            val labels = wallets.map { formatWalletWithBalance(it) }.toTypedArray()
            val currentIdx = wallets.indexOfFirst { it.equals(selectedToWallet, true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("To Wallet")
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    selectedToWallet = wallets[which]
                    updateDropdownLabels()
                    renderWalletChips()
                    dialog.dismiss()
                }
                .show()
        }
    }

    private fun setupTransferFeeSwitch() {
        binding.entryFeeSwitch.setOnCheckedChangeListener { _, isChecked ->
            binding.entryFeeInput.visibility = if (isChecked) View.VISIBLE else View.GONE
            if (!isChecked) {
                binding.entryFeeInput.setText("")
                binding.entryFeeSummaryText.text = CurrencyManager.formatMinor(this, 0L)
            }
        }
        binding.entryFeeInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val feeMinor = CurrencyManager.parseMinor(s?.toString().orEmpty())
                binding.entryFeeSummaryText.text = CurrencyManager.formatMinor(this@AddTransactionActivity, feeMinor)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupDateAndRecurring() {
        updateDateTimeChip()
        updateRecurringChip()

        binding.entryDateTimeChip.setOnClickListener {
            val cal = Calendar.getInstance().apply { timeInMillis = selectedTimestampMillis }
            DatePickerDialog(this, { _, y, m, d ->
                cal.set(y, m, d)
                TimePickerDialog(this, { _, h, min ->
                    cal.set(Calendar.HOUR_OF_DAY, h)
                    cal.set(Calendar.MINUTE, min)
                    selectedTimestampMillis = cal.timeInMillis
                    updateDateTimeChip()
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }

        binding.entryRecurringChip.setOnClickListener {
            isRecurring = !isRecurring
            updateRecurringChip()
        }
    }

    private fun setupCalculationListeners() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = recalculateTotal()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        binding.entryCountInput.addTextChangedListener(watcher)
        binding.entryAmountInput.addTextChangedListener(watcher)
    }

    private fun setupSmartMemory() {
        binding.entryDescriptionInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                if (query.length >= 2 && selectedType != "Transfer") {
                    val suggestion = smartMemory.suggestCategory(query)
                    if (suggestion != null && !suggestion.equals(selectedCategory, true)) {
                        binding.entrySmartMemoryChip.text = "💡 Smart Memory: $suggestion (tap)"
                        ThemeManager.applyAccentPill(binding.entrySmartMemoryChip)
                        binding.entrySmartMemoryChip.visibility = View.VISIBLE
                        binding.entrySmartMemoryChip.setOnClickListener {
                            selectedCategory = suggestion
                            updateDropdownLabels()
                            renderCategoryGrid()
                            binding.entrySmartMemoryChip.visibility = View.GONE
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

    private fun setupLineItemComposer() {
        binding.entryAddItemToggle.setOnClickListener {
            val showing = binding.entryItemComposer.visibility == View.VISIBLE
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
            lineItems.add(LineItemDraft(name, qty, unitMinor))
            clearItemComposer()
            binding.entryItemComposer.visibility = View.GONE
            syncAmountFromLineItems()
            renderLineItems()
        }
    }

    private fun clearItemComposer() {
        binding.itemNameInput.setText("")
        binding.itemQtyInput.setText("1")
        binding.itemPriceInput.setText("")
    }

    private fun syncAmountFromLineItems() {
        if (lineItems.isEmpty()) return
        val itemsSum = lineItems.sumOf { it.lineTotalMinor }
        if (itemsSum > 0L) {
            binding.entryCountInput.setText("1")
            binding.entryAmountInput.setText(BigDecimal.valueOf(itemsSum, 2).stripTrailingZeros().toPlainString())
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
            text = "Line Items (${lineItems.size})"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_muted))
            setPadding(0, 0, 0, dp(6))
        })
        lineItems.forEachIndexed { idx, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            row.addView(TextView(this).apply {
                text = "${item.name} • ${item.quantity} × ${CurrencyManager.formatMinor(this@AddTransactionActivity, item.unitMinor)}"
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(this).apply {
                text = CurrencyManager.formatMinor(this@AddTransactionActivity, item.lineTotalMinor)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
                setPadding(dp(8), 0, dp(10), 0)
            })
            row.addView(TextView(this).apply {
                text = "✕"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_expense))
                setPadding(dp(6), dp(2), dp(4), dp(2))
                isClickable = true
                setOnClickListener {
                    lineItems.removeAt(idx)
                    if (lineItems.isNotEmpty()) syncAmountFromLineItems()
                    renderLineItems()
                }
            })
            binding.entryItemsSection.addView(row)
        }
    }

    private fun setupPhotoPicker() {
        binding.entryPhotoButton.setOnClickListener {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    private fun setupCalculatorKeypad() {
        binding.entryToggleKeypadButton.setOnClickListener {
            val showing = binding.entryKeypadContainer.visibility == View.VISIBLE
            binding.entryKeypadContainer.visibility = if (showing) View.GONE else View.VISIBLE
        }

        val keypadRows = listOf(
            listOf("1", "2", "3", "⌫"),
            listOf("4", "5", "6", "+", "×"),
            listOf("7", "8", "9", "-", "÷"),
            listOf(".", "0", "00", "=")
        )
        binding.entryKeypadContainer.removeAllViews()
        keypadRows.forEach { keys ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(6) }
            }
            keys.forEachIndexed { i, k ->
                val isEquals = k == "="
                val weight = if (keys.size == 5 && i >= 3) 0.5f else 1f
                val btn = TextView(this).apply {
                    text = k
                    textSize = 16f
                    setTypeface(typeface, if (isEquals) Typeface.BOLD else Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    if (isEquals) {
                        setTextColor(ThemeManager.getColorTheme(this@AddTransactionActivity).onAccent)
                        background = ThemeManager.roundedAccentDrawable(this@AddTransactionActivity, 10f)
                    } else {
                        setTextColor(ContextCompat.getColor(this@AddTransactionActivity, R.color.rss_text))
                        setBackgroundResource(R.drawable.keypad_key_bg)
                    }
                    isClickable = true
                    layoutParams = LinearLayout.LayoutParams(0, -1, weight).apply {
                        if (i > 0) marginStart = dp(6)
                    }
                    setOnClickListener { applyKeypadKey(k) }
                }
                row.addView(btn)
            }
            binding.entryKeypadContainer.addView(row)
        }
    }

    private fun applyKeypadKey(key: String) {
        val target: EditText = when {
            binding.entryCountInput.hasFocus() -> binding.entryCountInput
            binding.entryFeeInput.hasFocus() -> binding.entryFeeInput
            else -> binding.entryAmountInput
        }
        val cur = target.text.toString()
        when (key) {
            "⌫" -> if (cur.isNotEmpty()) target.setText(cur.dropLast(1))
            "+", "-", "×", "÷" -> {
                pendingCalcFirst = cur.toBigDecimalOrNull() ?: BigDecimal.ZERO
                pendingCalcOp = key[0]
                target.setText("")
            }
            "=" -> {
                if (pendingCalcOp != null && pendingCalcFirst != null && cur.isNotEmpty()) {
                    val second = cur.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val result = when (pendingCalcOp) {
                        '+' -> pendingCalcFirst!! + second
                        '-' -> (pendingCalcFirst!! - second).max(BigDecimal.ZERO)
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
            "." -> {
                if (target !== binding.entryCountInput && !cur.contains(".")) {
                    target.setText(if (cur.isEmpty()) "0." else "$cur.")
                }
            }
            else -> target.setText(if (cur == "0") key else cur + key)
        }
        target.setSelection(target.text.length)
        recalculateTotal()
    }

    private fun loadExistingTransaction(id: Long) {
        binding.entrySaveButton.text = "Update Transaction"
        binding.entryDeleteButton.visibility = View.VISIBLE
        lifecycleScope.launch {
            val tx = withContext(Dispatchers.IO) { transactionRepository.getById(id) } ?: return@launch
            selectedType = tx.type
            selectedCategory = tx.category.ifBlank { selectedCategory }
            selectedTimestampMillis = tx.date
            isRecurring = tx.recurring
            if (tx.type == "Transfer" && tx.wallet.contains("→")) {
                val parts = tx.wallet.split("→").map { it.trim() }
                selectedFromWallet = parts.getOrNull(0).orEmpty().ifBlank { selectedFromWallet }
                selectedToWallet = parts.getOrNull(1).orEmpty().ifBlank { selectedToWallet }
            } else {
                selectedWallet = tx.wallet.ifBlank { selectedWallet }
            }

            binding.entryCountInput.setText(tx.count.coerceAtLeast(1L).toString())
            val unitValue = if (tx.unitMinor > 0L) tx.unitMinor else tx.amount
            binding.entryAmountInput.setText(BigDecimal.valueOf(unitValue, 2).stripTrailingZeros().toPlainString())
            binding.entryDescriptionInput.setText(tx.description)
            binding.entryMemoInput.setText(tx.memo)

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

            updateDateTimeChip()
            updateRecurringChip()
            updateTypeUi()
            renderCategoryGrid()
            renderWalletChips()
            renderLineItems()
            recalculateTotal()
        }
    }

    private fun renderCategoryGrid() {
        binding.entryCategoryGrid.removeAllViews()
        val categories = loadCategories()
        categories.chunked(4).forEach { rowCats ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            }
            rowCats.forEach { catName ->
                val selected = catName.equals(selectedCategory, true)
                val badge = CategoryIconHelper.badgeForCategory(catName)
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        selectedCategory = catName
                        updateDropdownLabels()
                        renderCategoryGrid()
                    }
                }
                val iconCircle = TextView(this).apply {
                    text = badge.emoji
                    textSize = 22f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
                    if (selected) {
                        background = ThemeManager.selectedCircleDrawable(this@AddTransactionActivity)
                    } else {
                        setBackgroundResource(R.drawable.circle_icon_bg)
                    }
                }
                val label = TextView(this).apply {
                    text = catName
                    textSize = 11f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@AddTransactionActivity, if (selected) R.color.rss_text else R.color.rss_muted))
                    setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setPadding(dp(2), dp(4), dp(2), 0)
                }
                cell.addView(iconCircle)
                cell.addView(label)
                row.addView(cell)
            }
            repeat(4 - rowCats.size) {
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            }
            binding.entryCategoryGrid.addView(row)
        }
        updateDropdownLabels()
    }

    private fun renderWalletChips() {
        updateDropdownLabels()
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

        binding.entryCountContainer.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryTotalBanner.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryRecurringChip.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryAddItemToggle.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryItemComposer.visibility = View.GONE
        binding.entryItemsSection.visibility = if (isTransfer || lineItems.isEmpty()) View.GONE else View.VISIBLE
        binding.entryCategorySection.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entrySingleWalletBox.visibility = if (isTransfer) View.GONE else View.VISIBLE
        binding.entryTransferWalletsBox.visibility = if (isTransfer) View.VISIBLE else View.GONE
        updateDropdownLabels()
    }

    private fun updateDateTimeChip() {
        val formatted = SimpleDateFormat("MM/dd/yyyy    h:mm a", Locale.US).format(Date(selectedTimestampMillis))
        binding.entryDateTimeChip.text = formatted
    }

    private fun updateRecurringChip() {
        binding.entryRecurringChip.text = if (isRecurring) "🔁\nRecurring ✓" else "🔁\nRecurring"
        binding.entryRecurringChip.setTextColor(
            ContextCompat.getColor(this, if (isRecurring) R.color.rss_income else R.color.rss_text)
        )
        binding.entryRecurringChip.setTypeface(null, if (isRecurring) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun applyThemeAccents() {
        ThemeManager.applyAccentPill(binding.entrySaveButton)
        ThemeManager.applyAccentPill(binding.itemConfirmButton)
    }

    internal fun calculateCurrentTotalMinor(): Long {
        val count = binding.entryCountInput.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
        val unitMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
        return try {
            Math.multiplyExact(count, unitMinor)
        } catch (_: ArithmeticException) {
            Long.MAX_VALUE
        }
    }

    private fun recalculateTotal() {
        val total = calculateCurrentTotalMinor()
        binding.entryTotalValue.text = if (total == Long.MAX_VALUE) "—" else CurrencyManager.formatMinor(this, total)
        val hasValidAmount = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString()) > 0L
        binding.entryTopSaveButton.setTextColor(
            ContextCompat.getColor(this, if (hasValidAmount) R.color.rss_text else R.color.rss_muted)
        )
    }

    private fun saveTransaction() {
        val descInput = binding.entryDescriptionInput.text.toString().trim()
        val feeMinor = if (selectedType == "Transfer" && binding.entryFeeSwitch.isChecked) {
            CurrencyManager.parseMinor(binding.entryFeeInput.text.toString())
        } else 0L

        val memo = buildString {
            val baseMemo = binding.entryMemoInput.text.toString().trim()
            if (baseMemo.isNotEmpty()) append(baseMemo)
            if (feeMinor > 0L) {
                if (isNotEmpty()) append(" • ")
                append("Fee: ${CurrencyManager.formatMinor(this@AddTransactionActivity, feeMinor)}")
            }
            if (attachedPhotoUri != null) {
                if (isNotEmpty()) append(" • ")
                append("Photo attached")
            }
        }

        val entity: Transaction
        if (selectedType == "Transfer") {
            val amountMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
            if (amountMinor <= 0L || selectedFromWallet == selectedToWallet) {
                Snackbar.make(binding.root, "Enter a valid amount and two different wallets", Snackbar.LENGTH_SHORT).show()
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
                memo = memo,
                recurring = false,
                itemsJson = "[]"
            )
        } else {
            val count = binding.entryCountInput.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val unitMinor = CurrencyManager.parseMinor(binding.entryAmountInput.text.toString())
            val totalMinor = try { Math.multiplyExact(count, unitMinor) } catch (_: ArithmeticException) { Long.MAX_VALUE }
            if (unitMinor <= 0L || totalMinor == Long.MAX_VALUE) {
                Snackbar.make(binding.root, "Enter a valid amount", Snackbar.LENGTH_SHORT).show()
                return
            }
            val category = selectedCategory.ifBlank { "Other" }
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
            entity = Transaction(
                id = editTransactionId,
                amount = totalMinor,
                description = description,
                category = category,
                date = selectedTimestampMillis,
                type = if (selectedType == "Income") "Income" else "Expense",
                count = count,
                unitMinor = unitMinor,
                wallet = selectedWallet.ifBlank { "Cash" },
                memo = memo,
                recurring = isRecurring,
                itemsJson = itemsArray.toString()
            )
            smartMemory.learn(description, category)
        }

        binding.entrySaveButton.isEnabled = false
        binding.entryTopSaveButton.isEnabled = false
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (editTransactionId > 0L) {
                    transactionRepository.update(entity.copy(id = editTransactionId))
                } else {
                    transactionRepository.insert(entity.copy(id = 0L))
                }
            }
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun confirmDeleteExisting() {
        if (editTransactionId <= 0L) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete Transaction")
            .setMessage("Are you sure you want to delete this transaction?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        transactionRepository.deleteById(editTransactionId)
                    }
                    setResult(RESULT_OK)
                    finish()
                }
            }
            .show()
    }

    private fun loadCategories(): List<String> {
        val raw = prefs.getString("categories_json", prefs.getString("categories", null))
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val c = arr.optString(i).trim()
                        if (c.isNotEmpty()) add(c)
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return defaultCategories
    }

    private fun loadWallets(): List<String> {
        val raw = prefs.getString("wallets_json", prefs.getString("wallets", null))
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val name = arr.getJSONObject(i).optString("name").trim()
                        if (name.isNotEmpty()) add(name)
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return defaultWallets
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_TRANSACTION_ID = "extra_transaction_id"
    }
}
