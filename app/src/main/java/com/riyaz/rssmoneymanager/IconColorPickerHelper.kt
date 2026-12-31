package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

data class GoalDepositRecord(
    val id: String = java.util.UUID.randomUUID().toString(),
    val amountMinor: Long,
    val timestampMillis: Long = System.currentTimeMillis(),
    val note: String = "",
    val walletName: String = "",
    val linkedTxMarker: String = "",
    val walletAmountMinor: Long = 0L,
    val currencyCode: String = "",
    val exchangeRateToLkrScaled: Long = 0L
) {
    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        put("id", id)
        put("amountMinor", amountMinor)
        put("timestampMillis", timestampMillis)
        if (note.isNotBlank()) put("note", note)
        if (walletName.isNotBlank()) put("walletName", walletName)
        if (linkedTxMarker.isNotBlank()) put("linkedTxMarker", linkedTxMarker)
        if (walletAmountMinor > 0L) put("walletAmountMinor", walletAmountMinor)
        if (currencyCode.isNotBlank()) put("currencyCode", currencyCode)
        if (exchangeRateToLkrScaled > 0L) put("exchangeRateToLkrScaled", exchangeRateToLkrScaled)
    }

    companion object {
        fun fromJson(obj: org.json.JSONObject): GoalDepositRecord = GoalDepositRecord(
            id = obj.optString("id", java.util.UUID.randomUUID().toString()),
            amountMinor = obj.optLong("amountMinor", 0L),
            timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
            note = obj.optString("note", ""),
            walletName = obj.optString("walletName", ""),
            linkedTxMarker = obj.optString("linkedTxMarker", ""),
            walletAmountMinor = obj.optLong("walletAmountMinor", 0L),
            currencyCode = obj.optString("currencyCode", ""),
            exchangeRateToLkrScaled = obj.optLong("exchangeRateToLkrScaled", 0L)
        )
    }
}

data class SavingsGoalRecord(
    var name: String,
    var targetMinor: Long,
    var currentMinor: Long,
    var targetDate: String = "",
    var icon: String = "🎯",
    var color: Int = 0,
    var currencyCode: String = "",
    var achievedDate: String = "",
    var deposits: MutableList<GoalDepositRecord> = mutableListOf(),
    val id: String = java.util.UUID.randomUUID().toString(),
    var walletName: String = "",
    var updateWalletAndTransactions: Boolean = false
) {
    fun isAchieved(): Boolean = targetMinor > 0L && currentMinor >= targetMinor

    fun toJson(): org.json.JSONObject = org.json.JSONObject().apply {
        put("id", id)
        put("name", name)
        put("targetMinor", targetMinor)
        put("currentMinor", currentMinor)
        put("targetDate", targetDate)
        if (icon.isNotBlank()) put("icon", icon)
        if (color != 0) put("color", color)
        if (currencyCode.isNotBlank()) put("currencyCode", currencyCode)
        if (achievedDate.isNotBlank()) put("achievedDate", achievedDate)
        if (walletName.isNotBlank()) put("walletName", walletName)
        put("updateWalletAndTransactions", updateWalletAndTransactions)
        if (deposits.isNotEmpty()) {
            put("deposits", org.json.JSONArray().apply { deposits.forEach { put(it.toJson()) } })
        }
    }

    companion object {
        fun fromJson(obj: org.json.JSONObject): SavingsGoalRecord {
            val depList = mutableListOf<GoalDepositRecord>()
            obj.optJSONArray("deposits")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { depList.add(GoalDepositRecord.fromJson(it)) }
                }
            }
            return SavingsGoalRecord(
                id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                name = obj.optString("name", "Savings Goal"),
                targetMinor = obj.optLong("targetMinor", 0L),
                currentMinor = obj.optLong("currentMinor", 0L),
                targetDate = obj.optString("targetDate", ""),
                icon = obj.optString("icon", "🎯"),
                color = obj.optInt("color", 0),
                currencyCode = obj.optString("currencyCode", ""),
                achievedDate = obj.optString("achievedDate", ""),
                deposits = depList,
                walletName = obj.optString("walletName", ""),
                updateWalletAndTransactions = obj.optBoolean("updateWalletAndTransactions", false)
            )
        }

        fun fromJsonArray(raw: String): MutableList<SavingsGoalRecord> {
            val out = mutableListOf<SavingsGoalRecord>()
            runCatching {
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { out.add(fromJson(it)) }
                }
            }
            return out
        }

        fun toJsonArray(list: List<SavingsGoalRecord>): org.json.JSONArray =
            org.json.JSONArray().apply { list.forEach { put(it.toJson()) } }
    }
}

