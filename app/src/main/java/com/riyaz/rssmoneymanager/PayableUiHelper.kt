package com.riyaz.rssmoneymanager

import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.snackbar.Snackbar
import org.json.JSONArray
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * UI components for the Payable Wallet / Pay Later ledger:
 * - Embedded Payable Wallet recall views (Unpaid / Partially Paid / Fully Paid / All)
 * - Search and filtering by description, amount, original transaction date, and payment status
 * - Full-screen Pay Now settlement screen supporting both Single Wallet and Split Wallet payments
 */
object PayableUiHelper {

    internal enum class PayableTab(val label: String) {
        UNPAID("Unpaid"),
        PARTIALLY_PAID("Partially Paid"),
        FULLY_PAID("Fully Paid"),
        ALL("All")
    }

    internal fun filterPayableStates(
        states: List<PayableTransactionState>,
        tab: PayableTab,
        query: String = "",
        selectedOriginalDayMillis: Long? = null,
        currencyFormatter: (PayableTransactionState) -> String = {
            BigDecimal.valueOf(it.originalMinor, 2).stripTrailingZeros().toPlainString()
        }
    ): List<PayableTransactionState> {
        val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val q = query.trim().lowercase(Locale.ROOT)
        return states.filter { state ->
            val matchesStatus = when (tab) {
                PayableTab.UNPAID -> state.status == PayableStatus.UNPAID
                PayableTab.PARTIALLY_PAID -> state.status == PayableStatus.PARTIALLY_PAID
                PayableTab.FULLY_PAID -> state.status == PayableStatus.FULLY_PAID
                PayableTab.ALL -> true
            }
            if (!matchesStatus) return@filter false
            if (selectedOriginalDayMillis != null && !sameDayMillis(state.tx.date, selectedOriginalDayMillis)) {
                return@filter false
            }
            if (q.isEmpty()) return@filter true
            val dateText = dateFmt.format(Date(state.tx.date)).lowercase(Locale.ROOT)
            val isoDateText = isoFmt.format(Date(state.tx.date)).lowercase(Locale.ROOT)
            val origAmtPlain = BigDecimal.valueOf(state.originalMinor, 2).stripTrailingZeros().toPlainString()
            val outAmtPlain = BigDecimal.valueOf(state.outstandingMinor, 2).stripTrailingZeros().toPlainString()
            val formattedAmt = currencyFormatter(state).lowercase(Locale.ROOT)
            state.tx.description.lowercase(Locale.ROOT).contains(q) ||
                state.tx.category.lowercase(Locale.ROOT).contains(q) ||
                state.status.label.lowercase(Locale.ROOT).contains(q) ||
                dateText.contains(q) ||
                isoDateText.contains(q) ||
                origAmtPlain.contains(q) ||
                outAmtPlain.contains(q) ||
                formattedAmt.contains(q)
        }
    }

    private data class NormalWalletInfo(
        val name: String,
        val currencyCode: String
    )

    private data class SplitRowDraft(
        var wallet: String,
        var amountText: String
    )

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun formatWalletMinor(
        context: Context,
        minor: Long,
        currencyCode: String,
        defaultFormatter: (Long) -> String
    ): String {
        val cur = CurrencyManager.findByCode(currencyCode)
        return if (cur != null) CurrencyManager.formatMinorWithCurrency(context, minor, cur)
        else defaultFormatter(minor)
    }

    private fun formatMinorAsInput(minor: Long): String =
        if (minor <= 0L) "" else BigDecimal.valueOf(minor, 2).stripTrailingZeros().toPlainString()

