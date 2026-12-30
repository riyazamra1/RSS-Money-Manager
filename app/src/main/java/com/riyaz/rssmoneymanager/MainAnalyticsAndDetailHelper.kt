package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AnalyticsTxSnapshot(
    val id: Long,
    val type: String,
    val totalMinor: Long,
    val description: String,
    val category: String,
    val wallet: String,
    val memo: String,
    val recurring: Boolean,
    val timestampMillis: Long,
    val walletSplitsJson: String = "",
    val currencyCode: String = "LKR",
    val lkrAmountMinor: Long = totalMinor,
    val exchangeRateToLkrScaled: Long = HistoricalCurrencyConversion.RATE_SCALE
)

data class WalletInitialAmountChange(
    val previousMinor: Long,
    val newMinor: Long,
    val timestampMillis: Long
)

data class WalletSnapshot(
    val name: String,
    val type: String,
    val openingMinor: Long,
    val excluded: Boolean,
    val currencyCode: String,
    val icon: String,
    val color: Int,
    val currentBalanceMinor: Long,
    val initialAmountHistory: List<WalletInitialAmountChange> = emptyList(),
    val bankLogoId: String = "",
    val payLaterEnabled: Boolean = false
)

/**
 * Modular screens matching reference screenshots:
 * - Search screen (`DATE ▾`, `CATEGORY ▾`, `WALLET ▾`, EmptySearchIllustrationView)
 * - Statistic Balance / Overview / Structure preview cards (`003248`)
 * - Full-Screen Structure screen (`INCOME | EXPENSE`, `DonutChartView(withCallouts = true)`, breakdown list) (`003241`)
 * - Full-Screen Wallet Detail screen (`*This wallet is excluded from the total.`, `ADJUST BALANCE`, tx counts, FAB) (`003409`)
 */
object MainAnalyticsAndDetailHelper {

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun formatWithOptionalWalletCurrency(
        context: Context,
        minor: Long,
        currencyCode: String,
        defaultFormatter: (Long) -> String
    ): String {
        val cur = CurrencyManager.findByCode(currencyCode)
        return if (cur != null) CurrencyManager.formatMinorWithCurrency(context, minor, cur) else defaultFormatter(minor)
    }

