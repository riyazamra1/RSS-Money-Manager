package com.riyaz.rssmoneymanager

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Switch
import androidx.core.content.ContextCompat
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Full-screen feature screens with colorful live previews, Icon Pickers, and Color Pickers:
 * 1. Savings Goals (ONGOING | ACHIEVE tabs, Goal Detail with Deposit History, Full-screen Set/Edit Goal)
 * 2. Debt Tracking (Full-screen list + Full-screen Add/Edit Debt)
 * 3. Recurring Schedules (Full-screen list + Full-screen Add/Edit Recurring Schedule with RecurringPickerBottomSheet)
 */
object FeatureScreensOverlay {

    private val integrationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun simpleWatcher(onChanged: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = onChanged()
        override fun afterTextChanged(s: Editable?) = Unit
    }

    private fun minorToPlain(minor: Long): String =
        if (minor <= 0L) "" else BigDecimal.valueOf(minor, 2).stripTrailingZeros().toPlainString()

    private fun installStickyHeaderStage(
        context: Context,
        handle: IconColorPickerHelper.FullScreenOverlayHandle,
        normalCard: View,
        compactCard: View,
        pinnedTopBar: View? = null,
        collapseRangeDp: Int = 84,
        bottomPaddingDp: Int = 90
    ): ScrollView {
        fun dp(v: Int) = IconColorPickerHelper.dp(context, v)
        val scroll = handle.content.parent as ScrollView
        val outer = scroll.parent as LinearLayout
        val insertIndex = outer.indexOfChild(scroll).coerceAtLeast(0)
        outer.removeView(scroll)

        pinnedTopBar?.let { topBar ->
            (topBar.parent as? ViewGroup)?.removeView(topBar)
            outer.addView(topBar, insertIndex)
        }

        val stage = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        scroll.layoutParams = FrameLayout.LayoutParams(-1, -1)
        handle.content.setPadding(
            handle.content.paddingLeft,
            dp(12),
            handle.content.paddingRight,
            dp(bottomPaddingDp)
        )
        stage.addView(scroll)

        val stickyHeader = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            setPadding(dp(16), dp(10), dp(16), dp(4))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        }
        normalCard.layoutParams = FrameLayout.LayoutParams(-1, -2)
        compactCard.layoutParams = FrameLayout.LayoutParams(-1, -2)
        compactCard.visibility = View.GONE
        stickyHeader.addView(normalCard)
        stickyHeader.addView(compactCard)
        stage.addView(stickyHeader)