    private fun loadNormalWalletInfos(context: Context): List<NormalWalletInfo> {
        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val raw = listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
            .firstOrNull { !it.isNullOrBlank() && runCatching { JSONArray(it).length() > 0 }.getOrDefault(false) }
        val defaultCur = CurrencyManager.getSelectedCurrency(context).code
        val out = mutableListOf<NormalWalletInfo>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    if (!obj.optBoolean("payLaterEnabled", false)) {
                        out.add(
                            NormalWalletInfo(
                                name = name,
                                currencyCode = obj.optString("currencyCode", "").ifBlank { defaultCur }
                            )
                        )
                    }
                }
            }
        }
        return out.distinctBy { it.name.lowercase(Locale.ROOT) }
    }

    private fun sameDayMillis(tsMillis: Long, dayStartMillis: Long): Boolean {
        val c1 = Calendar.getInstance().apply { timeInMillis = tsMillis }
        val c2 = Calendar.getInstance().apply { timeInMillis = dayStartMillis }
        return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
            c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
    }

    private fun statusColors(context: Context, status: PayableStatus): Pair<Int, Int> = when (status) {
        PayableStatus.UNPAID -> Color.argb(28, 220, 38, 38) to ContextCompat.getColor(context, R.color.rss_expense)
        PayableStatus.PARTIALLY_PAID -> Color.argb(30, 217, 119, 6) to Color.parseColor("#D97706")
        PayableStatus.FULLY_PAID -> Color.argb(28, 16, 185, 129) to ContextCompat.getColor(context, R.color.rss_income)
    }

    /**
     * Renders the Payable Wallet obligation summary, status tabs, search/date filters,
     * and Pay Now action cards inside a Payable Wallet detail screen.
     */
    fun renderPayableWalletBody(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        content: LinearLayout,
        wallet: WalletSnapshot,
        allTransactions: List<AnalyticsTxSnapshot>,
        hideAmounts: Boolean,
        formatMinor: (Long) -> String,
        onTransactionClick: (AnalyticsTxSnapshot) -> Unit,
        onPayableUpdated: () -> Unit,
        onDismissOverlay: (() -> Unit)? = null
    ) {
        val payableManager = PayableManager.getInstance(context)
        payableManager.reloadFromPrefs()

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val softColor = ContextCompat.getColor(context, R.color.rss_surface_soft)
        val borderColor = ContextCompat.getColor(context, R.color.rss_card_border)
        val theme = ThemeManager.getColorTheme(context)
        val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val dayFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun disp(minor: Long): String =
            if (hideAmounts) "••••••" else formatWalletMinor(context, minor, wallet.currencyCode, formatMinor)

        fun dispUnmasked(minor: Long): String =
            formatWalletMinor(context, minor, wallet.currencyCode, formatMinor)

        val entities = allTransactions.map { PayableManager.snapshotToEntity(it) }
        val allStates = payableManager.statesForPayableWallet(wallet.name, entities)
        val totalBilled = allStates.sumOf { it.originalMinor }
        val totalPaid = allStates.sumOf { it.paidMinor }
        val totalOutstanding = allStates.sumOf { it.outstandingMinor }

        // Liability Summary Card (replaces Initial Balance / Cash stats on Payable Wallets)
        val summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
        }
        fun addSummaryLine(label: String, value: String, valueColor: Int) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(context, 6), 0, dp(context, 6))
            }
            row.addView(TextView(context).apply {
                text = label
                textSize = 14f
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(context).apply {
                text = value
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(valueColor)
            })
            summaryCard.addView(row)
        }
        addSummaryLine("Account Type", "Pay Later (Payable Liability)", ContextCompat.getColor(context, R.color.rss_orange))
        addSummaryLine("Total Recorded Bills (${allStates.size})", disp(totalBilled), textColor)
        addSummaryLine("Total Settled", disp(totalPaid), ContextCompat.getColor(context, R.color.rss_income))
        addSummaryLine(
            "Outstanding Payable",
            disp(totalOutstanding),
            if (totalOutstanding > 0L) ContextCompat.getColor(context, R.color.rss_expense) else ContextCompat.getColor(context, R.color.rss_income)
        )
        content.addView(summaryCard)

        // Tabs & Search/Filter Controls
        var activeTab = PayableTab.UNPAID
        var searchQuery = ""
        var selectedOriginalDayMillis: Long? = null

        val tabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 10) }
        }
        content.addView(tabsRow)

        val filterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 10) }
        }
        val searchInput = EditText(context).apply {
            hint = "Search description, amount, or date"
            textSize = 13.5f
            setSingleLine(true)
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 12).toFloat()
                setColor(surfaceColor)
                setStroke(dp(context, 1), borderColor)
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 1f).apply {
                marginEnd = dp(context, 8)
            }
        }
        val dateFilterBtn = TextView(context).apply {
            text = "📅 Date"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(textColor)
            setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 12).toFloat()
                setColor(surfaceColor)
                setStroke(dp(context, 1), borderColor)
            }
            layoutParams = LinearLayout.LayoutParams(-2, dp(context, 44))
            isClickable = true
            isFocusable = true
        }
        filterRow.addView(searchInput)
        filterRow.addView(dateFilterBtn)
        content.addView(filterRow)

        val listHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        content.addView(listHost)

        fun openPaymentFor(state: PayableTransactionState) {
            showPayNowScreen(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                payableState = state,
                allAnalyticsTransactions = allTransactions,
                formatMinor = formatMinor,
                onPaymentRecorded = {
                    onDismissOverlay?.invoke()
                    onPayableUpdated()
                }
            )
        }

        fun renderList() {
            val freshStates = payableManager.statesForPayableWallet(wallet.name, entities)
            val unpaidCount = freshStates.count { it.status == PayableStatus.UNPAID }
            val partialCount = freshStates.count { it.status == PayableStatus.PARTIALLY_PAID }
            val paidCount = freshStates.count { it.status == PayableStatus.FULLY_PAID }

            tabsRow.removeAllViews()
            PayableTab.values().forEachIndexed { idx, tab ->
                val count = when (tab) {
                    PayableTab.UNPAID -> unpaidCount
                    PayableTab.PARTIALLY_PAID -> partialCount
                    PayableTab.FULLY_PAID -> paidCount
                    PayableTab.ALL -> freshStates.size
                }
                val selected = tab == activeTab
                tabsRow.addView(TextView(context).apply {
                    text = "${tab.label}\n($count)"
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (selected) theme.onAccent else mutedColor)
                    setPadding(dp(context, 6), dp(context, 8), dp(context, 6), dp(context, 8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(context, 12).toFloat()
                        setColor(if (selected) theme.accent else surfaceColor)
                        if (!selected) setStroke(dp(context, 1), borderColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (idx > 0) marginStart = dp(context, 6)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        activeTab = tab
                        renderList()
                    }
                })
            }

            if (selectedOriginalDayMillis != null) {
                dateFilterBtn.text = "✕ ${dayFmt.format(Date(selectedOriginalDayMillis!!))}"
                dateFilterBtn.setTextColor(theme.accent)
            } else {
                dateFilterBtn.text = "📅 Date"
                dateFilterBtn.setTextColor(textColor)
            }

            val filtered = filterPayableStates(
                states = freshStates,
                tab = activeTab,
                query = searchQuery,
                selectedOriginalDayMillis = selectedOriginalDayMillis,
                currencyFormatter = { state -> dispUnmasked(state.originalMinor) }
            )

            listHost.removeAllViews()
            if (filtered.isEmpty()) {
                listHost.addView(TextView(context).apply {
                    text = when {
                        freshStates.isEmpty() -> "No payable bills recorded yet for ${wallet.name}.\nAdd an Expense and choose ${wallet.name} to track a payable."
                        else -> "No ${activeTab.label.lowercase(Locale.ROOT)} payable transactions match this filter."
                    }
                    textSize = 13.5f
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.surface_card)
                    setTextColor(mutedColor)
                    setPadding(dp(context, 16), dp(context, 28), dp(context, 16), dp(context, 28))
                })
                return
            }

            filtered.forEach { state ->
                val tx = state.tx
                val txBadge = CategoryIconHelper.badgeForCategory(tx.category, context, tx.type)
                val (statusBg, statusFg) = statusColors(context, state.status)

                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 10) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        allTransactions.firstOrNull {
                            (tx.id > 0L && it.id == tx.id) ||
                                (it.timestampMillis == tx.date && it.totalMinor == tx.amount && it.description == tx.description)
                        }?.let(onTransactionClick)
                    }
                }

                // Header row: Category icon + Description/Original Date + Status Pill
                val header = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                header.addView(TextView(context).apply {
                    text = txBadge.emoji
                    textSize = 18f
                    gravity = Gravity.CENTER
                    background = CategoryIconHelper.colorfulBadgeDrawable(txBadge, solidVibrant = true)
                    layoutParams = LinearLayout.LayoutParams(dp(context, 38), dp(context, 38)).apply {
                        marginEnd = dp(context, 10)
                    }
                })
                val titleCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                titleCol.addView(TextView(context).apply {
                    text = tx.description.ifBlank { tx.category.ifBlank { "Payable Bill" } }
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                titleCol.addView(TextView(context).apply {
                    val catLabel = CategoryIconHelper.formatCategoryWithParent(context, tx.category, tx.type)
                    text = "Bill Date: ${dayFmt.format(Date(tx.date))} • $catLabel"
                    textSize = 11.5f
                    setTextColor(mutedColor)
                })
                header.addView(titleCol)
                header.addView(TextView(context).apply {
                    text = state.status.label
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(statusFg)
                    setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(context, 999).toFloat()
                        setColor(statusBg)
                    }
                })
                card.addView(header)

                // Amounts bar: Original | Paid | Outstanding
                val amountsBox = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(context, 10).toFloat()
                        setColor(softColor)
                    }
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 10) }
                }
                fun amountCol(title: String, value: String, color: Int, alignEnd: Boolean = false) =
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = if (alignEnd) Gravity.END else Gravity.START
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        addView(TextView(context).apply {
                            text = title
                            textSize = 10.5f
                            setTextColor(mutedColor)
                        })
                        addView(TextView(context).apply {
                            text = value
                            textSize = 13f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(color)
                        })
                    }
                amountsBox.addView(amountCol("Original", disp(state.originalMinor), textColor))
                amountsBox.addView(amountCol("Paid", disp(state.paidMinor), ContextCompat.getColor(context, R.color.rss_income)))
                amountsBox.addView(
                    amountCol(
                        "Outstanding",
                        disp(state.outstandingMinor),
                        if (state.outstandingMinor > 0L) ContextCompat.getColor(context, R.color.rss_expense)
                        else ContextCompat.getColor(context, R.color.rss_income),
                        alignEnd = true
                    )
                )
                card.addView(amountsBox)

                // Payment History Preview (when partial/full payments exist)
                if (state.payments.isNotEmpty()) {
                    val latest = state.payments.first()
                    val allocText = latest.allocations.joinToString(" + ") {
                        "${it.wallet}: ${dispUnmasked(it.amountMinor)}"
                    }
                    card.addView(TextView(context).apply {
                        text = if (state.payments.size == 1) {
                            "Last payment (${dayFmt.format(Date(latest.paymentDateMillis))}): $allocText"
                        } else {
                            "${state.payments.size} payments • Latest ${dayFmt.format(Date(latest.paymentDateMillis))}: $allocText"
                        }
                        textSize = 11.5f
                        setTextColor(mutedColor)
                        setPadding(0, dp(context, 8), 0, 0)
                    })
                }

                // Pay Now action button on all Unpaid & Partially Paid transactions
                if (state.status != PayableStatus.FULLY_PAID && state.outstandingMinor > 0L) {
                    val actionRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.END
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 10) }
                    }
                    actionRow.addView(TextView(context).apply {
                        text = "Pay Now  →"
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(theme.onAccent)
                        gravity = Gravity.CENTER
                        setPadding(dp(context, 18), dp(context, 9), dp(context, 18), dp(context, 9))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(context, 12).toFloat()
                            setColor(theme.accent)
                        }
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Pay Now for ${tx.description}"
                        setOnClickListener { openPaymentFor(state) }
                    })
                    card.addView(actionRow)
                }

                listHost.addView(card)
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                renderList()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        dateFilterBtn.setOnClickListener {
            if (selectedOriginalDayMillis != null) {
                selectedOriginalDayMillis = null
                renderList()
            } else {
                val cal = Calendar.getInstance()
                DatePickerDialog(context, { _, year, month, day ->
                    cal.set(Calendar.YEAR, year)
                    cal.set(Calendar.MONTH, month)
                    cal.set(Calendar.DAY_OF_MONTH, day)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    selectedOriginalDayMillis = cal.timeInMillis
                    renderList()
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
            }
        }

        renderList()
    }

    /**
     * Full-screen settlement screen for settling an existing Payable transaction via Single Wallet
     * or Split Wallet payment without creating duplicate Expense records.
     */
    fun showPayNowScreen(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        payableState: PayableTransactionState,
        allAnalyticsTransactions: List<AnalyticsTxSnapshot>,
        formatMinor: (Long) -> String,
        onPaymentRecorded: () -> Unit
    ) {
        val payableManager = PayableManager.getInstance(context)
        payableManager.reloadFromPrefs()
        val liveState = payableManager.stateForTransaction(payableState.tx)
        val targetTx = liveState.tx

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val softColor = ContextCompat.getColor(context, R.color.rss_surface_soft)
        val borderColor = ContextCompat.getColor(context, R.color.rss_card_border)
        val theme = ThemeManager.getColorTheme(context)
        val dayFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

        val txCurrency = targetTx.currencyCode.ifBlank { CurrencyManager.getSelectedCurrency(context).code }
        fun fmt(minor: Long): String = formatWalletMinor(context, minor, txCurrency, formatMinor)

        val entities = allAnalyticsTransactions.map { PayableManager.snapshotToEntity(it) }
        val normalWalletBalances = PayableManager.computeAvailableNormalWalletBalances(context, entities)
        val allNormalWallets = loadNormalWalletInfos(context)
        val walletCurrenciesByLower = allNormalWallets.associate {
            it.name.lowercase(Locale.ROOT) to it.currencyCode
        }
        val payableNamesLower = WalletPolicy.loadPayableWalletNames(context)

        val eligibleNormalNames = allNormalWallets
            .filter { it.currencyCode.equals(txCurrency, ignoreCase = true) || it.currencyCode.isBlank() }
            .map { it.name }
            .ifEmpty { allNormalWallets.map { it.name } }

        val sessionIdempotencyKey = UUID.randomUUID().toString()
        var isSubmitting = false
        var selectedPaymentDateMillis = System.currentTimeMillis()
        var isSplitMode = false
        var selectedSingleWallet = eligibleNormalNames.firstOrNull().orEmpty()
        val splitDrafts = mutableListOf<SplitRowDraft>().apply {
            val first = eligibleNormalNames.firstOrNull().orEmpty()
            val second = eligibleNormalNames.getOrNull(1) ?: first
            add(SplitRowDraft(first, formatMinorAsInput(liveState.outstandingMinor)))
            add(SplitRowDraft(second, ""))
        }

        lateinit var handle: IconColorPickerHelper.FullScreenOverlayHandle
        lateinit var submitPayment: () -> Unit

        handle = IconColorPickerHelper.openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = "Pay Payable Bill",
            screenTag = "payable_pay_now_fullscreen",
            slideMenuKey = "wallets",
            bottomButtonLabel = "Confirm Payment",
            bottomButtonTag = "payable_confirm_payment_button",
            onBottomButton = { submitPayment() },
            elevationDp = 42f
        )

        val content = handle.content

        // 1. Original Payable Details Card
        val infoCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
        }
        infoCard.addView(TextView(context).apply {
            text = targetTx.description.ifBlank { targetTx.category.ifBlank { "Payable Obligation" } }
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
        })
        infoCard.addView(TextView(context).apply {
            text = "Payable Account: ${targetTx.wallet}  •  Bill Date: ${dayFmt.format(Date(targetTx.date))}"
            textSize = 12.5f
            setTextColor(mutedColor)
            setPadding(0, dp(context, 3), 0, dp(context, 10))
        })
        fun addInfoRow(label: String, valText: String, color: Int) {
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(context, 4), 0, dp(context, 4))
            }
            r.addView(TextView(context).apply {
                text = label
                textSize = 13.5f
                setTextColor(mutedColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            r.addView(TextView(context).apply {
                text = valText
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(color)
            })
            infoCard.addView(r)
        }
        addInfoRow("Original Amount", fmt(liveState.originalMinor), textColor)
        addInfoRow("Previously Paid", fmt(liveState.paidMinor), ContextCompat.getColor(context, R.color.rss_income))
        addInfoRow("Outstanding Amount", fmt(liveState.outstandingMinor), ContextCompat.getColor(context, R.color.rss_expense))
        content.addView(infoCard)

        // 2. Payment Form Card
        val formCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
        }

        formCard.addView(TextView(context).apply {
            text = "Payment Amount ($txCurrency)"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
        })
        val paymentAmountInput = EditText(context).apply {
            tag = "payable_payment_amount_input"
            hint = "0.00"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            setText(formatMinorAsInput(liveState.outstandingMinor))
            setBackgroundResource(R.drawable.keypad_key_bg)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 8) }
        }
        RssNumberKeypad.attach(paymentAmountInput)
        formCard.addView(paymentAmountInput)

        // Quick preset chips: Full Due / 50%
        val quickAmountsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 8) }
        }
        fun addQuickChip(label: String, targetMinor: Long) {
            quickAmountsRow.addView(TextView(context).apply {
                text = label
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(theme.accent)
                gravity = Gravity.CENTER
                setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(context, 10).toFloat()
                    setColor(theme.accentSoft(ThemeManager.isDarkActive(context)))
                }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(context, 8) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val v = formatMinorAsInput(targetMinor)
                    paymentAmountInput.setText(v)
                    paymentAmountInput.setSelection(v.length)
                }
            })
        }
        addQuickChip("Full (${fmt(liveState.outstandingMinor)})", liveState.outstandingMinor)
        if (liveState.outstandingMinor >= 200L) {
            addQuickChip("50% (${fmt(liveState.outstandingMinor / 2L)})", liveState.outstandingMinor / 2L)
        }
        formCard.addView(quickAmountsRow)

        // Actual Payment Date (defaults to today, editable)
        formCard.addView(TextView(context).apply {
            text = "Actual Payment Date"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setPadding(0, dp(context, 14), 0, dp(context, 6))
        })
        val paymentDateBtn = TextView(context).apply {
            tag = "payable_payment_date_button"
            text = "📅  ${dayFmt.format(Date(selectedPaymentDateMillis))}  (Today)"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            setBackgroundResource(R.drawable.keypad_key_bg)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            isClickable = true
            isFocusable = true
        }
        paymentDateBtn.setOnClickListener {
            val cal = Calendar.getInstance().apply { timeInMillis = selectedPaymentDateMillis }
            DatePickerDialog(context, { _, year, month, day ->
                cal.set(Calendar.YEAR, year)
                cal.set(Calendar.MONTH, month)
                cal.set(Calendar.DAY_OF_MONTH, day)
                selectedPaymentDateMillis = cal.timeInMillis
                paymentDateBtn.text = "📅  ${dayFmt.format(Date(selectedPaymentDateMillis))}"
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        formCard.addView(paymentDateBtn)

        // Payment Method Toggle: Single Wallet | Split Wallet
        formCard.addView(TextView(context).apply {
            text = "Payment Method"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setPadding(0, dp(context, 14), 0, dp(context, 8))
        })
        val modeToggleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 10) }
        }
        val singleModeBtn = TextView(context).apply {
            text = "Single Wallet"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(context, 8) }
            isClickable = true
            isFocusable = true
        }
        val splitModeBtn = TextView(context).apply {
            text = "Split Wallet"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            isClickable = true
            isFocusable = true
        }
        modeToggleRow.addView(singleModeBtn)
        modeToggleRow.addView(splitModeBtn)
        formCard.addView(modeToggleRow)

        val walletSourceHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        formCard.addView(walletSourceHost)

        // Payment Note
        formCard.addView(TextView(context).apply {
            text = "Payment Note (optional)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setPadding(0, dp(context, 14), 0, dp(context, 6))
        })
        val noteInput = EditText(context).apply {
            hint = "e.g., Invoice #102 settlement"
            textSize = 14f
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            setSingleLine(true)
            setBackgroundResource(R.drawable.keypad_key_bg)
            setPadding(dp(context, 14), dp(context, 11), dp(context, 14), dp(context, 11))
        }
        formCard.addView(noteInput)

        val validationBanner = TextView(context).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 12) }
        }
        formCard.addView(validationBanner)
        content.addView(formCard)

        fun walletAvailLabel(name: String): String {
            val bal = normalWalletBalances[name] ?: 0L
            return "$name • Avail: ${fmt(bal)}"
        }

        fun currentAllocations(): List<WalletSplit> {
            val amtMinor = CurrencyManager.parseMinor(paymentAmountInput.text?.toString().orEmpty())
            return if (!isSplitMode) {
                listOf(WalletSplit(selectedSingleWallet, amtMinor))
            } else {
                splitDrafts.map { WalletSplit(it.wallet, CurrencyManager.parseMinor(it.amountText)) }
            }
        }

        fun refreshValidation() {
            val amtMinor = CurrencyManager.parseMinor(paymentAmountInput.text?.toString().orEmpty())
            val allocs = currentAllocations()
            val error = payableManager.validatePayment(
                targetTx = targetTx,
                paymentAmountMinor = amtMinor,
                allocations = allocs,
                isSplitMode = isSplitMode,
                normalWalletBalances = normalWalletBalances,
                payableWalletNamesLower = payableNamesLower,
                walletCurrenciesByLower = walletCurrenciesByLower
            )
            if (error == null) {
                validationBanner.text = "✓ Ready to pay ${fmt(amtMinor)} (Remaining due: ${fmt((liveState.outstandingMinor - amtMinor).coerceAtLeast(0L))})"
                validationBanner.setTextColor(ContextCompat.getColor(context, R.color.rss_income))
                validationBanner.background = GradientDrawable().apply {
                    cornerRadius = dp(context, 10).toFloat()
                    setColor(Color.argb(24, 16, 185, 129))
                }
            } else {
                validationBanner.text = "⚠ $error"
                validationBanner.setTextColor(ContextCompat.getColor(context, R.color.rss_expense))
                validationBanner.background = GradientDrawable().apply {
                    cornerRadius = dp(context, 10).toFloat()
                    setColor(Color.argb(24, 220, 38, 38))
                }
            }
        }

        fun renderWalletSourceSection() {
            singleModeBtn.setTypeface(null, if (!isSplitMode) Typeface.BOLD else Typeface.NORMAL)
            singleModeBtn.setTextColor(if (!isSplitMode) theme.onAccent else mutedColor)
            singleModeBtn.background = GradientDrawable().apply {
                cornerRadius = dp(context, 12).toFloat()
                setColor(if (!isSplitMode) theme.accent else softColor)
            }
            splitModeBtn.setTypeface(null, if (isSplitMode) Typeface.BOLD else Typeface.NORMAL)
            splitModeBtn.setTextColor(if (isSplitMode) theme.onAccent else mutedColor)
            splitModeBtn.background = GradientDrawable().apply {
                cornerRadius = dp(context, 12).toFloat()
                setColor(if (isSplitMode) theme.accent else softColor)
            }

            walletSourceHost.removeAllViews()
            val walletMetaMap = WalletIconHelper.loadSavedWalletMap(context)

            if (!isSplitMode) {
                if (eligibleNormalNames.isEmpty()) {
                    walletSourceHost.addView(TextView(context).apply {
                        text = "No normal Cash or Bank wallet found. Create a normal wallet first."
                        textSize = 13f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_expense))
                    })
                } else {
                    val pickerPill = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.keypad_key_bg)
                        setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
                        layoutParams = LinearLayout.LayoutParams(-1, -2)
                        isClickable = true
                        isFocusable = true
                    }
                    pickerPill.addView(
                        WalletIconHelper.createWalletIconView(
                            context = context,
                            walletName = selectedSingleWallet,
                            sizeDp = 30,
                            metaMap = walletMetaMap
                        ).apply {
                            (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 10)
                        }
                    )
                    pickerPill.addView(TextView(context).apply {
                        text = walletAvailLabel(selectedSingleWallet)
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textColor)
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    pickerPill.addView(TextView(context).apply {
                        text = "▾"
                        textSize = 16f
                        setTextColor(mutedColor)
                    })
                    pickerPill.setOnClickListener {
                        CategoryWalletPickerHelper.showWalletPicker(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            selected = selectedSingleWallet,
                            walletLabel = { walletAvailLabel(it) },
                            excludePayLater = true,
                            anchor = pickerPill
                        ) { picked ->
                            selectedSingleWallet = picked
                            renderWalletSourceSection()
                            refreshValidation()
                        }
                    }
                    walletSourceHost.addView(pickerPill)
                }
            } else {
                splitDrafts.forEachIndexed { idx, draft ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                            if (idx > 0) topMargin = dp(context, 8)
                        }
                    }
                    val walletPill = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.keypad_key_bg)
                        setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                        layoutParams = LinearLayout.LayoutParams(0, dp(context, 46), 1.2f).apply {
                            marginEnd = dp(context, 8)
                        }
                        isClickable = true
                        isFocusable = true
                    }
                    walletPill.addView(
                        WalletIconHelper.createWalletIconView(
                            context = context,
                            walletName = draft.wallet,
                            sizeDp = 24,
                            metaMap = walletMetaMap
                        ).apply {
                            (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 6)
                        }
                    )
                    val avail = normalWalletBalances[draft.wallet] ?: 0L
                    walletPill.addView(TextView(context).apply {
                        text = "${draft.wallet} (${fmt(avail)}) ▾"
                        textSize = 12.5f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textColor)
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    walletPill.setOnClickListener {
                        CategoryWalletPickerHelper.showWalletPicker(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            selected = draft.wallet,
                            walletLabel = { walletAvailLabel(it) },
                            excludePayLater = true,
                            anchor = row
                        ) { picked ->
                            draft.wallet = picked
                            renderWalletSourceSection()
                            refreshValidation()
                        }
                    }

                    val rowAmtInput = EditText(context).apply {
                        hint = "0.00"
                        setText(draft.amountText)
                        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                        textSize = 14.5f
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        setTextColor(textColor)
                        setHintTextColor(mutedColor)
                        setBackgroundResource(R.drawable.keypad_key_bg)
                        setPadding(dp(context, 10), dp(context, 8), dp(context, 12), dp(context, 8))
                        isSingleLine = true
                        layoutParams = LinearLayout.LayoutParams(0, dp(context, 46), 0.9f)
                        RssNumberKeypad.attach(this)
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                                draft.amountText = s?.toString().orEmpty()
                                refreshValidation()
                            }
                            override fun afterTextChanged(s: Editable?) = Unit
                        })
                    }

                    row.addView(walletPill)
                    row.addView(rowAmtInput)
                    if (splitDrafts.size > 2) {
                        row.addView(TextView(context).apply {
                            text = "✕"
                            textSize = 15f
                            gravity = Gravity.CENTER
                            setTextColor(ContextCompat.getColor(context, R.color.rss_expense))
                            layoutParams = LinearLayout.LayoutParams(dp(context, 34), dp(context, 38)).apply {
                                marginStart = dp(context, 4)
                            }
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                if (idx in splitDrafts.indices) {
                                    splitDrafts.removeAt(idx)
                                    renderWalletSourceSection()
                                    refreshValidation()
                                }
                            }
                        })
                    }
                    walletSourceHost.addView(row)
                }

                val splitActions = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 10) }
                }
                splitActions.addView(TextView(context).apply {
                    text = "＋ Add Wallet"
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(theme.accent)
                    setPadding(dp(context, 6), dp(context, 6), dp(context, 10), dp(context, 6))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val used = splitDrafts.map { it.wallet.lowercase(Locale.ROOT) }.toSet()
                        val next = eligibleNormalNames.firstOrNull { it.lowercase(Locale.ROOT) !in used }
                            ?: eligibleNormalNames.firstOrNull().orEmpty()
                        val targetTotal = CurrencyManager.parseMinor(paymentAmountInput.text?.toString().orEmpty())
                        val allocSum = splitDrafts.sumOf { CurrencyManager.parseMinor(it.amountText) }
                        val rem = (targetTotal - allocSum).coerceAtLeast(0L)
                        splitDrafts.add(SplitRowDraft(next, formatMinorAsInput(rem)))
                        renderWalletSourceSection()
                        refreshValidation()
                    }
                })
                splitActions.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
                splitActions.addView(TextView(context).apply {
                    text = "Auto-fill Remaining"
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_blue))
                    setPadding(dp(context, 10), dp(context, 6), dp(context, 6), dp(context, 6))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val targetTotal = CurrencyManager.parseMinor(paymentAmountInput.text?.toString().orEmpty())
                        val targetIdx = splitDrafts.indexOfFirst { CurrencyManager.parseMinor(it.amountText) <= 0L }
                            .takeIf { it >= 0 } ?: splitDrafts.lastIndex
                        val others = splitDrafts.mapIndexed { i, d ->
                            if (i == targetIdx) 0L else CurrencyManager.parseMinor(d.amountText)
                        }.sum()
                        val rem = (targetTotal - others).coerceAtLeast(0L)
                        if (targetIdx in splitDrafts.indices) {
                            splitDrafts[targetIdx].amountText = formatMinorAsInput(rem)
                            renderWalletSourceSection()
                            refreshValidation()
                        }
                    }
                })
                walletSourceHost.addView(splitActions)
            }
        }

        singleModeBtn.setOnClickListener {
            if (isSplitMode) {
                isSplitMode = false
                renderWalletSourceSection()
                refreshValidation()
            }
        }
        splitModeBtn.setOnClickListener {
            if (!isSplitMode) {
                if (eligibleNormalNames.size < 2) {
                    Snackbar.make(root, "Create at least 2 normal wallets for Split Wallet payment", Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                isSplitMode = true
                if (splitDrafts.size < 2) {
                    splitDrafts.clear()
                    val first = selectedSingleWallet.ifBlank { eligibleNormalNames.first() }
                    val second = eligibleNormalNames.firstOrNull { !it.equals(first, true) } ?: first
                    val amt = CurrencyManager.parseMinor(paymentAmountInput.text?.toString().orEmpty())
                    splitDrafts.add(SplitRowDraft(first, formatMinorAsInput(amt)))
                    splitDrafts.add(SplitRowDraft(second, ""))
                }
                renderWalletSourceSection()
                refreshValidation()
            }
        }

        paymentAmountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshValidation()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        // 3. Previous Payment History Card (if any partial settlements were recorded earlier)
        if (liveState.payments.isNotEmpty()) {
            val histCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
            }
            histCard.addView(TextView(context).apply {
                text = "Previous Payment History (${liveState.payments.size})"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                setPadding(0, 0, 0, dp(context, 8))
            })
            liveState.payments.forEach { p ->
                val itemRow = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(context, 6), 0, dp(context, 6))
                }
                itemRow.addView(TextView(context).apply {
                    text = "${dayFmt.format(Date(p.paymentDateMillis))}  •  ${fmt(p.totalPaidMinor)}"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_income))
                })
                itemRow.addView(TextView(context).apply {
                    val splitDesc = p.allocations.joinToString(" + ") { "${it.wallet}: ${fmt(it.amountMinor)}" }
                    text = if (p.note.isNotBlank()) "$splitDesc • ${p.note}" else splitDesc
                    textSize = 12f
                    setTextColor(mutedColor)
                })
                histCard.addView(itemRow)
            }
            content.addView(histCard)
        }

        submitPayment = {
            if (!isSubmitting) {
                isSubmitting = true
                val amtMinor = CurrencyManager.parseMinor(paymentAmountInput.text?.toString().orEmpty())
                val allocs = currentAllocations()
                when (val result = payableManager.recordPayment(
                    targetTx = targetTx,
                    paymentAmountMinor = amtMinor,
                    paymentDateMillis = selectedPaymentDateMillis,
                    allocations = allocs,
                    isSplitMode = isSplitMode,
                    normalWalletBalances = normalWalletBalances,
                    payableWalletNamesLower = payableNamesLower,
                    walletCurrenciesByLower = walletCurrenciesByLower,
                    note = noteInput.text?.toString().orEmpty(),
                    idempotencyKey = sessionIdempotencyKey
                )) {
                    is PayablePaymentResult.Success -> {
                        Snackbar.make(
                            root,
                            "Payment recorded (${fmt(result.payment.totalPaidMinor)}) • Status: ${result.stateAfter.status.label}",
                            Snackbar.LENGTH_LONG
                        ).show()
                        handle.dismiss()
                        onPaymentRecorded()
                    }
                    is PayablePaymentResult.DuplicateGuard -> {
                        handle.dismiss()
                        onPaymentRecorded()
                    }
                    is PayablePaymentResult.ValidationError -> {
                        isSubmitting = false
                        Snackbar.make(root, result.message, Snackbar.LENGTH_LONG).show()
                        refreshValidation()
                    }
                }
            }
        }

        renderWalletSourceSection()
        refreshValidation()
    }
}