    // =========================================================================
    // 1. FULL-SCREEN SEARCH (DATE ▾, CATEGORY ▾, WALLET ▾, Empty State)
    // =========================================================================
    fun showSearchOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        transactions: List<AnalyticsTxSnapshot>,
        categories: List<String>,
        wallets: List<String>,
        initialPeriod: PeriodFilterState,
        hideAmounts: Boolean,
        formatMinor: (Long) -> String,
        onTransactionClick: (AnalyticsTxSnapshot) -> Unit
    ) {
        val searchExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
        var searchGeneration = 0
        val page = FrameLayout(context).apply {
            tag = "search_fullscreen"
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            elevation = 32f
            isClickable = true
            isFocusable = true
        }
        val dismiss: () -> Unit = {
            searchGeneration++
            searchExecutor.shutdownNow()
            activeOverlays.remove(page)
            root.removeView(page)
        }

        var periodFilter = initialPeriod
        var selectedCategory: String? = null
        var selectedTypeFilter: String? = null
        var selectedCategoryType = "Expense"
        var selectedWallet: String? = null

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // Top Search App Bar
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 8), dp(context, 10), dp(context, 14), dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        topBar.addView(TextView(context).apply {
            text = "←"
            textSize = 24f
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
            setOnClickListener { dismiss() }
        })
        val searchInput = EditText(context).apply {
            hint = "Search..."
            textSize = 17f
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            setHintTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            background = null
            setSingleLine(true)
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 1f).apply {
                marginStart = dp(context, 4)
            }
        }
        topBar.addView(searchInput)
        val clearTextBtn = TextView(context).apply {
            text = "✕"
            textSize = 16f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 36))
            setOnClickListener { searchInput.setText("") }
        }
        topBar.addView(clearTextBtn)
        outer.addView(topBar)

        // Filter Chips Row: DATE ▾ | CATEGORY ▾ | WALLET ▾ (matching 003300)
        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(context, 16), dp(context, 4), dp(context, 16), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val isDark = ThemeManager.isDarkActive(context)
        val chipBgColor = if (isDark) ContextCompat.getColor(context, R.color.rss_surface_soft) else Color.parseColor("#F1F3F5")
        fun makeFilterChip(initialText: String): TextView = TextView(context).apply {
            text = initialText
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(context, 14), dp(context, 9), dp(context, 14), dp(context, 9))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 8).toFloat()
                setColor(chipBgColor)
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(context, 8) }
        }

        val dateChip = makeFilterChip("DATE ▾")
        val catChip = makeFilterChip("CATEGORY ▾")
        val walletChip = makeFilterChip("WALLET ▾")
        val clearFiltersChip = makeFilterChip("CLEAR").apply {
            setTextColor(Color.parseColor("#0D8BFF"))
            visibility = View.GONE
            contentDescription = "Clear search text and all filters"
        }
        chipsRow.addView(dateChip)
        chipsRow.addView(catChip)
        chipsRow.addView(walletChip)
        chipsRow.addView(clearFiltersChip)
        outer.addView(chipsRow)

        outer.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1))
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
        })

        // Recycled results list: only visible rows are created/bound, even for 10k+ records.
        val resultsRecycler = androidx.recyclerview.widget.RecyclerView(context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            setHasFixedSize(false)
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 24))
            clipToPadding = false
        }
        val emptyWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(context, 24), dp(context, 72), dp(context, 24), dp(context, 72))
        }
        emptyWrap.addView(EmptySearchIllustrationView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(context, 150), dp(context, 140)).apply {
                bottomMargin = dp(context, 16)
            }
        })
        emptyWrap.addView(TextView(context).apply {
            text = "No result found"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        })
        val resultsFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            addView(resultsRecycler, FrameLayout.LayoutParams(-1, -1))
            addView(emptyWrap, FrameLayout.LayoutParams(-1, -1))
        }
        outer.addView(resultsFrame)

        // Fixed, modern two-row search summary. Header counts and totals always
        // reflect the exact filtered result set, not the full transaction database.
        val summarySurface = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(context, 18).toFloat(), dp(context, 18).toFloat(),
                    dp(context, 18).toFloat(), dp(context, 18).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setColor(ContextCompat.getColor(context, R.color.rss_surface))
            }
            elevation = dp(context, 10).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val summaryColumns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val summaryHeaders = listOf(
            TextView(context), TextView(context), TextView(context), TextView(context)
        )
        val summaryValues = listOf(
            TextView(context), TextView(context), TextView(context), TextView(context)
        )
        val headerLabels = listOf("Total", "Income (0)", "Expenses (0)", "Transfer (0)")
        for (index in 0..3) {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                if (index > 0) setPadding(dp(context, 3), 0, 0, 0)
            }
            summaryHeaders[index].apply {
                text = headerLabels[index]
                textSize = 10.5f
                maxLines = 1
                includeFontPadding = false
                setTypeface(null, Typeface.BOLD)
                gravity = if (index == 0) Gravity.START else Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, if (index == 1) R.color.rss_income else if (index == 2) R.color.rss_expense else R.color.rss_text))
            }
            summaryValues[index].apply {
                text = if (index == 0) "0" else formatMinor(0L)
                textSize = 10.5f
                maxLines = 1
                includeFontPadding = false
                setTypeface(null, Typeface.BOLD)
                gravity = if (index == 0) Gravity.START else Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, if (index == 1) R.color.rss_income else if (index == 2) R.color.rss_expense else R.color.rss_text))
                setPadding(0, dp(context, 7), 0, 0)
            }
            column.addView(summaryHeaders[index])
            column.addView(summaryValues[index])
            summaryColumns.addView(column)
        }
        summarySurface.addView(summaryColumns)
        summarySurface.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                topMargin = dp(context, 9)
            }
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
        })
        outer.addView(summarySurface)

        class SearchResultHolder(
            val row: LinearLayout,
            val icon: TextView,
            val description: TextView,
            val rate: TextView,
            val subtitle: TextView,
            val amount: TextView
        ) : androidx.recyclerview.widget.RecyclerView.ViewHolder(row)

        val resultAdapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<SearchResultHolder>() {
            var items: List<AnalyticsTxSnapshot> = emptyList()

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SearchResultHolder {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                    layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2).apply {
                        bottomMargin = dp(context, 8)
                    }
                }
                val icon = TextView(context).apply {
                    textSize = 19f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)).apply {
                        marginEnd = dp(context, 12)
                    }
                }
                val body = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val description = TextView(context).apply {
                    textSize = 15f
                    maxLines = 1
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                }
                val rate = TextView(context).apply {
                    textSize = 10f
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                }
                val subtitle = TextView(context).apply {
                    textSize = 12f
                    maxLines = 2
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                }
                body.addView(description)
                body.addView(rate)
                body.addView(subtitle)
                val amount = TextView(context).apply {
                    textSize = 15f
                    maxLines = 1
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                        marginStart = dp(context, 10)
                    }
                }
                row.addView(icon)
                row.addView(body)
                row.addView(amount)
                return SearchResultHolder(row, icon, description, rate, subtitle, amount)
            }

            override fun getItemCount(): Int = items.size

            override fun onBindViewHolder(holder: SearchResultHolder, position: Int) {
                val tx = items[position]
                val badge = if (tx.type == "Transfer") CategoryIconHelper.badgeForCategory("Transfer", context)
                    else CategoryIconHelper.badgeForCategory(tx.category, context)
                holder.icon.text = badge.emoji
                holder.icon.background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                holder.description.text = tx.description.ifBlank { tx.category.ifBlank { tx.type } }
                val transferCurrency = if (tx.type == "Transfer")
                    WalletSplitHelper.parseTransferCurrencyDetails(tx.walletSplitsJson) else null
                val showTargetRate = transferCurrency != null && !transferCurrency.targetCurrencyCode.equals("LKR", true)
                val rateCode = if (showTargetRate) transferCurrency!!.targetCurrencyCode else tx.currencyCode
                val rateScaled = if (showTargetRate) transferCurrency!!.targetExchangeRateToLkrScaled else tx.exchangeRateToLkrScaled
                if (!rateCode.equals("LKR", true) && rateScaled > 0L) {
                    val rateText = BigDecimal.valueOf(rateScaled, 8).stripTrailingZeros().toPlainString()
                    holder.rate.text = "1 ${rateCode.uppercase(Locale.ROOT)} = Rs. $rateText"
                    holder.rate.visibility = View.VISIBLE
                } else {
                    holder.rate.text = ""
                    holder.rate.visibility = View.GONE
                }
                val catLabel = CategoryIconHelper.formatCategoryWithParent(context, tx.category)
                val walletLabel = WalletSplitHelper.detailedWalletSummary(context, tx.walletSplitsJson, tx.wallet, maskAmounts = false)
                val dateText = SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault()).format(Date(tx.timestampMillis))
                holder.subtitle.text = "$catLabel • $walletLabel • $dateText"
                val sign = WalletIntegrationHelper.displaySign(tx.type).ifEmpty { "⇄ " }
                val lkrCurrency = CurrencyManager.findByCode("LKR")!!
                val amountInLkr = if (tx.currencyCode.equals("LKR", true)) tx.totalMinor else tx.lkrAmountMinor
                holder.amount.text = "$sign${CurrencyManager.formatMinor(amountInLkr, lkrCurrency)}"
                val color = when (WalletIntegrationHelper.walletMovementSign(tx.type)) {
                    1L -> R.color.rss_income
                    -1L -> R.color.rss_expense
                    else -> R.color.rss_blue
                }
                holder.amount.setTextColor(ContextCompat.getColor(context, color))
                holder.row.setOnClickListener { onTransactionClick(tx) }
            }
        }
        resultsRecycler.adapter = resultAdapter

        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

        fun renderResults() {
            val q = searchInput.text.toString().trim().lowercase(Locale.US)
            clearTextBtn.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
            val hasActiveSearchOrFilter = q.isNotEmpty() ||
                periodFilter.mode != PeriodMode.ALL ||
                selectedCategory != null ||
                selectedTypeFilter != null ||
                selectedWallet != null
            clearFiltersChip.visibility = if (hasActiveSearchOrFilter) View.VISIBLE else View.GONE
            dateChip.text = if (periodFilter.mode == PeriodMode.ALL) "DATE ▾" else "${periodFilter.mode.title.uppercase(Locale.US)} ▾"
            catChip.text = if (selectedCategory == null) "CATEGORY ▾" else "${selectedCategory!!.uppercase(Locale.US)} ▾"
            walletChip.text = if (selectedWallet == null) "WALLET ▾" else "${selectedWallet!!.uppercase(Locale.US)} ▾"

            val generation = ++searchGeneration
            val queryPeriod = periodFilter
            val queryCategory = selectedCategory
            val queryType = selectedTypeFilter
            val queryWallet = selectedWallet
            searchExecutor.execute {
                val matched = transactions.asSequence().filter { tx ->
                    val matchPeriod = queryPeriod.matches(tx.timestampMillis)
                    val matchCatType = queryType == null || tx.type.equals(queryType, ignoreCase = true)
                    val matchCat = queryCategory == null || tx.category.equals(queryCategory, ignoreCase = true)
                    val matchWallet = queryWallet == null ||
                        WalletSplitHelper.matchesWallet(tx.type, queryWallet, tx.wallet, tx.walletSplitsJson)
                    val matchQuery = q.isEmpty() ||
                        tx.description.contains(q, ignoreCase = true) ||
                        tx.category.contains(q, ignoreCase = true) ||
                        tx.wallet.contains(q, ignoreCase = true) ||
                        tx.walletSplitsJson.contains(q, ignoreCase = true) ||
                        tx.memo.contains(q, ignoreCase = true)
                    matchPeriod && matchCatType && matchCat && matchWallet && matchQuery
                }.sortedWith { left, right ->
                    val dateOrder = right.timestampMillis.compareTo(left.timestampMillis)
                    if (dateOrder != 0) dateOrder else {
                        val leftIsFee = WalletSplitHelper.isLinkedTransferFeeMemo(left.memo)
                        val rightIsFee = WalletSplitHelper.isLinkedTransferFeeMemo(right.memo)
                        when {
                            leftIsFee && !rightIsFee -> 1
                            !leftIsFee && rightIsFee -> -1
                            else -> left.id.compareTo(right.id)
                        }
                    }
                }.toList()
                mainHandler.post {
                    if (generation != searchGeneration || page.parent == null) return@post
                    resultAdapter.items = matched
                    resultAdapter.notifyDataSetChanged()

                    val incomeMatches = matched.filter { it.type.equals("Income", true) }
                    val expenseMatches = matched.filter { it.type.equals("Expense", true) }
                    val transferMatches = matched.filter { it.type.equals("Transfer", true) }
                    val incomeTotalMinor = incomeMatches.sumOf { if (it.currencyCode.equals("LKR", true)) it.totalMinor else it.lkrAmountMinor }
                    val expenseTotalMinor = expenseMatches.sumOf { if (it.currencyCode.equals("LKR", true)) it.totalMinor else it.lkrAmountMinor }
                    val transferTotalMinor = transferMatches.sumOf { if (it.currencyCode.equals("LKR", true)) it.totalMinor else it.lkrAmountMinor }

                    summaryHeaders[0].text = "Total"
                    summaryHeaders[1].text = "Income (${incomeMatches.size})"
                    summaryHeaders[2].text = "Expenses (${expenseMatches.size})"
                    summaryHeaders[3].text = "Transfer (${transferMatches.size})"
                    summaryValues[0].text = matched.size.toString()
                    summaryValues[1].text = if (hideAmounts) "••••••" else formatMinor(incomeTotalMinor)
                    summaryValues[2].text = if (hideAmounts) "••••••" else formatMinor(expenseTotalMinor)
                    summaryValues[3].text = if (hideAmounts) "••••••" else formatMinor(transferTotalMinor)

                    val isEmpty = matched.isEmpty()
                    emptyWrap.visibility = if (isEmpty) View.VISIBLE else View.GONE
                    resultsRecycler.visibility = if (isEmpty) View.GONE else View.VISIBLE
                    resultsRecycler.scrollToPosition(0)
                }
            }
        }

        clearFiltersChip.setOnClickListener {
            periodFilter = PeriodFilterState()
            selectedCategory = null
            selectedTypeFilter = null
            selectedWallet = null
            if (searchInput.text.isNotEmpty()) {
                searchInput.setText("")
            } else {
                renderResults()
            }
        }

        dateChip.setOnClickListener {
            PeriodPickerBottomSheet.show(context, periodFilter) { next ->
                periodFilter = next
                renderResults()
            }
        }
        catChip.setOnClickListener {
            var categoryDialog: Dialog? = null
            val categoryPage = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
                setPadding(dp(context, 18), dp(context, 8), dp(context, 18), dp(context, 12))
            }
            val categoryHeader = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val closeCategory = TextView(context).apply {
                text = "‹"
                textSize = 32f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 52))
                isClickable = true
                setOnClickListener { categoryDialog?.dismiss() }
            }
            categoryHeader.addView(closeCategory)
            categoryHeader.addView(TextView(context).apply {
                text = "Filter by category"
                textSize = 19f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            categoryPage.addView(categoryHeader, LinearLayout.LayoutParams(-1, dp(context, 56)))

            val categoryTabs = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val categorySearch = EditText(context).apply {
                hint = "Search categories"
                textSize = 15f
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_TEXT
                setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(context, 12).toFloat()
                    setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                }
            }
            categoryPage.addView(categoryTabs, LinearLayout.LayoutParams(-1, dp(context, 48)))
            categoryPage.addView(categorySearch, LinearLayout.LayoutParams(-1, dp(context, 48)).apply {
                topMargin = dp(context, 8)
                bottomMargin = dp(context, 8)
            })

            val categoryList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val categoryScroll = ScrollView(context).apply {
                isFillViewport = true
                addView(categoryList)
            }
            categoryPage.addView(categoryScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            fun applyCategory(category: String?, type: String?) {
                selectedCategory = category
                selectedTypeFilter = type
                renderResults()
                categoryDialog?.dismiss()
            }

            fun renderCategoryChoices() {
                categoryList.removeAllViews()
                val query = categorySearch.text.toString().trim()
                val available = CategoryIconHelper.loadOrderedCategories(context, selectedCategoryType)
                    .ifEmpty { categories.filter { CategoryIconHelper.getCategoryType(context, it).equals(selectedCategoryType, true) } }
                    .distinct()
                    .filter { query.isBlank() || it.contains(query, ignoreCase = true) }

                fun addChoice(label: String, selected: Boolean = false, onClick: () -> Unit) {
                    categoryList.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
                        background = if (selected) GradientDrawable().apply {
                            cornerRadius = dp(context, 10).toFloat()
                            setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                        } else null
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { onClick() }
                        addView(TextView(context).apply {
                            text = label
                            textSize = 15f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        if (selected) addView(TextView(context).apply {
                            text = "✓"
                            textSize = 17f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_income))
                        })
                    }, LinearLayout.LayoutParams(-1, -2))
                }

                addChoice("All transaction categories", selectedCategory == null && selectedTypeFilter == null) {
                    applyCategory(null, null)
                }
                addChoice("All " + selectedCategoryType + " categories", selectedCategory == null && selectedTypeFilter == selectedCategoryType) {
                    applyCategory(null, selectedCategoryType)
                }
                available.forEach { category ->
                    val badge = CategoryIconHelper.badgeForCategory(category, context, selectedCategoryType)
                    categoryList.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(context, 10), dp(context, 9), dp(context, 10), dp(context, 9))
                        background = if (selectedCategory.equals(category, true)) GradientDrawable().apply {
                            cornerRadius = dp(context, 10).toFloat()
                            setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                        } else null
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { applyCategory(category, selectedCategoryType) }
                        addView(TextView(context).apply {
                            text = badge.emoji
                            textSize = 19f
                            gravity = Gravity.CENTER
                            background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                            layoutParams = LinearLayout.LayoutParams(dp(context, 38), dp(context, 38)).apply {
                                marginEnd = dp(context, 12)
                            }
                        })
                        addView(TextView(context).apply {
                            text = category
                            textSize = 15f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        if (selectedCategory.equals(category, true)) addView(TextView(context).apply {
                            text = "✓"
                            textSize = 17f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_income))
                        })
                    }, LinearLayout.LayoutParams(-1, -2))
                }
                if (available.isEmpty()) {
                    categoryList.addView(TextView(context).apply {
                        text = "No matching categories"
                        textSize = 14f
                        gravity = Gravity.CENTER
                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                        setPadding(0, dp(context, 28), 0, dp(context, 28))
                    })
                }
            }

            fun categoryTab(label: String, type: String) = TextView(context).apply {
                text = label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(context, 18), dp(context, 12), dp(context, 18), dp(context, 12))
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                isClickable = true
                setOnClickListener {
                    selectedCategoryType = type
                    selectedTypeFilter = type
                    if (selectedCategory != null &&
                        CategoryIconHelper.getCategoryType(context, selectedCategory!!) != type
                    ) selectedCategory = null
                    categoryTabs.getChildAt(0).alpha = if (type == "Income") 1f else 0.55f
                    categoryTabs.getChildAt(1).alpha = if (type == "Expense") 1f else 0.55f
                    renderCategoryChoices()
                }
            }
            val incomeTab = categoryTab("INCOME", "Income")
            val expenseTab = categoryTab("EXPENSE", "Expense")
            categoryTabs.addView(incomeTab, LinearLayout.LayoutParams(0, -2, 1f))
            categoryTabs.addView(expenseTab, LinearLayout.LayoutParams(0, -2, 1f))
            incomeTab.alpha = if (selectedCategoryType == "Income") 1f else 0.55f
            expenseTab.alpha = if (selectedCategoryType == "Expense") 1f else 0.55f
            categorySearch.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderCategoryChoices()
                override fun afterTextChanged(s: Editable?) = Unit
            })

            fun selectCategoryTypeTab(type: String) {
                selectedCategoryType = type
                selectedTypeFilter = type
                if (selectedCategory != null &&
                    CategoryIconHelper.getCategoryType(context, selectedCategory!!) != type
                ) selectedCategory = null
                incomeTab.alpha = if (type == "Income") 1f else 0.55f
                expenseTab.alpha = if (type == "Expense") 1f else 0.55f
                renderCategoryChoices()
            }
            incomeTab.setOnClickListener { selectCategoryTypeTab("Income") }
            expenseTab.setOnClickListener { selectCategoryTypeTab("Expense") }

            categoryDialog = Dialog(context).apply {
                setContentView(categoryPage)
            }
            renderCategoryChoices()
            categoryDialog?.show()
            categoryDialog?.window?.setBackgroundDrawable(ColorDrawable(ContextCompat.getColor(context, R.color.rss_surface)))
            categoryDialog?.window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            categoryDialog?.let { dlg ->
                SwipeTabNavigator.installDialogSwipe(
                    dialog = dlg,
                    tabCount = 2,
                    selectedIndexProvider = { if (selectedCategoryType == "Income") 0 else 1 }
                ) { nextIndex ->
                    selectCategoryTypeTab(if (nextIndex == 0) "Income" else "Expense")
                }
            }
        }
        walletChip.setOnClickListener {
            val walletContent = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 18), dp(context, 8), dp(context, 18), dp(context, 8))
            }
            val walletScroll = ScrollView(context).apply {
                isFillViewport = true
                addView(walletContent)
            }
            var walletDialog: androidx.appcompat.app.AlertDialog? = null
            val savedWalletMap = WalletIconHelper.loadSavedWalletMap(context)
            fun walletChoice(label: String, isAll: Boolean) {
                val badge = if (isAll) CategoryBadge("👛", Color.parseColor("#0D8BFF"), Color.parseColor("#E6F4FF"))
                    else WalletIconHelper.resolveBadge(context, label, savedWalletMap)
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
                    isClickable = true
                    setOnClickListener {
                        selectedWallet = if (isAll) null else label
                        renderResults()
                        walletDialog?.dismiss()
                    }
                }
                val iconView: View = if (isAll) {
                    TextView(context).apply {
                        text = badge.emoji
                        textSize = 19f
                        gravity = Gravity.CENTER
                        background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                        layoutParams = LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)).apply {
                            marginEnd = dp(context, 12)
                        }
                    }
                } else {
                    WalletIconHelper.createWalletIconView(
                        context = context,
                        walletName = label,
                        sizeDp = 40,
                        metaMap = savedWalletMap
                    ).apply {
                        (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 12)
                    }
                }
                row.addView(iconView)
                row.addView(TextView(context).apply {
                    text = label
                    textSize = 15f
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                })
                walletContent.addView(row)
            }
            walletDialog = MaterialAlertDialogBuilder(context)
                .setTitle("Filter Wallet")
                .setView(walletScroll)
                .setNegativeButton("Close", null)
                .create()
            walletChoice("All wallets", true)
            wallets.distinct().forEach { walletChoice(it, false) }
            walletDialog?.show()
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderResults()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        renderResults()
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
    }

    // =========================================================================
    // 2. STATISTIC TAB CARDS (Balance, Overview, Structure Preview) - 003248
    // =========================================================================
    fun populateStatisticSummaryCards(
        context: Context,
        container: LinearLayout,
        wallets: List<WalletSnapshot>,
        periodTx: List<AnalyticsTxSnapshot>,
        openingTotalMinor: Long,
        endingTotalMinor: Long,
        hideAmounts: Boolean,
        formatMinor: (Long) -> String,
        onOpenStructure: () -> Unit,
        onCategoryClick: ((String) -> Unit)? = null
    ) {
        container.removeAllViews()
        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val incomeColor = ContextCompat.getColor(context, R.color.rss_income)
        val expenseColor = ContextCompat.getColor(context, R.color.rss_expense)
        val blueAccent = Color.parseColor("#0D8BFF")
        fun disp(minor: Long): String = if (hideAmounts) "••••••" else formatMinor(minor)

        // The pinned Normal & Sticky Balance Card now lives at the top of reports_screen
        // (matching the Transaction screen). Show only a compact note if wallets are excluded.
        val excludedCount = wallets.count { it.excluded }
        if (excludedCount > 0) {
            container.addView(TextView(context).apply {
                text = "*Excluded $excludedCount wallet${if (excludedCount == 1) "" else "s"} from total balance."
                textSize = 11.5f
                setTypeface(null, Typeface.ITALIC)
                setTextColor(mutedColor)
                setPadding(dp(context, 4), 0, dp(context, 4), dp(context, 8))
            })
        }

        // Card 2: Overview Card
        val periodIncome = periodTx.filter { it.type == "Income" }.sumOf { it.lkrAmountMinor }
        val periodExpense = periodTx.filter { it.type == "Expense" }.sumOf { it.lkrAmountMinor }
        val netFlow = periodIncome - periodExpense

        val overviewCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
        }
        val ovHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ovHeader.addView(TextView(context).apply {
            text = "Overview"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        ovHeader.addView(TextView(context).apply {
            text = "Net: ${if (netFlow >= 0) "+" else "-"}${disp(kotlin.math.abs(netFlow))}"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (netFlow >= 0) incomeColor else expenseColor)
        })
        overviewCard.addView(ovHeader)

        val ovGrid = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 12), 0, 0)
        }
        val incBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        incBox.addView(TextView(context).apply { text = "Income"; textSize = 12f; setTextColor(mutedColor) })
        incBox.addView(TextView(context).apply { text = "+${disp(periodIncome)}"; textSize = 15.5f; setTypeface(null, Typeface.BOLD); setTextColor(incomeColor) })
        val expBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        expBox.addView(TextView(context).apply { text = "Expense"; textSize = 12f; setTextColor(mutedColor) })
        expBox.addView(TextView(context).apply { text = "-${disp(periodExpense)}"; textSize = 15.5f; setTypeface(null, Typeface.BOLD); setTextColor(expenseColor) })
        ovGrid.addView(incBox)
        ovGrid.addView(expBox)
        overviewCard.addView(ovGrid)
        container.addView(overviewCard)

        // Card 3: Expense Structure Card with DonutChartView + Top 4 + Others + Show more >
        val structureCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenStructure() }
        }
        val stHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
        }
        stHeader.addView(TextView(context).apply {
            text = "Expense Structure"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        stHeader.addView(TextView(context).apply {
            text = "Show more  ›"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(blueAccent)
        })
        structureCard.addView(stHeader)

        val groupedExp = periodTx
            .filter { it.type == "Expense" }
            .groupBy { it.category.ifBlank { "Other" } }
            .entries
            .map { (cat, list) -> cat to list.sumOf { it.lkrAmountMinor } }
            .sortedByDescending { it.second }

        val stBody = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val compactSlices = groupedExp.map { (cat, minor) ->
            val badge = CategoryIconHelper.badgeForCategory(cat, context)
            CategoryPieChartView.Slice(cat, BigDecimal.valueOf(minor, 2).toDouble(), badge.accentColor)
        }
        val donut = DonutChartView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(context, 148), dp(context, 148)).apply {
                marginEnd = dp(context, 12)
            }
            setData(
                data = compactSlices,
                title = "Expense",
                amountLabel = if (hideAmounts) "••••" else "-${formatMinor(periodExpense)}",
                withCallouts = false
            )
        }
        stBody.addView(donut)

        val legendCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        if (groupedExp.isEmpty()) {
            legendCol.addView(TextView(context).apply {
                text = "No expense records in this period."
                textSize = 13f
                setTextColor(mutedColor)
            })
        } else {
            val topFour = groupedExp.take(4)
            val othersMinor = groupedExp.drop(4).sumOf { it.second }
            val displayRows = topFour.toMutableList().apply {
                if (othersMinor > 0L) add("Others" to othersMinor)
            }
            displayRows.forEach { (cat, minor) ->
                val pct = if (periodExpense > 0L) (minor * 100.0) / periodExpense else 0.0
                val dotColor = if (cat == "Others") Color.parseColor("#9CA3AF")
                else CategoryIconHelper.badgeForCategory(cat, context).accentColor

                val lRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(context, 4), 0, dp(context, 4))
                    if (cat != "Others" && onCategoryClick != null) {
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { onCategoryClick(cat) }
                    }
                }
                lRow.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(context, 10), dp(context, 10)).apply {
                        marginEnd = dp(context, 8)
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(dotColor)
                    }
                })
                lRow.addView(TextView(context).apply {
                    text = cat
                    textSize = 12.5f
                    maxLines = 1
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                lRow.addView(TextView(context).apply {
                    text = String.format(Locale.US, "%.1f%%", pct)
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(mutedColor)
                })
                legendCol.addView(lRow)
            }
        }
        stBody.addView(legendCol)
        structureCard.addView(stBody)
        container.addView(structureCard)
    }

    // =========================================================================
    // 3. FULL-SCREEN STRUCTURE SCREEN (INCOME | EXPENSE Donut + Callouts) - 003241
    // =========================================================================
    fun showStructureFullScreen(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        transactions: List<AnalyticsTxSnapshot>,
        wallets: List<String>,
        initialPeriod: PeriodFilterState,
        initialWalletFilter: String? = null,
        hideAmounts: Boolean,
        formatMinor: (Long) -> String,
        ignoreFuture: Boolean = false,
        onTransactionClick: (AnalyticsTxSnapshot) -> Unit = {}
    ) {
        val page = FrameLayout(context).apply {
            tag = "structure_fullscreen"
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            elevation = 32f
            isClickable = true
            isFocusable = true
        }
        val dismiss: () -> Unit = {
            activeOverlays.remove(page)
            root.removeView(page)
        }

        var activeType = "Expense" // "Income" or "Expense"
        var periodState = initialPeriod
        var selectedWallet = initialWalletFilter

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val blueAccent = Color.parseColor("#0D8BFF")

        // Top Toolbar
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(context, 8), dp(context, 10), dp(context, 14), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 54))
        }
        toolbar.addView(TextView(context).apply {
            text = "←"
            textSize = 24f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
            setOnClickListener { dismiss() }
        })
        toolbar.addView(TextView(context).apply {
            text = "Structure"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setPadding(dp(context, 10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val walletFilterBtn = TextView(context).apply {
            text = if (selectedWallet == null) "All Wallets ▾" else "${selectedWallet} ▾"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            isClickable = true
            isFocusable = true
            setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 14).toFloat()
                setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                setStroke(1, ContextCompat.getColor(context, R.color.rss_card_border))
            }
        }
        toolbar.addView(walletFilterBtn)
        outer.addView(toolbar)

        // INCOME | EXPENSE Tab Row
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(surfaceColor)
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 46))
        }
        fun buildTab(label: String): Pair<LinearLayout, View> {
            val wrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                isClickable = true
                isFocusable = true
            }
            val tv = TextView(context).apply {
                text = label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            }
            val line = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(context, 3))
            }
            wrap.addView(tv)
            wrap.addView(line)
            return wrap to line
        }
        val (incomeTab, incomeLine) = buildTab("INCOME")
        val (expenseTab, expenseLine) = buildTab("EXPENSE")
        tabBar.addView(incomeTab)
        tabBar.addView(expenseTab)
        outer.addView(tabBar)

        // Period Navigation Row
        val periodBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 44))
        }
        val prevBtn = TextView(context).apply {
            text = "‹"; textSize = 24f; setTextColor(textColor); gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(context, 40), -1)
        }
        val periodLabel = TextView(context).apply {
            text = periodState.displayTitle(); textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(textColor); gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val nextBtn = TextView(context).apply {
            text = "›"; textSize = 24f; setTextColor(textColor); gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(context, 40), -1)
        }
        periodBar.addView(prevBtn)
        periodBar.addView(periodLabel)
        periodBar.addView(nextBtn)
        outer.addView(periodBar)

        val stage = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val scroll = ScrollView(context).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            isFillViewport = true
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 28))
        }
        scroll.addView(content)
        stage.addView(scroll)

        val stickyStructureBar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            elevation = dp(context, 3).toFloat()
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 8))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
                setMargins(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 4))
            }
            visibility = View.GONE
        }
        val stickyTopRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stickyLeftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(context, 8), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val stickyTitleLabel = TextView(context).apply {
            textSize = 10.5f
            letterSpacing = 0.04f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val stickyTotalLabel = TextView(context).apply {
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 2) }
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this,
                12,
                19,
                1,
                android.util.TypedValue.COMPLEX_UNIT_SP
            )
        }
        stickyLeftCol.addView(stickyTitleLabel)
        stickyLeftCol.addView(stickyTotalLabel)

        val stickyRightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        fun buildStickyStatRow(label: String): Pair<LinearLayout, TextView> {
            val valView = TextView(context).apply {
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                gravity = Gravity.END
                maxLines = 1
                minWidth = dp(context, 36)
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = label
                    textSize = 10f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(dp(context, 70), -2)
                })
                addView(valView)
            }
            return row to valView
        }
        val (stickyCatRow, stickyCategoryCountValue) = buildStickyStatRow("CATEGORIES")
        val (stickyTxRow, stickyTxCountValue) = buildStickyStatRow("ENTRIES")
        stickyTxRow.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(context, 3) }
        stickyRightCol.addView(stickyCatRow)
        stickyRightCol.addView(stickyTxRow)

        stickyTopRow.addView(stickyLeftCol)
        stickyTopRow.addView(stickyRightCol)
        stickyStructureBar.addView(stickyTopRow)
        stickyStructureBar.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                topMargin = dp(context, 6)
                bottomMargin = dp(context, 5)
            }
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
        })
        val stickyBrandRow = LinearLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 15))
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(context).apply {
                text = "RSS MONEY MANAGER"
                textSize = 9.5f
                letterSpacing = 0.04f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
            })
            val bars = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-2, -1).apply { marginStart = dp(context, 6) }
                listOf(
                    3.5f to 12 to "#4CAF50",
                    3.5f to 14 to "#E53935",
                    4f to 9 to "#D4A017",
                    3.5f to 13 to "#E91E63",
                    3.5f to 10 to "#9C27B0",
                    3.5f to 14 to "#1E40AF"
                ).forEachIndexed { idx, spec ->
                    val wPx = (spec.first.first * context.resources.displayMetrics.density).toInt()
                    val hPx = dp(context, spec.first.second)
                    addView(View(context).apply {
                        setBackgroundColor(Color.parseColor(spec.second))
                        layoutParams = LinearLayout.LayoutParams(wPx, hPx).apply {
                            if (idx > 0) marginStart = dp(context, 1)
                        }
                    })
                }
            }
            addView(bars)
        }
        stickyStructureBar.addView(stickyBrandRow)
        stage.addView(stickyStructureBar)
        outer.addView(stage)

        var currentChartCard: View? = null

        fun renderStructure() {
            val incText = incomeTab.getChildAt(0) as TextView
            val expText = expenseTab.getChildAt(0) as TextView
            if (activeType == "Income") {
                incText.setTextColor(Color.parseColor("#129A5A"))
                incomeLine.setBackgroundColor(Color.parseColor("#129A5A"))
                expText.setTextColor(mutedColor)
                expenseLine.setBackgroundColor(Color.TRANSPARENT)
            } else {
                expText.setTextColor(Color.parseColor("#EF4444"))
                expenseLine.setBackgroundColor(Color.parseColor("#EF4444"))
                incText.setTextColor(mutedColor)
                incomeLine.setBackgroundColor(Color.TRANSPARENT)
            }

            periodLabel.text = "${periodState.displayTitle()} ▾"
            walletFilterBtn.text = if (selectedWallet == null) "All Wallets ▾" else "$selectedWallet ▾"

            val filtered = transactions.filter { tx ->
                tx.type == activeType &&
                    periodState.matches(tx.timestampMillis) &&
                    (selectedWallet == null || WalletSplitHelper.matchesWallet(tx.type, selectedWallet!!, tx.wallet, tx.walletSplitsJson))
            }
            val amountForTx: (AnalyticsTxSnapshot) -> Long = { tx ->
                if (selectedWallet == null) tx.totalMinor
                else WalletSplitHelper.amountShareForWallet(tx.type, selectedWallet!!, tx.totalMinor, tx.wallet, tx.walletSplitsJson)
            }
            val totalMinor = filtered.sumOf(amountForTx)
            val grouped = filtered
                .groupBy { it.category.ifBlank { "Other" } }
                .entries
                .map { (cat, list) -> Triple(cat, list.sumOf(amountForTx), list.size) }
                .sortedByDescending { it.second }

            val sign = if (activeType == "Expense") "-" else "+"
            val centerAmt = if (hideAmounts) "••••••" else "$sign${formatMinor(totalMinor)}"
            stickyTitleLabel.text = buildString {
                append(activeType.uppercase(Locale.US))
                append(" • ")
                append(periodState.displayTitle())
                if (!selectedWallet.isNullOrBlank()) {
                    append(" • ")
                    append(selectedWallet)
                }
            }
            stickyCategoryCountValue.text = grouped.size.toString()
            stickyTxCountValue.text = filtered.size.toString()
            stickyTotalLabel.text = centerAmt
            stickyTotalLabel.setTextColor(
                if (activeType == "Expense") Color.parseColor("#EF4444") else Color.parseColor("#129A5A")
            )

            content.removeAllViews()

            // Donut card
            val chartCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(context, 10), dp(context, 12), dp(context, 10), dp(context, 12))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
            }
            currentChartCard = chartCard
            val slices = grouped.map { (cat, minor, _) ->
                val b = CategoryIconHelper.badgeForCategory(cat, context)
                CategoryPieChartView.Slice(cat, BigDecimal.valueOf(minor, 2).toDouble(), b.accentColor)
            }
            chartCard.addView(DonutChartView(context).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(context, 250))
                setData(slices, activeType, centerAmt, withCallouts = true)
            })
            content.addView(chartCard)

            // Breakdown rows
            if (grouped.isEmpty()) {
                content.addView(TextView(context).apply {
                    text = "No ${activeType.lowercase(Locale.US)} transactions in this period."
                    textSize = 14f
                    setTextColor(mutedColor)
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(context, 16), dp(context, 28), dp(context, 16), dp(context, 28))
                })
            } else {
                val listCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
                }
                grouped.forEachIndexed { idx, (cat, minor, count) ->
                    val pct = if (totalMinor > 0L) (minor * 100.0) / totalMinor else 0.0
                    val badge = CategoryIconHelper.badgeForCategory(cat, context)

                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(context, 10), 0, dp(context, 10))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            showCategoryDetailOverlay(
                                context = context,
                                root = root,
                                activeOverlays = activeOverlays,
                                categoryOrWalletName = cat,
                                isWalletMode = false,
                                transactionType = activeType,
                                initialPeriod = periodState,
                                walletFilter = selectedWallet,
                                transactions = transactions,
                                ignoreFuture = ignoreFuture,
                                hideAmounts = hideAmounts,
                                formatMinor = formatMinor,
                                onTransactionClick = onTransactionClick
                            )
                        }
                    }
                    row.addView(TextView(context).apply {
                        text = badge.emoji
                        textSize = 20f
                        gravity = Gravity.CENTER
                        background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                        layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)).apply {
                            marginEnd = dp(context, 12)
                        }
                    })
                    val meta = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    meta.addView(TextView(context).apply {
                        text = "$cat • ${String.format(Locale.US, "%.1f%%", pct)}"
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textColor)
                    })
                    meta.addView(TextView(context).apply {
                        text = "$count transaction${if (count == 1) "" else "s"}"
                        textSize = 12f
                        setTextColor(mutedColor)
                    })
                    row.addView(meta)
                    row.addView(TextView(context).apply {
                        text = if (hideAmounts) "••••" else "$sign${formatMinor(minor)}"
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(if (activeType == "Expense") Color.parseColor("#EF4444") else Color.parseColor("#129A5A"))
                    })
                    listCard.addView(row)
                    if (idx < grouped.lastIndex) {
                        listCard.addView(View(context).apply {
                            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1))
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                        })
                    }
                }
                content.addView(listCard)
            }
        }

        GlobalStickyHeaderHelper.attachScrollRevealStickyBar(scroll, stickyStructureBar) {
            (currentChartCard?.height ?: dp(context, 240)) - dp(context, 24)
        }

        SwipeTabNavigator.registerOverlaySwipe(
            overlayRoot = page,
            tabCount = 2,
            selectedIndexProvider = { if (activeType == "Income") 0 else 1 },
            onTabSelected = { nextIndex ->
                activeType = if (nextIndex == 0) "Income" else "Expense"
                scroll.scrollTo(0, 0)
                renderStructure()
            }
        )
        incomeTab.setOnClickListener { activeType = "Income"; scroll.scrollTo(0, 0); renderStructure() }
        expenseTab.setOnClickListener { activeType = "Expense"; scroll.scrollTo(0, 0); renderStructure() }
        prevBtn.setOnClickListener {
            if (periodState.mode != PeriodMode.ALL && periodState.mode != PeriodMode.CUSTOM) {
                periodState = periodState.copy(offset = periodState.offset - 1)
                scroll.scrollTo(0, 0)
                renderStructure()
            }
        }
        nextBtn.setOnClickListener {
            if (periodState.mode != PeriodMode.ALL && periodState.mode != PeriodMode.CUSTOM) {
                periodState = periodState.copy(offset = periodState.offset + 1)
                scroll.scrollTo(0, 0)
                renderStructure()
            }
        }
        periodLabel.setOnClickListener {
            PeriodPickerBottomSheet.show(context, periodState) { next ->
                periodState = next
                scroll.scrollTo(0, 0)
                renderStructure()
            }
        }
        walletFilterBtn.setOnClickListener {
            val opts = (listOf("All Wallets") + wallets.distinct()).toTypedArray()
            val cur = if (selectedWallet == null) 0 else opts.indexOfFirst { it.equals(selectedWallet, true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(context)
                .setTitle("Select Wallet")
                .setSingleChoiceItems(opts, cur) { d, which ->
                    selectedWallet = if (which == 0) null else opts[which]
                    d.dismiss()
                    scroll.scrollTo(0, 0)
                    renderStructure()
                }
                .show()
        }

        renderStructure()
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
    }

    // =========================================================================
    // 4. WALLET DETAIL SCREEN (003409)
    // =========================================================================
    fun showWalletDetailScreen(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        wallet: WalletSnapshot,
        allTransactions: List<AnalyticsTxSnapshot>,
        allWallets: List<String>,
        hideAmounts: Boolean,
        formatMinor: (Long) -> String,
        parseMinor: (String) -> Long,
        onEditWallet: () -> Unit,
        onAdjustBalance: (Long) -> Unit,
        onTransactionClick: (AnalyticsTxSnapshot) -> Unit,
        onAddTransactionForWallet: (String) -> Unit,
        onPayableUpdated: (() -> Unit)? = null
    ) {
        val page = FrameLayout(context).apply {
            tag = "wallet_detail_fullscreen"
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            elevation = 30f
            isClickable = true
            isFocusable = true
        }
        val dismiss: () -> Unit = {
            activeOverlays.remove(page)
            root.removeView(page)
        }

        val badge = CategoryIconHelper.badgeForWallet(
            wallet.name.ifBlank { wallet.type },
            wallet.icon,
            wallet.color
        )
        val matchedTxs = allTransactions.filter { tx ->
            WalletSplitHelper.matchesWallet(tx.type, wallet.name, tx.wallet, tx.walletSplitsJson)
        }.sortedWith { left, right ->
            val dateOrder = right.timestampMillis.compareTo(left.timestampMillis)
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

        fun dispWallet(minor: Long): String =
            if (hideAmounts) "••••••"
            else formatWithOptionalWalletCurrency(context, minor, wallet.currencyCode, formatMinor)

        fun dispWalletUnmasked(minor: Long): String =
            formatWithOptionalWalletCurrency(context, minor, wallet.currencyCode, formatMinor)

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val blueAccent = Color.parseColor("#0D8BFF")

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // Toolbar with Back, Wallet Title, Edit icon, Structure icon
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(context, 8), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 54))
        }
        toolbar.addView(TextView(context).apply {
            text = "←"; textSize = 24f; setTextColor(textColor); gravity = Gravity.CENTER
            isClickable = true; isFocusable = true; contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
            setOnClickListener { dismiss() }
        })
        toolbar.addView(TextView(context).apply {
            text = wallet.name
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        toolbar.addView(TextView(context).apply {
            text = "✎"
            textSize = 20f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Edit wallet"
            layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
            setOnClickListener {
                dismiss()
                onEditWallet()
            }
        })
        toolbar.addView(TextView(context).apply {
            text = "📊"
            textSize = 19f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Wallet Structure"
            layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
            setOnClickListener {
                showStructureFullScreen(
                    context = context,
                    root = root,
                    activeOverlays = activeOverlays,
                    transactions = allTransactions,
                    wallets = allWallets,
                    initialPeriod = PeriodFilterState(PeriodMode.ALL),
                    initialWalletFilter = wallet.name,
                    hideAmounts = hideAmounts,
                    formatMinor = formatMinor
                )
            }
        })
        outer.addView(toolbar)

        val stage = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val scroll = ScrollView(context).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            isFillViewport = true
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 90))
        }

        val showAdjustBalanceDialog: () -> Unit = {
            lateinit var overlayHandle: IconColorPickerHelper.FullScreenOverlayHandle
            val input = IconColorPickerHelper.styledEditText(
                context = context,
                hintText = "Enter current actual balance",
                initialValue = BigDecimal.valueOf(wallet.currentBalanceMinor, 2).stripTrailingZeros().toPlainString(),
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            )
            overlayHandle = IconColorPickerHelper.openFullScreenOverlay(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                title = "Adjust Balance (${wallet.name})",
                screenTag = "adjust_balance_fullscreen",
                bottomButtonLabel = "Update Balance",
                onBottomButton = {
                    val target = parseMinor(input.text.toString())
                    overlayHandle.dismiss()
                    dismiss()
                    onAdjustBalance(target)
                },
                elevationDp = 44f
            )
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
            }
            card.addView(TextView(context).apply {
                text = "Current balance: ${dispWallet(wallet.currentBalanceMinor)}"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                setPadding(0, 0, 0, dp(context, 6))
            })
            card.addView(TextView(context).apply {
                text = "Enter the new target balance:"
                textSize = 13.5f
                setTextColor(mutedColor)
                setPadding(0, 0, 0, dp(context, 12))
            })
            card.addView(input)
            overlayHandle.content.addView(card)
            input.requestFocus()
        }

        val stickyHeader = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 4))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        }

        // Hero Colored Card matching 003409 with real wallet icon
        val heroCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 16))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 18).toFloat()
                setColor(badge.accentColor)
            }
            elevation = dp(context, 3).toFloat()
            layoutParams = FrameLayout.LayoutParams(-1, -2)
        }
        val heroTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroTop.addView(
            WalletIconHelper.createWalletIconView(
                context = context,
                walletName = wallet.name,
                walletType = wallet.type,
                icon = wallet.icon,
                color = wallet.color,
                bankLogoId = wallet.bankLogoId,
                sizeDp = 32,
                forceWhiteCircle = true
            ).apply {
                (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 10)
            }
        )
        val payableSummary = if (wallet.payLaterEnabled) {
            PayableManager.getInstance(context).also { it.reloadFromPrefs() }
                .totalSummaryForWallet(wallet.name, matchedTxs.map(PayableManager::snapshotToEntity))
        } else null
        val heroDisplayAmount = payableSummary?.third ?: wallet.currentBalanceMinor

        heroTop.addView(TextView(context).apply {
            text = if (wallet.payLaterEnabled) "${wallet.type} • Pay Later" else wallet.type
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        if (wallet.currencyCode.isNotBlank()) {
            heroTop.addView(TextView(context).apply {
                text = wallet.currencyCode
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(context, 8), dp(context, 3), dp(context, 8), dp(context, 3))
                background = GradientDrawable().apply {
                    cornerRadius = dp(context, 10).toFloat()
                    setColor(Color.argb(55, 255, 255, 255))
                }
            })
        }
        heroCard.addView(heroTop)

        if (wallet.payLaterEnabled) {
            heroCard.addView(TextView(context).apply {
                text = "OUTSTANDING PAYABLE"
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                letterSpacing = 0.08f
                setTextColor(Color.argb(220, 255, 255, 255))
                setPadding(0, dp(context, 8), 0, 0)
            })
        }

        heroCard.addView(TextView(context).apply {
            text = dispWallet(heroDisplayAmount)
            textSize = 27f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, dp(context, if (wallet.payLaterEnabled) 2 else 8), 0, dp(context, 6))
        })

        if (wallet.excluded) {
            heroCard.addView(TextView(context).apply {
                text = "*This wallet is excluded from the total."
                textSize = 12f
                setTypeface(null, Typeface.ITALIC)
                setTextColor(Color.argb(230, 255, 255, 255))
                setPadding(0, 0, 0, dp(context, 10))
            })
        }

        heroCard.addView(TextView(context).apply {
            text = if (wallet.payLaterEnabled) "ADD PAYABLE BILL" else "ADJUST BALANCE"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badge.accentColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(context, 16), dp(context, 9), dp(context, 16), dp(context, 9))
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 18).toFloat()
                setColor(Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(context, 4) }
            setOnClickListener {
                if (wallet.payLaterEnabled) {
                    dismiss()
                    onAddTransactionForWallet(wallet.name)
                } else {
                    showAdjustBalanceDialog()
                }
            }
        })

        val compactHeroCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 16).toFloat()
                setColor(badge.accentColor)
            }
            elevation = dp(context, 3).toFloat()
            layoutParams = FrameLayout.LayoutParams(-1, -2)
            visibility = View.GONE
        }
        compactHeroCard.addView(
            WalletIconHelper.createWalletIconView(
                context = context,
                walletName = wallet.name,
                walletType = wallet.type,
                icon = wallet.icon,
                color = wallet.color,
                bankLogoId = wallet.bankLogoId,
                sizeDp = 30,
                forceWhiteCircle = true
            ).apply {
                (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 10)
            }
        )
        val compactInfoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        compactInfoCol.addView(TextView(context).apply {
            text = (if (wallet.payLaterEnabled) "${wallet.type} • Pay Later" else wallet.type) +
                if (wallet.excluded) " • Excluded" else ""
            textSize = 11f
            setTextColor(Color.argb(230, 255, 255, 255))
            maxLines = 1
        })
        compactInfoCol.addView(TextView(context).apply {
            text = dispWallet(heroDisplayAmount)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
        })
        compactHeroCard.addView(compactInfoCol)
        compactHeroCard.addView(TextView(context).apply {
            text = if (wallet.payLaterEnabled) "+ BILL" else "ADJUST"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badge.accentColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 14).toFloat()
                setColor(Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(context, 8) }
            setOnClickListener {
                if (wallet.payLaterEnabled) {
                    dismiss()
                    onAddTransactionForWallet(wallet.name)
                } else {
                    showAdjustBalanceDialog()
                }
            }
        })

        stickyHeader.addView(heroCard)
        stickyHeader.addView(compactHeroCard)

        if (wallet.payLaterEnabled) {
            PayableUiHelper.renderPayableWalletBody(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                content = content,
                wallet = wallet,
                allTransactions = allTransactions,
                hideAmounts = hideAmounts,
                formatMinor = formatMinor,
                onTransactionClick = onTransactionClick,
                onPayableUpdated = { onPayableUpdated?.invoke() },
                onDismissOverlay = dismiss
            )
        } else {
        // Transaction Breakdown Summary Card: Initial, Income, Expense, Transfer
        val incTxs = matchedTxs.filter { it.type == "Income" }
        val expTxs = matchedTxs.filter { it.type == "Expense" }
        val xferTxs = matchedTxs.filter { it.type == "Transfer" }

        val statsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 14) }
        }
        fun addStatLine(label: String, value: String, valueColor: Int) {
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(context, 7), 0, dp(context, 7))
            }
            r.addView(TextView(context).apply {
                text = label; textSize = 14f; setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            r.addView(TextView(context).apply {
                text = value; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(valueColor)
            })
            statsCard.addView(r)
        }
        addStatLine("Initial Balance", dispWallet(wallet.openingMinor), textColor)
        addStatLine(
            "Income (${incTxs.size})",
            "+${dispWalletUnmasked(incTxs.sumOf { WalletSplitHelper.amountShareForWallet(it.type, wallet.name, it.totalMinor, it.wallet, it.walletSplitsJson) })}",
            ContextCompat.getColor(context, R.color.rss_income)
        )
        addStatLine(
            "Expense (${expTxs.size})",
            "-${dispWalletUnmasked(expTxs.sumOf { WalletSplitHelper.amountShareForWallet(it.type, wallet.name, it.totalMinor, it.wallet, it.walletSplitsJson) })}",
            ContextCompat.getColor(context, R.color.rss_expense)
        )
        addStatLine(
            "Transfer (${xferTxs.size})",
            dispWalletUnmasked(xferTxs.sumOf {
                WalletSplitHelper.amountShareForWallet(it.type, wallet.name, it.totalMinor, it.wallet, it.walletSplitsJson)
            }),
            blueAccent
        )
        content.addView(statsCard)

        // Initial amount changes are intentionally kept separate from Transaction History.
        if (wallet.initialAmountHistory.isNotEmpty()) {
            val historyCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 14) }
            }
            historyCard.addView(TextView(context).apply {
                text = "Initial Amount History"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
            })
            val historyDate = SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault())
            wallet.initialAmountHistory.asReversed().forEach { change ->
                val line = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(context, 10), 0, dp(context, 8))
                }
                line.addView(TextView(context).apply {
                    text = "${dispWalletUnmasked(change.previousMinor)}  →  ${dispWalletUnmasked(change.newMinor)}"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                })
                line.addView(TextView(context).apply {
                    text = historyDate.format(Date(change.timestampMillis))
                    textSize = 11.5f
                    setTextColor(mutedColor)
                    setPadding(0, dp(context, 3), 0, 0)
                })
                historyCard.addView(line)
            }
            content.addView(historyCard)
        }

        // Category Transaction header + View all >
        val secHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 4), 0, dp(context, 4), dp(context, 10))
        }
        secHeader.addView(TextView(context).apply {
            text = "Category Transaction (${matchedTxs.size})"
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        secHeader.addView(TextView(context).apply {
            text = "View all  ›"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(blueAccent)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                showStructureFullScreen(
                    context = context,
                    root = root,
                    activeOverlays = activeOverlays,
                    transactions = allTransactions,
                    wallets = allWallets,
                    initialPeriod = PeriodFilterState(PeriodMode.ALL),
                    initialWalletFilter = wallet.name,
                    hideAmounts = hideAmounts,
                    formatMinor = formatMinor
                )
            }
        })
        content.addView(secHeader)

        if (matchedTxs.isEmpty()) {
            content.addView(TextView(context).apply {
                text = "No transactions yet for ${wallet.name}."
                textSize = 14f
                setBackgroundResource(R.drawable.surface_card)
                setTextColor(mutedColor)
                setPadding(dp(context, 16), dp(context, 28), dp(context, 16), dp(context, 28))
                gravity = Gravity.CENTER
            })
        } else {
            val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
            var renderedTransactionCount = 0
            val pageSize = 50

            fun appendNextTransactionPage() {
                val endIndex = minOf(renderedTransactionCount + pageSize, matchedTxs.size)
                for (index in renderedTransactionCount until endIndex) {
                    val tx = matchedTxs[index]
                    val txBadge = if (tx.type == "Transfer") CategoryIconHelper.badgeForCategory("Transfer")
                    else CategoryIconHelper.badgeForCategory(tx.category)

                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 8) }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { onTransactionClick(tx) }
                    }
                    row.addView(TextView(context).apply {
                        text = txBadge.emoji
                        textSize = 19f
                        gravity = Gravity.CENTER
                        background = CategoryIconHelper.colorfulBadgeDrawable(txBadge, solidVibrant = true)
                        layoutParams = LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)).apply { marginEnd = dp(context, 12) }
                    })
                    val meta = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    meta.addView(TextView(context).apply {
                        text = tx.description.ifBlank { tx.category.ifBlank { tx.type } }
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textColor)
                    })
                    val catLabel = CategoryIconHelper.formatCategoryWithParent(context, tx.category)
                    val walletShareMinor = WalletSplitHelper.amountShareForWallet(tx.type, wallet.name, tx.totalMinor, tx.wallet, tx.walletSplitsJson)
                    val isSplitShare = tx.type != "Transfer" && walletShareMinor > 0L && walletShareMinor < tx.totalMinor
                    meta.addView(TextView(context).apply {
                        text = if (isSplitShare) {
                            "$catLabel • Split share of ${dispWalletUnmasked(tx.totalMinor)} • ${dateFmt.format(Date(tx.timestampMillis))}"
                        } else {
                            "$catLabel • ${dateFmt.format(Date(tx.timestampMillis))}"
                        }
                        textSize = 12f
                        setTextColor(mutedColor)
                    })
                    row.addView(meta)
                    row.addView(TextView(context).apply {
                        val sign = WalletIntegrationHelper.displaySign(tx.type).ifEmpty { "⇄ " }
                        val displayAmt = if (tx.type == "Transfer" || isSplitShare) walletShareMinor else tx.totalMinor
                        text = "$sign${dispWalletUnmasked(displayAmt)}"
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        val colRes = when (WalletIntegrationHelper.walletMovementSign(tx.type)) {
                            1L -> R.color.rss_income
                            -1L -> R.color.rss_expense
                            else -> R.color.rss_blue
                        }
                        setTextColor(ContextCompat.getColor(context, colRes))
                    })
                    content.addView(row)
                }
                renderedTransactionCount = endIndex
            }

            appendNextTransactionPage()
            if (renderedTransactionCount < matchedTxs.size) {
                val loadMore = TextView(context).apply {
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(blueAccent)
                    gravity = Gravity.CENTER
                    setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(context, 14).toFloat()
                        setColor(ContextCompat.getColor(context, R.color.rss_surface))
                        setStroke(dp(context, 1), ContextCompat.getColor(context, R.color.rss_card_border))
                    }
                }
                fun updateLoadMoreLabel() {
                    val remaining = matchedTxs.size - renderedTransactionCount
                    loadMore.text = "Load 50 more • $remaining remaining"
                }
                updateLoadMoreLabel()
                loadMore.setOnClickListener {
                    content.removeView(loadMore)
                    appendNextTransactionPage()
                    if (renderedTransactionCount < matchedTxs.size) {
                        updateLoadMoreLabel()
                        content.addView(loadMore)
                    }
                }
                content.addView(loadMore)
            }
        }
        }

        scroll.addView(content)
        stage.addView(scroll)
        stage.addView(stickyHeader)
        outer.addView(stage)
        GlobalStickyHeaderHelper.attachOverlayStickySwap(
            scroll = scroll,
            scrollContent = content,
            stickyHeader = stickyHeader,
            normalCard = heroCard,
            compactCard = compactHeroCard,
            collapseRangeDp = 92,
            extraTopGapDp = 6
        )
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))

        // Floating Blue '+' FAB bottom-right matching 003409
        val fab = TextView(context).apply {
            text = "+"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            elevation = dp(context, 8).toFloat()
            contentDescription = "Add transaction to ${wallet.name}"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(blueAccent)
            }
            layoutParams = FrameLayout.LayoutParams(dp(context, 56), dp(context, 56)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                marginEnd = dp(context, 18)
                bottomMargin = dp(context, 20)
            }
            setOnClickListener {
                dismiss()
                onAddTransactionForWallet(wallet.name)
            }
        }
        page.addView(fab)

        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
    }

    internal fun filterCategoryDetailTransactions(
        transactions: List<AnalyticsTxSnapshot>,
        categoryOrWalletName: String,
        isWalletMode: Boolean,
        transactionType: String,
        periodState: PeriodFilterState,
        walletFilter: String? = null,
        ignoreFuture: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<AnalyticsTxSnapshot> {
        return transactions.filter { tx ->
            if (ignoreFuture && tx.timestampMillis > nowMs) return@filter false
            if (!tx.type.equals(transactionType, ignoreCase = true)) return@filter false
            if (!periodState.matches(tx.timestampMillis)) return@filter false
            if (walletFilter != null &&
                !WalletSplitHelper.matchesWallet(tx.type, walletFilter, tx.wallet, tx.walletSplitsJson)
            ) return@filter false
            if (isWalletMode) {
                WalletSplitHelper.matchesWallet(tx.type, categoryOrWalletName, tx.wallet, tx.walletSplitsJson)
            } else {
                tx.category.ifBlank { "Other" }.equals(categoryOrWalletName, ignoreCase = true)
            }
        }.sortedByDescending { it.timestampMillis }
    }

    fun showCategoryDetailOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        categoryOrWalletName: String,
        isWalletMode: Boolean,
        transactionType: String,
        initialPeriod: PeriodFilterState,
        walletFilter: String? = null,
        transactions: List<AnalyticsTxSnapshot>,
        ignoreFuture: Boolean = false,
        hideAmounts: Boolean = false,
        formatMinor: (Long) -> String,
        onTransactionClick: (AnalyticsTxSnapshot) -> Unit
    ) {
        val page = FrameLayout(context).apply {
            tag = "statistics_category_detail_fullscreen"
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            elevation = 34f
            isClickable = true
            isFocusable = true
        }
        val dismiss: () -> Unit = {
            activeOverlays.remove(page)
            root.removeView(page)
        }

        var activeType = if (transactionType.equals("Income", true)) "Income" else "Expense"
        var activePeriod = initialPeriod

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val walletMetaMap = if (isWalletMode) WalletIconHelper.loadSavedWalletMap(context) else emptyMap()
        val badge = if (isWalletMode) {
            WalletIconHelper.resolveBadge(context, categoryOrWalletName, walletMetaMap)
        } else {
            CategoryIconHelper.badgeForCategory(categoryOrWalletName, context, activeType)
        }

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // Top Toolbar
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(context, 8), dp(context, 10), dp(context, 14), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 56))
        }
        toolbar.addView(TextView(context).apply {
            text = "←"
            textSize = 24f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
            setOnClickListener { dismiss() }
        })
        toolbar.addView(
            if (isWalletMode) {
                WalletIconHelper.createWalletIconView(
                    context = context,
                    walletName = categoryOrWalletName,
                    sizeDp = 36,
                    metaMap = walletMetaMap
                ).apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 10)
                }
            } else {
                TextView(context).apply {
                    text = badge.emoji
                    textSize = 18f
                    gravity = Gravity.CENTER
                    background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                    layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 36)).apply {
                        marginEnd = dp(context, 10)
                    }
                }
            }
        )
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleCol.addView(TextView(context).apply {
            text = categoryOrWalletName
            textSize = 17f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
        })
        val subtitleLabel = TextView(context).apply {
            textSize = 11.5f
            setTextColor(mutedColor)
        }
        titleCol.addView(subtitleLabel)
        toolbar.addView(titleCol)

        val optionPill = TextView(context).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
        }
        toolbar.addView(optionPill)
        outer.addView(toolbar)

        // Period Navigation Row synced with Statistics selected date
        val periodBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(context, 12), dp(context, 4), dp(context, 12), dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 42))
        }
        val prevBtn = TextView(context).apply {
            text = "‹"; textSize = 23f; setTextColor(textColor); gravity = Gravity.CENTER
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(context, 40), -1)
        }
        val periodLabel = TextView(context).apply {
            textSize = 14.5f; setTypeface(null, Typeface.BOLD); setTextColor(textColor)
            gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val nextBtn = TextView(context).apply {
            text = "›"; textSize = 23f; setTextColor(textColor); gravity = Gravity.CENTER
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(context, 40), -1)
        }
        periodBar.addView(prevBtn)
        periodBar.addView(periodLabel)
        periodBar.addView(nextBtn)
        outer.addView(periodBar)

        outer.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1))
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
        })

        // Scrollable Summary + List inside sticky overlay stage
        val stage = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val scroll = ScrollView(context).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            isFillViewport = true
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 28))
        }
        scroll.addView(content)
        stage.addView(scroll)

        val stickyHeader = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 4))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        }

        val summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            layoutParams = FrameLayout.LayoutParams(-1, -2)
        }
        val summaryHeaderText = TextView(context).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(mutedColor)
        }
        val summaryTotalText = TextView(context).apply {
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(context, 4), 0, dp(context, 10))
        }
        summaryCard.addView(summaryHeaderText)
        summaryCard.addView(summaryTotalText)

        val metricsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun buildMetricCol(label: String): Pair<LinearLayout, TextView> {
            val valTv = TextView(context).apply {
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
            }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(TextView(context).apply { text = label; textSize = 11f; setTextColor(mutedColor) })
                addView(valTv)
            }
            return col to valTv
        }
        val (txCol, txValText) = buildMetricCol("Transactions")
        val (shareCol, shareValText) = buildMetricCol("Share")
        val (avgCol, avgValText) = buildMetricCol("Average")
        metricsRow.addView(txCol)
        metricsRow.addView(shareCol)
        metricsRow.addView(avgCol)
        summaryCard.addView(metricsRow)

        val compactSummaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            elevation = dp(context, 2).toFloat()
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 8))
            layoutParams = FrameLayout.LayoutParams(-1, -2)
            visibility = View.GONE
        }
        val compactTopRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val compactLeftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(context, 8), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val compactHeaderLabel = TextView(context).apply {
            textSize = 10.5f
            letterSpacing = 0.04f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val compactTotalText = TextView(context).apply {
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 2) }
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this,
                12,
                19,
                1,
                android.util.TypedValue.COMPLEX_UNIT_SP
            )
        }
        compactLeftCol.addView(compactHeaderLabel)
        compactLeftCol.addView(compactTotalText)

        val compactRightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        fun buildCompactStatRow(label: String): Pair<LinearLayout, TextView> {
            val valView = TextView(context).apply {
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                gravity = Gravity.END
                maxLines = 1
                minWidth = dp(context, 48)
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = label
                    textSize = 10f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(dp(context, 54), -2)
                })
                addView(valView)
            }
            return row to valView
        }
        val (compactEntriesRow, compactTxCountText) = buildCompactStatRow("ENTRIES")
        val (compactShareRow, compactShareText) = buildCompactStatRow("SHARE")
        compactShareRow.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(context, 3) }
        compactRightCol.addView(compactEntriesRow)
        compactRightCol.addView(compactShareRow)

        compactTopRow.addView(compactLeftCol)
        compactTopRow.addView(compactRightCol)
        compactSummaryCard.addView(compactTopRow)
        compactSummaryCard.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                topMargin = dp(context, 6)
                bottomMargin = dp(context, 5)
            }
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
        })
        val compactAvgText = TextView(context).apply {
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(mutedColor)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val compactBrandRow = LinearLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 15))
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            addView(compactAvgText)
            addView(TextView(context).apply {
                text = "RSS MONEY MANAGER"
                textSize = 9.5f
                letterSpacing = 0.04f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
            })
            val bars = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-2, -1).apply { marginStart = dp(context, 6) }
                listOf(
                    3.5f to 12 to "#4CAF50",
                    3.5f to 14 to "#E53935",
                    4f to 9 to "#D4A017",
                    3.5f to 13 to "#E91E63",
                    3.5f to 10 to "#9C27B0",
                    3.5f to 14 to "#1E40AF"
                ).forEachIndexed { idx, spec ->
                    val wPx = (spec.first.first * context.resources.displayMetrics.density).toInt()
                    val hPx = dp(context, spec.first.second)
                    addView(View(context).apply {
                        setBackgroundColor(Color.parseColor(spec.second))
                        layoutParams = LinearLayout.LayoutParams(wPx, hPx).apply {
                            if (idx > 0) marginStart = dp(context, 1)
                        }
                    })
                }
            }
            addView(bars)
        }
        compactSummaryCard.addView(compactBrandRow)

        stickyHeader.addView(summaryCard)
        stickyHeader.addView(compactSummaryCard)
        stage.addView(stickyHeader)
        outer.addView(stage)
        GlobalStickyHeaderHelper.attachOverlayStickySwap(
            scroll = scroll,
            scrollContent = content,
            stickyHeader = stickyHeader,
            normalCard = summaryCard,
            compactCard = compactSummaryCard,
            collapseRangeDp = 64,
            extraTopGapDp = 6
        )

        fun renderCategoryDetails() {
            val canStep = activePeriod.mode != PeriodMode.ALL && activePeriod.mode != PeriodMode.CUSTOM
            prevBtn.alpha = if (canStep) 1f else 0.35f
            nextBtn.alpha = if (canStep) 1f else 0.35f
            periodLabel.text = "${activePeriod.displayTitle()} ▾"
            subtitleLabel.text = buildString {
                append(activeType)
                append(" • ")
                append(activePeriod.displayTitle())
                if (!walletFilter.isNullOrBlank()) {
                    append(" • ")
                    append(walletFilter)
                }
            }
            val typeColor = ContextCompat.getColor(
                context,
                if (activeType == "Income") R.color.rss_income else R.color.rss_expense
            )
            optionPill.text = if (activeType == "Expense") "Expenses ⇄" else "Income ⇄"
            optionPill.setTextColor(typeColor)
            optionPill.background = GradientDrawable().apply {
                cornerRadius = dp(context, 14).toFloat()
                setColor(Color.argb(28, Color.red(typeColor), Color.green(typeColor), Color.blue(typeColor)))
            }

            val nowMs = System.currentTimeMillis()
            val matches = filterCategoryDetailTransactions(
                transactions = transactions,
                categoryOrWalletName = categoryOrWalletName,
                isWalletMode = isWalletMode,
                transactionType = activeType,
                periodState = activePeriod,
                walletFilter = walletFilter,
                ignoreFuture = ignoreFuture,
                nowMs = nowMs
            )
            val allTypePeriodTotal = transactions.asSequence().filter { tx ->
                (!ignoreFuture || tx.timestampMillis <= nowMs) &&
                    tx.type.equals(activeType, true) &&
                    activePeriod.matches(tx.timestampMillis) &&
                    (walletFilter == null || WalletSplitHelper.matchesWallet(tx.type, walletFilter, tx.wallet, tx.walletSplitsJson))
            }.sumOf { if (it.currencyCode.equals("LKR", true)) it.totalMinor else it.lkrAmountMinor }

            val amountOf: (AnalyticsTxSnapshot) -> Long = { tx ->
                if (isWalletMode) {
                    WalletSplitHelper.amountShareForWallet(tx.type, categoryOrWalletName, tx.totalMinor, tx.wallet, tx.walletSplitsJson)
                } else {
                    if (tx.currencyCode.equals("LKR", true)) tx.totalMinor else tx.lkrAmountMinor
                }
            }
            val categoryTotal = matches.sumOf(amountOf)
            val sharePct = if (allTypePeriodTotal > 0L) (categoryTotal * 100.0) / allTypePeriodTotal else 0.0
            val avgMinor = if (matches.isNotEmpty()) categoryTotal / matches.size else 0L
            val sign = if (activeType == "Income") "+" else "-"

            val totalFormatted = if (hideAmounts) "••••••" else "$sign${formatMinor(categoryTotal)}"
            val shareFormatted = String.format(Locale.US, "%.1f%%", sharePct)
            val headerTitle = "${activeType.uppercase(Locale.US)} TOTAL • ${activePeriod.displayTitle()}"
            summaryHeaderText.text = headerTitle
            summaryTotalText.text = totalFormatted
            summaryTotalText.setTextColor(typeColor)
            txValText.text = matches.size.toString()
            shareValText.text = shareFormatted
            avgValText.text = if (hideAmounts) "••••" else formatMinor(avgMinor)

            compactHeaderLabel.text = headerTitle
            compactTxCountText.text = matches.size.toString()
            compactShareText.text = shareFormatted
            compactShareText.setTextColor(typeColor)
            compactAvgText.text = "Avg: ${if (hideAmounts) "••••" else formatMinor(avgMinor)}"
            compactTotalText.text = totalFormatted
            compactTotalText.setTextColor(typeColor)

            content.removeAllViews()

            if (matches.isEmpty()) {
                content.addView(TextView(context).apply {
                    text = "No ${activeType.lowercase(Locale.US)} transactions for \"$categoryOrWalletName\" in ${activePeriod.displayTitle()}."
                    textSize = 13.5f
                    gravity = Gravity.CENTER
                    setTextColor(mutedColor)
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(context, 18), dp(context, 28), dp(context, 18), dp(context, 28))
                })
            } else {
                val dateFmt = SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault())
                matches.forEach { tx ->
                    val txBadge = if (tx.type == "Transfer") CategoryIconHelper.badgeForCategory("Transfer", context)
                    else CategoryIconHelper.badgeForCategory(tx.category, context, tx.type)
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 8) }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { onTransactionClick(tx) }
                    }
                    row.addView(TextView(context).apply {
                        text = txBadge.emoji
                        textSize = 19f
                        gravity = Gravity.CENTER
                        background = CategoryIconHelper.colorfulBadgeDrawable(txBadge, solidVibrant = true)
                        layoutParams = LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)).apply {
                            marginEnd = dp(context, 12)
                        }
                    })
                    val meta = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    meta.addView(TextView(context).apply {
                        text = tx.description.ifBlank { tx.category.ifBlank { tx.type } }
                        textSize = 14.5f
                        maxLines = 1
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textColor)
                    })
                    val catText = CategoryIconHelper.formatCategoryWithParent(context, tx.category)
                    val walletText = WalletSplitHelper.detailedWalletSummary(context, tx.walletSplitsJson, tx.wallet, hideAmounts)
                    meta.addView(TextView(context).apply {
                        text = "$catText • $walletText • ${dateFmt.format(Date(tx.timestampMillis))}"
                        textSize = 11.5f
                        maxLines = 2
                        setTextColor(mutedColor)
                    })
                    row.addView(meta)
                    row.addView(TextView(context).apply {
                        text = if (hideAmounts) "••••" else "$sign${formatMinor(amountOf(tx))}"
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(typeColor)
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(context, 10) }
                    })
                    content.addView(row)
                }
            }
        }

        optionPill.setOnClickListener {
            activeType = if (activeType == "Expense") "Income" else "Expense"
            scroll.scrollTo(0, 0)
            renderCategoryDetails()
        }
        prevBtn.setOnClickListener {
            if (activePeriod.mode != PeriodMode.ALL && activePeriod.mode != PeriodMode.CUSTOM) {
                activePeriod = activePeriod.copy(offset = activePeriod.offset - 1)
                scroll.scrollTo(0, 0)
                renderCategoryDetails()
            }
        }
        nextBtn.setOnClickListener {
            if (activePeriod.mode != PeriodMode.ALL && activePeriod.mode != PeriodMode.CUSTOM) {
                activePeriod = activePeriod.copy(offset = activePeriod.offset + 1)
                scroll.scrollTo(0, 0)
                renderCategoryDetails()
            }
        }
        periodLabel.setOnClickListener {
            PeriodPickerBottomSheet.show(context, activePeriod) { next ->
                activePeriod = next
                scroll.scrollTo(0, 0)
                renderCategoryDetails()
            }
        }
        SwipeTabNavigator.registerOverlaySwipe(
            overlayRoot = page,
            tabCount = 2,
            selectedIndexProvider = { if (activeType == "Expense") 0 else 1 },
            onTabSelected = { nextIndex ->
                activeType = if (nextIndex == 0) "Expense" else "Income"
                scroll.scrollTo(0, 0)
                renderCategoryDetails()
            }
        )

        renderCategoryDetails()
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays.add(page)
    }
}
