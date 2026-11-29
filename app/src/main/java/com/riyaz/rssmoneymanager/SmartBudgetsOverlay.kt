package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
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
    val limitMinor: Long
)

/**
 * Full-screen Smart Budgets screen matching the uploaded "Smart Budgets" reference:
 * - Header with back chevron, centered "Budget", and add button
 * - Hero Overall Budget card with circular BudgetRingView, Budget/Remaining/Daily avg metrics
 * - Category budget section with "+" button and individual category ring cards
 * - Monthly Budget vs Spending vertical bar chart card with "All categories >" yellow pill
 */
object SmartBudgetsOverlay {

    fun show(
        context: Context,
        root: ViewGroup,
        budgets: MutableList<BudgetRecord>,
        categoryNames: List<String>,
        expenseForCategory: (String) -> Long,
        monthlyExpenses: () -> List<Pair<String, Double>>,
        onBudgetsChanged: () -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val page = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            elevation = 28f
            isClickable = true
            isFocusable = true
        }
        val scroll = ScrollView(context).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(28))
        }

        // Top Bar
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(48))
        }
        val backBtn = TextView(context).apply {
            text = "‹"
            textSize = 32f
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(14), dp(4))
            isClickable = true
            contentDescription = "Back"
            setOnClickListener { root.removeView(page) }
        }
        val titleView = TextView(context).apply {
            text = "Budget"
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val topAddBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_square_plus)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = true
            contentDescription = "Add budget"
        }
        toolbar.addView(backBtn)
        toolbar.addView(titleView)
        toolbar.addView(topAddBtn)
        content.addView(toolbar)

        val monthLabel = SimpleDateFormat("MMM", Locale.getDefault()).format(Calendar.getInstance().time) + " ▾"

        // Overall Budget Hero Card
        val heroCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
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
        val overallBudgetVal = TextView(context).apply { textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(ContextCompat.getColor(context, R.color.rss_text)) }
        val overallRemainingVal = TextView(context).apply { textSize = 15f; setTextColor(ContextCompat.getColor(context, R.color.rss_text)) }
        val overallDailyVal = TextView(context).apply { textSize = 15f; setTextColor(ContextCompat.getColor(context, R.color.rss_text)) }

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
        content.addView(heroCard)

        // Category Budget Section Header
        val catHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(8) }
        }
        catHeader.addView(TextView(context).apply {
            text = "Category budget"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val catAddBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_square_plus)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setPadding(dp(6), dp(6), dp(6), dp(6))
            isClickable = true
            contentDescription = "Add category budget"
        }
        catHeader.addView(catAddBtn)
        content.addView(catHeader)

        val categoryBudgetList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(categoryBudgetList)

        // Monthly Bar Chart Card (Matching Smart Budgets Bottom Card)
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

        fun openBudgetEditor(existing: BudgetRecord? = null, editIndex: Int = -1) {
            val form = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(10), dp(22), 0)
            }
            val nameInput = EditText(context).apply {
                hint = "Budget name"
                setText(existing?.name ?: "")
                setSingleLine(true)
            }
            val catOptions = listOf("Overall") + categoryNames
            val catInput = AutoCompleteTextView(context).apply {
                hint = "Category"
                setText(existing?.category ?: "Overall", false)
                setAdapter(ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, catOptions))
                setOnClickListener { showDropDown() }
            }
            val limitInput = EditText(context).apply {
                hint = "Monthly limit"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(existing?.limitMinor?.let { BigDecimal.valueOf(it, 2).toPlainString() } ?: "")
                setSingleLine(true)
            }
            form.addView(nameInput)
            form.addView(catInput)
            form.addView(limitInput)

            val builder = MaterialAlertDialogBuilder(context)
                .setTitle(if (existing == null) "Add Budget" else "Edit Budget")
                .setView(form)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ ->
                    val chosenCat = catInput.text.toString().trim().ifEmpty { "Overall" }
                    val chosenName = nameInput.text.toString().trim().ifEmpty { "$chosenCat Budget" }
                    val limitMinor = CurrencyManager.parseMinor(limitInput.text.toString())
                    if (limitMinor <= 0L) {
                        Snackbar.make(root, "Enter a valid budget limit", Snackbar.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val record = BudgetRecord(chosenName, chosenCat, limitMinor)
                    if (editIndex >= 0 && editIndex < budgets.size) {
                        budgets[editIndex] = record
                    } else {
                        budgets.add(record)
                    }
                    onBudgetsChanged()
                    refresh()
                }
            if (editIndex >= 0) {
                builder.setNeutralButton("Delete") { _, _ ->
                    budgets.removeAt(editIndex)
                    onBudgetsChanged()
                    refresh()
                }
            }
            builder.show()
        }

        topAddBtn.setOnClickListener { openBudgetEditor() }
        catAddBtn.setOnClickListener { openBudgetEditor() }
        heroCard.setOnClickListener {
            val idx = budgets.indexOfFirst { it.category.equals("Overall", true) }
            if (idx >= 0) openBudgetEditor(budgets[idx], idx)
            else openBudgetEditor(BudgetRecord("Monthly Overall", "Overall", 0L), -1)
        }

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
            overallRing.setProgress(pct.coerceIn(0, 100), "${pct.coerceAtMost(999)}%", totalLimitMinor > 0L && totalSpentMinor > totalLimitMinor)
            overallBudgetVal.text = if (totalLimitMinor > 0L) "${CurrencyManager.formatMinor(context, totalLimitMinor)} ✎" else "Set budget ✎"
            overallRemainingVal.text = CurrencyManager.formatMinor(context, remainingMinor)
            overallRemainingVal.setTextColor(
                ContextCompat.getColor(context, if (remainingMinor < 0L) R.color.rss_expense else R.color.rss_text)
            )
            overallDailyVal.text = CurrencyManager.formatMinor(context, dailyAvgMinor)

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
                    val badge = CategoryIconHelper.badgeForCategory(budget.category)

                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        isClickable = true
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                        setOnClickListener { openBudgetEditor(budget, realIndex) }
                    }
                    val rowTop = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    rowTop.addView(TextView(context).apply {
                        text = budget.category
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
                        text = badge.emoji
                        textSize = 20f
                        gravity = Gravity.CENTER
                    }, FrameLayout.LayoutParams(-1, -1))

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
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
    }
}
