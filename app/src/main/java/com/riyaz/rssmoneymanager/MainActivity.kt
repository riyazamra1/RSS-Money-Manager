package com.riyaz.rssmoneymanager

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityMainBinding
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
    private val recentTransactions = mutableListOf<Transaction>()
    private val categories = mutableListOf<String>()
    private val defaultCategories = listOf("House Expenses", "Food", "Transport", "Bills", "Shopping", "Salary", "Other")
    private val wallets = mutableListOf<Wallet>()
    private val budgets = mutableListOf<Budget>()
    private val savingsGoals = mutableListOf<SavingsGoal>()
    private val defaultWallets = listOf(
        Wallet("Cash", "Cash", 0L),
        Wallet("Bank", "Bank", 0L),
        Wallet("Card", "Card", 0L),
        Wallet("Savings", "Savings", 0L),
        Wallet("Other", "Other", 0L)
    )
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }
    private var isSessionUnlocked = false
    private var currentFilterType = "All"
    private var currentSearchQuery = ""
    private var photoUriHolder: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        _binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        RssDynamicPricing.refresh(this)
        setupMagicNavigation()

        binding.menuButton.setOnClickListener { startActivity(Intent(this, RssKitMenuActivity::class.java)) }
        binding.addTransactionButton.setOnClickListener { showTransactionDialog() }
        binding.addWalletButton.setOnClickListener { showWalletDialog(null) }
        binding.homeAddButton.setOnClickListener { showTransactionDialog() }
        binding.homeAccountsButton.setOnClickListener { showScreen(binding.accountsScreen) }
        binding.homeCategoriesButton.setOnClickListener { showCategoryManager() }

        loadPersistedState()

        // More Screen Buttons
        binding.budgetsButton.setOnClickListener { showBudgetManager() }
        binding.savingsGoalsButton.setOnClickListener { showSavingsGoalManager() }
        binding.reportsButton.setOnClickListener { showReports() }
        binding.debtTrackingButton.setOnClickListener { showDebtTracker() }
        binding.recurringButton.setOnClickListener { showRecurringManager() }
        binding.smartMemoryButton.setOnClickListener { showSmartMemoryDialog() }
        binding.moreCategoriesButton.setOnClickListener { showCategoryManager() }
        binding.exportBackupButton.setOnClickListener { showBackupRestoreDialog() }
        binding.securityLockButton.setOnClickListener { showSecurityDialog() }
        binding.moreSettingsButton.setOnClickListener { startActivity(Intent(this, RssKitMenuActivity::class.java)) }

        // Transactions search and filter
        binding.transactionsSearchInput.addTextChangedListener(SimpleTextWatcher {
            currentSearchQuery = binding.transactionsSearchInput.text.toString().trim()
            renderTransactions()
        })
        binding.filterAll.setOnClickListener { setTransactionFilter("All") }
        binding.filterIncome.setOnClickListener { setTransactionFilter("Income") }
        binding.filterExpense.setOnClickListener { setTransactionFilter("Expense") }
        binding.filterTransfer.setOnClickListener { setTransactionFilter("Transfer") }

        renderDashboard()
        renderTransactions()
        renderAccounts()

        when (intent.getStringExtra("open_screen")) {
            "transactions" -> showScreen(binding.transactionsScreen)
            "accounts" -> showScreen(binding.accountsScreen)
            "more" -> showScreen(binding.moreScreen)
        }
    }

    override fun onResume() {
        super.onResume()
        checkPinProtection()
        loadPersistedState()
        renderDashboard()
        renderTransactions()
        renderAccounts()
    }

    private fun checkPinProtection() {
        val security = SecurityManager.getInstance(this)
        if (security.isPinEnabled() && !isSessionUnlocked) {
            showPinUnlockDialog()
        }
    }

    private fun showPinUnlockDialog() {
        val input = EditText(this).apply {
            hint = "Enter 4-digit PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(24, 20, 24, 20)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("🔒 RSS Money Manager Locked")
            .setMessage("Please enter your PIN to access your financial records.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Unlock", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val entered = input.text.toString()
                if (SecurityManager.getInstance(this).verifyPin(entered)) {
                    isSessionUnlocked = true
                    dialog.dismiss()
                } else {
                    input.setText("")
                    Snackbar.make(binding.root, "Incorrect PIN. Please try again.", Snackbar.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun setTransactionFilter(filter: String) {
        currentFilterType = filter
        val primaryColor = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        binding.filterAll.setTextColor(if (filter == "All") primaryColor else mutedColor)
        binding.filterIncome.setTextColor(if (filter == "Income") primaryColor else mutedColor)
        binding.filterExpense.setTextColor(if (filter == "Expense") primaryColor else mutedColor)
        binding.filterTransfer.setTextColor(if (filter == "Transfer") primaryColor else mutedColor)
        renderTransactions()
    }

    private fun setupMagicNavigation() {
        MagicNavigation.setup(
            binding.navActiveIndicator,
            binding.navHome,
            binding.navTransactions,
            binding.addTransactionButton,
            binding.navAccounts,
            binding.navMore
        ) { index ->
            when (index) {
                0 -> showScreen(binding.homeScreen)
                1 -> showScreen(binding.transactionsScreen)
                2 -> showTransactionDialog()
                3 -> showScreen(binding.accountsScreen)
                4 -> showScreen(binding.moreScreen)
            }
        }
    }

    private fun showScreen(screen: View) {
        val screens = listOf(binding.homeScreen, binding.transactionsScreen, binding.accountsScreen, binding.moreScreen)
        screens.forEach { if (it !== screen) it.visibility = View.GONE }
        screen.visibility = View.VISIBLE
        screen.alpha = 0f
        screen.translationY = 22f
        screen.animate().alpha(1f).translationY(0f).setDuration(240L).start()
    }

    private fun showTransactionDialog() = showTransactionEditor()

    private fun showTransactionEditor(existing: Transaction? = null, editIndex: Int = -1) {
        val root = binding.root as? ViewGroup ?: return
        val page = FrameLayout(this).apply {
            setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))
            elevation = 24f
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 28)
        }

        // Top Toolbar
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 38f
            gravity = Gravity.CENTER
            setPadding(4, 0, 18, 0)
            isClickable = true
            contentDescription = "Back"
        }
        val title = TextView(this).apply {
            text = if (existing == null) "Add Transaction" else "Edit Transaction"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val deleteButton = TextView(this).apply {
            text = if (existing != null) "DELETE" else ""
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(10, 12, 12, 12)
            isClickable = existing != null
            visibility = if (existing != null) View.VISIBLE else View.GONE
            contentDescription = "Delete transaction"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
        }
        val save = TextView(this).apply {
            text = "SAVE"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(12, 12, 4, 12)
            isClickable = true
            setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
        }
        toolbar.addView(back)
        toolbar.addView(title)
        toolbar.addView(deleteButton)
        toolbar.addView(save)
        content.addView(toolbar)

        var selectedType = existing?.type ?: "Expense"

        // Type Tabs: Income, Expense, Transfer
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4, 0, 16)
        }
        val incomeTab = entryTab("Income")
        val expenseTab = entryTab("Expenses")
        val transferTab = entryTab("Transfer")
        tabs.addView(incomeTab, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(expenseTab, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = 6; marginEnd = 6 })
        tabs.addView(transferTab, LinearLayout.LayoutParams(0, -2, 1f))

        // Mandatory Field 1: Date / Time / Recurring with icon
        val dateTimeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 10)
        }
        val dateTime = TextView(this).apply {
            text = "📅 " + formatDateTime(existing?.timestampMillis ?: System.currentTimeMillis())
            textSize = 15f
            setPadding(4, 10, 12, 10)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        dateTime.setOnClickListener { pickDateTime(dateTime) }

        val recurring = TextView(this).apply {
            text = if (existing?.recurring == true) "↻ Recurring: On" else "↻ Recurring: Off"
            textSize = 14f
            setPadding(10, 8, 10, 8)
            isClickable = true
        }
        recurring.setOnClickListener {
            recurring.text = if (recurring.text.toString().endsWith("Off")) "↻ Recurring: On" else "↻ Recurring: Off"
        }
        dateTimeRow.addView(dateTime)
        dateTimeRow.addView(recurring)

        // Mandatory Field 2 & 3: Count (default 1) and Amount (unit price)
        val count = field("Count", (existing?.count ?: 1L).toString(), InputType.TYPE_CLASS_NUMBER)
        val amount = field(
            "Amount",
            BigDecimal.valueOf(existing?.unitMinor ?: 0L, 2).toPlainString(),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        )
        val countAmountRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(count, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 8 })
            addView(amount, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = 8 })
        }

        // Mandatory Field 4: Total — read-only calculated field: Count × Amount
        val total = TextView(this).apply {
            textSize = 18f
            setPadding(4, 6, 4, 14)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_navy))
        }

        fun recalculate() {
            val c = count.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val unit = parseMinor(amount.text.toString())
            val calculated = try {
                Math.multiplyExact(c, unit)
            } catch (_: ArithmeticException) {
                Long.MAX_VALUE
            }
            total.text = if (calculated == Long.MAX_VALUE) "Total: —" else "Total: ${formatMinor(calculated)}"
        }
        count.addTextChangedListener(SimpleTextWatcher { recalculate() })
        amount.addTextChangedListener(SimpleTextWatcher { recalculate() })

        // Mandatory Field 5: Description with Smart Memory category learning
        val description = field("Description", existing?.description ?: "", InputType.TYPE_CLASS_TEXT)
        val smartMemory = SmartMemoryManager.getInstance(this)
        val suggestionChip = TextView(this).apply {
            textSize = 13f
            setPadding(4, 2, 4, 8)
            visibility = View.GONE
            setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
            isClickable = true
        }

        // Mandatory Field 7: Category — list view selection
        val categoryValues = categoryNames()
        val category = dropdownField("Category", categoryValues, existing?.category ?: categoryValues.firstOrNull().orEmpty())

        description.addTextChangedListener(SimpleTextWatcher {
            val text = description.text.toString().trim()
            if (text.length >= 2) {
                val suggested = smartMemory.suggestCategory(text)
                if (suggested != null && !suggested.equals(category.text.toString().trim(), ignoreCase = true)) {
                    suggestionChip.text = "💡 Smart Memory: Suggest \"$suggested\" (tap to apply)"
                    suggestionChip.visibility = View.VISIBLE
                    suggestionChip.setOnClickListener {
                        category.setText(suggested, false)
                        suggestionChip.visibility = View.GONE
                    }
                } else {
                    suggestionChip.visibility = View.GONE
                }
            } else {
                suggestionChip.visibility = View.GONE
            }
        })

        // Mandatory Field 6: Items — optional and hidden when empty
        val itemsSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val itemRows = existing?.items?.map { item ->
            ItemDraft().apply {
                name = item.name
                quantity = item.quantity
                unitMinor = item.unitMinor
            }
        }?.toMutableList() ?: mutableListOf()
        val itemsSummary = TextView(this).apply { textSize = 13f; setPadding(4, 4, 4, 4) }
        val addItemButton = TextView(this).apply {
            text = "+ Add item (Optional)"; textSize = 14f; setPadding(4, 8, 4, 8); isClickable = true
            setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
        }

        fun renderItems() {
            itemsSection.removeAllViews()
            itemsSummary.text = if (itemRows.isEmpty()) "" else "${itemRows.size} item(s)"
            itemRows.forEachIndexed { index, item ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 6, 0, 6)
                }
                row.addView(TextView(this).apply {
                    text = "${item.name.ifBlank { "Item" }} • ${item.quantity} × ${formatMinor(item.unitMinor)}"
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                row.addView(TextView(this).apply {
                    text = "Remove"
                    isClickable = true
                    setPadding(10, 8, 0, 8)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
                    setOnClickListener {
                        itemRows.removeAt(index)
                        renderItems()
                    }
                })
                itemsSection.addView(row)
            }
            itemsSection.visibility = if (itemRows.isEmpty()) View.GONE else View.VISIBLE
        }

        fun addItemEditor() {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 8, 0, 8) }
            val name = field("Product name", "", InputType.TYPE_CLASS_TEXT)
            val qty = field("Quantity", "1", InputType.TYPE_CLASS_NUMBER)
            val price = field("Unit price", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            box.addView(name)
            box.addView(qty)
            box.addView(price)
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
            val cancel = TextView(this).apply { text = "Cancel"; isClickable = true; setPadding(14, 10, 14, 10) }
            val add = TextView(this).apply {
                text = "Add Item"
                isClickable = true
                setPadding(14, 10, 4, 10)
                setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
            }
            actions.addView(cancel)
            actions.addView(add)
            box.addView(actions)
            cancel.setOnClickListener { content.removeView(box) }
            add.setOnClickListener {
                val q = qty.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                val u = parseMinor(price.text.toString())
                if (name.text.toString().trim().isEmpty() || u <= 0L) {
                    Snackbar.make(binding.root, "Enter a product name and valid price", Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                itemRows.add(ItemDraft().apply {
                    this.name = name.text.toString().trim()
                    quantity = q
                    unitMinor = u
                })
                content.removeView(box)
                renderItems()
            }
            content.addView(box, content.indexOfChild(itemsSection))
        }
        addItemButton.setOnClickListener { addItemEditor() }
        renderItems()

        // Mandatory Field 8: Wallet — list view selection
        val walletValues = walletNames()
        val wallet = dropdownField("Wallet", walletValues, existing?.wallet ?: walletValues.firstOrNull().orEmpty())
        val fromWallet = dropdownField("From Account / Wallet", walletValues, walletValues.firstOrNull().orEmpty())
        val toWallet = dropdownField("To Account / Wallet", walletValues, walletValues.getOrNull(1) ?: walletValues.firstOrNull().orEmpty())

        // Mandatory Field 9: Separator
        val separator = TextView(this).apply {
            text = "────────────────────────────────────"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
            setPadding(0, 10, 0, 8)
        }

        // Mandatory Field 10: Memo + camera/gallery photo attachment
        val memo = field("Memo (optional)", existing?.memo ?: "", InputType.TYPE_CLASS_TEXT)
        val photoButton = TextView(this).apply {
            text = "📷 Add receipt / product photo"
            textSize = 14f
            setPadding(0, 10, 0, 10)
            isClickable = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_navy))
        }
        photoButton.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, PHOTO_REQUEST)
            photoButton.text = "📷 Product photo selected"
        }

        fun selectType(type: String) {
            selectedType = type
            listOf(incomeTab, expenseTab, transferTab).forEach {
                it.isSelected = it.text.toString() == type || (type == "Expense" && it.text.toString() == "Expenses")
            }
            val transfer = type == "Transfer"
            countAmountRow.visibility = if (transfer) View.GONE else View.VISIBLE
            total.visibility = if (transfer) View.GONE else View.VISIBLE
            category.visibility = if (transfer) View.GONE else View.VISIBLE
            wallet.visibility = if (transfer) View.GONE else View.VISIBLE
            fromWallet.visibility = if (transfer) View.VISIBLE else View.GONE
            toWallet.visibility = if (transfer) View.VISIBLE else View.GONE
            recurring.visibility = if (transfer) View.GONE else View.VISIBLE
            addItemButton.visibility = if (transfer) View.GONE else View.VISIBLE
            itemsSection.visibility = if (transfer || itemRows.isEmpty()) View.GONE else View.VISIBLE
            itemsSummary.visibility = if (transfer) View.GONE else View.VISIBLE
            photoButton.visibility = if (transfer) View.GONE else View.VISIBLE
        }

        incomeTab.setOnClickListener { selectType("Income") }
        expenseTab.setOnClickListener { selectType("Expense") }
        transferTab.setOnClickListener { selectType("Transfer") }

        // Assemble in the exact mandatory order
        content.addView(tabs)
        content.addView(dateTimeRow)           // 1. Date / Time / Recurring
        content.addView(countAmountRow)         // 2 & 3. Count, Amount
        content.addView(total)                  // 4. Total
        content.addView(description)            // 5. Description
        content.addView(suggestionChip)         // Smart Memory hint
        content.addView(addItemButton)          // 6. Items section toggle
        content.addView(itemsSection)
        content.addView(itemsSummary)
        content.addView(category)               // 7. Category
        content.addView(wallet)                 // 8. Wallet
        content.addView(fromWallet)
        content.addView(toWallet)
        content.addView(separator)              // 9. Separator
        content.addView(memo)                   // 10. Memo
        content.addView(photoButton)            // Photo attachment

        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))

        fun closePage() { root.removeView(page) }
        back.setOnClickListener { closePage() }

        deleteButton.setOnClickListener {
            if (editIndex >= 0 && editIndex < recentTransactions.size) {
                recentTransactions.removeAt(editIndex)
                recalculateFinancialState()
                persistState()
                renderDashboard()
                renderTransactions()
                renderAccounts()
                closePage()
                showScreen(binding.transactionsScreen)
                Snackbar.make(binding.root, "Transaction deleted", Snackbar.LENGTH_SHORT).show()
            }
        }

        save.setOnClickListener {
            val desc = description.text.toString().trim()
            if (desc.isEmpty()) {
                Snackbar.make(binding.root, "Enter a description", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val timestamp = parseReportDate(dateTime.text.toString().replace("📅 ", ""))
            val transaction: Transaction
            if (selectedType == "Transfer") {
                val transferAmount = parseMinor(amount.text.toString())
                val from = fromWallet.text.toString().trim().ifEmpty { "Cash" }
                val to = toWallet.text.toString().trim().ifEmpty { "Bank" }
                if (transferAmount <= 0L || from == to) {
                    Snackbar.make(binding.root, "Enter a valid transfer and use different accounts", Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                transaction = Transaction("Transfer", 1L, transferAmount, transferAmount, desc, "Transfer", "$from → $to", memo.text.toString().trim(), emptyList(), false, timestamp)
            } else {
                val c = count.text.toString().toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                val unit = parseMinor(amount.text.toString())
                val calculated = try {
                    Math.multiplyExact(c, unit)
                } catch (_: ArithmeticException) {
                    Long.MAX_VALUE
                }
                if (unit <= 0L || calculated == Long.MAX_VALUE) {
                    Snackbar.make(binding.root, "Enter a valid amount", Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val chosenCategory = category.text.toString().trim().ifEmpty { "Uncategorized" }
                transaction = Transaction(
                    type = if (selectedType == "Income") "Income" else "Expense",
                    count = c,
                    unitMinor = unit,
                    totalMinor = calculated,
                    description = desc,
                    category = chosenCategory,
                    wallet = wallet.text.toString().trim().ifEmpty { "Cash" },
                    memo = memo.text.toString().trim(),
                    items = itemRows.map { it.toTransactionItem() },
                    recurring = recurring.text.toString().endsWith("On"),
                    timestampMillis = timestamp
                )
                // Learn Description -> Category mapping in Smart Memory locally!
                smartMemory.learn(desc, chosenCategory)
            }

            if (editIndex >= 0 && editIndex < recentTransactions.size) {
                recentTransactions[editIndex] = transaction
            } else {
                recentTransactions.add(0, transaction)
            }

            recalculateFinancialState()
            persistState()
            renderDashboard()
            renderTransactions()
            renderAccounts()
            closePage()
            showScreen(binding.transactionsScreen)
            Snackbar.make(binding.root, "Transaction saved", Snackbar.LENGTH_SHORT).show()
        }

        selectType(selectedType)
        recalculate()
    }

    private fun showDebtTracker() {
        val root = binding.root as? ViewGroup ?: return
        val page = FrameLayout(this).apply {
            setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))
            elevation = 24f
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 28)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 38f
            gravity = Gravity.CENTER
            setPadding(4, 0, 18, 0)
            isClickable = true
            contentDescription = "Back"
        }
        val title = TextView(this).apply {
            text = "Debt Tracking"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val addBtn = TextView(this).apply {
            text = "+ ADD"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(12, 12, 4, 12)
            isClickable = true
            setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
        }
        toolbar.addView(back)
        toolbar.addView(title)
        toolbar.addView(addBtn)
        content.addView(toolbar)

        val debtManager = DebtManager.getInstance(this)
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            setBackgroundResource(R.drawable.surface_card)
        }
        val lentText = TextView(this).apply { textSize = 15f }
        val borrowedText = TextView(this).apply { textSize = 15f; setPadding(0, 4, 0, 4) }
        val netText = TextView(this).apply {
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_navy))
        }
        summaryCard.addView(lentText)
        summaryCard.addView(borrowedText)
        summaryCard.addView(netText)
        content.addView(summaryCard)

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }
        content.addView(listContainer)

        fun refresh() {
            val totalLent = debtManager.getTotalLentMinor()
            val totalBorrowed = debtManager.getTotalBorrowedMinor()
            val net = totalLent - totalBorrowed
            lentText.text = "Owed to you (Lent): ${formatMinor(totalLent)}"
            borrowedText.text = "You owe (Borrowed): ${formatMinor(totalBorrowed)}"
            netText.text = "Net Balance: ${formatMinor(net)}"

            listContainer.removeAllViews()
            val debts = debtManager.getAllDebts()
            if (debts.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "No active debts recorded. Tap + ADD to record a debt or loan."
                    setPadding(12, 24, 12, 24)
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                })
            } else {
                debts.forEach { debt ->
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(16, 12, 16, 12)
                        setBackgroundResource(R.drawable.surface_card)
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 }
                    }
                    val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    topRow.addView(TextView(this).apply {
                        text = "${debt.personName} (${debt.type})"
                        textSize = 16f
                        setTypeface(typeface, Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    topRow.addView(TextView(this).apply {
                        text = if (debt.isSettled) "SETTLED" else formatMinor(debt.remainingMinor)
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (debt.isSettled) ContextCompat.getColor(this@MainActivity, R.color.rss_income) else ContextCompat.getColor(this@MainActivity, R.color.rss_navy))
                    })
                    card.addView(topRow)

                    val sub = "Initial: ${formatMinor(debt.initialMinor)}" + if (debt.dueDate.isNotBlank()) " • Due: ${debt.dueDate}" else ""
                    card.addView(TextView(this).apply { text = sub; textSize = 13f; setPadding(0, 4, 0, 4) })
                    if (debt.notes.isNotBlank()) {
                        card.addView(TextView(this).apply { text = "Note: ${debt.notes}"; textSize = 12f })
                    }

                    val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
                    if (!debt.isSettled) {
                        val repayBtn = TextView(this).apply {
                            text = "Record Repayment"
                            textSize = 13f
                            setPadding(12, 8, 12, 8)
                            isClickable = true
                            setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
                            setOnClickListener {
                                val repayInput = field("Repayment amount", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                                MaterialAlertDialogBuilder(this@MainActivity)
                                    .setTitle("Record Repayment")
                                    .setMessage("Enter the amount paid towards debt with ${debt.personName}:")
                                    .setView(repayInput)
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Record") { _, _ ->
                                        val amount = parseMinor(repayInput.text.toString())
                                        if (amount > 0L) {
                                            debtManager.recordRepayment(debt.id, amount)
                                            refresh()
                                        }
                                    }.show()
                            }
                        }
                        actions.addView(repayBtn)
                    }
                    val deleteDebtBtn = TextView(this).apply {
                        text = "Delete"
                        textSize = 13f
                        setPadding(12, 8, 4, 8)
                        isClickable = true
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
                        setOnClickListener {
                            MaterialAlertDialogBuilder(this@MainActivity)
                                .setTitle("Delete Debt")
                                .setMessage("Delete debt record for ${debt.personName}?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ ->
                                    debtManager.deleteDebt(debt.id)
                                    refresh()
                                }.show()
                        }
                    }
                    actions.addView(deleteDebtBtn)
                    card.addView(actions)
                    listContainer.addView(card)
                }
            }
        }

        addBtn.setOnClickListener {
            val addBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
            val person = field("Person / Entity Name", "", InputType.TYPE_CLASS_TEXT)
            val typeSpinner = dropdownField("Type", listOf("Lent (Owed to me)", "Borrowed (I owe)"), "Lent (Owed to me)")
            val initial = field("Total Amount", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val due = field("Due Date (optional)", "", InputType.TYPE_CLASS_TEXT)
            val notes = field("Notes (optional)", "", InputType.TYPE_CLASS_TEXT)
            addBox.addView(person)
            addBox.addView(typeSpinner)
            addBox.addView(initial)
            addBox.addView(due)
            addBox.addView(notes)

            MaterialAlertDialogBuilder(this)
                .setTitle("Add New Debt / Loan")
                .setView(addBox)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ ->
                    val pName = person.text.toString().trim()
                    val amt = parseMinor(initial.text.toString())
                    val dType = if (typeSpinner.text.toString().contains("Borrowed")) "Borrowed" else "Lent"
                    if (pName.isNotEmpty() && amt > 0L) {
                        debtManager.addDebt(Debt(
                            personName = pName,
                            type = dType,
                            initialMinor = amt,
                            remainingMinor = amt,
                            dueDate = due.text.toString().trim(),
                            notes = notes.text.toString().trim()
                        ))
                        refresh()
                    }
                }.show()
        }

        refresh()
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        back.setOnClickListener { root.removeView(page) }
    }

    private fun showRecurringManager() {
        val root = binding.root as? ViewGroup ?: return
        val page = FrameLayout(this).apply {
            setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))
            elevation = 24f
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 28)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 38f
            gravity = Gravity.CENTER
            setPadding(4, 0, 18, 0)
            isClickable = true
            contentDescription = "Back"
        }
        val title = TextView(this).apply {
            text = "Recurring Transactions"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val addBtn = TextView(this).apply {
            text = "+ ADD"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(12, 12, 4, 12)
            isClickable = true
            setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
        }
        toolbar.addView(back)
        toolbar.addView(title)
        toolbar.addView(addBtn)
        content.addView(toolbar)

        val recManager = RecurringTransactionManager.getInstance(this)
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 12, 0, 0)
        }
        content.addView(listContainer)

        fun refresh() {
            listContainer.removeAllViews()
            val schedules = recManager.getAll()
            if (schedules.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "No recurring schedules set up yet. Tap + ADD to create a recurring income or expense."
                    setPadding(12, 24, 12, 24)
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                })
            } else {
                schedules.forEach { s ->
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(16, 12, 16, 12)
                        setBackgroundResource(R.drawable.surface_card)
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 }
                    }
                    val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    row1.addView(TextView(this).apply {
                        text = s.description
                        textSize = 16f
                        setTypeface(typeface, Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    row1.addView(TextView(this).apply {
                        text = formatMinor(s.totalMinor)
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (s.type == "Income") ContextCompat.getColor(this@MainActivity, R.color.rss_income) else ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
                    })
                    card.addView(row1)

                    val sub = "${s.type} • ${s.frequency} • ${s.category} • ${s.wallet}"
                    card.addView(TextView(this).apply { text = sub; textSize = 13f; setPadding(0, 4, 0, 2) })
                    card.addView(TextView(this).apply {
                        text = "Next: " + formatDateTime(s.nextDueDateMillis) + if (s.isActive) " (Active)" else " (Paused)"
                        textSize = 12f
                        setTextColor(if (s.isActive) ContextCompat.getColor(this@MainActivity, R.color.rss_income) else ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                    })

                    val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
                    val processBtn = TextView(this).apply {
                        text = "Execute Now"
                        textSize = 13f
                        setPadding(12, 8, 12, 8)
                        isClickable = true
                        setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
                        setOnClickListener {
                            // Add transaction
                            recentTransactions.add(0, Transaction(
                                type = s.type,
                                count = s.count,
                                unitMinor = s.unitMinor,
                                totalMinor = s.totalMinor,
                                description = s.description + " (Recurring)",
                                category = s.category,
                                wallet = s.wallet,
                                memo = "Auto-generated from schedule",
                                items = emptyList(),
                                recurring = true,
                                timestampMillis = System.currentTimeMillis()
                            ))
                            s.nextDueDateMillis = recManager.calculateNextDate(s.nextDueDateMillis, s.frequency)
                            recManager.update(s)
                            recalculateFinancialState()
                            persistState()
                            renderDashboard()
                            renderTransactions()
                            renderAccounts()
                            refresh()
                            Snackbar.make(binding.root, "Recurring transaction created!", Snackbar.LENGTH_SHORT).show()
                        }
                    }
                    val toggleBtn = TextView(this).apply {
                        text = if (s.isActive) "Pause" else "Resume"
                        textSize = 13f
                        setPadding(12, 8, 12, 8)
                        isClickable = true
                        setOnClickListener {
                            recManager.toggleActive(s.id)
                            refresh()
                        }
                    }
                    val deleteBtn = TextView(this).apply {
                        text = "Delete"
                        textSize = 13f
                        setPadding(12, 8, 4, 8)
                        isClickable = true
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
                        setOnClickListener {
                            recManager.delete(s.id)
                            refresh()
                        }
                    }
                    actions.addView(processBtn)
                    actions.addView(toggleBtn)
                    actions.addView(deleteBtn)
                    card.addView(actions)
                    listContainer.addView(card)
                }
            }
        }

        addBtn.setOnClickListener {
            val addBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
            val descInput = field("Description", "", InputType.TYPE_CLASS_TEXT)
            val typeSpinner = dropdownField("Type", listOf("Expense", "Income"), "Expense")
            val amountInput = field("Amount", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val freqSpinner = dropdownField("Frequency", listOf("Monthly", "Weekly", "Daily"), "Monthly")
            val catSpinner = dropdownField("Category", categoryNames(), categoryNames().firstOrNull().orEmpty())
            val walletSpinner = dropdownField("Wallet", walletNames(), walletNames().firstOrNull().orEmpty())
            addBox.addView(descInput)
            addBox.addView(typeSpinner)
            addBox.addView(amountInput)
            addBox.addView(freqSpinner)
            addBox.addView(catSpinner)
            addBox.addView(walletSpinner)

            MaterialAlertDialogBuilder(this)
                .setTitle("New Recurring Schedule")
                .setView(addBox)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ ->
                    val desc = descInput.text.toString().trim()
                    val amt = parseMinor(amountInput.text.toString())
                    val freq = freqSpinner.text.toString().trim()
                    if (desc.isNotEmpty() && amt > 0L) {
                        val nextDate = recManager.calculateNextDate(System.currentTimeMillis(), freq)
                        recManager.add(RecurringSchedule(
                            description = desc,
                            type = typeSpinner.text.toString().trim(),
                            count = 1L,
                            unitMinor = amt,
                            totalMinor = amt,
                            category = catSpinner.text.toString().trim().ifEmpty { "General" },
                            wallet = walletSpinner.text.toString().trim().ifEmpty { "Cash" },
                            frequency = freq,
                            nextDueDateMillis = nextDate,
                            isActive = true
                        ))
                        refresh()
                    }
                }.show()
        }

        refresh()
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        back.setOnClickListener { root.removeView(page) }
    }

    private fun showSmartMemoryDialog() {
        val root = binding.root as? ViewGroup ?: return
        val page = FrameLayout(this).apply {
            setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))
            elevation = 24f
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 28)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 38f
            gravity = Gravity.CENTER
            setPadding(4, 0, 18, 0)
            isClickable = true
            contentDescription = "Back"
        }
        val title = TextView(this).apply {
            text = "Smart Memory"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val clearBtn = TextView(this).apply {
            text = "CLEAR ALL"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(12, 12, 4, 12)
            isClickable = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
        }
        toolbar.addView(back)
        toolbar.addView(title)
        toolbar.addView(clearBtn)
        content.addView(toolbar)

        val sm = SmartMemoryManager.getInstance(this)
        val infoText = TextView(this).apply {
            text = "Smart Memory learns Description → Category associations strictly on your device. When entering transactions, it suggests matching categories automatically with zero cloud dependency."
            textSize = 14f
            setPadding(4, 6, 4, 16)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
        }
        content.addView(infoText)

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listContainer)

        fun refresh() {
            listContainer.removeAllViews()
            val mappings = sm.getAll()
            if (mappings.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "No learned associations yet. Enter transactions and Smart Memory will start learning automatically!"
                    setPadding(12, 24, 12, 24)
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                })
            } else {
                mappings.forEach { entry ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(16, 12, 16, 12)
                        setBackgroundResource(R.drawable.surface_card)
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }
                    }
                    val details = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    details.addView(TextView(this).apply {
                        text = "\"${entry.sampleDescription}\" → ${entry.category}"
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    details.addView(TextView(this).apply {
                        text = "Used ${entry.usageCount} time(s) • Normalized: ${entry.normalizedKey}"
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted))
                    })
                    row.addView(details)

                    val del = TextView(this).apply {
                        text = "Remove"
                        textSize = 13f
                        isClickable = true
                        setPadding(10, 8, 4, 8)
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
                        setOnClickListener {
                            sm.remove(entry.normalizedKey)
                            refresh()
                        }
                    }
                    row.addView(del)
                    listContainer.addView(row)
                }
            }
        }

        clearBtn.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Reset Smart Memory")
                .setMessage("Delete all learned category associations? You can re-learn them as you use the app.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset") { _, _ ->
                    sm.clear()
                    refresh()
                    Snackbar.make(binding.root, "Smart Memory reset.", Snackbar.LENGTH_SHORT).show()
                }.show()
        }

        refresh()
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        back.setOnClickListener { root.removeView(page) }
    }

    private fun showBackupRestoreDialog() {
        val options = arrayOf(
            "Export Full Backup (JSON with Checksum)",
            "Restore Full Backup (from JSON)",
            "Export Transactions to CSV"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Backup & Export")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> exportBackupJson()
                    1 -> showRestoreDialog()
                    2 -> exportCsv()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun exportBackupJson() {
        val json = BackupRestoreManager.createBackupJson(this)
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val preview = TextView(this).apply {
            text = "Backup generated with integrity checksum. You can copy it or share it securely."
            textSize = 14f
            setPadding(0, 0, 0, 10)
        }
        val content = EditText(this).apply {
            setText(json)
            textSize = 12f
            isFocusable = false
            isClickable = true
            maxLines = 8
        }
        container.addView(preview)
        container.addView(content)

        MaterialAlertDialogBuilder(this)
            .setTitle("JSON Backup")
            .setView(container)
            .setNeutralButton("Share") { _, _ ->
                val sendIntent = Intent().apply {
                    action = Intent.ACTION_SEND
                    putExtra(Intent.EXTRA_TEXT, json)
                    type = "text/plain"
                }
                startActivity(Intent.createChooser(sendIntent, "Share RSS Money Manager Backup"))
            }
            .setPositiveButton("Copy to Clipboard") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("RSS Money Manager Backup", json))
                Snackbar.make(binding.root, "Backup JSON copied to clipboard!", Snackbar.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showRestoreDialog() {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val edit = EditText(this).apply {
            hint = "Paste RSS Money Manager backup JSON here"
            textSize = 13f
            minLines = 4
        }
        container.addView(edit)

        MaterialAlertDialogBuilder(this)
            .setTitle("Restore Backup")
            .setMessage("Paste your verified backup JSON below. Existing data will be replaced safely.")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Verify & Restore") { _, _ ->
                val raw = edit.text.toString().trim()
                if (raw.isEmpty()) {
                    Snackbar.make(binding.root, "Please paste valid backup JSON.", Snackbar.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val validation = BackupRestoreManager.validateBackupJson(raw)
                if (!validation.isValid || validation.parsedJson == null) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Backup Error")
                        .setMessage(validation.message)
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Confirm Restore")
                        .setMessage("Found ${validation.transactionCount} transactions and ${validation.walletCount} wallets. Restore now?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Confirm Restore") { _, _ ->
                            BackupRestoreManager.restoreBackup(this, validation.parsedJson)
                            loadPersistedState()
                            renderDashboard()
                            renderTransactions()
                            renderAccounts()
                            Snackbar.make(binding.root, "Backup restored successfully!", Snackbar.LENGTH_SHORT).show()
                        }.show()
                }
            }.show()
    }

    private fun exportCsv() {
        val csv = BackupRestoreManager.exportTransactionsToCsv(this)
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val content = EditText(this).apply {
            setText(csv)
            textSize = 12f
            isFocusable = false
            maxLines = 10
        }
        container.addView(content)

        MaterialAlertDialogBuilder(this)
            .setTitle("CSV Export")
            .setMessage("All transactions exported in CSV format (compatible with Excel, Google Sheets).")
            .setView(container)
            .setNeutralButton("Share") { _, _ ->
                val sendIntent = Intent().apply {
                    action = Intent.ACTION_SEND
                    putExtra(Intent.EXTRA_TEXT, csv)
                    type = "text/plain"
                }
                startActivity(Intent.createChooser(sendIntent, "Share CSV Transactions"))
            }
            .setPositiveButton("Copy to Clipboard") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("RSS Money Manager CSV", csv))
                Snackbar.make(binding.root, "CSV copied to clipboard!", Snackbar.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showSecurityDialog() {
        val sec = SecurityManager.getInstance(this)
        val isEnabled = sec.isPinEnabled()

        if (!isEnabled) {
            val input = EditText(this).apply {
                hint = "Enter 4-digit PIN"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                textSize = 20f
                gravity = Gravity.CENTER
            }
            MaterialAlertDialogBuilder(this)
                .setTitle("Set PIN Lock")
                .setMessage("Create a 4-digit numeric PIN to protect your financial records on this device.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Enable PIN") { _, _ ->
                    val pin = input.text.toString().trim()
                    if (pin.length == 4 && pin.all { it.isDigit() }) {
                        sec.setPin(pin)
                        isSessionUnlocked = true
                        Snackbar.make(binding.root, "PIN protection enabled!", Snackbar.LENGTH_SHORT).show()
                    } else {
                        Snackbar.make(binding.root, "PIN must be exactly 4 digits.", Snackbar.LENGTH_SHORT).show()
                    }
                }.show()
        } else {
            val options = arrayOf("Change PIN", "Disable PIN Lock")
            MaterialAlertDialogBuilder(this)
                .setTitle("Security & PIN Lock")
                .setItems(options) { _, which ->
                    if (which == 0) {
                        promptPinChange()
                    } else {
                        promptPinDisable()
                    }
                }
                .setNegativeButton("Close", null)
                .show()
        }
    }

    private fun promptPinChange() {
        val sec = SecurityManager.getInstance(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val oldPin = EditText(this).apply {
            hint = "Current PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 18f
        }
        val newPin = EditText(this).apply {
            hint = "New 4-digit PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 18f
        }
        box.addView(oldPin)
        box.addView(newPin)

        MaterialAlertDialogBuilder(this)
            .setTitle("Change PIN")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Change") { _, _ ->
                if (sec.verifyPin(oldPin.text.toString())) {
                    val np = newPin.text.toString().trim()
                    if (np.length == 4 && np.all { it.isDigit() }) {
                        sec.setPin(np)
                        Snackbar.make(binding.root, "PIN updated successfully!", Snackbar.LENGTH_SHORT).show()
                    } else {
                        Snackbar.make(binding.root, "New PIN must be 4 digits.", Snackbar.LENGTH_SHORT).show()
                    }
                } else {
                    Snackbar.make(binding.root, "Current PIN was incorrect.", Snackbar.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun promptPinDisable() {
        val sec = SecurityManager.getInstance(this)
        val input = EditText(this).apply {
            hint = "Enter current PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 18f
            gravity = Gravity.CENTER
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Disable PIN Lock")
            .setMessage("Confirm your PIN to turn off app lock:")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Disable") { _, _ ->
                if (sec.verifyPin(input.text.toString())) {
                    sec.disablePin()
                    Snackbar.make(binding.root, "PIN protection disabled.", Snackbar.LENGTH_SHORT).show()
                } else {
                    Snackbar.make(binding.root, "Incorrect PIN.", Snackbar.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun resolveThemeColor(attr: Int): Int {
        val tv = android.util.TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
    }

    private fun categoryNames(): List<String> = categories.ifEmpty { defaultCategories }

    private fun showCategoryManager() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 4, 24, 0)
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = field("New category name", "", InputType.TYPE_CLASS_TEXT)
        container.addView(name)
        container.addView(list)

        fun refresh() {
            list.removeAllViews()
            categories.forEach { categoryName ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 6, 0, 6)
                }
                row.addView(TextView(this).apply {
                    text = categoryName
                    textSize = 16f
                    setPadding(0, 8, 0, 8)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this).apply {
                    text = "Edit"
                    textSize = 14f
                    isClickable = true
                    setPadding(12, 8, 12, 8)
                    setOnClickListener {
                        val edit = field("Category name", categoryName, InputType.TYPE_CLASS_TEXT)
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Edit Category")
                            .setView(edit)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Save") { _, _ ->
                                val newName = edit.text.toString().trim()
                                if (newName.isNotEmpty() && !categories.any { it.equals(newName, true) && it != categoryName }) {
                                    val index = categories.indexOf(categoryName)
                                    if (index >= 0) categories[index] = newName
                                    recentTransactions.forEach { if (it.category.equals(categoryName, true)) it.category = newName }
                                    persistState()
                                    refresh()
                                    renderDashboard()
                                    renderTransactions()
                                }
                            }.show()
                    }
                })
                row.addView(TextView(this).apply {
                    text = "Delete"
                    textSize = 14f
                    isClickable = true
                    setPadding(12, 8, 4, 8)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_expense))
                    setOnClickListener {
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Delete Category")
                            .setMessage("Delete $categoryName? Existing transactions will keep their category.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                categories.remove(categoryName)
                                if (categories.isEmpty()) categories.add("Other")
                                persistState()
                                refresh()
                            }.show()
                    }
                })
                list.addView(row)
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Categories")
            .setMessage("Create and manage categories used by transactions.")
            .setView(container)
            .setNegativeButton("Close", null)
            .setPositiveButton("Add", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    refresh()
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val newName = name.text.toString().trim()
                        if (newName.isEmpty()) {
                            Snackbar.make(binding.root, "Enter a category name", Snackbar.LENGTH_SHORT).show()
                        } else if (categories.any { it.equals(newName, true) }) {
                            Snackbar.make(binding.root, "Category already exists", Snackbar.LENGTH_SHORT).show()
                        } else {
                            categories.add(newName)
                            name.setText("")
                            persistState()
                            refresh()
                        }
                    }
                }
                dialog.show()
            }
    }

    private fun walletNames(): List<String> = wallets.map { it.name }.ifEmpty { listOf("Cash") }

    private fun showWalletDialog(existing: Wallet?) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
        }
        val name = field("Wallet name", existing?.name ?: "", InputType.TYPE_CLASS_TEXT)
        val type = dropdownField(
            "Account type",
            listOf("Cash", "Bank", "Card", "Savings", "Credit", "Investment", "Other"),
            existing?.type ?: "Cash"
        )
        val opening = field(
            "Opening balance",
            existing?.openingMinor?.let { BigDecimal.valueOf(it, 2).toPlainString() } ?: "0.00",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        )
        container.addView(name)
        container.addView(type)
        container.addView(opening)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "Add Wallet" else "Edit Wallet")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (existing == null) "Add" else "Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newName = name.text.toString().trim()
                val newType = type.text.toString().trim().ifEmpty { "Other" }
                val newOpening = parseMinor(opening.text.toString())
                if (newName.isEmpty()) {
                    Snackbar.make(binding.root, "Enter a wallet name", Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (wallets.any { it.name.equals(newName, true) && it !== existing }) {
                    Snackbar.make(binding.root, "A wallet with this name already exists", Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (existing == null) {
                    wallets.add(Wallet(newName, newType, newOpening))
                } else {
                    val oldName = existing.name
                    existing.name = newName
                    existing.type = newType
                    existing.openingMinor = newOpening
                    recentTransactions.forEach { transaction ->
                        if (transaction.type == "Transfer") {
                            transaction.wallet = transaction.wallet.replace("$oldName → ", "$newName → ")
                                .replace(" → $oldName", " → $newName")
                        } else if (transaction.wallet.equals(oldName, true)) {
                            transaction.wallet = newName
                        }
                    }
                }
                recalculateFinancialState()
                persistState()
                renderDashboard()
                renderTransactions()
                renderAccounts()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun confirmDeleteWallet(wallet: Wallet) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete Wallet")
            .setMessage("Delete ${wallet.name}? Existing transaction history will be kept.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                val name = wallet.name
                wallets.remove(wallet)
                recentTransactions.forEach { transaction ->
                    if (transaction.type == "Transfer") {
                        transaction.wallet = transaction.wallet.replace(name, "Deleted wallet")
                    } else if (transaction.wallet.equals(name, true)) {
                        transaction.wallet = "Deleted wallet"
                    }
                }
                if (wallets.isEmpty()) wallets.add(Wallet("Cash", "Cash", 0L))
                recalculateFinancialState()
                persistState()
                renderDashboard()
                renderTransactions()
                renderAccounts()
            }
            .show()
    }

    private fun renderAccounts() {
        binding.accountsContainer.removeAllViews()
        if (wallets.isEmpty()) wallets.addAll(defaultWallets.map { it.copy() })
        wallets.forEach { wallet ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(18, 16, 18, 16)
                setBackgroundResource(R.drawable.surface_card)
                isClickable = true
                setOnClickListener { showWalletDialog(wallet) }
                setOnLongClickListener { confirmDeleteWallet(wallet); true }
            }
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply {
                text = wallet.name
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
            })
            info.addView(TextView(this).apply {
                text = wallet.type
                textSize = 12f
            })
            header.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(TextView(this).apply {
                text = formatMinor(walletBalance(wallet))
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
            })
            card.addView(header)
            card.addView(TextView(this).apply {
                text = "Tap to edit • Long press to delete"
                textSize = 11f
                setPadding(0, 8, 0, 0)
            })
            binding.accountsContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 })
        }
    }

    private fun walletBalance(wallet: Wallet): Long {
        var balance = wallet.openingMinor
        recentTransactions.forEach { transaction ->
            when (transaction.type) {
                "Income" -> if (transaction.wallet.equals(wallet.name, true)) balance += transaction.totalMinor
                "Expense" -> if (transaction.wallet.equals(wallet.name, true)) balance -= transaction.totalMinor
                "Transfer" -> {
                    val parts = transaction.wallet.split(" → ")
                    if (parts.size == 2) {
                        if (parts[0].equals(wallet.name, true)) balance -= transaction.totalMinor
                        if (parts[1].equals(wallet.name, true)) balance += transaction.totalMinor
                    }
                }
            }
        }
        return balance
    }

    private fun recalculateFinancialState() {
        balanceMinor = wallets.sumOf { wallet -> walletBalance(wallet) }
        incomeMinor = recentTransactions.filter { it.type == "Income" }.sumOf { it.totalMinor }
        expenseMinor = recentTransactions.filter { it.type == "Expense" }.sumOf { it.totalMinor }
    }

    private fun entryTab(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(8, 14, 8, 14)
        isClickable = true
        isFocusable = true
        alpha = if (label == "Expenses") 1f else .72f
    }

    private fun pickDateTime(target: TextView) {
        val calendar = Calendar.getInstance()
        DatePickerDialog(this, { _, year, month, day ->
            calendar.set(year, month, day)
            TimePickerDialog(this, { _, hour, minute ->
                calendar.set(Calendar.HOUR_OF_DAY, hour)
                calendar.set(Calendar.MINUTE, minute)
                target.text = "📅 " + formatDateTime(calendar.timeInMillis)
            }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true).show()
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun persistState() {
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
        prefs.edit()
            .putString("budgets", JSONArray().apply {
                budgets.forEach { b -> put(JSONObject().apply { put("name", b.name); put("category", b.category); put("limitMinor", b.limitMinor) }) }
            }.toString())
            .putString("savingsGoals", JSONArray().apply {
                savingsGoals.forEach { g -> put(JSONObject().apply { put("name", g.name); put("targetMinor", g.targetMinor); put("currentMinor", g.currentMinor); put("targetDate", g.targetDate) }) }
            }.toString())
            .putLong("balanceMinor", balanceMinor)
            .putLong("incomeMinor", incomeMinor)
            .putLong("expenseMinor", expenseMinor)
            .putString("transactions", transactionsJson.toString())
            .putString("categories", JSONArray(categories).toString())
            .putString("wallets", JSONArray().apply {
                wallets.forEach { wallet ->
                    put(JSONObject().apply {
                        put("name", wallet.name)
                        put("type", wallet.type)
                        put("openingMinor", wallet.openingMinor)
                    })
                }
            }.toString())
            .apply()
    }

    private fun loadPersistedState() {
        budgets.clear()
        prefs.getString("budgets", null)?.let { raw ->
            try {
                val a = JSONArray(raw)
                for (i in 0 until a.length()) {
                    a.getJSONObject(i).let { budgets.add(Budget(it.optString("name"), it.optString("category"), it.optLong("limitMinor"))) }
                }
            } catch (_: Exception) {}
        }
        savingsGoals.clear()
        prefs.getString("savingsGoals", null)?.let { raw ->
            try {
                val a = JSONArray(raw)
                for (i in 0 until a.length()) {
                    a.getJSONObject(i).let { savingsGoals.add(SavingsGoal(it.optString("name"), it.optLong("targetMinor"), it.optLong("currentMinor"), it.optString("targetDate"))) }
                }
            } catch (_: Exception) {}
        }
        balanceMinor = prefs.getLong("balanceMinor", 0L)
        incomeMinor = prefs.getLong("incomeMinor", 0L)
        expenseMinor = prefs.getLong("expenseMinor", 0L)
        categories.clear()
        val categoriesRaw = prefs.getString("categories", null)
        if (!categoriesRaw.isNullOrBlank()) {
            try {
                val savedCategories = JSONArray(categoriesRaw)
                for (i in 0 until savedCategories.length()) categories.add(savedCategories.optString(i))
            } catch (_: Exception) {
                categories.clear()
            }
        }
        if (categories.isEmpty()) categories.addAll(defaultCategories)
        wallets.clear()
        val walletsRaw = prefs.getString("wallets", null)
        if (!walletsRaw.isNullOrBlank()) {
            try {
                val savedWallets = JSONArray(walletsRaw)
                for (i in 0 until savedWallets.length()) {
                    val obj = savedWallets.getJSONObject(i)
                    wallets.add(Wallet(
                        obj.optString("name"),
                        obj.optString("type", "Other"),
                        obj.optLong("openingMinor", 0L)
                    ))
                }
            } catch (_: Exception) {
                wallets.clear()
            }
        }
        if (wallets.isEmpty()) wallets.addAll(defaultWallets.map { it.copy() })
        recentTransactions.clear()
        val raw = prefs.getString("transactions", null) ?: return
        try {
            val transactions = JSONArray(raw)
            for (i in 0 until transactions.length()) {
                val obj = transactions.getJSONObject(i)
                val itemsJson = obj.optJSONArray("items") ?: JSONArray()
                val items = buildList {
                    for (j in 0 until itemsJson.length()) {
                        val item = itemsJson.getJSONObject(j)
                        add(TransactionItem(
                            item.optString("name"),
                            item.optLong("quantity", 1L),
                            item.optLong("unitMinor", 0L),
                            item.optLong("totalMinor", 0L)
                        ))
                    }
                }
                recentTransactions.add(Transaction(
                    obj.optString("type"),
                    obj.optLong("count", 1L),
                    obj.optLong("unitMinor", 0L),
                    obj.optLong("totalMinor", 0L),
                    obj.optString("description"),
                    obj.optString("category"),
                    obj.optString("wallet"),
                    obj.optString("memo"),
                    items,
                    obj.optBoolean("recurring", false),
                    obj.optLong("timestampMillis", System.currentTimeMillis())
                ))
            }
        } catch (_: Exception) {
            recentTransactions.clear()
        }
        recalculateFinancialState()
    }

    private fun showBudgetManager() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 4, 24, 0) }
        val name = field("Budget name", "", InputType.TYPE_CLASS_TEXT)
        val category = dropdownField("Category", listOf("Overall") + categoryNames(), "Overall")
        val limit = field("Limit", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(name)
        box.addView(category)
        box.addView(limit)
        box.addView(list)
        fun spentFor(cat: String): Long = recentTransactions.filter { it.type == "Expense" && (cat == "Overall" || it.category.equals(cat, true)) }.sumOf { it.totalMinor }
        lateinit var refresh: () -> Unit
        fun renderBudget(budget: Budget, index: Int) {
            val spent = spentFor(budget.category)
            val remaining = budget.limitMinor - spent
            val percent = if (budget.limitMinor > 0L) ((spent.toDouble() / budget.limitMinor.toDouble()) * 100.0).coerceIn(0.0, 100.0).toInt() else 0
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 12, 0, 12) }
            row.addView(TextView(this).apply { text = "${budget.name} • ${budget.category}"; textSize = 16f })
            row.addView(TextView(this).apply { text = "Spent ${formatMinor(spent)} / ${formatMinor(budget.limitMinor)} • $percent%"; textSize = 13f })
            row.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progress = percent; layoutParams = LinearLayout.LayoutParams(-1, 12).apply { topMargin = 6; bottomMargin = 6 } })
            row.addView(TextView(this).apply { text = if (remaining >= 0L) "${formatMinor(remaining)} remaining" else "${formatMinor(-remaining)} over budget"; textSize = 13f })
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(TextView(this).apply {
                text = "Edit"; isClickable = true; setPadding(12, 8, 16, 8)
                setOnClickListener {
                    val editBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 4, 24, 0) }
                    val editName = field("Budget name", budget.name, InputType.TYPE_CLASS_TEXT)
                    val editCategory = dropdownField("Category", listOf("Overall") + categoryNames(), budget.category)
                    val editLimit = field("Limit", BigDecimal.valueOf(budget.limitMinor, 2).toPlainString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    editBox.addView(editName); editBox.addView(editCategory); editBox.addView(editLimit)
                    MaterialAlertDialogBuilder(this@MainActivity).setTitle("Edit Budget").setView(editBox).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                        val newName = editName.text.toString().trim(); val newLimit = parseMinor(editLimit.text.toString())
                        if (newName.isNotEmpty() && newLimit > 0L) { budgets[index] = Budget(newName, editCategory.text.toString().ifBlank { "Overall" }, newLimit); persistState(); refresh() }
                    }.show()
                }
            })
            actions.addView(TextView(this).apply {
                text = "Delete"; isClickable = true; setPadding(16, 8, 12, 8)
                setOnClickListener { MaterialAlertDialogBuilder(this@MainActivity).setTitle("Delete Budget").setMessage("Delete ${budget.name}?").setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ -> budgets.removeAt(index); persistState(); refresh() }.show() }
            })
            row.addView(actions); list.addView(row)
        }
        refresh = {
            list.removeAllViews()
            if (budgets.isEmpty()) list.addView(TextView(this).apply { text = "No budgets yet. Add a budget to track spending progress."; textSize = 14f; setPadding(0, 12, 0, 12) })
            else budgets.forEachIndexed { index, budget -> renderBudget(budget, index) }
        }
        MaterialAlertDialogBuilder(this).setTitle("Budgets").setView(box).setNegativeButton("Close", null).setPositiveButton("Add Budget", null).create().also { dialog ->
            dialog.setOnShowListener {
                refresh()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val newName = name.text.toString().trim()
                    val newLimit = parseMinor(limit.text.toString())
                    val newCategory = category.text.toString().ifBlank { "Overall" }
                    if (newName.isEmpty() || newLimit <= 0L) Snackbar.make(binding.root, "Enter a budget name and valid limit", Snackbar.LENGTH_SHORT).show()
                    else { budgets.add(Budget(newName, newCategory, newLimit)); name.setText(""); limit.setText("0.00"); persistState(); refresh() }
                }
            }; dialog.show()
        }
    }

    private fun showReports() {
        val root = binding.root as? ViewGroup ?: return
        val page = FrameLayout(this).apply {
            setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))
            elevation = 24f
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = 64 }
        val back = TextView(this).apply { text = "‹"; textSize = 38f; gravity = Gravity.CENTER; setPadding(4, 0, 18, 0); isClickable = true; contentDescription = "Back" }
        val title = TextView(this).apply { text = "Reports & Statistics"; textSize = 21f; setTypeface(typeface, Typeface.BOLD); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        toolbar.addView(back); toolbar.addView(title)
        content.addView(toolbar)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 4, 20, 24)
        }
        val period = dropdownField("Period", listOf("All time", "This month", "This year"), "All time")
        val summary = TextView(this).apply { textSize = 15f; setPadding(0, 12, 0, 8) }
        val categoryList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val walletList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(period); box.addView(summary)
        box.addView(TextView(this).apply { text = "Expense by category"; textSize = 17f; setPadding(0, 12, 0, 6) })
        box.addView(categoryList)
        box.addView(TextView(this).apply { text = "Expense by wallet"; textSize = 17f; setPadding(0, 16, 0, 6) })
        box.addView(walletList)
        fun inPeriod(t: Transaction): Boolean {
            val now = Calendar.getInstance()
            val date = Calendar.getInstance().apply { timeInMillis = t.timestampMillis }
            return when (period.text.toString()) {
                "This month" -> now.get(Calendar.YEAR) == date.get(Calendar.YEAR) && now.get(Calendar.MONTH) == date.get(Calendar.MONTH)
                "This year" -> now.get(Calendar.YEAR) == date.get(Calendar.YEAR)
                else -> true
            }
        }
        fun refresh() {
            val filtered = recentTransactions.filter(::inPeriod)
            val income = filtered.filter { it.type == "Income" }.sumOf { it.totalMinor }
            val expense = filtered.filter { it.type == "Expense" }.sumOf { it.totalMinor }
            val transfers = filtered.filter { it.type == "Transfer" }.sumOf { it.totalMinor }
            summary.text = "Income: ${formatMinor(income)}\nExpenses: ${formatMinor(expense)}\nNet: ${formatMinor(income - expense)}\nTransfers: ${formatMinor(transfers)}\nTransactions: ${filtered.size}"
            categoryList.removeAllViews()
            filtered.filter { it.type == "Expense" }.groupBy { it.category }.entries.sortedByDescending { it.value.sumOf(Transaction::totalMinor) }.forEach { (category, items) ->
                categoryList.addView(TextView(this).apply { text = "$category • ${formatMinor(items.sumOf(Transaction::totalMinor))}"; textSize = 14f; setPadding(0, 5, 0, 5) })
            }
            if (categoryList.childCount == 0) categoryList.addView(TextView(this).apply { text = "No expense data"; textSize = 13f })
            walletList.removeAllViews()
            filtered.filter { it.type == "Expense" }.groupBy { it.wallet }.entries.sortedByDescending { it.value.sumOf(Transaction::totalMinor) }.forEach { (wallet, items) ->
                walletList.addView(TextView(this).apply { text = "$wallet • ${formatMinor(items.sumOf(Transaction::totalMinor))}"; textSize = 14f; setPadding(0, 5, 0, 5) })
            }
            if (walletList.childCount == 0) walletList.addView(TextView(this).apply { text = "No expense data"; textSize = 13f })
        }
        period.setOnItemClickListener { _, _, _, _ -> refresh() }
        refresh()
        content.addView(box)
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        back.setOnClickListener { root.removeView(page) }
    }

    private fun parseReportDate(value: String): Long = try {
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).parse(value)?.time ?: System.currentTimeMillis()
    } catch (_: Exception) { System.currentTimeMillis() }

    private fun renderDashboard() {
        binding.balanceText.text = formatMinor(balanceMinor)
        binding.incomeText.text = formatMinor(incomeMinor)
        binding.expenseText.text = formatMinor(expenseMinor)
        binding.transactionCount.text = "${recentTransactions.size} transactions"
        binding.recentContainer.removeAllViews()
        binding.emptyText.visibility = if (recentTransactions.isEmpty()) View.VISIBLE else View.GONE
        recentTransactions.take(8).forEach { transaction ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 14, 16, 14) }
            row.addView(TextView(this).apply { text = transaction.description; textSize = 16f; setTypeface(typeface, Typeface.BOLD) })
            row.addView(TextView(this).apply {
                text = "${transaction.type} • ${transaction.count} × ${formatMinor(transaction.unitMinor)} = ${formatMinor(transaction.totalMinor)} • ${transaction.category}"
                textSize = 13f
            })
            row.addView(TextView(this).apply { text = transaction.wallet + if (transaction.recurring) " • Recurring" else ""; textSize = 12f })
            if (transaction.items.isNotEmpty()) row.addView(TextView(this).apply { text = "${transaction.items.size} item(s)"; textSize = 12f })
            row.isClickable = true
            row.setOnClickListener { val index = recentTransactions.indexOf(transaction); if (index >= 0) showTransactionEditor(transaction, index) }
            binding.recentContainer.addView(row)
        }
    }

    private fun renderTransactions() {
        binding.transactionsContainer.removeAllViews()
        val query = currentSearchQuery.lowercase()
        val filtered = recentTransactions.filter { t ->
            val matchesType = when (currentFilterType) {
                "Income" -> t.type == "Income"
                "Expense" -> t.type == "Expense"
                "Transfer" -> t.type == "Transfer"
                else -> true
            }
            val matchesQuery = query.isBlank() ||
                t.description.lowercase().contains(query) ||
                t.category.lowercase().contains(query) ||
                t.wallet.lowercase().contains(query) ||
                t.memo.lowercase().contains(query) ||
                t.items.any { it.name.lowercase().contains(query) }
            matchesType && matchesQuery
        }

        binding.transactionsEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        val totalFilteredMinor = filtered.sumOf { it.totalMinor }
        binding.transactionsSummary.text = "${filtered.size} transaction(s)" + if (currentFilterType != "All") " ($currentFilterType: ${formatMinor(totalFilteredMinor)})" else ""

        filtered.forEach { transaction ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 14, 16, 14)
                setBackgroundResource(R.drawable.surface_card)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }
            }
            val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            topRow.addView(TextView(this).apply {
                text = transaction.description
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            topRow.addView(TextView(this).apply {
                text = formatMinor(transaction.totalMinor)
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(when (transaction.type) {
                    "Income" -> ContextCompat.getColor(this@MainActivity, R.color.rss_income)
                    "Expense" -> ContextCompat.getColor(this@MainActivity, R.color.rss_expense)
                    else -> ContextCompat.getColor(this@MainActivity, R.color.rss_navy)
                })
            })
            row.addView(topRow)

            val details = if (transaction.type == "Transfer") transaction.wallet else "${transaction.category} • ${transaction.wallet}"
            row.addView(TextView(this).apply { text = details; textSize = 13f; setPadding(0, 2, 0, 2) })
            val dateStr = formatDateTime(transaction.timestampMillis) + if (transaction.recurring) " • Recurring" else ""
            row.addView(TextView(this).apply { text = dateStr; textSize = 12f; setTextColor(ContextCompat.getColor(this@MainActivity, R.color.rss_muted)) })
            if (transaction.items.isNotEmpty()) {
                val itemNames = transaction.items.joinToString(", ") { "${it.name} (${it.quantity}x)" }
                row.addView(TextView(this).apply { text = "Items: $itemNames"; textSize = 12f })
            }

            row.isClickable = true
            row.setOnClickListener {
                val index = recentTransactions.indexOf(transaction)
                if (index >= 0) showTransactionEditor(transaction, index)
            }
            binding.transactionsContainer.addView(row)
        }
    }

    private fun field(hint: String, value: String, inputType: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        this.inputType = inputType
        textSize = 16f
        setSingleLine(true)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }
    }

    private fun dropdownField(hint: String, values: List<String>, value: String): AutoCompleteTextView = AutoCompleteTextView(this).apply {
        this.hint = hint
        setText(value, false)
        setAdapter(ArrayAdapter(this@MainActivity, android.R.layout.simple_dropdown_item_1line, values))
        inputType = InputType.TYPE_CLASS_TEXT
        textSize = 16f
        setSingleLine(true)
        setOnClickListener { showDropDown() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }
    }

    private fun parseMinor(value: String): Long = CurrencyManager.parseMinor(value)

    private fun formatMinor(value: Long): String = CurrencyManager.formatMinor(this, value)

    private fun formatDateTime(millis: Long): String = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(millis))

    @Deprecated("Activity Result API migration will be handled with attachment persistence")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PHOTO_REQUEST && resultCode == RESULT_OK) data?.data?.let { uri ->
            photoUriHolder = uri
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    override fun onDestroy() {
        _binding = null
        super.onDestroy()
    }

    private data class Transaction(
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
        val timestampMillis: Long = System.currentTimeMillis()
    )

    private data class Wallet(var name: String, var type: String, var openingMinor: Long)
    private data class Budget(val name: String, val category: String, val limitMinor: Long)
    private data class SavingsGoal(val name: String, val targetMinor: Long, val currentMinor: Long, val targetDate: String)
    private data class TransactionItem(val name: String, val quantity: Long, val unitMinor: Long, val totalMinor: Long)

    private class ItemDraft {
        var name = ""
        var quantity = 1L
        var unitMinor = 0L
        fun toTransactionItem(): TransactionItem {
            val total = try { Math.multiplyExact(quantity, unitMinor) } catch (_: ArithmeticException) { 0L }
            return TransactionItem(name, quantity, unitMinor, total)
        }
    }

    private class SimpleTextWatcher(private val callback: () -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = callback()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    companion object {
        private const val PHOTO_REQUEST = 7001
    }

    private fun showSavingsGoalManager() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 4, 24, 0) }
        val name = field("Goal name", "", InputType.TYPE_CLASS_TEXT)
        val target = field("Target amount", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val current = field("Current saved", "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val date = field("Target date (optional)", "", InputType.TYPE_CLASS_TEXT)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(name)
        box.addView(target)
        box.addView(current)
        box.addView(date)
        box.addView(list)
        lateinit var refresh: () -> Unit
        fun renderGoal(goal: SavingsGoal, index: Int) {
            val percent = if (goal.targetMinor > 0L) ((goal.currentMinor.toDouble() / goal.targetMinor.toDouble()) * 100.0).coerceIn(0.0, 100.0).toInt() else 0
            val remaining = (goal.targetMinor - goal.currentMinor).coerceAtLeast(0L)
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 12, 0, 12) }
            row.addView(TextView(this).apply { text = "${goal.name} • $percent%"; textSize = 16f })
            row.addView(TextView(this).apply {
                text = formatMinor(goal.currentMinor) + " / " + formatMinor(goal.targetMinor) + if (goal.targetDate.isNotBlank()) " • " + goal.targetDate else ""
                textSize = 13f
            })
            row.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = percent
                layoutParams = LinearLayout.LayoutParams(-1, 12).apply { topMargin = 6; bottomMargin = 6 }
            })
            row.addView(TextView(this).apply { text = if (remaining > 0L) "${formatMinor(remaining)} remaining" else "Goal reached!"; textSize = 13f })
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(TextView(this).apply {
                text = "Edit"; isClickable = true; setPadding(12, 8, 16, 8)
                setOnClickListener {
                    val editBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 4, 24, 0) }
                    val editName = field("Goal name", goal.name, InputType.TYPE_CLASS_TEXT)
                    val editTarget = field("Target amount", BigDecimal.valueOf(goal.targetMinor, 2).toPlainString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    val editCurrent = field("Current saved", BigDecimal.valueOf(goal.currentMinor, 2).toPlainString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    val editDate = field("Target date (optional)", goal.targetDate, InputType.TYPE_CLASS_TEXT)
                    editBox.addView(editName)
                    editBox.addView(editTarget)
                    editBox.addView(editCurrent)
                    editBox.addView(editDate)
                    MaterialAlertDialogBuilder(this@MainActivity).setTitle("Edit Savings Goal").setView(editBox).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                        val newName = editName.text.toString().trim()
                        val newTarget = parseMinor(editTarget.text.toString())
                        val newCurrent = parseMinor(editCurrent.text.toString()).coerceAtLeast(0L)
                        if (newName.isNotEmpty() && newTarget > 0L) {
                            savingsGoals[index] = SavingsGoal(newName, newTarget, newCurrent.coerceAtMost(newTarget), editDate.text.toString().trim())
                            persistState()
                            refresh()
                        }
                    }.show()
                }
            })
            actions.addView(TextView(this).apply {
                text = "Delete"; isClickable = true; setPadding(16, 8, 12, 8)
                setOnClickListener {
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle("Delete Savings Goal")
                        .setMessage("Delete ${goal.name}?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            savingsGoals.removeAt(index)
                            persistState()
                            refresh()
                        }.show()
                }
            })
            row.addView(actions)
            list.addView(row)
        }
        refresh = {
            list.removeAllViews()
            if (savingsGoals.isEmpty()) list.addView(TextView(this).apply { text = "No savings goals yet. Add a goal to track progress."; textSize = 14f; setPadding(0, 12, 0, 12) })
            else savingsGoals.forEachIndexed { index, goal -> renderGoal(goal, index) }
        }
        MaterialAlertDialogBuilder(this).setTitle("Savings Goals").setView(box).setNegativeButton("Close", null).setPositiveButton("Add Goal", null).create().also { dialog ->
            dialog.setOnShowListener {
                refresh()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val newName = name.text.toString().trim()
                    val newTarget = parseMinor(target.text.toString())
                    val newCurrent = parseMinor(current.text.toString()).coerceAtLeast(0L)
                    if (newName.isEmpty() || newTarget <= 0L) Snackbar.make(binding.root, "Enter a goal name and valid target", Snackbar.LENGTH_SHORT).show()
                    else {
                        savingsGoals.add(SavingsGoal(newName, newTarget, newCurrent.coerceAtMost(newTarget), date.text.toString().trim()))
                        name.setText("")
                        target.setText("0.00")
                        current.setText("0.00")
                        date.setText("")
                        persistState()
                        refresh()
                    }
                }
            }
            dialog.show()
        }
    }
}