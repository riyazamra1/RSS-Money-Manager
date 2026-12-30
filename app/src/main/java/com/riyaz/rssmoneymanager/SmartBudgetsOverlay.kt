package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class BudgetRecord(
    val name: String,
    val category: String,
    val limitMinor: Long,
    val icon: String = "",
    val color: Int = 0,
    val period: String = "Monthly",
    val dayOfMonth: Int = 1
) {
    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        put("name", name)
        put("category", category)
        put("limitMinor", limitMinor)
        if (icon.isNotBlank()) put("icon", icon)
        if (color != 0) put("color", color)
        put("period", period)
        put("dayOfMonth", dayOfMonth.coerceIn(1, 31))
    }

    companion object {
        fun fromJson(obj: org.json.JSONObject): BudgetRecord = BudgetRecord(
            name = obj.optString("name", obj.optString("category", "Budget")),
            category = obj.optString("category", ""),
            limitMinor = obj.optLong("limitMinor", 0L),
            icon = obj.optString("icon", ""),
            color = obj.optInt("color", 0),
            period = obj.optString("period", "Monthly"),
            dayOfMonth = obj.optInt("dayOfMonth", 1).coerceIn(1, 31)
        )

        fun fromJsonArray(raw: String): MutableList<BudgetRecord> {
            val out = mutableListOf<BudgetRecord>()
            runCatching {
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { out.add(fromJson(it)) }
                }
            }
            return out
        }

        fun toJsonArray(list: List<BudgetRecord>): org.json.JSONArray =
            org.json.JSONArray().apply { list.forEach { put(it.toJson()) } }
    }
}

/**
 * Full-screen Smart Budgets screen with:
 * - Slide menu + Back button + centered "Budget" + Add button
 * - Hero Overall Budget card with circular BudgetRingView, Budget/Remaining/Daily avg metrics
 * - Category budget cards displaying custom colorful icon & color badge
 * - Full-screen Add / Edit Budget screen with live preview + Color & Icon pickers
 * - Monthly Spending bar chart
 */
object SmartBudgetsOverlay {