        outer.addView(stage)
        GlobalStickyHeaderHelper.attachOverlayStickySwap(
            scroll = scroll,
            scrollContent = handle.content,
            stickyHeader = stickyHeader,
            normalCard = normalCard,
            compactCard = compactCard,
            collapseRangeDp = collapseRangeDp,
            extraTopGapDp = 6
        )
        return scroll
    }

    // =========================================================================
    // 1. SAVINGS GOALS (ONGOING | ACHIEVE + GOAL DETAIL + ADD/EDIT GOAL)
    // =========================================================================

    fun showSavingsGoalsScreen(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        goals: MutableList<SavingsGoalRecord>,
        formatMinor: (Long) -> String,
        parseMinor: (String) -> Long,
        onGoalsChanged: () -> Unit
    ) {
        fun dp(v: Int) = IconColorPickerHelper.dp(context, v)
        var selectedTab = "ONGOING" // "ONGOING" or "ACHIEVE"
        lateinit var refreshList: () -> Unit
        lateinit var openGoalEditor: (SavingsGoalRecord?, Int) -> Unit
        lateinit var openGoalDetail: (Int) -> Unit

        fun formatGoalMinor(goal: SavingsGoalRecord?, minor: Long): String {
            val c = goal?.currencyCode?.let { CurrencyManager.findByCode(it) }
            return if (c != null) CurrencyManager.formatMinorWithCurrency(context, minor, c) else formatMinor(minor)
        }

        fun actionChip(label: String, tint: String, onClick: () -> Unit): TextView =
            TextView(context).apply {
                text = label
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(tint))
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor(tint).let { Color.argb(24, Color.red(it), Color.green(it), Color.blue(it)) })
                    setStroke(dp(1), Color.argb(70, Color.red(Color.parseColor(tint)), Color.green(Color.parseColor(tint)), Color.blue(Color.parseColor(tint))))
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }

        val handle = IconColorPickerHelper.openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = "Goal",
            screenTag = "savings_goals_fullscreen",
            slideMenuKey = "goals"
        )

        // ONGOING | ACHIEVE top tab bar (pinned above sticky summary stage)
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(46))
        }
        val ongoingTab = TextView(context).apply {
            text = "ONGOING"
            textSize = 13f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
        }
        val achieveTab = TextView(context).apply {
            text = "ACHIEVE"
            textSize = 13f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
        }
        tabRow.addView(ongoingTab)
        tabRow.addView(achieveTab)

        fun styleTabs() {
            val activeBlue = ThemeManager.getColorTheme(context).accent
            val muted = ContextCompat.getColor(context, R.color.rss_muted)
            val surface = ContextCompat.getColor(context, R.color.rss_surface)
            val ongoingActive = selectedTab == "ONGOING"
            ongoingTab.setTextColor(if (ongoingActive) Color.WHITE else muted)
            ongoingTab.setBackgroundColor(if (ongoingActive) activeBlue else surface)
            ongoingTab.setTypeface(null, if (ongoingActive) Typeface.BOLD else Typeface.NORMAL)

            achieveTab.setTextColor(if (!ongoingActive) Color.WHITE else muted)
            achieveTab.setBackgroundColor(if (!ongoingActive) activeBlue else surface)
            achieveTab.setTypeface(null, if (!ongoingActive) Typeface.BOLD else Typeface.NORMAL)
        }

        // Summary Progress Card (Normal & Compact Sticky)
        val summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val summaryTitle = TextView(context).apply {
            text = "Total Saved Progress"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        }
        val summaryAmount = TextView(context).apply {
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            setPadding(0, dp(4), 0, dp(8))
        }
        val summaryBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(-1, dp(8))
        }
        val summarySub = TextView(context).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            setPadding(0, dp(6), 0, 0)
        }
        summaryCard.addView(summaryTitle)
        summaryCard.addView(summaryAmount)
        summaryCard.addView(summaryBar)
        summaryCard.addView(summarySub)

        val compactSummaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val compactLeftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        compactLeftCol.addView(TextView(context).apply {
            text = "TOTAL SAVED"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        })
        val compactSummaryAmount = TextView(context).apply {
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            maxLines = 1
        }
        val compactSummaryMeta = TextView(context).apply {
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            maxLines = 1
        }
        compactLeftCol.addView(compactSummaryAmount)
        compactLeftCol.addView(compactSummaryMeta)
        val compactPctPill = TextView(context).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ThemeManager.getColorTheme(context).accent)
            }
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
        }
        compactSummaryCard.addView(compactLeftCol)
        compactSummaryCard.addView(compactPctPill)

        val goalsScroll = installStickyHeaderStage(
            context = context,
            handle = handle,
            normalCard = summaryCard,
            compactCard = compactSummaryCard,
            pinnedTopBar = tabRow,
            collapseRangeDp = 80,
            bottomPaddingDp = 92
        )

        ongoingTab.setOnClickListener { selectedTab = "ONGOING"; styleTabs(); goalsScroll.scrollTo(0, 0); refreshList() }
        achieveTab.setOnClickListener { selectedTab = "ACHIEVE"; styleTabs(); goalsScroll.scrollTo(0, 0); refreshList() }
        SwipeTabNavigator.registerOverlaySwipe(
            overlayRoot = handle.page,
            tabCount = 2,
            selectedIndexProvider = { if (selectedTab == "ONGOING") 0 else 1 },
            onTabSelected = { nextIndex ->
                selectedTab = if (nextIndex == 0) "ONGOING" else "ACHIEVE"
                styleTabs()
                goalsScroll.scrollTo(0, 0)
                refreshList()
            }
        )
        SwipeTabNavigator.attachOptionBar(
            bar = tabRow,
            selectedIndexProvider = { if (selectedTab == "ONGOING") 0 else 1 },
            tabCount = 2
        ) { nextIndex ->
            selectedTab = if (nextIndex == 0) "ONGOING" else "ACHIEVE"
            styleTabs()
            goalsScroll.scrollTo(0, 0)
            refreshList()
        }
        styleTabs()

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        handle.content.addView(listContainer)

        // Floating Blue Circular + FAB (matching 015250)
        val fabAdd = TextView(context).apply {
            text = "+"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            tag = "savings_goals_add_button"
            contentDescription = "Add Goal"
            isClickable = true
            isFocusable = true
            elevation = dp(6).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.getColorTheme(context).accent)
            }
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(20), dp(22))
            }
            setOnClickListener { openGoalEditor(null, -1) }
        }
        handle.page.addView(fabAdd)

        openGoalDetail = { realIndex ->
            if (realIndex !in goals.indices) {
                refreshList()
            } else {
                val g = goals[realIndex]
                val detailHandle = IconColorPickerHelper.openFullScreenOverlay(
                    context = context,
                    root = root,
                    activeOverlays = activeOverlays,
                    title = g.name,
                    screenTag = "goal_detail_fullscreen",
                    slideMenuKey = "goals",
                    rightActionLabel = "✎ Edit",
                    rightActionTag = "goal_detail_edit_button",
                    onRightAction = {
                        activeOverlays.lastOrNull()?.let { top ->
                            activeOverlays.remove(top)
                            root.removeView(top)
                        }
                        openGoalEditor(g, realIndex)
                    },
                    elevationDp = 32f
                )

                val detailCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(16), dp(16), dp(16), dp(16))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
                }

                val targetHeader = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
                }
                val (emoji, accent) = IconColorPickerHelper.resolveIconAndColor(g.icon, g.color, "🎯", CategoryIconHelper.COLOR_PALETTE[5])
                targetHeader.addView(TextView(context).apply {
                    text = emoji
                    textSize = 24f
                    gravity = Gravity.CENTER
                    background = IconColorPickerHelper.badgeDrawable(accent)
                    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) }
                })
                val headCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val targetTitle = TextView(context).apply {
                    textSize = 17f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                }
                val targetSub = TextView(context).apply {
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                }
                headCol.addView(targetTitle)
                headCol.addView(targetSub)
                targetHeader.addView(headCol)
                val deleteBtn = TextView(context).apply {
                    text = "🗑"
                    textSize = 20f
                    gravity = Gravity.CENTER
                    isClickable = true
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                    setOnClickListener {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Goal?",
                            "Remove \"${g.name}\" and its goal details?",
                            "Delete", danger = true
                        ) {
                            if (realIndex in goals.indices) {
                                goals.removeAt(realIndex)
                                onGoalsChanged()
                                refreshList()
                            }
                            detailHandle.dismiss()
                        }
                    }
                }
                targetHeader.addView(deleteBtn)
                detailCard.addView(targetHeader)

                // Saved | Remain two-column stats (matching 015243)
                val savedRemainRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
                }
                val savedVal = TextView(context).apply {
                    textSize = 17f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                }
                val remainVal = TextView(context).apply {
                    textSize = 17f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                }
                fun colStat(lbl: String, vView: TextView) = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    addView(TextView(context).apply {
                        text = lbl
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    })
                    addView(vView)
                }
                savedRemainRow.addView(colStat("Saved", savedVal))
                savedRemainRow.addView(colStat("Remain", remainVal))
                detailCard.addView(savedRemainRow)

                // Wide Progress bar with centered percentage text (matching 015243)
                val progressFrame = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, dp(26)).apply { bottomMargin = dp(14) }
                }
                val detailBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 10000
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                    progressDrawable = GradientDrawable().apply {
                        cornerRadius = dp(13).toFloat()
                        setColor(Color.parseColor("#E5E7EB"))
                    }
                }
                val barFill = FrameLayout(context)
                val barTrack = FrameLayout(context).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(13).toFloat()
                        setColor(Color.parseColor("#E5E7EB"))
                    }
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                }
                barFill.background = GradientDrawable().apply {
                    cornerRadius = dp(13).toFloat()
                    setColor(ThemeManager.getColorTheme(context).accent)
                }
                val pctOverlay = TextView(context).apply {
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                }
                progressFrame.addView(barTrack)
                progressFrame.addView(barFill)
                progressFrame.addView(pctOverlay)
                detailCard.addView(progressFrame)

                val depositBtn = TextView(context).apply {
                    text = "+ Deposit"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        cornerRadius = dp(24).toFloat()
                        setColor(ThemeManager.getColorTheme(context).accent)
                    }
                    layoutParams = LinearLayout.LayoutParams(-1, dp(46))
                }
                detailCard.addView(depositBtn)
                val withdrawBtn = TextView(context).apply {
                    text = "− Withdraw"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ThemeManager.getColorTheme(context).accent)
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        cornerRadius = dp(24).toFloat()
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(1), ThemeManager.getColorTheme(context).accent)
                    }
                    layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) }
                }
                detailCard.addView(withdrawBtn)

                var refreshDetail: () -> Unit = {}
                var suppressGoalSwitch = false
                val goalWalletSwitchRow = Switch(context).apply {
                    text = "Update Wallet & Transactions: ${if (g.updateWalletAndTransactions) "ON" else "OFF"}"
                    textSize = 13.5f
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    isChecked = g.updateWalletAndTransactions
                    layoutParams = LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) }
                    setOnCheckedChangeListener { _, checked ->
                        if (suppressGoalSwitch) return@setOnCheckedChangeListener
                        val curGoal = goals.getOrNull(realIndex) ?: g
                        if (checked && WalletIntegrationHelper.resolveRealWallet(context, curGoal.walletName) == null) {
                            WalletIntegrationHelper.promptWalletSelection(
                                context = context,
                                root = root,
                                activeOverlays = activeOverlays,
                                assignedWallet = curGoal.walletName,
                                title = "Select Wallet for \"${curGoal.name}\"",
                                onSelected = { picked ->
                                    curGoal.walletName = picked
                                    curGoal.updateWalletAndTransactions = true
                                    text = "Update Wallet & Transactions: ON"
                                    onGoalsChanged()
                                    refreshDetail()
                                    refreshList()
                                },
                                onCanceled = {
                                    suppressGoalSwitch = true
                                    isChecked = false
                                    suppressGoalSwitch = false
                                    text = "Update Wallet & Transactions: OFF"
                                }
                            )
                        } else {
                            curGoal.updateWalletAndTransactions = checked
                            text = "Update Wallet & Transactions: ${if (checked) "ON" else "OFF"}"
                            onGoalsChanged()
                            refreshDetail()
                            refreshList()
                        }
                    }
                }
                detailCard.addView(goalWalletSwitchRow)

                val compactDetailCard = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                }
                compactDetailCard.addView(TextView(context).apply {
                    text = emoji
                    textSize = 17f
                    gravity = Gravity.CENTER
                    background = IconColorPickerHelper.badgeDrawable(accent)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) }
                })
                val compactDetailCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val compactGoalSavedText = TextView(context).apply {
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    maxLines = 1
                }
                val compactGoalSubText = TextView(context).apply {
                    textSize = 11.5f
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    maxLines = 1
                }
                compactDetailCol.addView(compactGoalSavedText)
                compactDetailCol.addView(compactGoalSubText)
                val compactDepositBtn = TextView(context).apply {
                    text = "+ Deposit"
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(ThemeManager.getColorTheme(context).accent)
                    }
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
                    setOnClickListener { depositBtn.performClick() }
                }
                compactDetailCard.addView(compactDetailCol)
                compactDetailCard.addView(compactDepositBtn)

                installStickyHeaderStage(
                    context = context,
                    handle = detailHandle,
                    normalCard = detailCard,
                    compactCard = compactDetailCard,
                    collapseRangeDp = 96,
                    bottomPaddingDp = 28
                )

                // Keep withdrawals separate from legacy deposit records for safe backward compatibility.
                fun withdrawalPrefsKey(goal: SavingsGoalRecord): String =
                    "goal_withdrawals_" + goal.name.trim().lowercase(Locale.ROOT) + "_" + goal.currencyCode.uppercase(Locale.ROOT)
                fun loadWithdrawals(goal: SavingsGoalRecord): JSONArray = runCatching {
                    context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                        .getString(withdrawalPrefsKey(goal), "[]")?.let(::JSONArray) ?: JSONArray()
                }.getOrDefault(JSONArray())

                detailHandle.content.addView(IconColorPickerHelper.sectionLabel(context, "Goal Activity History"))
                val historyContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                detailHandle.content.addView(historyContainer)

                refreshDetail = fun() {
                    val curGoal = goals.getOrNull(realIndex) ?: return
                    val rem = (curGoal.targetMinor - curGoal.currentMinor).coerceAtLeast(0L)
                    val pctFloat = if (curGoal.targetMinor > 0L) {
                        ((curGoal.currentMinor.toDouble() / curGoal.targetMinor.toDouble()) * 100.0).coerceIn(0.0, 100.0)
                    } else 0.0
                    targetTitle.text = "Target: ${formatGoalMinor(curGoal, curGoal.targetMinor)}"
                    targetSub.text = buildString {
                        if (curGoal.targetDate.isNotBlank()) append("Due ${curGoal.targetDate}")
                        if (curGoal.achievedDate.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append("Achieved ${curGoal.achievedDate}")
                        }
                        if (isNotEmpty()) append(" • ")
                        if (curGoal.updateWalletAndTransactions) {
                            append("Wallet: ${curGoal.walletName.ifBlank { "Select on action" }}")
                        } else {
                            append("Wallet sync: OFF")
                        }
                    }
                    savedVal.text = formatGoalMinor(curGoal, curGoal.currentMinor)
                    remainVal.text = formatGoalMinor(curGoal, rem)
                    pctOverlay.text = String.format(Locale.US, "%.2f%%", pctFloat)
                    pctOverlay.setTextColor(if (pctFloat >= 45.0) Color.WHITE else ContextCompat.getColor(context, R.color.rss_text))
                    compactGoalSavedText.text = "${formatGoalMinor(curGoal, curGoal.currentMinor)} / ${formatGoalMinor(curGoal, curGoal.targetMinor)}"
                    compactGoalSubText.text = "${String.format(Locale.US, "%.1f%%", pctFloat)} • Remain ${formatGoalMinor(curGoal, rem)}"
                    progressFrame.post {
                        val w = progressFrame.width
                        if (w > 0) {
                            val fillW = ((w * pctFloat) / 100.0).toInt().coerceIn(if (pctFloat > 0) dp(24) else 0, w)
                            barFill.layoutParams = FrameLayout.LayoutParams(fillW, -1)
                        }
                    }

                    historyContainer.removeAllViews()
                    val withdrawalHistory = loadWithdrawals(curGoal)
                    for (withdrawalIndex in withdrawalHistory.length() - 1 downTo 0) {
                        val event = withdrawalHistory.optJSONObject(withdrawalIndex) ?: continue
                        val amount = event.optLong("amountMinor", 0L)
                        val whenText = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
                            .format(Date(event.optLong("timestampMillis", 0L)))
                        historyContainer.addView(TextView(context).apply {
                            text = "− ${formatGoalMinor(curGoal, amount)}  •  $whenText" +
                                event.optString("note").takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                            textSize = 13f
                            setTextColor(Color.rgb(220, 80, 80))
                            setBackgroundResource(R.drawable.surface_card)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
                        })
                    }
                    if (curGoal.deposits.isEmpty() && curGoal.currentMinor > 0L) {
                        historyContainer.addView(TextView(context).apply {
                            text = "🐷  Initial / Saved Balance • ${formatGoalMinor(curGoal, curGoal.currentMinor)}"
                            textSize = 13f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            setBackgroundResource(R.drawable.surface_card)
                            setPadding(dp(14), dp(14), dp(14), dp(14))
                        })
                    } else if (curGoal.deposits.isEmpty()) {
                        historyContainer.addView(TextView(context).apply {
                            text = "No deposits recorded yet. Tap \"+ Deposit\" above."
                            textSize = 13f
                            gravity = Gravity.CENTER
                            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                            setBackgroundResource(R.drawable.surface_card)
                            setPadding(dp(16), dp(22), dp(16), dp(22))
                        })
                    } else {
                        val dayFmt = SimpleDateFormat("dd", Locale.getDefault())
                        val dowFmt = SimpleDateFormat("EEEE\nMMM yyyy", Locale.getDefault())
                        curGoal.deposits.sortedByDescending { it.timestampMillis }.forEach { dep ->
                            val rowCard = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                setBackgroundResource(R.drawable.surface_card)
                                setPadding(dp(14), dp(12), dp(14), dp(12))
                                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                            }
                            val dateHdr = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                            }
                            val dt = Date(dep.timestampMillis)
                            dateHdr.addView(TextView(context).apply {
                                text = dayFmt.format(dt)
                                textSize = 22f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                                setPadding(0, 0, dp(8), 0)
                            })
                            dateHdr.addView(TextView(context).apply {
                                text = dowFmt.format(dt)
                                textSize = 11f
                                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                            })
                            dateHdr.addView(TextView(context).apply {
                                text = formatGoalMinor(curGoal, dep.amountMinor)
                                textSize = 14f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            })
                            rowCard.addView(dateHdr)

                            val depLine = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                            }
                            depLine.addView(TextView(context).apply {
                                text = "🐷"
                                textSize = 18f
                                gravity = Gravity.CENTER
                                background = IconColorPickerHelper.badgeDrawable(ThemeManager.getColorTheme(context).accent)
                                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) }
                            })
                            depLine.addView(TextView(context).apply {
                                text = dep.note.ifBlank { "Deposit" }
                                textSize = 14f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                            })
                            depLine.addView(TextView(context).apply {
                                text = formatGoalMinor(curGoal, dep.amountMinor)
                                textSize = 14f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(ThemeManager.getColorTheme(context).accent)
                            })
                            rowCard.addView(depLine)

                            val depositActions = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER
                                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                            }
                            fun depositActionChip(label: String, tint: String, onClick: () -> Unit): TextView =
                                TextView(context).apply {
                                    text = label
                                    textSize = 11.5f
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(Color.parseColor(tint))
                                    gravity = Gravity.CENTER
                                    background = GradientDrawable().apply {
                                        shape = GradientDrawable.RECTANGLE
                                        cornerRadius = dp(14).toFloat()
                                        setColor(Color.argb(24, Color.red(Color.parseColor(tint)), Color.green(Color.parseColor(tint)), Color.blue(Color.parseColor(tint))))
                                    }
                                    layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                                        marginStart = dp(3); marginEnd = dp(3)
                                    }
                                    isClickable = true
                                    isFocusable = true
                                    setOnClickListener { onClick() }
                                }
                            depositActions.addView(depositActionChip("View", String.format(Locale.US, "#%06X", 0xFFFFFF and ThemeManager.getColorTheme(context).accent)) {
                                val detail = "Amount: ${formatGoalMinor(curGoal, dep.amountMinor)}\nDate: ${SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault()).format(Date(dep.timestampMillis))}\nNote: ${dep.note.ifBlank { "Deposit" }}"
                                IconColorPickerHelper.showActionInfo(context, "🐷", "Goal Deposit", detail)
                            })
                            depositActions.addView(depositActionChip("Edit", "#7C3AED") {
                                val amountInput = IconColorPickerHelper.styledEditText(
                                    context, "Deposit amount", minorToPlain(dep.amountMinor),
                                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                                )
                                val noteInput = IconColorPickerHelper.styledEditText(context, "Note (optional)", dep.note)
                                lateinit var editOverlay: IconColorPickerHelper.FullScreenOverlayHandle
                                editOverlay = IconColorPickerHelper.openFullScreenOverlay(
                                    context = context,
                                    root = root,
                                    activeOverlays = activeOverlays,
                                    title = "Edit Goal Deposit",
                                    screenTag = "goal_deposit_edit_fullscreen",
                                    elevationDp = 42f,
                                    bottomButtonLabel = "Save Deposit",
                                    onBottomButton = {
                                        val newAmount = parseMinor(amountInput.text.toString())
                                        val allowedMax = (curGoal.targetMinor - curGoal.currentMinor + dep.amountMinor).coerceAtLeast(dep.amountMinor)
                                        val depositIndex = curGoal.deposits.indexOfFirst { it.id == dep.id }
                                        if (newAmount <= 0L || newAmount > allowedMax || depositIndex < 0) {
                                            android.widget.Toast.makeText(context, "Enter an amount within the goal's remaining limit.", android.widget.Toast.LENGTH_LONG).show()
                                        } else {
                                            val updatedNote = noteInput.text.toString().trim()
                                            val applyEdit: (String) -> Unit = { savedMarker ->
                                                curGoal.currentMinor = curGoal.currentMinor - dep.amountMinor + newAmount
                                                curGoal.deposits[depositIndex] = dep.copy(
                                                    amountMinor = newAmount,
                                                    note = updatedNote,
                                                    linkedTxMarker = savedMarker.ifBlank { dep.linkedTxMarker }
                                                )
                                                if (!curGoal.isAchieved()) curGoal.achievedDate = ""
                                                if (curGoal.isAchieved() && curGoal.achievedDate.isBlank()) {
                                                    curGoal.achievedDate = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                                                }
                                                onGoalsChanged()
                                                refreshDetail()
                                                refreshList()
                                                editOverlay.dismiss()
                                            }
                                            if (dep.linkedTxMarker.isNotBlank() && dep.walletName.isNotBlank()) {
                                                integrationScope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        WalletIntegrationHelper.recordGoalDepositTransaction(
                                                            context = context.applicationContext,
                                                            dao = AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                            goalName = curGoal.name,
                                                            depositId = dep.id,
                                                            amountMinor = newAmount,
                                                            goalCurrencyCode = curGoal.currencyCode,
                                                            walletName = dep.walletName,
                                                            note = updatedNote,
                                                            timestampMillis = dep.timestampMillis,
                                                            updateIfExists = true
                                                        )
                                                    }
                                                    applyEdit(dep.linkedTxMarker)
                                                }
                                            } else {
                                                applyEdit(dep.linkedTxMarker)
                                            }
                                        }
                                    }
                                )
                                val card = LinearLayout(context).apply {
                                    orientation = LinearLayout.VERTICAL
                                    setBackgroundResource(R.drawable.surface_card)
                                    setPadding(dp(16), dp(14), dp(16), dp(14))
                                    addView(IconColorPickerHelper.sectionLabel(context, "Deposit Amount"))
                                    addView(amountInput)
                                    addView(IconColorPickerHelper.sectionLabel(context, "Note (optional)"))
                                    addView(noteInput)
                                }
                                editOverlay.content.addView(card)
                            })
                            depositActions.addView(depositActionChip("Duplicate", "#059669") {
                                IconColorPickerHelper.showActionConfirm(
                                    context, "📄", "Duplicate Deposit?",
                                    "Copy this deposit amount into the goal history?",
                                    "Duplicate", danger = false
                                ) {
                                    val room = (curGoal.targetMinor - curGoal.currentMinor).coerceAtLeast(0L)
                                    if (room < dep.amountMinor) {
                                        android.widget.Toast.makeText(context, "There isn't enough remaining goal balance for this duplicate deposit.", android.widget.Toast.LENGTH_LONG).show()
                                    } else {
                                        val dupId = java.util.UUID.randomUUID().toString()
                                        val dupNote = "${dep.note.ifBlank { "Deposit" }} (Copy)"
                                        val dupTs = System.currentTimeMillis()
                                        val saveDup: (String, String, Long, String, Long) -> Unit = { wName, marker, wAmt, cCode, rate ->
                                            curGoal.deposits.add(dep.copy(
                                                id = dupId,
                                                timestampMillis = dupTs,
                                                note = dupNote,
                                                walletName = wName,
                                                linkedTxMarker = marker,
                                                walletAmountMinor = wAmt,
                                                currencyCode = cCode,
                                                exchangeRateToLkrScaled = rate
                                            ))
                                            curGoal.currentMinor = Math.addExact(curGoal.currentMinor, dep.amountMinor)
                                            if (curGoal.isAchieved() && curGoal.achievedDate.isBlank()) {
                                                curGoal.achievedDate = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                                            }
                                            onGoalsChanged()
                                            refreshDetail()
                                            refreshList()
                                        }
                                        if (curGoal.updateWalletAndTransactions) {
                                            WalletIntegrationHelper.promptWalletSelection(
                                                context = context,
                                                root = root,
                                                activeOverlays = activeOverlays,
                                                assignedWallet = curGoal.walletName.ifBlank { dep.walletName },
                                                title = "Select Wallet for \"${curGoal.name}\" Deposit",
                                                onSelected = { resolvedWallet ->
                                                    integrationScope.launch {
                                                        val (savedTx, _) = withContext(Dispatchers.IO) {
                                                            WalletIntegrationHelper.recordGoalDepositTransaction(
                                                                context = context.applicationContext,
                                                                dao = AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                                goalName = curGoal.name,
                                                                depositId = dupId,
                                                                amountMinor = dep.amountMinor,
                                                                goalCurrencyCode = curGoal.currencyCode,
                                                                walletName = resolvedWallet,
                                                                note = dupNote,
                                                                timestampMillis = dupTs
                                                            )
                                                        }
                                                        saveDup(
                                                            resolvedWallet,
                                                            WalletIntegrationHelper.goalDepositMarker(dupId),
                                                            savedTx.amount,
                                                            savedTx.currencyCode,
                                                            savedTx.exchangeRateToLkrScaled
                                                        )
                                                    }
                                                }
                                            )
                                        } else {
                                            saveDup("", "", 0L, curGoal.currencyCode, 0L)
                                        }
                                    }
                                }
                            })
                            depositActions.addView(depositActionChip("Delete", "#EF4444") {
                                IconColorPickerHelper.showActionConfirm(
                                    context, "🗑️", "Delete Deposit?",
                                    "Remove ${formatGoalMinor(curGoal, dep.amountMinor)} from “${curGoal.name}”?",
                                    "Delete", danger = true
                                ) {
                                    val removeRecord = {
                                        val depositIndex = curGoal.deposits.indexOfFirst { it.id == dep.id }
                                        if (depositIndex >= 0) {
                                            curGoal.deposits.removeAt(depositIndex)
                                            curGoal.currentMinor = (curGoal.currentMinor - dep.amountMinor).coerceAtLeast(0L)
                                            if (!curGoal.isAchieved()) curGoal.achievedDate = ""
                                            onGoalsChanged()
                                            refreshDetail()
                                            refreshList()
                                        }
                                    }
                                    val marker = dep.linkedTxMarker.ifBlank { "" }
                                    if (marker.isNotBlank()) {
                                        integrationScope.launch {
                                            withContext(Dispatchers.IO) {
                                                WalletIntegrationHelper.deleteTransactionByMarker(
                                                    AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                    marker
                                                )
                                            }
                                            removeRecord()
                                        }
                                    } else {
                                        removeRecord()
                                    }
                                }
                            })
                            rowCard.addView(depositActions)
                            historyContainer.addView(rowCard)
                        }
                    }
                }

                withdrawBtn.setOnClickListener {
                    val amtInput = IconColorPickerHelper.styledEditText(
                        context, "Withdrawal amount", "",
                        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    )
                    val noteInput = IconColorPickerHelper.styledEditText(context, "Note (optional)", "")
                    lateinit var withdrawOverlay: IconColorPickerHelper.FullScreenOverlayHandle
                    withdrawOverlay = IconColorPickerHelper.openFullScreenOverlay(
                        context = context,
                        root = root,
                        activeOverlays = activeOverlays,
                        title = "Withdraw from ${g.name}",
                        screenTag = "goal_withdraw_fullscreen",
                        elevationDp = 42f,
                        bottomButtonLabel = "Withdraw",
                        onBottomButton = {
                            val amount = parseMinor(amtInput.text.toString())
                            val curGoal = goals.getOrNull(realIndex) ?: g
                            val note = noteInput.text.toString().trim()
                            if (amount <= 0L) {
                                android.widget.Toast.makeText(context, "Enter a withdrawal amount greater than zero.", android.widget.Toast.LENGTH_SHORT).show()
                            } else if (amount > curGoal.currentMinor) {
                                android.widget.Toast.makeText(context, "Withdrawal exceeds the available goal balance.", android.widget.Toast.LENGTH_LONG).show()
                            } else {
                                val withdrawalId = java.util.UUID.randomUUID().toString()
                                val ts = System.currentTimeMillis()
                                val applyWithdrawal: (String, String) -> Unit = { wName, marker ->
                                    val history = loadWithdrawals(curGoal)
                                    history.put(JSONObject().apply {
                                        put("id", withdrawalId)
                                        put("amountMinor", amount)
                                        put("timestampMillis", ts)
                                        put("note", note)
                                        if (wName.isNotBlank()) put("walletName", wName)
                                        if (marker.isNotBlank()) put("linkedTxMarker", marker)
                                    })
                                    context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                                        .edit().putString(withdrawalPrefsKey(curGoal), history.toString()).apply()
                                    curGoal.currentMinor = Math.subtractExact(curGoal.currentMinor, amount)
                                    if (!curGoal.isAchieved()) curGoal.achievedDate = ""
                                    onGoalsChanged()
                                    refreshDetail()
                                    refreshList()
                                    withdrawOverlay.dismiss()
                                }
                                if (curGoal.updateWalletAndTransactions) {
                                    WalletIntegrationHelper.promptWalletSelection(
                                        context = context,
                                        root = root,
                                        activeOverlays = activeOverlays,
                                        assignedWallet = curGoal.walletName,
                                        title = "Select Wallet for \"${curGoal.name}\" Withdrawal",
                                        onSelected = { resolvedWallet ->
                                            integrationScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    WalletIntegrationHelper.recordGoalWithdrawalTransaction(
                                                        context = context.applicationContext,
                                                        dao = AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                        goalName = curGoal.name,
                                                        withdrawalId = withdrawalId,
                                                        amountMinor = amount,
                                                        goalCurrencyCode = curGoal.currencyCode,
                                                        walletName = resolvedWallet,
                                                        note = note,
                                                        timestampMillis = ts
                                                    )
                                                }
                                                applyWithdrawal(resolvedWallet, WalletIntegrationHelper.goalWithdrawMarker(withdrawalId))
                                            }
                                        }
                                    )
                                } else {
                                    applyWithdrawal("", "")
                                }
                            }
                        }
                    )
                    withdrawOverlay.content.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        addView(TextView(context).apply {
                            text = "Available goal balance: ${formatGoalMinor(g, g.currentMinor)}"
                            textSize = 13.5f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                            setPadding(0, 0, 0, dp(8))
                        })
                        addView(IconColorPickerHelper.sectionLabel(context, "Withdrawal Amount"))
                        addView(amtInput)
                        addView(IconColorPickerHelper.sectionLabel(context, "Note (optional)"))
                        addView(noteInput)
                    })
                }

                depositBtn.setOnClickListener {
                    val amtInput = IconColorPickerHelper.styledEditText(
                        context, "Deposit amount", "",
                        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    )
                    val noteInput = IconColorPickerHelper.styledEditText(
                        context, "Note (optional)", ""
                    )
                    lateinit var depositOverlay: IconColorPickerHelper.FullScreenOverlayHandle
                    depositOverlay = IconColorPickerHelper.openFullScreenOverlay(
                        context = context,
                        root = root,
                        activeOverlays = activeOverlays,
                        title = "Deposit to ${g.name}",
                        screenTag = "goal_deposit_fullscreen",
                        elevationDp = 42f,
                        bottomButtonLabel = "Deposit",
                        onBottomButton = {
                            val curGoal = goals.getOrNull(realIndex) ?: g
                            val add = parseMinor(amtInput.text.toString())
                            val note = noteInput.text.toString().trim()
                            val remaining = (curGoal.targetMinor - curGoal.currentMinor).coerceAtLeast(0L)
                            if (add <= 0L) {
                                android.widget.Toast.makeText(context, "Enter a deposit amount greater than zero.", android.widget.Toast.LENGTH_SHORT).show()
                            } else if (add > remaining) {
                                android.widget.Toast.makeText(
                                    context,
                                    "Deposit exceeds the remaining goal amount: " + formatGoalMinor(curGoal, remaining),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            } else {
                                val depositId = java.util.UUID.randomUUID().toString()
                                val ts = System.currentTimeMillis()
                                val applyDeposit: (String, String, Long, String, Long) -> Unit = { wName, marker, wAmt, cCode, rate ->
                                    curGoal.currentMinor = Math.addExact(curGoal.currentMinor, add)
                                    curGoal.deposits.add(
                                        GoalDepositRecord(
                                            id = depositId,
                                            amountMinor = add,
                                            timestampMillis = ts,
                                            note = note,
                                            walletName = wName,
                                            linkedTxMarker = marker,
                                            walletAmountMinor = wAmt,
                                            currencyCode = cCode,
                                            exchangeRateToLkrScaled = rate
                                        )
                                    )
                                    if (curGoal.isAchieved() && curGoal.achievedDate.isBlank()) {
                                        curGoal.achievedDate = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                                    }
                                    onGoalsChanged()
                                    refreshDetail()
                                    refreshList()
                                    depositOverlay.dismiss()
                                }
                                if (curGoal.updateWalletAndTransactions) {
                                    WalletIntegrationHelper.promptWalletSelection(
                                        context = context,
                                        root = root,
                                        activeOverlays = activeOverlays,
                                        assignedWallet = curGoal.walletName,
                                        title = "Select Wallet for \"${curGoal.name}\" Deposit",
                                        onSelected = { resolvedWallet ->
                                            integrationScope.launch {
                                                val (savedTx, _) = withContext(Dispatchers.IO) {
                                                    WalletIntegrationHelper.recordGoalDepositTransaction(
                                                        context = context.applicationContext,
                                                        dao = AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                        goalName = curGoal.name,
                                                        depositId = depositId,
                                                        amountMinor = add,
                                                        goalCurrencyCode = curGoal.currencyCode,
                                                        walletName = resolvedWallet,
                                                        note = note,
                                                        timestampMillis = ts
                                                    )
                                                }
                                                applyDeposit(
                                                    resolvedWallet,
                                                    WalletIntegrationHelper.goalDepositMarker(depositId),
                                                    savedTx.amount,
                                                    savedTx.currencyCode,
                                                    savedTx.exchangeRateToLkrScaled
                                                )
                                            }
                                        }
                                    )
                                } else {
                                    applyDeposit("", "", 0L, curGoal.currencyCode, 0L)
                                }
                            }
                        }
                    )
                    depositOverlay.content.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        addView(IconColorPickerHelper.sectionLabel(context, "Deposit Amount"))
                        addView(amtInput)
                        addView(IconColorPickerHelper.sectionLabel(context, "Note (optional)"))
                        addView(noteInput)
                    })
                }

                refreshDetail()
            }
        }

        openGoalEditor = { existing, editIndex ->
            val defaultColor = CategoryIconHelper.COLOR_PALETTE[5]
            var chosenIcon = existing?.icon?.ifBlank { "🎯" } ?: "🎯"
            var chosenColor = if (existing != null && existing.color != 0) existing.color else defaultColor
            var chosenCurrency = existing?.currencyCode?.ifBlank {
                CurrencyManager.getSelectedCurrency(context).code
            } ?: CurrencyManager.getSelectedCurrency(context).code

            lateinit var submitGoal: () -> Unit

            val editor = IconColorPickerHelper.openFullScreenOverlay(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                title = if (existing == null) "Set Savings Goal" else "Edit Savings Goal",
                screenTag = "goal_editor_fullscreen",
                slideMenuKey = "goals",
                rightActionLabel = if (existing != null) "Delete" else null,
                rightActionTag = "goal_editor_delete_button",
                onRightAction = {
                    if (existing != null) {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Goal?",
                            "Remove \"${existing.name}\" and its saved progress?",
                            "Delete", danger = true
                        ) {
                            if (editIndex in goals.indices) {
                                goals.removeAt(editIndex)
                                onGoalsChanged()
                                refreshList()
                            }
                            activeOverlays.lastOrNull()?.let { top ->
                                activeOverlays.remove(top)
                                root.removeView(top)
                            }
                        }
                    }
                },
                bottomButtonLabel = if (existing == null) "Save Goal" else "Update Goal",
                bottomButtonTag = "goal_editor_save_button",
                onBottomButton = { submitGoal() },
                elevationDp = 36f
            )

            val formCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Goal Name"))
            val nameInput = IconColorPickerHelper.styledEditText(
                context, "e.g., Emergency Fund, Travel, Bike", existing?.name ?: ""
            )
            formCard.addView(nameInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Amount"))
            val targetInput = IconColorPickerHelper.styledEditText(
                context, "0.00", minorToPlain(existing?.targetMinor ?: 0L),
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
            formCard.addView(targetInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Already Saved"))
            val currentInput = IconColorPickerHelper.styledEditText(
                context, "0.00", minorToPlain(existing?.currentMinor ?: 0L),
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
            formCard.addView(currentInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Target Date"))
            val dateInput = IconColorPickerHelper.styledEditText(
                context, "Tap to pick target date", existing?.targetDate ?: "", InputType.TYPE_CLASS_TEXT
            ).apply {
                isFocusable = false
                setOnClickListener {
                    val cal = Calendar.getInstance()
                    DatePickerDialog(context, { _, y, m, d ->
                        val picked = Calendar.getInstance().apply { set(y, m, d) }
                        setText(SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(picked.time))
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
            }
            formCard.addView(dateInput)

            lateinit var refreshPreview: () -> Unit

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Currency"))
            val initialCur = CurrencyManager.findByCode(chosenCurrency) ?: CurrencyManager.getSelectedCurrency(context)
            val currencySelector = TextView(context).apply {
                text = "${initialCur.code} - ${initialCur.symbol} ▾"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(4) }
                isClickable = true
                setOnClickListener {
                    val all = CurrencyManager.SUPPORTED_CURRENCIES
                    val labels = all.map { "${it.code} (${it.symbol}) — ${it.name}" }
                    val idx = all.indexOfFirst { it.code.equals(chosenCurrency, true) }.coerceAtLeast(0)
                    IconColorPickerHelper.openSingleChoiceOverlay(
                        context = context,
                        root = root,
                        activeOverlays = activeOverlays,
                        title = "Goal Currency",
                        items = labels,
                        selectedIndex = idx,
                        onSelected = { which ->
                            val picked = all[which]
                            chosenCurrency = picked.code
                            text = "${picked.code} - ${picked.symbol} ▾"
                            refreshPreview()
                        }
                    )
                }
            }
            formCard.addView(currencySelector)

            var updateWalletEnabled = existing?.updateWalletAndTransactions ?: false
            var chosenGoalWallet = existing?.walletName.orEmpty()
            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Wallet Integration"))
            val goalWalletSwitch = Switch(context).apply {
                text = "Update Wallet & Transactions: ${if (updateWalletEnabled) "ON" else "OFF"}"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                isChecked = updateWalletEnabled
                layoutParams = LinearLayout.LayoutParams(-1, dp(48))
            }
            val goalWalletSelector = TextView(context).apply {
                text = chosenGoalWallet.ifBlank { "Select Wallet ▾" }
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(4) }
                isClickable = true
                setOnClickListener {
                    CategoryWalletPickerHelper.showWalletPicker(context, root, activeOverlays, chosenGoalWallet, anchor = this@apply) { picked ->
                        chosenGoalWallet = picked
                        text = "$picked ▾"
                    }
                }
            }
            goalWalletSelector.visibility = if (updateWalletEnabled) View.VISIBLE else View.GONE
            goalWalletSwitch.setOnCheckedChangeListener { _, checked ->
                updateWalletEnabled = checked
                goalWalletSwitch.text = "Update Wallet & Transactions: ${if (checked) "ON" else "OFF"}"
                goalWalletSelector.visibility = if (checked) View.VISIBLE else View.GONE
            }
            formCard.addView(goalWalletSwitch)
            formCard.addView(goalWalletSelector)
            formCard.addView(TextView(context).apply {
                text = "When ON, deposits create Expense transactions (debit wallet) and withdrawals create Income transactions (credit wallet)."
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(0, dp(2), 0, dp(6))
            })

            editor.content.addView(formCard)

            val updatePreview = IconColorPickerHelper.attachLivePreviewAndPickers(
                context = context,
                parent = editor.content,
                starterIcons = IconColorPickerHelper.GOAL_ICONS,
                initialIcon = chosenIcon,
                initialColor = chosenColor,
                initialTitle = existing?.name?.ifBlank { "My Savings Goal" } ?: "My Savings Goal",
                initialSubtitle = if (existing != null) {
                    "${formatGoalMinor(existing, existing.currentMinor)} / ${formatGoalMinor(existing, existing.targetMinor)}"
                } else "Target: ${formatMinor(0L)}",
                initialRightBadge = if (existing != null && existing.targetMinor > 0L) {
                    "${((existing.currentMinor.toDouble() / existing.targetMinor.toDouble()) * 100.0).toInt().coerceIn(0, 100)}%"
                } else "0%",
                onSelectionChanged = { icon, color ->
                    chosenIcon = icon
                    chosenColor = color
                }
            )

            refreshPreview = {
                val n = nameInput.text.toString().trim().ifEmpty { "My Savings Goal" }
                val t = parseMinor(targetInput.text.toString())
                val c = parseMinor(currentInput.text.toString()).coerceAtLeast(0L)
                val pct = if (t > 0L) ((c.toDouble() / t.toDouble()) * 100.0).toInt().coerceIn(0, 100) else 0
                val curObj = CurrencyManager.findByCode(chosenCurrency)
                val fmtT = if (curObj != null) CurrencyManager.formatMinorWithCurrency(context, t, curObj) else formatMinor(t)
                val fmtC = if (curObj != null) CurrencyManager.formatMinorWithCurrency(context, c, curObj) else formatMinor(c)
                val datePart = dateInput.text.toString().trim().let { if (it.isNotEmpty()) " • $it" else "" }
                updatePreview(n, "$fmtC / $fmtT$datePart", "$pct%")
            }

            nameInput.addTextChangedListener(simpleWatcher { refreshPreview() })
            targetInput.addTextChangedListener(simpleWatcher { refreshPreview() })
            currentInput.addTextChangedListener(simpleWatcher { refreshPreview() })
            dateInput.addTextChangedListener(simpleWatcher { refreshPreview() })

            submitGoal = {
                val n = nameInput.text.toString().trim()
                val t = parseMinor(targetInput.text.toString())
                val c = parseMinor(currentInput.text.toString()).coerceAtLeast(0L)
                if (n.isEmpty() || t <= 0L) {
                    Snackbar.make(root, "Please enter a goal name and valid target amount", Snackbar.LENGTH_SHORT).show()
                } else {
                    val persistGoal: (String) -> Unit = { resolvedWallet ->
                        val savedMinor = c.coerceAtMost(t)
                        val achievedDt = if (savedMinor >= t) {
                            existing?.achievedDate?.ifBlank {
                                SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                            } ?: SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                        } else ""
                        val updated = SavingsGoalRecord(
                            id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                            name = n,
                            targetMinor = t,
                            currentMinor = savedMinor,
                            targetDate = dateInput.text.toString().trim(),
                            icon = chosenIcon,
                            color = chosenColor,
                            currencyCode = chosenCurrency,
                            achievedDate = achievedDt,
                            deposits = existing?.deposits?.toMutableList() ?: mutableListOf(),
                            walletName = if (updateWalletEnabled) resolvedWallet else chosenGoalWallet,
                            updateWalletAndTransactions = updateWalletEnabled
                        )
                        if (editIndex in goals.indices) {
                            goals[editIndex] = updated
                        } else {
                            goals.add(0, updated)
                        }
                        onGoalsChanged()
                        refreshList()
                        editor.dismiss()
                        Snackbar.make(root, "Saved goal \"$n\"!", Snackbar.LENGTH_SHORT).show()
                    }
                    if (updateWalletEnabled) {
                        WalletIntegrationHelper.promptWalletSelection(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            assignedWallet = chosenGoalWallet,
                            title = "Select Wallet for \"$n\"",
                            onSelected = { resolved -> persistGoal(resolved) }
                        )
                    } else {
                        persistGoal("")
                    }
                }
            }
        }

        refreshList = {
            val totalSaved = goals.sumOf { it.currentMinor }
            val totalTarget = goals.sumOf { it.targetMinor }
            val overallPct = if (totalTarget > 0L) {
                ((totalSaved.toDouble() / totalTarget.toDouble()) * 100.0).toInt().coerceIn(0, 100)
            } else 0
            summaryAmount.text = "${formatMinor(totalSaved)} / ${formatMinor(totalTarget)}"
            summaryBar.progress = overallPct
            summaryBar.progressTintList = ColorStateList.valueOf(ThemeManager.getColorTheme(context).accent)
            val achievedCount = goals.count { it.isAchieved() }
            val ongoingCount = goals.size - achievedCount
            summarySub.text = "$ongoingCount ongoing • $achievedCount achieved • $overallPct% overall"

            compactSummaryAmount.text = "${formatMinor(totalSaved)} / ${formatMinor(totalTarget)}"
            compactSummaryMeta.text = "$ongoingCount ongoing • $achievedCount achieved"
            compactPctPill.text = "$overallPct%"
            (compactPctPill.background as? GradientDrawable)?.setColor(ThemeManager.getColorTheme(context).accent)

            listContainer.removeAllViews()
            val indexedFiltered = goals.mapIndexed { idx, g -> idx to g }.filter { (_, g) ->
                if (selectedTab == "ACHIEVE") g.isAchieved() else !g.isAchieved()
            }
            if (indexedFiltered.isEmpty()) {
                listContainer.addView(TextView(context).apply {
                    text = if (selectedTab == "ACHIEVE") {
                        "No achieved goals yet.\nComplete a savings goal to celebrate it here!"
                    } else {
                        "No ongoing goals.\nTap the blue + button to start saving."
                    }
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.surface_card)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    setPadding(dp(20), dp(34), dp(20), dp(34))
                })
            } else {
                indexedFiltered.forEach { (realIdx, g) ->
                    val (emoji, accent) = IconColorPickerHelper.resolveIconAndColor(
                        g.icon, g.color, "🎯", CategoryIconHelper.COLOR_PALETTE[realIdx % CategoryIconHelper.COLOR_PALETTE.size]
                    )
                    val pct = if (g.targetMinor > 0L) {
                        ((g.currentMinor.toDouble() / g.targetMinor.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                    } else 0
                    val rem = (g.targetMinor - g.currentMinor).coerceAtLeast(0L)

                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(14), dp(14), dp(14), dp(12))
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                        setOnClickListener { openGoalDetail(realIdx) }
                        setOnLongClickListener {
                            IconColorPickerHelper.openOptionsOverlay(
                                context = context,
                                root = root,
                                activeOverlays = activeOverlays,
                                title = g.name,
                                options = listOf(
                                    "View" to { openGoalDetail(realIdx) },
                                    "Edit" to { openGoalEditor(g, realIdx) },
                                    "Duplicate" to {
                                        var copyName = "${g.name} (Copy)"
                                        var copyNumber = 2
                                        while (goals.any { it.name.equals(copyName, true) }) {
                                            copyName = "${g.name} (Copy $copyNumber)"
                                            copyNumber++
                                        }
                                        goals.add(0, g.copy(id = java.util.UUID.randomUUID().toString(), name = copyName, currentMinor = 0L, achievedDate = "", deposits = mutableListOf()))
                                        selectedTab = "ONGOING"
                                        styleTabs()
                                        onGoalsChanged()
                                        refreshList()
                                    },
                                    "Delete" to {
                                        IconColorPickerHelper.showActionConfirm(
                                            context, "🗑️", "Delete Goal?",
                                            "“${g.name}” and its saved progress will be removed.",
                                            "Delete", danger = true
                                        ) {
                                            val currentIndex = goals.indexOfFirst { it.name.equals(g.name, true) }
                                            if (currentIndex >= 0) goals.removeAt(currentIndex)
                                            onGoalsChanged()
                                            refreshList()
                                        }
                                    }
                                )
                            )
                            true
                        }
                    }

                    val header = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    header.addView(TextView(context).apply {
                        text = emoji
                        textSize = 20f
                        gravity = Gravity.CENTER
                        background = IconColorPickerHelper.badgeDrawable(accent)
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
                    })
                    val titleCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    titleCol.addView(TextView(context).apply {
                        text = g.name
                        textSize = 16f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    })
                    val subLine = if (g.isAchieved() && g.achievedDate.isNotBlank()) {
                        "Achieved date ${g.achievedDate}"
                    } else if (g.targetDate.isNotBlank()) {
                        "Target date ${g.targetDate}"
                    } else {
                        "${formatGoalMinor(g, g.currentMinor)} / ${formatGoalMinor(g, g.targetMinor)}"
                    }
                    titleCol.addView(TextView(context).apply {
                        text = subLine
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    })
                    header.addView(titleCol)
                    header.addView(TextView(context).apply {
                        text = formatGoalMinor(g, g.targetMinor)
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    })
                    card.addView(header)

                    card.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100
                        progress = pct
                        progressTintList = ColorStateList.valueOf(ThemeManager.getColorTheme(context).accent)
                        layoutParams = LinearLayout.LayoutParams(-1, dp(7)).apply {
                            topMargin = dp(10)
                            bottomMargin = dp(6)
                        }
                    })

                    val footer = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    footer.addView(TextView(context).apply {
                        text = if (rem > 0L) "Saved ${formatGoalMinor(g, g.currentMinor)} ($pct%)" else "🎉 Achieved!"
                        textSize = 12f
                        setTypeface(null, if (rem == 0L) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(if (rem == 0L) ContextCompat.getColor(context, R.color.rss_income) else ContextCompat.getColor(context, R.color.rss_muted))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    footer.addView(TextView(context).apply {
                        text = "Details ›"
                        textSize = 12f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ThemeManager.getColorTheme(context).accent)
                    })
                    card.addView(footer)

                    val actionRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                    }
                    actionRow.addView(actionChip("View", String.format(Locale.US, "#%06X", 0xFFFFFF and ThemeManager.getColorTheme(context).accent)) { openGoalDetail(realIdx) })
                    actionRow.addView(actionChip("Edit", "#7C3AED") { openGoalEditor(g, realIdx) })
                    actionRow.addView(actionChip("Duplicate", "#059669") {
                        var copyName = "${g.name} (Copy)"
                        var copyNumber = 2
                        while (goals.any { it.name.equals(copyName, true) }) {
                            copyName = "${g.name} (Copy $copyNumber)"
                            copyNumber++
                        }
                        val copied = g.copy(
                            id = java.util.UUID.randomUUID().toString(),
                            name = copyName,
                            currentMinor = 0L,
                            achievedDate = "",
                            deposits = mutableListOf()
                        )
                        goals.add(0, copied)
                        selectedTab = "ONGOING"
                        styleTabs()
                        onGoalsChanged()
                        refreshList()
                    })
                    actionRow.addView(actionChip("Delete", "#EF4444") {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Goal?",
                            "“${g.name}” and its saved progress will be removed.",
                            "Delete", danger = true
                        ) {
                            if (realIdx in goals.indices) {
                                goals.removeAt(realIdx)
                                onGoalsChanged()
                                refreshList()
                            }
                        }
                    })
                    card.addView(actionRow)
                    listContainer.addView(card)
                }
            }
        }

        refreshList()
    }

    // =========================================================================
    // 2. DEBT TRACKING (FULL SCREEN LIST + FULL SCREEN ADD / EDIT DEBT)
    // =========================================================================

    fun showDebtTrackingScreen(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        formatMinor: (Long) -> String,
        parseMinor: (String) -> Long,
        onDebtsChanged: () -> Unit
    ) {
        fun dp(v: Int) = IconColorPickerHelper.dp(context, v)
        val debtManager = DebtManager.getInstance(context)
        lateinit var refreshList: () -> Unit
        lateinit var openDebtEditor: (Debt?) -> Unit

        val handle = IconColorPickerHelper.openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = "Debt Tracking",
            screenTag = "debt_tracking_fullscreen",
            slideMenuKey = "debts",
            showBackButton = false
        )

        val summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val lentText = TextView(context).apply {
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.rss_income))
            setTypeface(null, Typeface.BOLD)
        }
        val borrowedText = TextView(context).apply {
            textSize = 14f
            setPadding(0, dp(4), 0, dp(6))
            setTextColor(ContextCompat.getColor(context, R.color.rss_expense))
            setTypeface(null, Typeface.BOLD)
        }
        val netText = TextView(context).apply {
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        }
        summaryCard.addView(lentText)
        summaryCard.addView(borrowedText)
        summaryCard.addView(netText)

        val compactSummaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val compactLeftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        compactLeftCol.addView(TextView(context).apply {
            text = "DEBT NET BALANCE"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        })
        val compactFlowLabel = TextView(context).apply {
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            maxLines = 1
        }
        compactLeftCol.addView(compactFlowLabel)
        val compactNetText = TextView(context).apply {
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
        }
        compactSummaryCard.addView(compactLeftCol)
        compactSummaryCard.addView(compactNetText)

        val debtFilterOptions = listOf("ALL", "LENT", "BORROWED", "SETTLED")
        var selectedDebtFilter = "ALL"
        val debtFilterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(42))
        }
        val debtFilterTabs = debtFilterOptions.map { filterName ->
            TextView(context).apply {
                text = filterName
                textSize = 11.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            }.also { debtFilterRow.addView(it) }
        }
        fun styleDebtFilterTabs() {
            val activeAccent = ThemeManager.getColorTheme(context).accent
            val muted = ContextCompat.getColor(context, R.color.rss_muted)
            val surface = ContextCompat.getColor(context, R.color.rss_surface)
            debtFilterOptions.forEachIndexed { idx, opt ->
                val tab = debtFilterTabs[idx]
                val active = opt == selectedDebtFilter
                tab.setTextColor(if (active) Color.WHITE else muted)
                tab.setBackgroundColor(if (active) activeAccent else surface)
                tab.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        val debtScroll = installStickyHeaderStage(
            context = context,
            handle = handle,
            normalCard = summaryCard,
            compactCard = compactSummaryCard,
            pinnedTopBar = debtFilterRow,
            collapseRangeDp = 76,
            bottomPaddingDp = 92
        )
        debtFilterOptions.forEachIndexed { idx, opt ->
            debtFilterTabs[idx].setOnClickListener {
                selectedDebtFilter = opt
                styleDebtFilterTabs()
                debtScroll.scrollTo(0, 0)
                refreshList()
            }
        }
        SwipeTabNavigator.registerOverlaySwipe(
            overlayRoot = handle.page,
            tabCount = debtFilterOptions.size,
            selectedIndexProvider = { debtFilterOptions.indexOf(selectedDebtFilter).coerceAtLeast(0) },
            onTabSelected = { nextIdx ->
                selectedDebtFilter = debtFilterOptions[nextIdx]
                styleDebtFilterTabs()
                debtScroll.scrollTo(0, 0)
                refreshList()
            }
        )
        SwipeTabNavigator.attachOptionBar(
            bar = debtFilterRow,
            selectedIndexProvider = { debtFilterOptions.indexOf(selectedDebtFilter).coerceAtLeast(0) },
            tabCount = debtFilterOptions.size
        ) { nextIdx ->
            selectedDebtFilter = debtFilterOptions[nextIdx]
            styleDebtFilterTabs()
            debtScroll.scrollTo(0, 0)
            refreshList()
        }
        styleDebtFilterTabs()

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        handle.content.addView(listContainer)
        val debtFab = TextView(context).apply {
            text = "+"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Add Debt"
            tag = "debt_tracking_add_button"
            elevation = dp(6).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.getColorTheme(context).accent)
            }
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(20), dp(22))
            }
            setOnClickListener { openDebtEditor(null) }
        }
        handle.page.addView(debtFab)

        openDebtEditor = { existing ->
            var chosenType = existing?.type?.takeIf { it.equals("Borrowed", true) } ?: "Lent"
            var chosenIcon = existing?.icon?.ifBlank { if (chosenType == "Lent") "🤝" else "💸" } ?: "🤝"
            var chosenColor = existing?.color?.takeIf { it != 0 }
                ?: if (chosenType == "Lent") Color.parseColor("#10B981") else Color.parseColor("#EF4444")

            lateinit var submitDebt: () -> Unit

            val editor = IconColorPickerHelper.openFullScreenOverlay(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                title = if (existing == null) "Add Debt / Loan" else "Edit Debt / Loan",
                screenTag = "debt_editor_fullscreen",
                slideMenuKey = "debts",
                showBackButton = false,
                rightActionLabel = if (existing != null) "Delete" else null,
                rightActionTag = "debt_editor_delete_button",
                onRightAction = {
                    if (existing != null) {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Debt?",
                            "Remove the record for \"${existing.personName}\"?",
                            "Delete", danger = true
                        ) {
                            integrationScope.launch {
                                withContext(Dispatchers.IO) {
                                    WalletIntegrationHelper.deleteDebtLinkedTransactions(
                                        AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                        existing
                                    )
                                }
                                debtManager.deleteDebt(existing.id)
                                onDebtsChanged()
                                refreshList()
                                activeOverlays.lastOrNull()?.let { top ->
                                    activeOverlays.remove(top)
                                    root.removeView(top)
                                }
                            }
                        }
                    }
                },
                bottomButtonLabel = if (existing == null) "Save Debt" else "Update Debt",
                bottomButtonTag = "debt_editor_save_button",
                onBottomButton = { submitDebt() },
                elevationDp = 36f
            )

            val formCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Debt Type"))
            lateinit var refreshPreview: () -> Unit
            formCard.addView(
                IconColorPickerHelper.buildOptionChips(
                    context = context,
                    options = listOf("Lent" to "🤝 Lent (Owed to me)", "Borrowed" to "💸 Borrowed (I owe)"),
                    initialValue = chosenType
                ) { selected ->
                    chosenType = selected
                    refreshPreview()
                }
            )

            var chosenWallet = existing?.walletName.orEmpty()
            var dontUseWallet = existing?.dontUseWallet ?: true
            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Wallet Integration"))
            val updateWalletSwitch = Switch(context).apply {
                text = "Update Wallet & Transactions: ${if (!dontUseWallet) "ON" else "OFF"}"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                isChecked = !dontUseWallet
                layoutParams = LinearLayout.LayoutParams(-1, dp(48))
            }
            val walletSelector = TextView(context).apply {
                text = chosenWallet.ifBlank { "Select Wallet ▾" }
                textSize = 15f; setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL; setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
                isClickable = true
                setOnClickListener {
                    CategoryWalletPickerHelper.showWalletPicker(context, root, activeOverlays, chosenWallet, anchor = this@apply) { picked ->
                        chosenWallet = picked; text = "$picked ▾"
                    }
                }
            }
            walletSelector.visibility = if (dontUseWallet) View.GONE else View.VISIBLE
            updateWalletSwitch.setOnCheckedChangeListener { _, checked ->
                dontUseWallet = !checked
                updateWalletSwitch.text = "Update Wallet & Transactions: ${if (checked) "ON" else "OFF"}"
                walletSelector.visibility = if (checked) View.VISIBLE else View.GONE
            }
            formCard.addView(updateWalletSwitch)
            formCard.addView(walletSelector)
            formCard.addView(TextView(context).apply {
                text = "When ON, Borrowed/Lent entries and repayments automatically update the selected wallet balance and transaction history."
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(0, dp(2), 0, dp(6))
            })

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Person / Entity Name"))
            val personInput = IconColorPickerHelper.styledEditText(
                context, "e.g., Ahmed, Bank Loan, Friend", existing?.personName ?: ""
            )
            formCard.addView(personInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Total Amount"))
            val amountInput = IconColorPickerHelper.styledEditText(
                context, "0.00", minorToPlain(existing?.initialMinor ?: 0L),
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
            formCard.addView(amountInput)

            val remainingInput = if (existing != null) {
                formCard.addView(IconColorPickerHelper.sectionLabel(context, "Remaining Balance"))
                IconColorPickerHelper.styledEditText(
                    context, "0.00", minorToPlain(existing.remainingMinor),
                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                ).also { formCard.addView(it) }
            } else null

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Due Date (optional)"))
            val dueInput = IconColorPickerHelper.styledEditText(
                context, "Tap to pick due date", existing?.dueDate ?: "", InputType.TYPE_CLASS_TEXT
            ).apply {
                setOnClickListener {
                    val cal = Calendar.getInstance()
                    DatePickerDialog(context, { _, y, m, d ->
                        val picked = Calendar.getInstance().apply { set(y, m, d) }
                        setText(SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(picked.time))
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
            }
            formCard.addView(dueInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Notes (optional)"))
            val notesInput = IconColorPickerHelper.styledEditText(
                context, "Short note or agreement", existing?.notes ?: ""
            )
            formCard.addView(notesInput)

            editor.content.addView(formCard)

            val updatePreview = IconColorPickerHelper.attachLivePreviewAndPickers(
                context = context,
                parent = editor.content,
                starterIcons = IconColorPickerHelper.DEBT_ICONS,
                initialIcon = chosenIcon,
                initialColor = chosenColor,
                initialTitle = existing?.personName?.ifBlank { "Person / Entity" } ?: "Person / Entity",
                initialSubtitle = if (chosenType == "Lent") "Lent (Owed to me)" else "Borrowed (I owe)",
                initialRightBadge = formatMinor(existing?.remainingMinor ?: 0L),
                onSelectionChanged = { icon, color ->
                    chosenIcon = icon
                    chosenColor = color
                }
            )

            refreshPreview = {
                val p = personInput.text.toString().trim().ifEmpty { "Person / Entity" }
                val amt = parseMinor((remainingInput ?: amountInput).text.toString())
                val due = dueInput.text.toString().trim().let { if (it.isNotEmpty()) " • Due $it" else "" }
                val label = if (chosenType == "Lent") "Lent (Owed to me)$due" else "Borrowed (I owe)$due"
                updatePreview(p, label, formatMinor(amt))
            }

            personInput.addTextChangedListener(simpleWatcher { refreshPreview() })
            amountInput.addTextChangedListener(simpleWatcher { refreshPreview() })
            remainingInput?.addTextChangedListener(simpleWatcher { refreshPreview() })
            dueInput.addTextChangedListener(simpleWatcher { refreshPreview() })

            submitDebt = {
                val p = personInput.text.toString().trim()
                val initial = parseMinor(amountInput.text.toString())
                if (p.isEmpty() || initial <= 0L) {
                    Snackbar.make(root, "Enter a person/entity name and valid amount", Snackbar.LENGTH_SHORT).show()
                } else {
                    val rem = remainingInput?.let { parseMinor(it.text.toString()).coerceIn(0L, initial) } ?: initial
                    val persistDebt: (String) -> Unit = persistDebt@{ resolvedWallet ->
                        val activeCurrency = existing?.currencyCode?.ifBlank {
                            CurrencyManager.getSelectedCurrency(context).code
                        } ?: CurrencyManager.getSelectedCurrency(context).code
                        if (existing == null) {
                            val newDebt = Debt(
                                personName = p,
                                type = chosenType,
                                initialMinor = initial,
                                remainingMinor = initial,
                                dueDate = dueInput.text.toString().trim(),
                                notes = notesInput.text.toString().trim(),
                                icon = chosenIcon,
                                color = chosenColor,
                                walletName = if (dontUseWallet) "" else resolvedWallet,
                                dontUseWallet = dontUseWallet,
                                currencyCode = activeCurrency,
                                linkedTxMarker = ""
                            )
                            val finalDebt = if (dontUseWallet) newDebt else newDebt.copy(
                                linkedTxMarker = WalletIntegrationHelper.debtCreateMarker(newDebt.id)
                            )
                            if (!dontUseWallet) {
                                integrationScope.launch {
                                    val (savedTx, _) = withContext(Dispatchers.IO) {
                                        WalletIntegrationHelper.recordDebtCreationTransaction(
                                            context = context.applicationContext,
                                            dao = AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                            debt = finalDebt,
                                            walletName = resolvedWallet
                                        )
                                    }
                                    finalDebt.currencyCode = savedTx.currencyCode
                                    finalDebt.exchangeRateToLkrScaled = savedTx.exchangeRateToLkrScaled
                                    debtManager.addDebt(finalDebt)
                                    onDebtsChanged()
                                    refreshList()
                                    editor.dismiss()
                                    Snackbar.make(root, "Saved debt record for \"$p\"!", Snackbar.LENGTH_SHORT).show()
                                }
                            } else {
                                debtManager.addDebt(finalDebt)
                                onDebtsChanged()
                                refreshList()
                                editor.dismiss()
                                Snackbar.make(root, "Saved debt record for \"$p\"!", Snackbar.LENGTH_SHORT).show()
                            }
                        } else {
                            val prevSnapshot = existing.copy(repayments = existing.repayments.toList())
                            val oldMarker = existing.linkedTxMarker.ifBlank { WalletIntegrationHelper.debtCreateMarker(existing.id) }
                            existing.personName = p
                            existing.type = chosenType
                            existing.initialMinor = initial
                            existing.remainingMinor = rem
                            existing.isSettled = rem == 0L
                            existing.dueDate = dueInput.text.toString().trim()
                            existing.notes = notesInput.text.toString().trim()
                            existing.icon = chosenIcon
                            existing.color = chosenColor
                            existing.walletName = if (dontUseWallet) "" else resolvedWallet
                            existing.dontUseWallet = dontUseWallet
                            existing.currencyCode = activeCurrency
                            existing.linkedTxMarker = if (dontUseWallet) "" else oldMarker
                            try {
                                debtManager.updateDebt(existing)
                            } catch (e: IllegalArgumentException) {
                                existing.personName = prevSnapshot.personName
                                existing.type = prevSnapshot.type
                                existing.initialMinor = prevSnapshot.initialMinor
                                existing.remainingMinor = prevSnapshot.remainingMinor
                                existing.isSettled = prevSnapshot.isSettled
                                existing.dueDate = prevSnapshot.dueDate
                                existing.notes = prevSnapshot.notes
                                existing.icon = prevSnapshot.icon
                                existing.color = prevSnapshot.color
                                existing.walletName = prevSnapshot.walletName
                                existing.dontUseWallet = prevSnapshot.dontUseWallet
                                existing.currencyCode = prevSnapshot.currencyCode
                                existing.linkedTxMarker = prevSnapshot.linkedTxMarker
                                Snackbar.make(root, e.message ?: "Unable to update debt record.", Snackbar.LENGTH_LONG).show()
                                return@persistDebt
                            }
                            integrationScope.launch {
                                withContext(Dispatchers.IO) {
                                    val dao = AppDatabase.getInstance(context.applicationContext).transactionDao()
                                    if (dontUseWallet) {
                                        WalletIntegrationHelper.deleteTransactionByMarker(dao, oldMarker)
                                    } else {
                                        WalletIntegrationHelper.recordDebtCreationTransaction(
                                            context = context.applicationContext,
                                            dao = dao,
                                            debt = existing,
                                            walletName = resolvedWallet,
                                            updateIfExists = true
                                        )
                                    }
                                }
                                onDebtsChanged()
                                refreshList()
                                editor.dismiss()
                                Snackbar.make(root, "Saved debt record for \"$p\"!", Snackbar.LENGTH_SHORT).show()
                            }
                        }
                    }
                    if (!dontUseWallet) {
                        WalletIntegrationHelper.promptWalletSelection(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            assignedWallet = chosenWallet,
                            title = "Select Wallet for \"$p\"",
                            onSelected = { resolved -> persistDebt(resolved) }
                        )
                    } else {
                        persistDebt("")
                    }
                }
            }
        }

        refreshList = {
            val totalLent = debtManager.getTotalLentMinor()
            val totalBorrowed = debtManager.getTotalBorrowedMinor()
            val netMinor = totalLent - totalBorrowed
            lentText.text = "🤝 Owed to you (Lent): ${formatMinor(totalLent)}"
            borrowedText.text = "💸 You owe (Borrowed): ${formatMinor(totalBorrowed)}"
            netText.text = "Net Balance: ${formatMinor(netMinor)}"
            compactFlowLabel.text = "Lent ${formatMinor(totalLent)} • Owe ${formatMinor(totalBorrowed)}"
            compactNetText.text = formatMinor(netMinor)
            compactNetText.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (netMinor < 0L) R.color.rss_expense else R.color.rss_text
                )
            )
            onDebtsChanged()

            listContainer.removeAllViews()
            val debts = debtManager.getAllDebts().filter { debt ->
                when (selectedDebtFilter) {
                    "LENT" -> !debt.isSettled && debt.type.equals("Lent", true)
                    "BORROWED" -> !debt.isSettled && debt.type.equals("Borrowed", true)
                    "SETTLED" -> debt.isSettled
                    else -> true
                }
            }
            if (debts.isEmpty()) {
                listContainer.addView(TextView(context).apply {
                    text = if (selectedDebtFilter == "ALL") {
                        "No debts recorded yet.\nTap \"+ Add Debt\" to track lent or borrowed money."
                    } else {
                        "No ${selectedDebtFilter.lowercase(Locale.ROOT)} debts yet."
                    }
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.surface_card)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    setPadding(dp(20), dp(34), dp(20), dp(34))
                })
            } else {
                debts.forEach { debt ->
                    val defaultEmoji = if (debt.type.equals("Lent", true)) "🤝" else "💸"
                    val defaultColor = if (debt.type.equals("Lent", true)) Color.parseColor("#10B981") else Color.parseColor("#EF4444")
                    val (emoji, accent) = IconColorPickerHelper.resolveIconAndColor(debt.icon, debt.color, defaultEmoji, defaultColor)
                    val paidMinor = (debt.initialMinor - debt.remainingMinor).coerceAtLeast(0L)
                    val paidPct = if (debt.initialMinor > 0L) {
                        ((paidMinor.toDouble() / debt.initialMinor.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                    } else 100

                    val openDebtDetail: () -> Unit = {
                        lateinit var detailHandle: IconColorPickerHelper.FullScreenOverlayHandle
                        detailHandle = IconColorPickerHelper.openFullScreenOverlay(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            title = if (debt.type.equals("Lent", true)) "Lent" else "Debt",
                            screenTag = "debt_detail_fullscreen",
                            elevationDp = 38f,
                            rightIconActions = listOf(
                                Triple(R.drawable.ic_action_edit, "Edit") {
                                    detailHandle.dismiss()
                                    openDebtEditor(debt)
                                },
                                Triple(R.drawable.ic_action_delete, "Delete") {
                                    IconColorPickerHelper.showActionConfirm(
                                        context, "🗑️", "Delete Debt?",
                                        "Delete record for \"${debt.personName}\"? This cannot be undone.",
                                        "Delete", danger = true
                                    ) {
                                        integrationScope.launch {
                                            withContext(Dispatchers.IO) {
                                                WalletIntegrationHelper.deleteDebtLinkedTransactions(
                                                    AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                    debt
                                                )
                                            }
                                            debtManager.deleteDebt(debt.id)
                                            onDebtsChanged()
                                            detailHandle.dismiss()
                                            refreshList()
                                        }
                                    }
                                }
                            )
                        )
                        detailHandle.content.setPadding(0, 0, 0, dp(24))
                        val cardSurface = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
                            setPadding(dp(18), dp(20), dp(18), dp(20))
                            layoutParams = LinearLayout.LayoutParams(-1, -2)
                        }
                        val topInfoRow = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) }
                        }
                        topInfoRow.addView(TextView(context).apply {
                            text = emoji
                            textSize = 24f
                            gravity = Gravity.CENTER
                            background = IconColorPickerHelper.badgeDrawable(accent)
                            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(14) }
                        })
                        topInfoRow.addView(TextView(context).apply {
                            text = debt.personName
                            textSize = 22f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        cardSurface.addView(topInfoRow)
                        cardSurface.addView(IconColorPickerHelper.buildDetailRow(context, "Type", if (debt.type.equals("Lent", true)) "Receivable • Lent" else "Payable • Borrowed"))
                        cardSurface.addView(IconColorPickerHelper.buildDetailRow(context, "Original", formatMinor(debt.initialMinor), ContextCompat.getColor(context, if (debt.type.equals("Lent", true)) R.color.rss_income else R.color.rss_expense)))
                        cardSurface.addView(IconColorPickerHelper.buildDetailRow(context, "Remaining", if (debt.isSettled) "SETTLED" else formatMinor(debt.remainingMinor)))
                        cardSurface.addView(IconColorPickerHelper.buildDetailRow(context, "Due Date", debt.dueDate.ifBlank { "Not set" }))
                        cardSurface.addView(IconColorPickerHelper.buildDetailRow(context, "Wallet", if (debt.dontUseWallet) "Not linked" else debt.walletName.ifBlank { "Not selected" }))
                        if (debt.notes.isNotBlank()) {
                            cardSurface.addView(IconColorPickerHelper.buildDetailRow(context, "Notes", debt.notes))
                        }
                        cardSurface.addView(View(context).apply {
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                                topMargin = dp(12); bottomMargin = dp(8)
                            }
                        })
                        var suppressDebtSwitch = false
                        val detailWalletSwitch = Switch(context).apply {
                            text = "Update Wallet & Transactions: ${if (!debt.dontUseWallet) "ON" else "OFF"}"
                            textSize = 14f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            isChecked = !debt.dontUseWallet
                            layoutParams = LinearLayout.LayoutParams(-1, dp(48))
                            setOnCheckedChangeListener { _, checked ->
                                if (suppressDebtSwitch) return@setOnCheckedChangeListener
                                if (checked && WalletIntegrationHelper.resolveRealWallet(context, debt.walletName) == null) {
                                    WalletIntegrationHelper.promptWalletSelection(
                                        context = context,
                                        root = root,
                                        activeOverlays = activeOverlays,
                                        assignedWallet = debt.walletName,
                                        title = "Select Wallet for \"${debt.personName}\"",
                                        onSelected = { picked ->
                                            debt.walletName = picked
                                            debt.dontUseWallet = false
                                            debtManager.updateDebt(debt)
                                            text = "Update Wallet & Transactions: ON"
                                            onDebtsChanged()
                                            refreshList()
                                        },
                                        onCanceled = {
                                            suppressDebtSwitch = true
                                            isChecked = false
                                            suppressDebtSwitch = false
                                            text = "Update Wallet & Transactions: OFF"
                                        }
                                    )
                                } else {
                                    debt.dontUseWallet = !checked
                                    debtManager.updateDebt(debt)
                                    text = "Update Wallet & Transactions: ${if (checked) "ON" else "OFF"}"
                                    onDebtsChanged()
                                    refreshList()
                                }
                            }
                        }
                        cardSurface.addView(detailWalletSwitch)
                        detailHandle.content.addView(cardSurface)
                        val historyCard = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
                            setPadding(dp(18), dp(14), dp(18), dp(16))
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
                        }
                        historyCard.addView(TextView(context).apply {
                            text = "Repayment History"
                            textSize = 13f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                            setPadding(0, 0, 0, dp(8))
                        })
                        val historyText = debt.repayments.sortedByDescending { it.timestampMillis }.joinToString("\n") { repayment ->
                            val date = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(repayment.timestampMillis))
                            val wInfo = if (repayment.walletName.isNotBlank()) " • ${repayment.walletName}" else ""
                            "• $date — ${formatMinor(repayment.amountMinor)}$wInfo${repayment.note.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()}"
                        }.ifBlank { "No repayments recorded" }
                        historyCard.addView(TextView(context).apply {
                            text = historyText
                            textSize = 14.5f
                            setLineSpacing(dp(4).toFloat(), 1.15f)
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                        })
                        detailHandle.content.addView(historyCard)
                    }

                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(14), dp(14), dp(14), dp(12))
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                        setOnClickListener { openDebtDetail() }
                        setOnLongClickListener {
                            IconColorPickerHelper.openOptionsOverlay(
                                context = context,
                                root = root,
                                activeOverlays = activeOverlays,
                                title = debt.personName,
                                options = listOf(
                                    "View" to { openDebtDetail() },
                                    "Edit" to { openDebtEditor(debt) },
                                    "Duplicate" to {
                                        var copyName = "${debt.personName} (Copy)"
                                        var suffix = 2
                                        while (debtManager.getAllDebts().any { it.personName.equals(copyName, true) }) {
                                            copyName = "${debt.personName} (Copy $suffix)"
                                            suffix++
                                        }
                                        debtManager.addDebt(debt.copy(
                                            id = java.util.UUID.randomUUID().toString(),
                                            personName = copyName,
                                            remainingMinor = debt.initialMinor,
                                            isSettled = false,
                                            timestampMillis = System.currentTimeMillis(),
                                            repayments = emptyList(),
                                            linkedTxMarker = ""
                                        ))
                                        onDebtsChanged()
                                        refreshList()
                                    },
                                    "Delete" to {
                                        IconColorPickerHelper.showActionConfirm(
                                            context, "🗑️", "Delete Debt?",
                                            "Delete record for \"${debt.personName}\"? This cannot be undone.",
                                            "Delete", danger = true
                                        ) {
                                            integrationScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    WalletIntegrationHelper.deleteDebtLinkedTransactions(
                                                        AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                        debt
                                                    )
                                                }
                                                debtManager.deleteDebt(debt.id)
                                                onDebtsChanged()
                                                refreshList()
                                            }
                                        }
                                    }
                                )
                            )
                            true
                        }
                    }

                    val topRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    topRow.addView(TextView(context).apply {
                        text = emoji
                        textSize = 20f
                        gravity = Gravity.CENTER
                        background = IconColorPickerHelper.badgeDrawable(accent)
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
                    })
                    val titleCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    titleCol.addView(TextView(context).apply {
                        text = "${debt.personName} • ${debt.type}"
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    })
                    val sub = "Initial: ${formatMinor(debt.initialMinor)}" +
                        if (debt.dueDate.isNotBlank()) " • Due: ${debt.dueDate}" else ""
                    titleCol.addView(TextView(context).apply {
                        text = sub
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    })
                    topRow.addView(titleCol)
                    topRow.addView(TextView(context).apply {
                        text = if (debt.isSettled) "SETTLED" else formatMinor(debt.remainingMinor)
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(if (debt.isSettled) ContextCompat.getColor(context, R.color.rss_income) else accent)
                    })
                    card.addView(topRow)

                    card.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100
                        progress = paidPct
                        progressTintList = ColorStateList.valueOf(accent)
                        layoutParams = LinearLayout.LayoutParams(-1, dp(6)).apply {
                            topMargin = dp(10)
                            bottomMargin = dp(6)
                        }
                    })

                    val actions = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    }
                    if (!debt.isSettled) {
                        actions.addView(TextView(context).apply {
                            text = "＋ Record Repayment"
                            textSize = 12f
                            setTypeface(null, Typeface.BOLD)
                            ThemeManager.applyAccentPill(this)
                            setPadding(dp(12), dp(7), dp(12), dp(7))
                            isClickable = true
                            setOnClickListener {
                                val repayInput = IconColorPickerHelper.styledEditText(
                                    context, "Repayment amount", "",
                                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                                )
                                val repayNoteInput = IconColorPickerHelper.styledEditText(
                                    context, "Note (optional)", "", InputType.TYPE_CLASS_TEXT
                                )
                                lateinit var repayOverlay: IconColorPickerHelper.FullScreenOverlayHandle
                                repayOverlay = IconColorPickerHelper.openFullScreenOverlay(
                                    context = context,
                                    root = root,
                                    activeOverlays = activeOverlays,
                                    title = "Record Repayment",
                                    screenTag = "debt_repayment_fullscreen",
                                    elevationDp = 42f,
                                    bottomButtonLabel = "Record Repayment",
                                    onBottomButton = {
                                        val amt = parseMinor(repayInput.text.toString())
                                        val note = repayNoteInput.text.toString().trim()
                                        if (amt <= 0L || amt > debt.remainingMinor) {
                                            Snackbar.make(repayOverlay.content, "Repayment must be greater than zero and cannot exceed the remaining balance.", Snackbar.LENGTH_LONG).show()
                                        } else if (debt.dontUseWallet) {
                                            if (debtManager.recordRepayment(debt.id, amt, note)) {
                                                onDebtsChanged()
                                                repayOverlay.dismiss()
                                                refreshList()
                                            } else {
                                                Snackbar.make(repayOverlay.content, "Repayment must be greater than zero and cannot exceed the remaining balance.", Snackbar.LENGTH_LONG).show()
                                            }
                                        } else {
                                            WalletIntegrationHelper.promptWalletSelection(
                                                context = context,
                                                root = root,
                                                activeOverlays = activeOverlays,
                                                assignedWallet = debt.walletName,
                                                title = "Select Wallet for Repayment",
                                                onSelected = { resolvedWallet ->
                                                    val repId = java.util.UUID.randomUUID().toString()
                                                    val repMarker = WalletIntegrationHelper.debtRepayMarker(repId)
                                                    val repPreview = DebtRepayment(
                                                        id = repId,
                                                        amountMinor = amt,
                                                        timestampMillis = System.currentTimeMillis(),
                                                        note = note,
                                                        walletName = resolvedWallet,
                                                        linkedTxMarker = repMarker,
                                                        currencyCode = debt.currencyCode,
                                                        exchangeRateToLkrScaled = debt.exchangeRateToLkrScaled
                                                    )
                                                    integrationScope.launch {
                                                        val (savedTx, _) = withContext(Dispatchers.IO) {
                                                            WalletIntegrationHelper.recordDebtRepaymentTransaction(
                                                                context = context.applicationContext,
                                                                dao = AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                                debt = debt,
                                                                repayment = repPreview,
                                                                walletName = resolvedWallet
                                                            )
                                                        }
                                                        val saved = debtManager.recordRepaymentEntry(
                                                            debtId = debt.id,
                                                            repaymentMinor = amt,
                                                            note = note,
                                                            repaymentId = repId,
                                                            walletName = resolvedWallet,
                                                            linkedTxMarker = repMarker,
                                                            currencyCode = savedTx.currencyCode,
                                                            exchangeRateToLkrScaled = savedTx.exchangeRateToLkrScaled
                                                        )
                                                        if (saved == null) {
                                                            withContext(Dispatchers.IO) {
                                                                WalletIntegrationHelper.deleteTransactionByMarker(
                                                                    AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                                                    repMarker
                                                                )
                                                            }
                                                            Snackbar.make(repayOverlay.content, "Repayment could not be recorded.", Snackbar.LENGTH_LONG).show()
                                                        } else {
                                                            onDebtsChanged()
                                                            repayOverlay.dismiss()
                                                            refreshList()
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                )
                                repayOverlay.content.addView(LinearLayout(context).apply {
                                    orientation = LinearLayout.VERTICAL
                                    setBackgroundResource(R.drawable.surface_card)
                                    setPadding(dp(16), dp(14), dp(16), dp(14))
                                    addView(TextView(context).apply {
                                        text = "${debt.personName} • Remaining: ${formatMinor(debt.remainingMinor)}"
                                        textSize = 13.5f
                                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                                        setPadding(0, 0, 0, dp(8))
                                    })
                                    addView(IconColorPickerHelper.sectionLabel(context, "Repayment Amount"))
                                    addView(repayInput)
                                    addView(IconColorPickerHelper.sectionLabel(context, "Note (optional)"))
                                    addView(repayNoteInput)
                                })
                            }
                        })
                    }
                    val actionRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                    }
                    fun actionChip(label: String, colorHex: String, callback: () -> Unit): TextView =
                        TextView(context).apply {
                            text = label
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor(colorHex))
                            gravity = Gravity.CENTER
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = dp(14).toFloat()
                                setColor(Color.argb(24, Color.red(Color.parseColor(colorHex)), Color.green(Color.parseColor(colorHex)), Color.blue(Color.parseColor(colorHex))))
                            }
                            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                                marginStart = dp(3); marginEnd = dp(3)
                            }
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { callback() }
                        }
                    actionRow.addView(actionChip("View", String.format(Locale.US, "#%06X", 0xFFFFFF and ThemeManager.getColorTheme(context).accent)) {
                        openDebtDetail()
                    })
                    actionRow.addView(actionChip("Edit", "#7C3AED") { openDebtEditor(debt) })
                    actionRow.addView(actionChip("Duplicate", "#059669") {
                        val copyDebt = debt.copy(
                            id = java.util.UUID.randomUUID().toString(),
                            personName = if (debt.personName.endsWith("(Copy)")) debt.personName else "${debt.personName} (Copy)",
                            remainingMinor = debt.initialMinor,
                            isSettled = false,
                            timestampMillis = System.currentTimeMillis(),
                            repayments = emptyList(),
                            linkedTxMarker = ""
                        )
                        debtManager.addDebt(copyDebt)
                        onDebtsChanged()
                        refreshList()
                    })
                    actionRow.addView(actionChip("Delete", "#EF4444") {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Debt?",
                            "Delete record for \"${debt.personName}\"? This cannot be undone.",
                            "Delete", danger = true
                        ) {
                            integrationScope.launch {
                                withContext(Dispatchers.IO) {
                                    WalletIntegrationHelper.deleteDebtLinkedTransactions(
                                        AppDatabase.getInstance(context.applicationContext).transactionDao(),
                                        debt
                                    )
                                }
                                debtManager.deleteDebt(debt.id)
                                onDebtsChanged()
                                refreshList()
                            }
                        }
                    })
                    actions.addView(actionRow)
                    card.addView(actions)
                    listContainer.addView(card)
                }
            }
        }

        refreshList()
    }

    // =========================================================================
    // 3. RECURRING SCHEDULES (FULL SCREEN LIST + FULL SCREEN ADD / EDIT)
    // =========================================================================

    fun showRecurringSchedulesScreen(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        categoryNames: List<String>,
        walletNames: List<String>,
        formatMinor: (Long) -> String,
        parseMinor: (String) -> Long,
        onExecuteSchedule: (RecurringSchedule, () -> Unit) -> Unit,
        onScheduleChanged: () -> Unit = {}
    ) {
        fun dp(v: Int) = IconColorPickerHelper.dp(context, v)
        val recManager = RecurringTransactionManager.getInstance(context)
        val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        lateinit var refreshList: () -> Unit
        lateinit var openRecurringEditor: (RecurringSchedule?) -> Unit

        val handle = IconColorPickerHelper.openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = "Recurring Schedules",
            screenTag = "recurring_schedules_fullscreen",
            slideMenuKey = "recurring",
            showBackButton = false
        )

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        handle.content.addView(listContainer)
        val recurringFab = TextView(context).apply {
            text = "+"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Add recurring schedule"
            tag = "recurring_schedules_add_button"
            elevation = dp(6).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ThemeManager.getColorTheme(context).accent)
            }
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(20), dp(22))
            }
            setOnClickListener { openRecurringEditor(null) }
        }
        handle.page.addView(recurringFab)

        openRecurringEditor = { existing ->
            var chosenType = existing?.type ?: "Expense"
            var chosenSpec = RecurringSpec(
                frequency = existing?.frequency?.takeIf { it != "None" } ?: "Monthly",
                interval = existing?.interval?.coerceAtLeast(1) ?: 1,
                weeklyDays = existing?.weeklyDaysSet() ?: emptySet(),
                monthlyMode = existing?.monthlyMode ?: "SameDay",
                endType = existing?.endType ?: "Forever",
                untilMillis = existing?.untilMillis ?: 0L,
                timesCount = existing?.timesCount ?: 12
            )
            val categoriesForType = CategoryIconHelper.loadOrderedCategories(context, chosenType)
            var chosenCategory = existing?.category?.takeIf { old -> categoriesForType.any { item -> item.equals(old, true) } }
                ?: categoriesForType.firstOrNull().orEmpty()
            var chosenWallet = existing?.wallet?.takeIf { old ->
                old.isNotBlank() && walletNames.any { it.equals(old, true) }
            } ?: walletNames.firstOrNull().orEmpty()
            var chosenDateMillis = existing?.nextDueDateMillis ?: System.currentTimeMillis()
            var showFutureTransactions = existing?.showFutureTransactions ?: false
            var autoUpdateWallet = existing?.autoUpdateWallet ?: false

            val defaultBadge = CategoryIconHelper.badgeForCategory(chosenCategory, context)
            var chosenIcon = existing?.icon?.ifBlank { defaultBadge.emoji } ?: "🔄"
            var chosenColor = existing?.color?.takeIf { it != 0 } ?: defaultBadge.accentColor

            lateinit var submitSchedule: () -> Unit

            val editor = IconColorPickerHelper.openFullScreenOverlay(
                context = context,
                root = root,
                activeOverlays = activeOverlays,
                title = if (existing == null) "New Recurring Schedule" else "Edit Recurring Schedule",
                screenTag = "recurring_editor_fullscreen",
                slideMenuKey = "recurring",
                showBackButton = false,
                rightActionLabel = if (existing != null) "Delete" else null,
                rightActionTag = "recurring_editor_delete_button",
                onRightAction = {
                    if (existing != null) {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Schedule?",
                            "Remove \"${existing.description}\" from recurring schedules?",
                            "Delete", danger = true
                        ) {
                            recManager.delete(existing.id)
                            refreshList()
                            onScheduleChanged()
                            activeOverlays.lastOrNull()?.let { top ->
                                activeOverlays.remove(top)
                                root.removeView(top)
                            }
                        }
                    }
                },
                bottomButtonLabel = if (existing == null) "Save Schedule" else "Update Schedule",
                bottomButtonTag = "recurring_editor_save_button",
                onBottomButton = { submitSchedule() },
                elevationDp = 36f
            )

            val formCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }

            lateinit var refreshPreview: () -> Unit

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Transaction Type"))
            var categorySelectorView: TextView? = null
            formCard.addView(
                IconColorPickerHelper.buildOptionChips(
                    context = context,
                    options = listOf("Expense" to "Expense", "Income" to "Income"),
                    initialValue = chosenType
                ) { selected ->
                    chosenType = selected
                    val validCategories = CategoryIconHelper.loadOrderedCategories(context, chosenType)
                    if (chosenCategory.isBlank() || validCategories.none { it.equals(chosenCategory, true) }) {
                        chosenCategory = validCategories.firstOrNull().orEmpty()
                        categorySelectorView?.text = if (chosenCategory.isBlank()) "Select Category ▾" else "$chosenCategory ▾"
                    }
                    refreshPreview()
                }
            )

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Description"))
            val descInput = IconColorPickerHelper.styledEditText(
                context, "Short description", existing?.description ?: ""
            )
            formCard.addView(descInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Amount"))
            val amountInput = IconColorPickerHelper.styledEditText(
                context, "0.00", minorToPlain(existing?.totalMinor ?: 0L),
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
            formCard.addView(amountInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Memo"))
            val memoInput = IconColorPickerHelper.styledEditText(context, "Add a note…", existing?.memo ?: "")
            formCard.addView(memoInput)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Date"))
            val dateSelector = TextView(context).apply {
                text = SimpleDateFormat("MM/dd/yyyy • hh:mm a", Locale.getDefault()).format(Date(chosenDateMillis))
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
                isClickable = true
                setOnClickListener {
                    val cal = Calendar.getInstance().apply { timeInMillis = chosenDateMillis }
                    DatePickerDialog(context, { _, year, month, day ->
                        val updated = Calendar.getInstance().apply {
                            timeInMillis = chosenDateMillis
                            set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
                        }
                        TimePickerDialog(context, { _, hour, minute ->
                            updated.set(Calendar.HOUR_OF_DAY, hour); updated.set(Calendar.MINUTE, minute)
                            updated.set(Calendar.SECOND, 0); updated.set(Calendar.MILLISECOND, 0)
                            chosenDateMillis = updated.timeInMillis
                            text = SimpleDateFormat("MM/dd/yyyy • hh:mm a", Locale.getDefault()).format(Date(chosenDateMillis))
                        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
            }
            formCard.addView(dateSelector)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Recurring Rule"))
            val ruleSelector = TextView(context).apply {
                text = "${chosenSpec.summaryLabel()} ▾"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
                isClickable = true
                setOnClickListener {
                    RecurringPickerBottomSheet.show(context, chosenSpec) { updatedSpec ->
                        chosenSpec = if (updatedSpec.frequency == "None") {
                            updatedSpec.copy(frequency = "Monthly")
                        } else updatedSpec
                        text = "${chosenSpec.summaryLabel()} ▾"
                        refreshPreview()
                    }
                }
            }
            formCard.addView(ruleSelector)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Category"))
            val catSelector = TextView(context).apply {
                text = chosenCategory.ifBlank { "Select Category" } + " ▾"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) }
                isClickable = true
                setOnClickListener {
                    CategoryWalletPickerHelper.showCategoryPicker(context, root, activeOverlays, chosenType, chosenCategory, anchor = this@apply) { picked ->
                        chosenCategory = picked; text = "$picked ▾"; refreshPreview()
                    }
                }
            }
            categorySelectorView = catSelector
            formCard.addView(catSelector)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Wallet"))
            val walletSelector = TextView(context).apply {
                text = "$chosenWallet ▾"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.keypad_key_bg)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(4) }
                isClickable = true
                setOnClickListener {
                    CategoryWalletPickerHelper.showWalletPicker(context, root, activeOverlays, chosenWallet, anchor = this@apply) { picked ->
                        chosenWallet = picked; text = "$picked ▾"; refreshPreview()
                    }
                }
            }
            formCard.addView(walletSelector)

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Future recurring transaction"))
            val futureSwitch = Switch(context).apply {
                text = "On / Off"; textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                isChecked = showFutureTransactions
                layoutParams = LinearLayout.LayoutParams(-1, dp(48))
                setOnCheckedChangeListener { _, checked -> showFutureTransactions = checked }
            }
            formCard.addView(futureSwitch)
            formCard.addView(TextView(context).apply {
                text = "Enable this option to display future recurring transactions in advance. Transactions will only be created on their scheduled dates."
                textSize = 12f; setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(0, dp(4), 0, dp(8))
            })

            formCard.addView(IconColorPickerHelper.sectionLabel(context, "Automatic Wallet Integration"))
            val autoWalletSwitch = Switch(context).apply {
                text = "Automatically Update Wallet & Transactions: ${if (autoUpdateWallet) "ON" else "OFF"}"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                isChecked = autoUpdateWallet
                layoutParams = LinearLayout.LayoutParams(-1, dp(48))
                setOnCheckedChangeListener { _, checked ->
                    autoUpdateWallet = checked
                    text = "Automatically Update Wallet & Transactions: ${if (checked) "ON" else "OFF"}"
                }
            }
            formCard.addView(autoWalletSwitch)
            formCard.addView(TextView(context).apply {
                text = "When ON, due and overdue occurrences automatically create transactions and update the selected wallet without duplicates."
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(0, dp(4), 0, dp(8))
            })

            editor.content.addView(formCard)

            val updatePreview = IconColorPickerHelper.attachLivePreviewAndPickers(
                context = context,
                parent = editor.content,
                starterIcons = IconColorPickerHelper.RECURRING_ICONS,
                initialIcon = chosenIcon,
                initialColor = chosenColor,
                initialTitle = existing?.description?.ifBlank { "Recurring Schedule" } ?: "Recurring Schedule",
                initialSubtitle = "${chosenSpec.summaryLabel()} • $chosenCategory • $chosenWallet",
                initialRightBadge = formatMinor(existing?.totalMinor ?: 0L),
                onSelectionChanged = { icon, color ->
                    chosenIcon = icon
                    chosenColor = color
                }
            )

            refreshPreview = {
                val d = descInput.text.toString().trim().ifEmpty { "Recurring Schedule" }
                val amt = parseMinor(amountInput.text.toString())
                updatePreview(d, "$chosenType • ${chosenSpec.summaryLabel()} • $chosenCategory", formatMinor(amt))
            }

            descInput.addTextChangedListener(simpleWatcher { refreshPreview() })
            amountInput.addTextChangedListener(simpleWatcher { refreshPreview() })

            submitSchedule = {
                val d = descInput.text.toString().trim()
                val a = parseMinor(amountInput.text.toString())
                if (d.isEmpty() || a <= 0L) {
                    Snackbar.make(root, "Please enter a description and valid amount", Snackbar.LENGTH_SHORT).show()
                } else {
                    val persistSchedule: (String) -> Unit = { resolvedWallet ->
                        val weeklyCsv = chosenSpec.weeklyDays.sorted().joinToString(",")
                        if (existing == null) {
                            recManager.add(
                                RecurringSchedule(
                                    description = d,
                                    type = chosenType,
                                    count = 1L,
                                    unitMinor = a,
                                    totalMinor = a,
                                    category = chosenCategory,
                                    wallet = resolvedWallet,
                                    frequency = chosenSpec.frequency,
                                    nextDueDateMillis = chosenDateMillis,
                                    isActive = true,
                                    icon = chosenIcon,
                                    color = chosenColor,
                                    interval = chosenSpec.interval,
                                    weeklyDaysCsv = weeklyCsv,
                                    monthlyMode = chosenSpec.monthlyMode,
                                    endType = chosenSpec.endType,
                                    untilMillis = chosenSpec.untilMillis,
                                    timesCount = chosenSpec.timesCount,
                                    memo = memoInput.text.toString().trim(),
                                    showFutureTransactions = showFutureTransactions,
                                    autoUpdateWallet = autoUpdateWallet,
                                    currencyCode = CurrencyManager.getSelectedCurrency(context).code
                                )
                            )
                        } else {
                            existing.description = d
                            existing.type = chosenType
                            existing.unitMinor = a
                            existing.totalMinor = a
                            existing.category = chosenCategory
                            existing.wallet = resolvedWallet
                            existing.frequency = chosenSpec.frequency
                            existing.interval = chosenSpec.interval
                            existing.weeklyDaysCsv = weeklyCsv
                            existing.monthlyMode = chosenSpec.monthlyMode
                            existing.endType = chosenSpec.endType
                            existing.untilMillis = chosenSpec.untilMillis
                            existing.timesCount = chosenSpec.timesCount
                            existing.memo = memoInput.text.toString().trim()
                            existing.showFutureTransactions = showFutureTransactions
                            existing.autoUpdateWallet = autoUpdateWallet
                            existing.nextDueDateMillis = chosenDateMillis
                            existing.icon = chosenIcon
                            existing.color = chosenColor
                            recManager.update(existing)
                        }
                        refreshList()
                        onScheduleChanged()
                        editor.dismiss()
                        Snackbar.make(root, "Saved recurring schedule \"$d\"!", Snackbar.LENGTH_SHORT).show()
                    }
                    if (autoUpdateWallet) {
                        WalletIntegrationHelper.promptWalletSelection(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            assignedWallet = chosenWallet,
                            title = "Select Wallet for \"$d\"",
                            onSelected = { resolved -> persistSchedule(resolved) }
                        )
                    } else {
                        persistSchedule(chosenWallet)
                    }
                }
            }
        }

        refreshList = {
            listContainer.removeAllViews()
            val schedules = recManager.getAll()
            if (schedules.isEmpty()) {
                listContainer.addView(TextView(context).apply {
                    text = "No recurring schedules yet.\nTap \"+ Add\" to automate repeating bills or income."
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.surface_card)
                    setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    setPadding(dp(20), dp(34), dp(20), dp(34))
                })
            } else {
                schedules.forEach { s ->
                    val catBadge = CategoryIconHelper.badgeForCategory(s.category, context)
                    val (emoji, accent) = IconColorPickerHelper.resolveIconAndColor(
                        s.icon, s.color, catBadge.emoji, catBadge.accentColor
                    )

                    val openRecurringDetail: () -> Unit = {
                        lateinit var detailHandle: IconColorPickerHelper.FullScreenOverlayHandle
                        detailHandle = IconColorPickerHelper.openFullScreenOverlay(
                            context = context,
                            root = root,
                            activeOverlays = activeOverlays,
                            title = "Recurring",
                            screenTag = "recurring_detail_fullscreen",
                            elevationDp = 38f,
                            rightIconActions = listOf(
                                Triple(R.drawable.ic_action_edit, "Edit") {
                                    detailHandle.dismiss()
                                    openRecurringEditor(s)
                                },
                                Triple(R.drawable.ic_action_delete, "Delete") {
                                    IconColorPickerHelper.showActionConfirm(
                                        context, "🗑️", "Delete Schedule?",
                                        "Remove “${s.description}” from your recurring schedules?",
                                        "Delete", danger = true
                                    ) {
                                        recManager.delete(s.id)
                                        refreshList()
                                        onScheduleChanged()
                                        detailHandle.dismiss()
                                    }
                                }
                            )
                        )
                        detailHandle.content.setPadding(0, 0, 0, dp(24))
                        // Subtle top hairline divider below toolbar matching screenshot
                        detailHandle.content.addView(View(context).apply {
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8) }
                        })
                        val detailCard = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
                            setPadding(dp(20), dp(20), dp(20), dp(22))
                            layoutParams = LinearLayout.LayoutParams(-1, -2)
                        }
                        val headerRow = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(20) }
                        }
                        headerRow.addView(TextView(context).apply {
                            text = emoji
                            textSize = 24f
                            gravity = Gravity.CENTER
                            background = IconColorPickerHelper.badgeDrawable(accent)
                            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(14) }
                        })
                        headerRow.addView(TextView(context).apply {
                            text = s.description
                            textSize = 22f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        detailCard.addView(headerRow)

                        val isIncome = s.type.equals("Income", ignoreCase = true)
                        val signedAmount = (if (isIncome) "+" else "-") + formatMinor(s.totalMinor)
                        val amountColor = ContextCompat.getColor(
                            context,
                            if (isIncome) R.color.rss_income else R.color.rss_expense
                        )
                        detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Category", s.category))
                        detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Amount", signedAmount, amountColor))
                        detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Wallet", s.wallet))
                        detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Type", s.type))
                        detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Repeat", s.formatRepeatSentence()))
                        detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Next Due", "${dateFmt.format(Date(s.nextDueDateMillis))} • ${if (s.isActive) "Active" else "Paused"}"))
                        if (s.memo.isNotBlank()) {
                            detailCard.addView(IconColorPickerHelper.buildDetailRow(context, "Memo", s.memo))
                        }

                        detailCard.addView(View(context).apply {
                            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                                topMargin = dp(14); bottomMargin = dp(8)
                            }
                        })
                        var suppressAutoSwitch = false
                        val detailAutoSwitch = Switch(context).apply {
                            text = "Update Wallet & Transactions: ${if (s.autoUpdateWallet) "ON" else "OFF"}"
                            textSize = 14f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            isChecked = s.autoUpdateWallet
                            layoutParams = LinearLayout.LayoutParams(-1, dp(48))
                            setOnCheckedChangeListener { _, checked ->
                                if (suppressAutoSwitch) return@setOnCheckedChangeListener
                                if (checked && WalletIntegrationHelper.resolveRealWallet(context, s.wallet) == null) {
                                    WalletIntegrationHelper.promptWalletSelection(
                                        context = context,
                                        root = root,
                                        activeOverlays = activeOverlays,
                                        assignedWallet = s.wallet,
                                        title = "Select Wallet for \"${s.description}\"",
                                        onSelected = { resolved ->
                                            s.wallet = resolved
                                            s.autoUpdateWallet = true
                                            recManager.update(s)
                                            text = "Update Wallet & Transactions: ON"
                                            refreshList()
                                            onScheduleChanged()
                                        },
                                        onCanceled = {
                                            suppressAutoSwitch = true
                                            isChecked = false
                                            suppressAutoSwitch = false
                                            text = "Update Wallet & Transactions: OFF"
                                        }
                                    )
                                } else {
                                    s.autoUpdateWallet = checked
                                    recManager.update(s)
                                    text = "Update Wallet & Transactions: ${if (checked) "ON" else "OFF"}"
                                    refreshList()
                                    onScheduleChanged()
                                }
                            }
                        }
                        detailCard.addView(detailAutoSwitch)
                        detailCard.addView(TextView(context).apply {
                            text = "When ON, due and overdue occurrences automatically create transactions and update the selected wallet without duplicates."
                            textSize = 12f
                            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                            setPadding(0, dp(2), 0, dp(14))
                        })

                        val btnRow = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        btnRow.addView(TextView(context).apply {
                            text = "Execute Now"
                            textSize = 13.5f
                            setTypeface(null, Typeface.BOLD)
                            ThemeManager.applyAccentPill(this)
                            gravity = Gravity.CENTER
                            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
                            isClickable = true
                            setOnClickListener {
                                onExecuteSchedule(s) {
                                    refreshList()
                                    onScheduleChanged()
                                    detailHandle.dismiss()
                                }
                            }
                        })
                        btnRow.addView(TextView(context).apply {
                            text = if (s.isActive) "Pause" else "Resume"
                            textSize = 13.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                            gravity = Gravity.CENTER
                            background = GradientDrawable().apply {
                                cornerRadius = dp(22).toFloat()
                                setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                                setStroke(dp(1), ContextCompat.getColor(context, R.color.rss_card_border))
                            }
                            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
                            isClickable = true
                            setOnClickListener {
                                recManager.toggleActive(s.id)
                                s.isActive = !s.isActive
                                text = if (s.isActive) "Pause" else "Resume"
                                refreshList()
                                onScheduleChanged()
                            }
                        })
                        detailCard.addView(btnRow)
                        detailHandle.content.addView(detailCard)
                    }

                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(14), dp(14), dp(14), dp(12))
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                        setOnClickListener { openRecurringDetail() }
                        setOnLongClickListener {
                            IconColorPickerHelper.openOptionsOverlay(
                                context = context,
                                root = root,
                                activeOverlays = activeOverlays,
                                title = s.description,
                                options = listOf(
                                    "View" to { openRecurringDetail() },
                                    "Edit" to { openRecurringEditor(s) },
                                    "Duplicate" to {
                                        var copyDescription = "${s.description} (Copy)"
                                        var copyNumber = 2
                                        while (recManager.getAll().any { it.description.equals(copyDescription, true) }) {
                                            copyDescription = "${s.description} (Copy $copyNumber)"
                                            copyNumber++
                                        }
                                        recManager.add(s.copy(id = java.util.UUID.randomUUID().toString(), description = copyDescription, isActive = true))
                                        refreshList()
                                        onScheduleChanged()
                                    },
                                    "Delete" to {
                                        IconColorPickerHelper.showActionConfirm(
                                            context, "🗑️", "Delete Schedule?",
                                            "Remove “${s.description}” from your recurring schedules?",
                                            "Delete", danger = true
                                        ) {
                                            recManager.delete(s.id)
                                            refreshList()
                                            onScheduleChanged()
                                        }
                                    }
                                )
                            )
                            true
                        }
                    }

                    val row1 = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    row1.addView(TextView(context).apply {
                        text = emoji
                        textSize = 20f
                        gravity = Gravity.CENTER
                        background = IconColorPickerHelper.badgeDrawable(accent)
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
                    })
                    val titleCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    titleCol.addView(TextView(context).apply {
                        text = s.description
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    })
                    titleCol.addView(TextView(context).apply {
                        text = "${s.frequency} • ${s.category} • ${s.wallet}"
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                    })
                    titleCol.addView(TextView(context).apply {
                        text = "Next: ${dateFmt.format(Date(s.nextDueDateMillis))} (${if (s.isActive) "Active" else "Paused"}) • Auto wallet: ${if (s.autoUpdateWallet) "ON" else "OFF"}"
                        textSize = 11f
                        setTextColor(
                            ContextCompat.getColor(context, if (s.isActive) R.color.rss_income else R.color.rss_muted)
                        )
                    })
                    row1.addView(titleCol)
                    row1.addView(TextView(context).apply {
                        text = formatMinor(s.totalMinor)
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(
                            ContextCompat.getColor(context, if (s.type == "Income") R.color.rss_income else R.color.rss_expense)
                        )
                    })
                    card.addView(row1)

                    val actions = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        setPadding(0, dp(10), 0, 0)
                    }
                    val executionRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    }
                    executionRow.addView(TextView(context).apply {
                        text = "Execute"
                        textSize = 12f
                        setTypeface(null, Typeface.BOLD)
                        ThemeManager.applyAccentPill(this)
                        setPadding(dp(12), dp(6), dp(12), dp(6))
                        isClickable = true
                        setOnClickListener {
                            onExecuteSchedule(s) {
                                refreshList()
                                onScheduleChanged()
                            }
                        }
                    })
                    executionRow.addView(TextView(context).apply {
                        text = if (s.isActive) "Pause" else "Resume"
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                        setPadding(dp(12), dp(6), dp(8), dp(6))
                        isClickable = true
                        setOnClickListener { recManager.toggleActive(s.id); refreshList(); onScheduleChanged() }
                    })
                    actions.addView(executionRow)
                    val actionRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                    }
                    fun actionChip(label: String, colorHex: String, callback: () -> Unit): TextView =
                        TextView(context).apply {
                            text = label
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor(colorHex))
                            gravity = Gravity.CENTER
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = dp(14).toFloat()
                                setColor(Color.argb(24, Color.red(Color.parseColor(colorHex)), Color.green(Color.parseColor(colorHex)), Color.blue(Color.parseColor(colorHex))))
                            }
                            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                                marginStart = dp(3); marginEnd = dp(3)
                            }
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { callback() }
                        }
                    actionRow.addView(actionChip("View", String.format(Locale.US, "#%06X", 0xFFFFFF and ThemeManager.getColorTheme(context).accent)) {
                        openRecurringDetail()
                    })
                    actionRow.addView(actionChip("Edit", "#7C3AED") { openRecurringEditor(s) })
                    actionRow.addView(actionChip("Duplicate", "#059669") {
                        IconColorPickerHelper.showActionConfirm(
                            context, "📄", "Duplicate Schedule?",
                            "Create a separate copy of “${s.description}” with the same schedule settings?",
                            "Duplicate", danger = false
                        ) {
                            var copyDescription = "${s.description} (Copy)"
                            var copyNumber = 2
                            while (recManager.getAll().any { it.description.equals(copyDescription, true) }) {
                                copyDescription = "${s.description} (Copy $copyNumber)"
                                copyNumber++
                            }
                            recManager.add(s.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                description = copyDescription,
                                isActive = true
                            ))
                            refreshList()
                            onScheduleChanged()
                        }
                    })
                    actionRow.addView(actionChip("Delete", "#EF4444") {
                        IconColorPickerHelper.showActionConfirm(
                            context, "🗑️", "Delete Schedule?",
                            "Remove “${s.description}” from your recurring schedules?",
                            "Delete", danger = true
                        ) {
                            recManager.delete(s.id)
                            refreshList()
                            onScheduleChanged()
                        }
                    })
                    actions.addView(actionRow)
                    card.addView(actions)
                    listContainer.addView(card)
                }
            }
        }

        refreshList()
    }
}