/**
 * Shared builder for full-screen overlays and interactive colorful Icon + Color pickers
 * across Savings Goals, Debt Tracking, Recurring Schedules, Smart Budgets, and Templates.
 */
object IconColorPickerHelper {

    /**
     * Branded confirmation surface used for destructive and duplicate actions.
     * Deliberately avoids the stock Android alert-dialog visual treatment.
     */
    fun showActionConfirm(
        context: Context,
        icon: String,
        title: String,
        message: String,
        confirmLabel: String,
        danger: Boolean = true,
        showCancel: Boolean = true,
        onConfirm: () -> Unit
    ) {
        val dialog = Dialog(context)
        val dp = { value: Int -> (value * context.resources.displayMetrics.density).toInt() }
        val accent = if (danger) Color.parseColor("#EF4444") else Color.parseColor("#0D8BFF")
        val surface = ContextCompat.getColor(context, R.color.rss_surface)
        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val muted = ContextCompat.getColor(context, R.color.rss_muted)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(18))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(surface)
                setStroke(dp(1), Color.argb(35, accent shr 16 and 0xFF, accent shr 8 and 0xFF, accent and 0xFF))
            }
        }
        panel.addView(TextView(context).apply {
            text = icon
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent)
            }
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        })
        panel.addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            gravity = Gravity.CENTER
        })
        panel.addView(TextView(context).apply {
            text = message
            textSize = 14f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(9), 0, dp(20))
        })
        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun button(label: String, fill: Int, foreground: Int, callback: () -> Unit): TextView =
            TextView(context).apply {
                text = label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(foreground)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(fill)
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginStart = dp(5)
                    marginEnd = dp(5)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { callback() }
            }
        if (showCancel) {
            buttonRow.addView(button("Cancel", ContextCompat.getColor(context, R.color.rss_surface_soft), textColor) { dialog.dismiss() })
        }
        buttonRow.addView(button(confirmLabel, accent, Color.WHITE) {
            dialog.dismiss()
            onConfirm()
        })
        panel.addView(buttonRow)
        dialog.setContentView(panel)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(0.62f)
        }
        dialog.setOnShowListener {
            dialog.window?.setLayout((context.resources.displayMetrics.widthPixels - dp(40)).coerceAtLeast(dp(280)), -2)
            FullScreenHelper.applyToWindow(dialog.window, panel)
        }
        dialog.show()
        dialog.window?.setLayout((context.resources.displayMetrics.widthPixels - dp(40)).coerceAtLeast(dp(280)), -2)
        FullScreenHelper.applyToWindow(dialog.window, panel)
    }

    fun showActionInfo(context: Context, icon: String, title: String, message: String) {
        val activity = context as? Activity
        val root = activity?.findViewById<ViewGroup>(android.R.id.content)
        if (root == null) {
            showActionConfirm(context, icon, title, message, "Got it", danger = false, showCancel = false) {}
            return
        }
        val handle = openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = null,
            title = title,
            screenTag = "info_detail_fullscreen",
            elevationDp = 42f,
            bottomButtonLabel = "Close"
        )
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            setPadding(dp(context, 18), dp(context, 18), dp(context, 18), dp(context, 18))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 16) }
        }
        headerRow.addView(TextView(context).apply {
            text = icon.ifBlank { "ℹ️" }
            textSize = 24f
            gravity = Gravity.CENTER
            background = badgeDrawable(ThemeManager.getColorTheme(context).accent)
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)).apply {
                marginEnd = dp(context, 14)
            }
        })
        headerRow.addView(TextView(context).apply {
            text = title
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        card.addView(headerRow)
        card.addView(TextView(context).apply {
            text = message
            textSize = 15f
            setLineSpacing(dp(context, 4).toFloat(), 1.15f)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        })
        handle.content.setPadding(0, 0, 0, dp(context, 24))
        handle.content.addView(card)
        // Re-wire close footer button directly to dismiss this overlay.
        handle.page.findViewWithTag<View>("info_detail_fullscreen_back_button")?.setOnClickListener {
            handle.dismiss()
        }
        val outer = handle.page.getChildAt(0) as? LinearLayout
        val footer = outer?.getChildAt(outer.childCount - 1) as? FrameLayout
        footer?.getChildAt(0)?.setOnClickListener { handle.dismiss() }
    }

    fun openOptionsOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>? = null,
        title: String,
        options: List<Pair<String, () -> Unit>>
    ) {
        val handle = openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = title,
            screenTag = "options_fullscreen",
            elevationDp = 44f
        )
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        options.forEachIndexed { index, (label, action) ->
            card.addView(TextView(context).apply {
                text = label
                textSize = 16f
                setTypeface(null, if (label.equals("Delete", true)) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    if (label.equals("Delete", true)) ContextCompat.getColor(context, R.color.rss_expense)
                    else ContextCompat.getColor(context, R.color.rss_text)
                )
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 16))
                layoutParams = LinearLayout.LayoutParams(-1, dp(context, 56))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    handle.dismiss()
                    action()
                }
            })
            if (index < options.lastIndex) {
                card.addView(View(context).apply {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                    layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                        marginStart = dp(context, 20)
                    }
                })
            }
        }
        handle.content.setPadding(0, dp(context, 8), 0, dp(context, 24))
        handle.content.addView(card)
    }

    fun openSingleChoiceOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>? = null,
        title: String,
        items: List<String>,
        selectedIndex: Int = -1,
        onSelected: (Int) -> Unit,
        onCanceled: () -> Unit = {}
    ) {
        var resolved = false
        val handle = openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = title,
            screenTag = "single_choice_fullscreen",
            elevationDp = 44f
        )
        handle.page.findViewWithTag<View>("single_choice_fullscreen_back_button")?.setOnClickListener {
            handle.dismiss()
            if (!resolved) onCanceled()
        }
        val accent = ThemeManager.getColorTheme(context).accent
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        items.forEachIndexed { index, label ->
            val isSelected = index == selectedIndex
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 20), dp(context, 15), dp(context, 20), dp(context, 15))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    resolved = true
                    handle.dismiss()
                    onSelected(index)
                }
            }
            row.addView(TextView(context).apply {
                text = label
                textSize = 15.5f
                setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (isSelected) accent else ContextCompat.getColor(context, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (isSelected) {
                row.addView(TextView(context).apply {
                    text = "✓"
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(accent)
                })
            }
            card.addView(row)
            if (index < items.lastIndex) {
                card.addView(View(context).apply {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                    layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                        marginStart = dp(context, 20)
                    }
                })
            }
        }
        handle.content.setPadding(0, dp(context, 8), 0, dp(context, 24))
        handle.content.addView(card)
    }

    fun openMultiChoiceOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>? = null,
        title: String,
        subtitle: String = "",
        items: List<String>,
        initialSelected: BooleanArray = BooleanArray(items.size),
        confirmLabel: String = "Continue",
        onConfirmed: (BooleanArray) -> Unit,
        onCanceled: () -> Unit = {}
    ) {
        val selected = initialSelected.copyOf(items.size)
        var resolved = false
        val handle = openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = title,
            screenTag = "multi_choice_fullscreen",
            elevationDp = 44f,
            bottomButtonLabel = confirmLabel,
            onBottomButton = {
                resolved = true
                handleDismissAndInvoke(root, activeOverlays, onConfirmed, selected)
            }
        )
        // Store late dismiss reference via tag/view lookup since onBottomButton runs after handle init.
        val page = handle.page
        val outer = page.getChildAt(0) as? LinearLayout
        val footer = outer?.getChildAt(outer.childCount - 1) as? FrameLayout
        footer?.getChildAt(0)?.setOnClickListener {
            resolved = true
            handle.dismiss()
            onConfirmed(selected)
        }
        page.findViewWithTag<View>("multi_choice_fullscreen_back_button")?.setOnClickListener {
            handle.dismiss()
            if (!resolved) onCanceled()
        }
        if (subtitle.isNotBlank()) {
            handle.content.addView(TextView(context).apply {
                text = subtitle
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(dp(context, 20), dp(context, 10), dp(context, 20), dp(context, 12))
            })
        }
        val accent = ThemeManager.getColorTheme(context).accent
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        items.forEachIndexed { index, label ->
            val checkMark = TextView(context).apply {
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(context, 30), dp(context, 30)).apply {
                    marginEnd = dp(context, 14)
                }
            }
            fun syncCheck() {
                val isChecked = selected[index]
                checkMark.text = if (isChecked) "✓" else ""
                checkMark.setTextColor(if (isChecked) Color.WHITE else Color.TRANSPARENT)
                checkMark.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(context, 8).toFloat()
                    if (isChecked) {
                        setColor(accent)
                    } else {
                        setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                        setStroke(dp(context, 2), ContextCompat.getColor(context, R.color.rss_card_border))
                    }
                }
            }
            syncCheck()
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 20), dp(context, 15), dp(context, 20), dp(context, 15))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selected[index] = !selected[index]
                    syncCheck()
                }
            }
            row.addView(checkMark)
            row.addView(TextView(context).apply {
                text = label
                textSize = 15.5f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            card.addView(row)
            if (index < items.lastIndex) {
                card.addView(View(context).apply {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.rss_card_border))
                    layoutParams = LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
                        marginStart = dp(context, 20)
                    }
                })
            }
        }
        handle.content.setPadding(0, dp(context, 8), 0, dp(context, 24))
        handle.content.addView(card)
    }

    private fun handleDismissAndInvoke(
        @Suppress("UNUSED_PARAMETER") root: ViewGroup,
        @Suppress("UNUSED_PARAMETER") activeOverlays: MutableList<View>?,
        onConfirmed: (BooleanArray) -> Unit,
        selected: BooleanArray
    ) {
        onConfirmed(selected)
    }

    fun openMultiActionInfoOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>? = null,
        icon: String,
        title: String,
        message: String,
        actions: List<Triple<String, Boolean, () -> Unit>>,
        extraLinkLabel: String? = null,
        onExtraLink: (() -> Unit)? = null,
        onCanceled: () -> Unit = {}
    ) {
        var resolved = false
        val handle = openFullScreenOverlay(
            context = context,
            root = root,
            activeOverlays = activeOverlays,
            title = title,
            screenTag = "multi_action_fullscreen",
            elevationDp = 44f
        )
        handle.page.findViewWithTag<View>("multi_action_fullscreen_back_button")?.setOnClickListener {
            handle.dismiss()
            if (!resolved) onCanceled()
        }
        val accent = ThemeManager.getColorTheme(context).accent
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            setPadding(dp(context, 18), dp(context, 18), dp(context, 18), dp(context, 18))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 16) }
        }
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 14) }
        }
        headerRow.addView(TextView(context).apply {
            text = icon.ifBlank { "📦" }
            textSize = 24f
            gravity = Gravity.CENTER
            background = badgeDrawable(accent)
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)).apply {
                marginEnd = dp(context, 14)
            }
        })
        headerRow.addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        card.addView(headerRow)
        card.addView(TextView(context).apply {
            text = message
            textSize = 14.5f
            setLineSpacing(dp(context, 4).toFloat(), 1.15f)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        })
        if (!extraLinkLabel.isNullOrBlank() && onExtraLink != null) {
            card.addView(TextView(context).apply {
                text = extraLinkLabel
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accent)
                setPadding(0, dp(context, 14), 0, dp(context, 4))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    resolved = true
                    handle.dismiss()
                    onExtraLink()
                }
            })
        }
        handle.content.addView(card)

        actions.forEach { (label, primary, callback) ->
            handle.content.addView(TextView(context).apply {
                text = label
                textSize = 15.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                if (primary) {
                    ThemeManager.applyAccentPill(this)
                } else {
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(context, 18).toFloat()
                        setColor(ContextCompat.getColor(context, R.color.rss_surface))
                        setStroke(dp(context, 1), ContextCompat.getColor(context, R.color.rss_card_border))
                    }
                }
                layoutParams = LinearLayout.LayoutParams(-1, dp(context, 52)).apply {
                    bottomMargin = dp(context, 10)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    resolved = true
                    handle.dismiss()
                    callback()
                }
            })
        }
    }

    fun buildDetailRow(
        context: Context,
        label: String,
        value: String,
        valueColor: Int? = null
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        setPadding(0, dp(context, 9), 0, dp(context, 9))
        addView(TextView(context).apply {
            text = label
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            layoutParams = LinearLayout.LayoutParams(dp(context, 108), -2)
        })
        addView(TextView(context).apply {
            text = value
            textSize = 15.5f
            setTextColor(valueColor ?: ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
    }

    val GOAL_ICONS = listOf(
        "🎯", "🏠", "🚗", "✈️", "🎓", "💍",
        "💻", "📱", "🐷", "💰", "🏥", "🌴",
        "👶", "🎁", "🛡️", "🏦", "💎", "🌟"
    )

    val DEBT_ICONS = listOf(
        "🤝", "💸", "🏦", "💳", "🧾", "💰",
        "👤", "👥", "🏠", "🚗", "📱", "🎓",
        "💼", "🔄", "⚖️", "📌", "🪙", "🛡️"
    )

    val RECURRING_ICONS = listOf(
        "🔄", "🏠", "⚡", "💧", "📶", "📱",
        "🚌", "⛽", "💰", "🎓", "🏥", "🎬",
        "🏋️", "🛒", "💳", "🧾", "🛡️", "📅"
    )

    val BUDGET_ICONS = listOf(
        "📊", "🍽️", "🥦", "🛒", "🏠", "🚌",
        "⚡", "📱", "🩺", "🎓", "👕", "🎁",
        "☕", "🎮", "✈️", "💰", "🧾", "🎯"
    )

    val TEMPLATE_ICONS = listOf(
        "⚡", "☕", "🍽️", "🚌", "⛽", "🛒",
        "🥦", "🍞", "📱", "🏠", "💰", "💊",
        "🎓", "👕", "🎁", "🔄", "🧾", "⭐"
    )

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun resolveIconAndColor(
        customIcon: String,
        customColor: Int,
        fallbackIcon: String,
        fallbackColor: Int
    ): Pair<String, Int> {
        val icon = customIcon.trim().ifEmpty { fallbackIcon }
        val color = if (customColor != 0) customColor else fallbackColor
        return icon to color
    }

    fun badgeDrawable(accentColor: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(accentColor)
    }

    fun softCardHighlightDrawable(accentColor: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(CategoryIconHelper.softTintFromAccent(accentColor))
        setStroke(2, accentColor)
    }

    data class FullScreenOverlayHandle(
        val page: FrameLayout,
        val content: LinearLayout,
        val topRightAction: TextView?,
        val dismiss: () -> Unit
    )

    /**
     * Creates a full-screen overlay page added on top of [root], complete with accessible
     * Slide Menu button, Back button, title, optional top-right action pill, scrollable content,
     * and optional sticky bottom primary CTA button.
     */
    fun openFullScreenOverlay(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>? = null,
        title: String,
        screenTag: String,
        slideMenuKey: String = "",
        rightActionLabel: String? = null,
        rightActionTag: String? = null,
        onRightAction: (() -> Unit)? = null,
        bottomButtonLabel: String? = null,
        bottomButtonTag: String? = null,
        onBottomButton: (() -> Unit)? = null,
        elevationDp: Float = 30f,
        showBackButton: Boolean = true,
        toolbarActions: List<Pair<String, () -> Unit>> = emptyList(),
        rightIconActions: List<Triple<Int, String, () -> Unit>> = emptyList()
    ): FullScreenOverlayHandle {
        fun dp(v: Int) = dp(context, v)

        val page = FrameLayout(context).apply {
            tag = screenTag
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
            elevation = elevationDp
            isClickable = true
            isFocusable = true
        }

        val dismiss: () -> Unit = {
            RssNumberKeypad.hide(page)
            activeOverlays?.remove(page)
            root.removeView(page)
        }

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // Top App Bar
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            setPadding(dp(12), dp(12), dp(14), dp(12))
            elevation = dp(2).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        if (slideMenuKey.isNotBlank() && context is Activity) {
            val menuBtn = ImageView(context).apply {
                setImageResource(R.drawable.ic_menu_drawer)
                contentDescription = "Open menu"
                tag = "${screenTag}_menu_button"
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener { GlobalSlideMenuHelper.showSlideMenu(context, activeScreenKey = slideMenuKey) }
            }
            toolbar.addView(menuBtn)
        }

        if (showBackButton) {
            val backBtn = TextView(context).apply {
                text = "‹"
                textSize = 30f
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = "Back"
                tag = "${screenTag}_back_button"
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener { dismiss() }
            }
            toolbar.addView(backBtn)
        }

        val titleView = TextView(context).apply {
            text = title
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) }
        }
        toolbar.addView(titleView)

        toolbarActions.forEachIndexed { index, action ->
            val actionView = TextView(context).apply {
                text = action.first
                textSize = if (index == 0) 27f else 23f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                contentDescription = if (index == 0) "Search" else "Category settings"
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(48))
                setOnClickListener { action.second.invoke() }
            }
            toolbar.addView(actionView)
        }

        rightIconActions.forEach { (iconRes, desc, onClick) ->
            val iconBtn = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(ContextCompat.getColor(context, R.color.rss_text))
                contentDescription = desc
                tag = "${screenTag}_action_${desc.lowercase().replace(' ', '_')}"
                isClickable = true
                isFocusable = true
                setPadding(dp(11), dp(11), dp(11), dp(11))
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
                setOnClickListener { onClick() }
            }
            toolbar.addView(iconBtn)
        }

        val rightBtn: TextView? = if (!rightActionLabel.isNullOrBlank()) {
            TextView(context).apply {
                text = rightActionLabel
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                ThemeManager.applyAccentPill(this)
                gravity = Gravity.CENTER
                minimumHeight = dp(40)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                isClickable = true
                isFocusable = true
                if (!rightActionTag.isNullOrBlank()) tag = rightActionTag
                setOnClickListener { onRightAction?.invoke() }
            }.also { toolbar.addView(it) }
        } else null

        outer.addView(toolbar)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }
        scroll.addView(content)
        outer.addView(scroll)

        if (!bottomButtonLabel.isNullOrBlank()) {
            val footer = FrameLayout(context).apply {
                setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
                setPadding(dp(16), dp(10), dp(16), dp(14))
                elevation = dp(4).toFloat()
            }
            val saveCta = TextView(context).apply {
                text = bottomButtonLabel
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                ThemeManager.applyAccentPill(this)
                isClickable = true
                isFocusable = true
                if (!bottomButtonTag.isNullOrBlank()) tag = bottomButtonTag
                layoutParams = FrameLayout.LayoutParams(-1, dp(52))
                setOnClickListener { onBottomButton?.invoke() }
            }
            footer.addView(saveCta)
            outer.addView(footer, LinearLayout.LayoutParams(-1, -2))
        }

        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays?.add(page)

        return FullScreenOverlayHandle(page, content, rightBtn, dismiss)
    }

    fun sectionLabel(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        setPadding(dp(context, 2), dp(context, 10), 0, dp(context, 6))
    }

    fun styledEditText(
        context: Context,
        hintText: String,
        initialValue: String = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    ): EditText = EditText(context).apply {
        hint = hintText
        setText(initialValue)
        this.inputType = inputType
        textSize = 15f
        setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        setHintTextColor(ContextCompat.getColor(context, R.color.rss_muted))
        setSingleLine(true)
        setBackgroundResource(R.drawable.keypad_key_bg)
        setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        layoutParams = LinearLayout.LayoutParams(-1, dp(context, 50)).apply {
            bottomMargin = dp(context, 8)
        }
        RssNumberKeypad.attach(this)
    }

    /**
     * Renders a horizontal selectable chip group (e.g., Expense/Income, Lent/Borrowed, Daily/Weekly/Monthly).
     */
    fun buildOptionChips(
        context: Context,
        options: List<Pair<String, String>>, // value to label
        initialValue: String,
        onSelected: (String) -> Unit
    ): LinearLayout {
        var current = initialValue
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 8) }
        }
        val views = mutableListOf<Pair<String, TextView>>()

        fun updateVisuals() {
            views.forEach { (value, tv) ->
                val active = value.equals(current, ignoreCase = true)
                if (active) {
                    ThemeManager.applyAccentPill(tv)
                } else {
                    tv.setBackgroundResource(R.drawable.soft_pill)
                    tv.setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                }
            }
        }

        options.forEachIndexed { idx, (value, label) ->
            val chip = TextView(context).apply {
                text = label
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                minimumHeight = dp(context, 44)
                isClickable = true
                isFocusable = true
                setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 1f).apply {
                    if (idx > 0) marginStart = dp(context, 8)
                }
                setOnClickListener {
                    current = value
                    updateVisuals()
                    onSelected(value)
                }
            }
            views.add(value to chip)
            row.addView(chip)
        }
        updateVisuals()
        return row
    }

    /**
     * Attaches the live colorful Preview Card (icon circle + title + subtitle + trailing badge)
     * plus interactive **Choose Color** and **Choose Icon** cards into [parent].
     * Returns a lambda `(previewTitle, previewSubtitle, previewRight) -> Unit` to refresh the preview text.
     */
    fun attachLivePreviewAndPickers(
        context: Context,
        parent: LinearLayout,
        starterIcons: List<String>,
        initialIcon: String,
        initialColor: Int,
        initialTitle: String,
        initialSubtitle: String,
        initialRightBadge: String = "",
        onSelectionChanged: (icon: String, color: Int) -> Unit
    ): (title: String, subtitle: String, rightBadge: String) -> Unit {
        fun dp(v: Int) = dp(context, v)
        var selectedIcon = initialIcon.ifBlank { starterIcons.firstOrNull() ?: "⭐" }
        var selectedColor = if (initialColor != 0) initialColor else CategoryIconHelper.COLOR_PALETTE.first()
        var showAllIcons = false

        // 1. Live Preview Card (top of editor)
        val previewCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        val previewBadge = TextView(context).apply {
            textSize = 26f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(14) }
        }
        val previewTextCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val previewTitleView = TextView(context).apply {
            text = initialTitle
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
        }
        val previewSubtitleView = TextView(context).apply {
            text = initialSubtitle
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            setPadding(0, dp(2), 0, 0)
        }
        previewTextCol.addView(previewTitleView)
        previewTextCol.addView(previewSubtitleView)

        val previewRightView = TextView(context).apply {
            text = initialRightBadge
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            visibility = if (initialRightBadge.isNotBlank()) View.VISIBLE else View.GONE
        }

        previewCard.addView(previewBadge)
        previewCard.addView(previewTextCol)
        previewCard.addView(previewRightView)
        parent.addView(previewCard, 0) // Always pinned at the top of the editor!

        // 2. Color Picker Card
        val colorCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = "icon_color_picker_color_section"
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(14), dp(14), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(12)
                bottomMargin = dp(10)
            }
        }
        colorCard.addView(TextView(context).apply {
            text = "Choose Color"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            setPadding(0, 0, 0, dp(10))
        })
        val colorGridHost = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        colorCard.addView(colorGridHost)
        parent.addView(colorCard)

        // 3. Icon Picker Card
        val iconCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = "icon_color_picker_icon_section"
            setBackgroundResource(R.drawable.surface_card)
            setPadding(dp(14), dp(14), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        val iconHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        iconHeader.addView(TextView(context).apply {
            text = "Choose Icon"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val moreIconsToggle = TextView(context).apply {
            text = "More Icons ▾"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_blue))
            setPadding(dp(10), dp(6), dp(6), dp(6))
            isClickable = true
            isFocusable = true
        }
        iconHeader.addView(moreIconsToggle)
        iconCard.addView(iconHeader)

        val iconGridHost = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        iconCard.addView(iconGridHost)
        parent.addView(iconCard)

        fun updatePreviewStyle() {
            previewCard.background = softCardHighlightDrawable(selectedColor, dp(18).toFloat())
            previewBadge.text = selectedIcon
            previewBadge.background = badgeDrawable(selectedColor)
            previewRightView.setTextColor(selectedColor)
        }

        lateinit var renderColors: () -> Unit
        lateinit var renderIcons: () -> Unit

        renderColors = {
            colorGridHost.removeAllViews()
            val palette = CategoryIconHelper.COLOR_PALETTE
            palette.chunked(8).forEach { rowColors ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                }
                rowColors.forEach { swatchColor ->
                    val isSelected = swatchColor == selectedColor
                    val cell = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Select color"
                        setOnClickListener {
                            selectedColor = swatchColor
                            updatePreviewStyle()
                            renderColors()
                            renderIcons()
                            onSelectionChanged(selectedIcon, selectedColor)
                        }
                    }
                    val dot = TextView(context).apply {
                        text = if (isSelected) "✓" else ""
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(swatchColor)
                            if (isSelected) {
                                setStroke(dp(3), ContextCompat.getColor(context, R.color.rss_text))
                            }
                        }
                    }
                    cell.addView(dot)
                    row.addView(cell)
                }
                repeat(8 - rowColors.size) {
                    row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f) })
                }
                colorGridHost.addView(row)
            }
            colorGridHost.addView(TextView(context).apply {
                text = "＋ Custom colour wheel"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.rss_blue))
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), ContextCompat.getColor(context, R.color.rss_card_border))
                    setColor(ContextCompat.getColor(context, R.color.rss_surface))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val hostActivity = context as? Activity ?: return@setOnClickListener
                    ColorWheelPicker.show(hostActivity, selectedColor) { color ->
                        selectedColor = color
                        updatePreviewStyle()
                        renderColors()
                        renderIcons()
                        onSelectionChanged(selectedIcon, selectedColor)
                    }
                }
            })
        }

        renderIcons = {
            iconGridHost.removeAllViews()
            val icons = if (showAllIcons) {
                (starterIcons + CategoryIconHelper.AVAILABLE_EMOJIS).distinct()
            } else {
                (listOf(selectedIcon) + starterIcons).distinct().take(18)
            }
            icons.chunked(6).forEach { rowIcons ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                }
                rowIcons.forEach { emoji ->
                    val isSelected = emoji == selectedIcon
                    val cell = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Select icon $emoji"
                        setOnClickListener {
                            selectedIcon = emoji
                            updatePreviewStyle()
                            renderIcons()
                            onSelectionChanged(selectedIcon, selectedColor)
                        }
                    }
                    val chip = TextView(context).apply {
                        text = emoji
                        textSize = 21f
                        gravity = Gravity.CENTER
                        layoutParams = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (isSelected) {
                                setColor(selectedColor)
                                setStroke(dp(2), ContextCompat.getColor(context, R.color.rss_text))
                            } else {
                                setColor(ContextCompat.getColor(context, R.color.rss_surface_soft))
                            }
                        }
                    }
                    cell.addView(chip)
                    row.addView(cell)
                }
                repeat(6 - rowIcons.size) {
                    row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f) })
                }
                iconGridHost.addView(row)
            }
        }

        moreIconsToggle.setOnClickListener {
            showAllIcons = !showAllIcons
            moreIconsToggle.text = if (showAllIcons) "Fewer Icons ▴" else "More Icons ▾"
            renderIcons()
        }

        updatePreviewStyle()
        renderColors()
        renderIcons()

        return { title, subtitle, rightBadge ->
            previewTitleView.text = title
            previewSubtitleView.text = subtitle
            previewRightView.text = rightBadge
            previewRightView.visibility = if (rightBadge.isNotBlank()) View.VISIBLE else View.GONE
        }
    }
}