    fun show(
        context: Context,
        root: ViewGroup,
        budgets: MutableList<BudgetRecord>,
        categoryNames: List<String>,
        expenseForCategory: (String) -> Long,
        monthlyExpenses: () -> List<Pair<String, Double>>,
        onBudgetsChanged: () -> Unit,
        activeOverlays: MutableList<View>? = null
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val page = FrameLayout(context).apply {
            tag = "smart_budgets_fullscreen"
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            elevation = 28f
            isClickable = true
            isFocusable = true
        }
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        val stage = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(92))
        }

        // Top Bar (pinned above scrollable stage)
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            setPadding(dp(8), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(-1, dp(54))
        }
        if (context is Activity) {
            toolbar.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_menu_drawer)
                contentDescription = "Open menu"
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener { GlobalSlideMenuHelper.showSlideMenu(context, activeScreenKey = "budgets") }
            })
        }
        val backBtn = TextView(context).apply {
            text = "‹"
            textSize = 32f
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener {
                activeOverlays?.remove(page)
                root.removeView(page)
            }
        }
        val titleView = TextView(context).apply {
            text = "Budget"
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val topSpacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        toolbar.addView(backBtn)
        toolbar.addView(titleView)
        toolbar.addView(topSpacer)
        outer.addView(toolbar)
        outer.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
        })

        val monthLabel = SimpleDateFormat("MMM", Locale.getDefault()).format(Calendar.getInstance().time) + " ▾"

        // Overall Budget Hero Card + Compact Sticky Card
        val stickyHeader = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            setPadding(dp(18), dp(10), dp(18), dp(4))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        }

        val heroCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = FrameLayout.LayoutParams(-1, -2)
        }
        val monthTitle = TextView(context).apply {
            text = monthLabel
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            setPadding(0, 0, 0, dp(10))
        }
        heroCard.addView(monthTitle)

        val heroBody = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val overallRing = BudgetRingView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply { marginEnd = dp(18) }
        }
        val overallStats = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val overallBudgetVal = TextView(context).apply {
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        }
        val overallRemainingVal = TextView(context).apply {
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        }
        val overallDailyVal = TextView(context).apply {
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        }

        fun statRow(label: String, valueView: TextView): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
            addView(TextView(context).apply {
                text = label
                textSize = 13f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(valueView)
        }
        overallStats.addView(statRow("Budget", overallBudgetVal))
        overallStats.addView(statRow("Remaining", overallRemainingVal))
        overallStats.addView(statRow("Daily avg", overallDailyVal))

        heroBody.addView(overallRing)
        heroBody.addView(overallStats)
        heroCard.addView(heroBody)

        val compactHeroCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = FrameLayout.LayoutParams(-1, -2)
            visibility = View.GONE
        }
        val compactPctPill = TextView(context).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ThemeManager.getColorTheme(context).accent)
            }
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) }
        }
        val compactCenterCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val compactTitleLabel = TextView(context).apply {
            text = "${monthLabel.replace(" ▾", "")} Budget"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        }
        val compactRemainingVal = TextView(context).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            maxLines = 1
        }
        compactCenterCol.addView(compactTitleLabel)
        compactCenterCol.addView(compactRemainingVal)

        val compactRightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        compactRightCol.addView(TextView(context).apply {
            text = "LIMIT"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        })
        val compactBudgetVal = TextView(context).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            maxLines = 1
        }
        compactRightCol.addView(compactBudgetVal)

        compactHeroCard.addView(compactPctPill)
        compactHeroCard.addView(compactCenterCol)
        compactHeroCard.addView(compactRightCol)

        stickyHeader.addView(heroCard)
        stickyHeader.addView(compactHeroCard)

        // Category Budget Section Header
        val catHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(8) }
        }
        catHeader.addView(TextView(context).apply {
            text = "Category budget"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        content.addView(catHeader)

        val categoryBudgetList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(categoryBudgetList)

        // Monthly Bar Chart Card
        val chartCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        }
        val chartHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chartHeader.addView(TextView(context).apply {
            text = "Monthly Spending"
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        chartHeader.addView(TextView(context).apply {
            text = "All categories ›"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            ThemeManager.applyAccentPill(this)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        })
        chartCard.addView(chartHeader)

        val barChart = BudgetBarChartView(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(185)).apply { topMargin = dp(12) }
        }
        chartCard.addView(barChart)
        content.addView(chartCard)

        lateinit var refresh: () -> Unit

        // Full-Screen Add / Edit Budget Editor with Live Preview + Color & Icon Pickers
        fun openBudgetEditor(existing: BudgetRecord? = null, editIndex: Int = -1) {
            var chosenCat = existing?.category?.ifBlank { "Overall" } ?: "Overall"
            var chosenPeriod = existing?.period?.ifBlank { "Monthly" } ?: "Monthly"
            var chosenDay = existing?.dayOfMonth?.coerceIn(1, 28) ?: 1
            val fallbackBadge = if (chosenCat.equals("Overall", true)) {
                CategoryBadge("📊", CategoryIconHelper.COLOR_PALETTE[6], CategoryIconHelper.softTintFromAccent(CategoryIconHelper.COLOR_PALETTE[6]))
            } else {
                CategoryIconHelper.badgeForCategory(chosenCat, context)
            }
            var chosenIcon = existing?.icon?.ifBlank { fallbackBadge.emoji } ?: fallbackBadge.emoji
            var chosenColor = existing?.color?.takeIf { it != 0 } ?: fallbackBadge.accentColor

            fun ordinalDay(d: Int): String = when {
                d in 11..13 -> "${d}th"
                d % 10 == 1 -> "${d}st"
                d % 10 == 2 -> "${d}nd"
                d % 10 == 3 -> "${d}rd"
                else -> "${d}th"
            }

            lateinit var submitBudget: () -> Unit

            val editor = IconColorPickerHelper.openFullScreenOverlay(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                title = if (existing == null || editIndex < 0) "Add Budget" else "Edit Budget",
                screenTag = "budget_editor_fullscreen",
                slideMenuKey = "budgets",
                rightActionLabel = if (editIndex >= 0) "Delete" else null,
                rightActionTag = "budget_editor_delete_button",
                onRightAction = {
                    if (editIndex in budgets.indices) {
                        budgets.removeAt(editIndex)
                        onBudgetsChanged()
                        refresh()
                    }
                    activeOverlays?.lastOrNull()?.let { top ->
                        activeOverlays.remove(top)
                        root.removeView(top)
                    } ?: run {
                        if (root.childCount > 0) root.removeViewAt(root.childCount - 1)
                    }
                },
                bottomButtonLabel = if (editIndex >= 0) "Update Budget" else "Save Budget",
                bottomButtonTag = "budget_editor_save_button",
                onBottomButton = { submitBudget() },
                elevationDp = 36f
            )

            val formCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Budget Name"))
            val nameInput = IconColorPickerHelper.styledEditText(
                context, "e.g., Monthly Food Budget", existing?.name ?: ""
            )
            formCard.addView(nameInput)

            lateinit var refreshPreview: () -> Unit

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Category"))
            val catPicker = TextView(context).apply {
                text = "$chosenCat ▾"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
                isClickable = true
                setOnClickListener {
                    CategoryWalletPickerHelper.showCategoryPicker(
                        context, root, activeOverlays ?: mutableListOf(), "Expense", chosenCat,
                        includeOverall = true, anchor = this@apply, allowedTypes = listOf("Expense")
                    ) { picked ->
                        chosenCat = picked; text = "$chosenCat ▾"; refreshPreview()
                    }
                }
            }
            formCard.addView(catPicker)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Amount Limit"))
            val limitInput = IconColorPickerHelper.styledEditText(
                context,
                "0.00",
                existing?.limitMinor?.takeIf { it > 0L }?.let { BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString() } ?: "",
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
            formCard.addView(limitInput)

            // Period & Day of month side-by-side / stacked cleanly
            val periodRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            }
            val periodCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
            }
            periodCol.addView(IconColorPickerHelper.sectionLabel(context, "Period"))
            val periodOptions = arrayOf("Daily", "Weekly", "Monthly", "Quarterly", "Yearly")
            val periodPicker = TextView(context).apply {
                text = "$chosenPeriod ▾"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, dp(48))
                isClickable = true
                setOnClickListener {
                    val idx = periodOptions.indexOfFirst { it.equals(chosenPeriod, true) }.coerceAtLeast(0)
                    IconColorPickerHelper.openSingleChoiceOverlay(
                        context = context,
                        root = root,
                        activeOverlays = activeOverlays,
                        title = "Budget Period",
                        items = periodOptions.toList(),
                        selectedIndex = idx,
                        onSelected = { which ->
                            chosenPeriod = periodOptions[which]
                            text = "$chosenPeriod ▾"
                            refreshPreview()
                        }
                    )
                }
            }
            periodCol.addView(periodPicker)

            val dayCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) }
            }
            dayCol.addView(IconColorPickerHelper.sectionLabel(context, "Day of month"))
            val dayNumbers = (1..28).toList()
            val dayLabels = dayNumbers.map { ordinalDay(it) }.toTypedArray()
            val dayPicker = TextView(context).apply {
                text = "${ordinalDay(chosenDay)} ▾"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, dp(48))
                isClickable = true
                setOnClickListener {
                    val idx = (chosenDay - 1).coerceIn(0, dayNumbers.size - 1)
                    IconColorPickerHelper.openSingleChoiceOverlay(
                        context = context,
                        root = root,
                        activeOverlays = activeOverlays,
                        title = "Start day of budget's period",
                        items = dayLabels.toList(),
                        selectedIndex = idx,
                        onSelected = { which ->
                            chosenDay = dayNumbers[which]
                            text = "${ordinalDay(chosenDay)} ▾"
                            refreshPreview()
                        }
                    )
                }
            }
            dayCol.addView(dayPicker)
            periodRow.addView(periodCol)
            periodRow.addView(dayCol)
            formCard.addView(periodRow)
            formCard.addView(TextView(context).apply {
                text = "Start day of budget's period"
                textSize = 11f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(dp(2), dp(4), 0, dp(2))
            })

            editor.content.addView(formCard)

            val updatePreview = IconColorPickerHelper.attachLivePreviewAndPickers(
                context = context,
                parent = editor.content,
                starterIcons = IconColorPickerHelper.BUDGET_ICONS,
                initialIcon = chosenIcon,
                initialColor = chosenColor,
                initialTitle = existing?.name?.ifBlank { "$chosenCat Budget" } ?: "$chosenCat Budget",
                initialSubtitle = "$chosenCat • $chosenPeriod (${ordinalDay(chosenDay)})",
                initialRightBadge = CurrencyManager.formatMinor(context, existing?.limitMinor ?: 0L),
                onSelectionChanged = { icon, color ->
                    chosenIcon = icon
                    chosenColor = color
                }
            )

            refreshPreview = {
                val n = nameInput.text.toString().trim().ifEmpty { "$chosenCat Budget" }
                val lim = CurrencyManager.parseMinor(limitInput.text.toString())
                updatePreview(n, "$chosenCat • $chosenPeriod (${ordinalDay(chosenDay)})", CurrencyManager.formatMinor(context, lim))
            }

            val watcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshPreview()
                override fun afterTextChanged(s: Editable?) = Unit
            }
            nameInput.addTextChangedListener(watcher)
            limitInput.addTextChangedListener(watcher)

            submitBudget = {
                val chosenName = nameInput.text.toString().trim().ifEmpty { "$chosenCat Budget" }
                val limitMinor = CurrencyManager.parseMinor(limitInput.text.toString())
                if (limitMinor <= 0L) {
                    Snackbar.make(root, "Enter a valid budget limit", Snackbar.LENGTH_SHORT).show()
                } else {
                    val record = BudgetRecord(chosenName, chosenCat, limitMinor, chosenIcon, chosenColor, chosenPeriod, chosenDay)
                    if (editIndex in budgets.indices) {
                        budgets[editIndex] = record
                    } else {
                        budgets.add(record)
                    }
                    onBudgetsChanged()
                    refresh()
                    editor.dismiss()
                    Snackbar.make(root, "Saved budget \"$chosenName\"!", Snackbar.LENGTH_SHORT).show()
                }
            }
        }

        val openOverallEditor: () -> Unit = {
            val idx = budgets.indexOfFirst { it.category.equals("Overall", true) }
            if (idx >= 0) openBudgetEditor(budgets[idx], idx)
            else openBudgetEditor(BudgetRecord("Monthly Overall", "Overall", 0L), -1)
        }
        heroCard.setOnClickListener { openOverallEditor() }
        compactHeroCard.setOnClickListener { openOverallEditor() }

        refresh = {
            val overallBudget = budgets.firstOrNull { it.category.equals("Overall", true) }
            val totalLimitMinor = overallBudget?.limitMinor ?: budgets.sumOf { it.limitMinor }
            val totalSpentMinor = expenseForCategory("Overall")
            val remainingMinor = totalLimitMinor - totalSpentMinor
            val daysInMonth = Calendar.getInstance().getActualMaximum(Calendar.DAY_OF_MONTH)
            val dayOfMonth = Calendar.getInstance().get(Calendar.DAY_OF_MONTH).coerceAtLeast(1)
            val daysLeft = (daysInMonth - dayOfMonth + 1).coerceAtLeast(1)
            val dailyAvgMinor = if (remainingMinor > 0L) remainingMinor / daysLeft else 0L

            val pct = if (totalLimitMinor > 0L) {
                ((totalSpentMinor.toDouble() / totalLimitMinor.toDouble()) * 100.0).toInt()
            } else 0
            val overBudget = totalLimitMinor > 0L && totalSpentMinor > totalLimitMinor
            overallRing.setProgress(pct.coerceIn(0, 100), "${pct.coerceAtMost(999)}%", overBudget)
            val limitLabel = if (totalLimitMinor > 0L) CurrencyManager.formatMinor(context, totalLimitMinor) else "Set budget"
            overallBudgetVal.text = "$limitLabel ✎"
            val remColor = ContextCompat.getColor(context, if (remainingMinor < 0L) R.color.rss_expense else R.color.rss_text)
            overallRemainingVal.text = CurrencyManager.formatMinor(context, remainingMinor)
            overallRemainingVal.setTextColor(remColor)
            overallDailyVal.text = CurrencyManager.formatMinor(context, dailyAvgMinor)

            compactPctPill.text = "${pct.coerceAtMost(999)}%"
            (compactPctPill.background as? GradientDrawable)?.setColor(
                if (overBudget) ContextCompat.getColor(context, R.color.rss_expense)
                else ThemeManager.getColorTheme(context).accent
            )
            compactRemainingVal.text = "Left: ${CurrencyManager.formatMinor(context, remainingMinor)}"
            compactRemainingVal.setTextColor(remColor)
            compactBudgetVal.text = "$limitLabel ✎"

            // Category budget cards
            categoryBudgetList.removeAllViews()
            val catBudgets = budgets.mapIndexed { idx, b -> idx to b }
                .filter { !it.second.category.equals("Overall", true) }
            if (catBudgets.isEmpty()) {
                categoryBudgetList.addView(TextView(context).apply {
                    text = "No category budgets yet. Tap + to create one."
                    textSize = 13f
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    setBackgroundResource(R.drawable.surface_card)
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(22), dp(16), dp(22))
                })
            } else {
                catBudgets.forEach { (realIndex, budget) ->
                    val spent = expenseForCategory(budget.category)
                    val rem = budget.limitMinor - spent
                    val usedPct = if (budget.limitMinor > 0L) {
                        ((spent.toDouble() / budget.limitMinor.toDouble()) * 100.0).toInt()
                    } else 0
                    val defaultBadge = CategoryIconHelper.badgeForCategory(budget.category, context)
                    val (emoji, accent) = IconColorPickerHelper.resolveIconAndColor(
                        budget.icon, budget.color, defaultBadge.emoji, defaultBadge.accentColor
                    )

                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        isClickable = true
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                        setOnClickListener { openBudgetEditor(budget, realIndex) }
                        setOnLongClickListener {
                            val used = expenseForCategory(budget.category)
                            val remaining = budget.limitMinor - used
                            IconColorPickerHelper.openOptionsOverlay(
                                context = context,
                                root = root,
                                activeOverlays = activeOverlays,
                                title = budget.name.ifBlank { budget.category },
                                options = listOf(
                                    "View" to {
                                        IconColorPickerHelper.showActionInfo(
                                            context, emoji, budget.name.ifBlank { budget.category },
                                            "Category: ${budget.category}\nBudget: ${CurrencyManager.formatMinor(context, budget.limitMinor)}\nSpent: ${CurrencyManager.formatMinor(context, used)}\nRemaining: ${CurrencyManager.formatMinor(context, remaining)}\nPeriod: ${budget.period}"
                                        )
                                    },
                                    "Edit" to { openBudgetEditor(budget, realIndex) },
                                    "Duplicate" to {
                                        var copyName = "${budget.name.ifBlank { budget.category }} (Copy)"
                                        var suffix = 2
                                        while (budgets.any { it.name.equals(copyName, true) }) {
                                            copyName = "${budget.name.ifBlank { budget.category }} (Copy $suffix)"
                                            suffix++
                                        }
                                        budgets.add((realIndex + 1).coerceIn(0, budgets.size), budget.copy(name = copyName))
                                        onBudgetsChanged()
                                        refresh()
                                    },
                                    "Delete" to {
                                        IconColorPickerHelper.showActionConfirm(
                                            context, "🗑️", "Delete Budget?",
                                            "Delete the budget for \"${budget.category}\"?",
                                            "Delete", danger = true
                                        ) {
                                            val index = budgets.indexOf(budget)
                                            if (index >= 0) budgets.removeAt(index)
                                            onBudgetsChanged()
                                            refresh()
                                        }
                                    }
                                )
                            )
                            true
                        }
                    }
                    val rowTop = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    rowTop.addView(TextView(context).apply {
                        text = budget.name.ifBlank { budget.category }
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    rowTop.addView(TextView(context).apply {
                        text = "›"
                        textSize = 20f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    })
                    card.addView(rowTop)

                    val rowBody = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(10), 0, 0)
                    }
                    val ringBox = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(14) }
                    }
                    ringBox.addView(BudgetRingView(context).apply {
                        setProgress(usedPct.coerceIn(0, 100), "", spent > budget.limitMinor)
                    }, FrameLayout.LayoutParams(-1, -1))
                    ringBox.addView(TextView(context).apply {
                        text = emoji
                        textSize = 18f
                        gravity = Gravity.CENTER
                        background = IconColorPickerHelper.badgeDrawable(accent)
                        layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
                    })

                    val statsCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    fun miniRow(lbl: String, v: String, danger: Boolean = false) = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(2), 0, dp(2))
                        addView(TextView(context).apply {
                            text = lbl
                            textSize = 12f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        addView(TextView(context).apply {
                            text = v
                            textSize = 13f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(context, if (danger) R.color.rss_expense else R.color.rss_text))
                        })
                    }
                    statsCol.addView(miniRow("Budget", CurrencyManager.formatMinor(context, budget.limitMinor)))
                    statsCol.addView(miniRow("Expenses", CurrencyManager.formatMinor(context, spent)))
                    statsCol.addView(miniRow("Remaining", CurrencyManager.formatMinor(context, rem), rem < 0L))

                    rowBody.addView(ringBox)
                    rowBody.addView(statsCol)
                    card.addView(rowBody)
                    categoryBudgetList.addView(card)
                }
            }

            // Monthly vertical bar chart
            val limitMajor = BigDecimal.valueOf(totalLimitMinor, 2).toDouble()
            val bars = monthlyExpenses().map { (month, spent) ->
                BudgetBarChartView.Bar(month, spent, limitMajor)
            }
            barChart.setBars(bars)
        }

        refresh()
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
            collapseRangeDp = 88,
            extraTopGapDp = 6
        )
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        val budgetFab = TextView(context).apply {
            text = "+"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Add budget"
            tag = "smart_budgets_add_button"
            elevation = dp(6).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.getColorTheme(context).accent)
            }
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(20), dp(22))
            }
            setOnClickListener { openBudgetEditor() }
        }
        page.addView(budgetFab)
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays?.add(page)
    }
}
