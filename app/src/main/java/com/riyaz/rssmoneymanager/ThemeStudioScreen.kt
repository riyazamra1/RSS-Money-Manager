package com.riyaz.rssmoneymanager

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils

/**
 * Full-page Theme Studio with a live Light/Dark preview card, modern preset swatch cards,
 * saved custom theme management, and isolated preview until Apply Theme is pressed.
 */
object ThemeStudioScreen {
    fun show(activity: Activity, onClose: (View) -> Unit): View {
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        val isAppDark = ThemeManager.isDarkActive(activity)
        val original = ThemeManager.getColorTheme(activity)
        var selected = original
        var darkPreview = when (ThemeManager.getAppearanceMode(activity)) {
            ThemeManager.APPEARANCE_DARK -> true
            ThemeManager.APPEARANCE_LIGHT -> false
            else -> isAppDark
        }
        var previewPage = "Home"
        var renderPreview: () -> Unit = {}
        var editCustomButton: TextView? = null
        var applyFooterButton: TextView? = null

        val rootBg = ContextCompat.getColor(activity, R.color.rss_surface_soft)
        val surfaceBg = ContextCompat.getColor(activity, R.color.rss_surface)
        val borderColor = ContextCompat.getColor(activity, R.color.rss_card_border)
        val textColor = ContextCompat.getColor(activity, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(activity, R.color.rss_muted)

        val root = FrameLayout(activity).apply {
            setBackgroundColor(rootBg)
            elevation = 100f
            isFocusableInTouchMode = true
            isClickable = true
        }

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun textLabel(
            text: String,
            size: Float = 14f,
            bold: Boolean = false,
            color: Int = textColor
        ) = TextView(activity).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

        // Top App Bar
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceBg)
            setPadding(dp(8), dp(8), dp(16), dp(8))
        }
        val backBtn = textLabel("←", 24f, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Back"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { onClose(root) }
        }
        val titleStack = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) }
        }
        titleStack.addView(textLabel("Theme Studio", 20f, true))
        titleStack.addView(textLabel("Preview palettes safely before applying", 12f, false, mutedColor))
        header.addView(backBtn)
        header.addView(titleStack)
        column.addView(header)
        column.addView(View(activity).apply {
            setBackgroundColor(borderColor)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
        })

        // Scrollable Body
        val scrollContent = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(20))
        }

        // ---- 1. LIVE INTERFACE PREVIEW CARD ----
        val previewSectionHeader = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
        val previewHeading = textLabel("LIVE PREVIEW", 11.5f, true, mutedColor).apply {
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val modeSwitch = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_pill_bg))
                setStroke(dp(1), borderColor)
            }
        }
        val lightModeBtn = textLabel("Light", 11.5f, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            isClickable = true
            isFocusable = true
        }
        val darkModeBtn = textLabel("Dark", 11.5f, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            isClickable = true
            isFocusable = true
        }
        modeSwitch.addView(lightModeBtn)
        modeSwitch.addView(darkModeBtn)
        SwipeTabNavigator.attachOptionBar(
            bar = modeSwitch,
            selectedIndexProvider = { if (darkPreview) 1 else 0 },
            tabCount = 2
        ) { nextIdx ->
            darkPreview = nextIdx == 1
            renderPreview()
        }
        previewSectionHeader.addView(previewHeading)
        previewSectionHeader.addView(modeSwitch)
        scrollContent.addView(previewSectionHeader)

        val previewCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }

        // Hero balance card inside preview (generous spacing, never cramped)
        val balanceCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val balanceTopRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val balanceCaption = textLabel("TOTAL BALANCE", 10.5f, true).apply {
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val balanceBadge = textLabel("Active", 10.5f, true).apply {
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        balanceTopRow.addView(balanceCaption)
        balanceTopRow.addView(balanceBadge)
        val balanceAmount = textLabel("Rs 124,500.00", 22f, true).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        }
        balanceCard.addView(balanceTopRow)
        balanceCard.addView(balanceAmount)
        previewCard.addView(balanceCard, LinearLayout.LayoutParams(-1, -2))

        // Income & Expense summary tiles
        val metricsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        fun buildMetricTile(title: String, amount: String, color: Int): Triple<LinearLayout, TextView, TextView> {
            val tile = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val titleTv = textLabel(title, 10.5f, true).apply { letterSpacing = 0.05f }
            val valueTv = textLabel(amount, 14f, true, color).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) }
            }
            tile.addView(titleTv)
            tile.addView(valueTv)
            return Triple(tile, titleTv, valueTv)
        }
        val (incomeTile, incomeLabel, incomeVal) = buildMetricTile("INCOME", "+Rs 85,000", Color.parseColor("#16A34A"))
        val (expenseTile, expenseLabel, expenseVal) = buildMetricTile("EXPENSE", "-Rs 32,400", Color.parseColor("#EF4444"))
        metricsRow.addView(incomeTile, LinearLayout.LayoutParams(0, -2, 1f))
        metricsRow.addView(View(activity), LinearLayout.LayoutParams(dp(10), 1))
        metricsRow.addView(expenseTile, LinearLayout.LayoutParams(0, -2, 1f))
        previewCard.addView(metricsRow)

        // Realistic sample transaction row inside preview
        val sampleRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        val sampleDot = TextView(activity).apply {
            text = "🛒"
            textSize = 14f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) }
        }
        val sampleTextCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val sampleTitle = textLabel("Groceries Market", 13f, true)
        val sampleSub = textLabel("House Expenses • Cash", 11f, false, mutedColor)
        sampleTextCol.addView(sampleTitle)
        sampleTextCol.addView(sampleSub)
        val sampleAmount = textLabel("-Rs 4,250", 13f, true, Color.parseColor("#EF4444"))
        sampleRow.addView(sampleDot)
        sampleRow.addView(sampleTextCol)
        sampleRow.addView(sampleAmount)
        previewCard.addView(sampleRow)

        // Primary action button preview
        val previewAction = textLabel("＋  New Transaction", 13.5f, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        previewCard.addView(previewAction)

        // Preview mini page switcher tabs
        val pageTabs = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        val previewPages = listOf("Home", "Wallets", "Transactions")
        previewPages.forEach { page ->
            val tab = textLabel(page, 11.5f, true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(8), dp(7), dp(8), dp(7))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener {
                    previewPage = page
                    renderPreview()
                }
            }
            pageTabs.addView(tab)
        }
        SwipeTabNavigator.attachOptionBar(
            bar = pageTabs,
            selectedIndexProvider = { previewPages.indexOf(previewPage).coerceAtLeast(0) },
            tabCount = previewPages.size
        ) { nextIdx ->
            previewPage = previewPages[nextIdx]
            renderPreview()
        }
        SwipeTabNavigator.registerOverlaySwipe(
            overlayRoot = root,
            tabCount = previewPages.size,
            selectedIndexProvider = { previewPages.indexOf(previewPage).coerceAtLeast(0) },
            onTabSelected = { nextIdx ->
                previewPage = previewPages[nextIdx]
                renderPreview()
            }
        )
        previewCard.addView(pageTabs)
        scrollContent.addView(previewCard, LinearLayout.LayoutParams(-1, -2))

        lightModeBtn.setOnClickListener {
            darkPreview = false
            renderPreview()
        }
        darkModeBtn.setOnClickListener {
            darkPreview = true
            renderPreview()
        }

        // ---- 2. BUILT-IN & CUSTOM PALETTES ----
        val presetGrid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val savedCustomGrid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        scrollContent.addView(textLabel("BUILT-IN THEMES", 11.5f, true, mutedColor).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(20), 0, dp(8))
        })
        scrollContent.addView(presetGrid)

        scrollContent.addView(textLabel("SAVED CUSTOM THEMES", 11.5f, true, mutedColor).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(18), 0, dp(8))
        })
        scrollContent.addView(savedCustomGrid)

        fun confirmAndDeleteCustomTheme(theme: AppColorTheme, onRefresh: () -> Unit) {
            androidx.appcompat.app.AlertDialog.Builder(activity)
                .setTitle("Delete saved theme?")
                .setMessage("\"${theme.displayName}\" will be removed. Built-in themes will not be affected.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ ->
                    ThemeManager.deleteCustomTheme(activity, theme.id)
                    if (selected.id == theme.id) selected = ThemeManager.getColorTheme(activity)
                    onRefresh()
                    editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                    renderPreview()
                }.show()
        }

        fun renderThemeCards(target: LinearLayout, themes: List<AppColorTheme>, customThemes: Boolean) {
            target.removeAllViews()
            if (customThemes && themes.isEmpty()) {
                val emptyBox = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(surfaceBg)
                        setStroke(dp(1), borderColor)
                    }
                }
                emptyBox.addView(textLabel("No custom themes saved yet", 13f, true))
                emptyBox.addView(textLabel("Use the color wheel below to craft your own palette.", 11.5f, false, mutedColor).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, 0)
                })
                target.addView(emptyBox)
                return
            }

            val refreshAll = {
                renderThemeCards(presetGrid, ThemeManager.AVAILABLE_THEMES, customThemes = false)
                renderThemeCards(savedCustomGrid, ThemeManager.getSavedCustomThemes(activity), customThemes = true)
            }

            themes.chunked(2).forEach { pair ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                }
                pair.forEachIndexed { idx, theme ->
                    val isSelected = theme.id == selected.id
                    val card = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        isClickable = true
                        isFocusable = true
                        background = GradientDrawable().apply {
                            cornerRadius = dp(16).toFloat()
                            setColor(if (isSelected) theme.accentSoft(isAppDark) else surfaceBg)
                            setStroke(dp(if (isSelected) 2 else 1), if (isSelected) theme.accent else borderColor)
                        }
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (idx == 0) marginEnd = dp(5) else marginStart = dp(5)
                        }
                        setOnClickListener {
                            selected = theme
                            refreshAll()
                            editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                            renderPreview()
                        }
                        if (customThemes) {
                            setOnLongClickListener {
                                confirmAndDeleteCustomTheme(theme, refreshAll)
                                true
                            }
                        }
                    }

                    // Rich swatch preview bar
                    val swatchRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { bottomMargin = dp(10) }
                    }
                    swatchRow.addView(View(activity).apply {
                        background = GradientDrawable().apply {
                            cornerRadii = floatArrayOf(dp(8).toFloat(), dp(8).toFloat(), 0f, 0f, 0f, 0f, dp(8).toFloat(), dp(8).toFloat())
                            setColor(theme.accent)
                        }
                        layoutParams = LinearLayout.LayoutParams(0, -1, 2.2f)
                    })
                    swatchRow.addView(View(activity).apply {
                        background = GradientDrawable().apply { setColor(theme.accentDark) }
                        layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                    })
                    swatchRow.addView(View(activity).apply {
                        background = GradientDrawable().apply {
                            cornerRadii = floatArrayOf(0f, 0f, dp(8).toFloat(), dp(8).toFloat(), dp(8).toFloat(), dp(8).toFloat(), 0f, 0f)
                            setColor(theme.accentSoft(darkPreview))
                        }
                        layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                    })
                    card.addView(swatchRow)

                    // Name + active checkmark / delete row
                    val metaRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val names = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    names.addView(textLabel(theme.displayName, 13f, true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    names.addView(textLabel(theme.accentHex.uppercase(), 10.5f, false, mutedColor).apply {
                        setPadding(0, dp(2), 0, 0)
                    })
                    metaRow.addView(names)

                    if (isSelected) {
                        metaRow.addView(TextView(activity).apply {
                            text = "✓"
                            textSize = 13f
                            gravity = Gravity.CENTER
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(theme.onAccent)
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(theme.accent)
                            }
                            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                        })
                    } else if (customThemes) {
                        metaRow.addView(TextView(activity).apply {
                            tag = "delete_custom_theme_${theme.id}"
                            text = "✕"
                            textSize = 12f
                            gravity = Gravity.CENTER
                            contentDescription = "Delete ${theme.displayName}"
                            setTextColor(mutedColor)
                            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                            setOnClickListener { confirmAndDeleteCustomTheme(theme, refreshAll) }
                        })
                    }
                    card.addView(metaRow)
                    row.addView(card)
                }
                if (pair.size == 1) {
                    row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(5) })
                }
                target.addView(row)
            }
        }

        fun refreshPalettes() {
            renderThemeCards(presetGrid, ThemeManager.AVAILABLE_THEMES, customThemes = false)
            renderThemeCards(savedCustomGrid, ThemeManager.getSavedCustomThemes(activity), customThemes = true)
        }

        // Action CTAs for Custom Color Wheel
        val createBtn = textLabel("＋  Create Custom Theme with Color Wheel", 14f, true, ContextCompat.getColor(activity, R.color.rss_blue)).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(surfaceBg)
                setStroke(dp(1), ContextCompat.getColor(activity, R.color.rss_blue))
            }
            setOnClickListener {
                ColorWheelPicker.showWithOptions(
                    activity = activity,
                    initialColor = selected.accent,
                    existingThemeId = null,
                    showNameInput = true,
                    initialName = ""
                ) { color, customName ->
                    selected = ThemeManager.saveCustomTheme(activity, color, customName = customName)
                    refreshPalettes()
                    editCustomButton?.visibility = View.VISIBLE
                    renderPreview()
                }
            }
        }
        scrollContent.addView(createBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val editBtn = textLabel("✎  Edit Selected Custom Theme", 13.5f, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(surfaceBg)
                setStroke(dp(1), borderColor)
            }
            visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
            setOnClickListener {
                val editingId = selected.id
                ColorWheelPicker.showWithOptions(
                    activity = activity,
                    initialColor = selected.accent,
                    existingThemeId = editingId,
                    showNameInput = true,
                    initialName = selected.displayName
                ) { color, customName ->
                    selected = ThemeManager.saveCustomTheme(activity, color, existingId = editingId, customName = customName)
                    refreshPalettes()
                    editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                    renderPreview()
                }
            }
        }
        editCustomButton = editBtn
        scrollContent.addView(editBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val scroller = ScrollView(activity).apply {
            isFillViewport = true
            addView(scrollContent)
        }
        column.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))

        // ---- 3. PINNED BOTTOM APPLY BAR ----
        column.addView(View(activity).apply {
            setBackgroundColor(borderColor)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
        })
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(surfaceBg)
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }
        val cancelBtn = textLabel("Cancel", 14.5f, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) }
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_pill_bg))
                setStroke(dp(1), borderColor)
            }
            setOnClickListener { onClose(root) }
        }
        val applyBtn = textLabel("Apply Theme", 14.5f, true, selected.onAccent).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1.4f).apply { marginStart = dp(4) }
            setOnClickListener {
                ThemeManager.setColorTheme(activity, selected.id)
                onClose(root)
                SecurityManager.markInternalRecreate()
                activity.recreate()
            }
        }
        applyFooterButton = applyBtn
        footer.addView(cancelBtn)
        footer.addView(applyBtn)
        column.addView(footer)

        // Render Live Preview
        renderPreview = {
            val previewSurface = if (darkPreview) Color.parseColor("#111318") else Color.parseColor("#F4F6FA")
            val previewTileBg = if (darkPreview) Color.parseColor("#1A1D24") else Color.WHITE
            val previewStroke = if (darkPreview) Color.parseColor("#2A2E39") else Color.parseColor("#E5E9F0")
            val previewText = if (darkPreview) Color.parseColor("#F4F6FA") else Color.parseColor("#182230")
            val previewMuted = if (darkPreview) Color.parseColor("#9BA3B4") else Color.parseColor("#6B7280")
            val heroBg = if (darkPreview) selected.accentDark else selected.accent
            val heroOnText = if (ColorUtils.calculateLuminance(heroBg) < 0.42) Color.WHITE else Color.parseColor("#171717")
            val incColor = if (darkPreview) Color.parseColor("#22C55E") else Color.parseColor("#16A34A")
            val expColor = if (darkPreview) Color.parseColor("#F87171") else Color.parseColor("#DC2626")

            // Update Light/Dark toggle buttons
            lightModeBtn.background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (!darkPreview) surfaceBg else Color.TRANSPARENT)
            }
            lightModeBtn.setTextColor(if (!darkPreview) textColor else mutedColor)
            darkModeBtn.background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (darkPreview) surfaceBg else Color.TRANSPARENT)
            }
            darkModeBtn.setTextColor(if (darkPreview) textColor else mutedColor)

            previewCard.background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(previewSurface)
                setStroke(dp(1), previewStroke)
            }
            balanceCard.background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(heroBg)
            }
            balanceCaption.text = when (previewPage) {
                "Wallets" -> "CONSOLIDATED WALLETS"
                "Transactions" -> "LEDGER BALANCE"
                else -> "TOTAL BALANCE"
            }
            balanceCaption.setTextColor(ColorUtils.setAlphaComponent(heroOnText, 200))
            balanceBadge.text = selected.displayName
            balanceBadge.setTextColor(heroOnText)
            balanceBadge.background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(ColorUtils.setAlphaComponent(heroOnText, 32))
            }
            balanceAmount.setTextColor(heroOnText)

            listOf(incomeTile, expenseTile).forEach {
                it.background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(previewTileBg)
                    setStroke(dp(1), previewStroke)
                }
            }
            incomeLabel.setTextColor(previewMuted)
            expenseLabel.setTextColor(previewMuted)
            incomeVal.setTextColor(incColor)
            expenseVal.setTextColor(expColor)

            sampleRow.background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(previewTileBg)
                setStroke(dp(1), previewStroke)
            }
            sampleDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(selected.accentSoft(darkPreview))
            }
            sampleTitle.setTextColor(previewText)
            sampleSub.setTextColor(previewMuted)
            sampleAmount.setTextColor(expColor)

            previewAction.text = when (previewPage) {
                "Wallets" -> "＋  Add Wallet"
                "Transactions" -> "＋  New Transaction"
                else -> "＋  Quick Add Entry"
            }
            previewAction.background = GradientDrawable().apply {
                cornerRadius = dp(13).toFloat()
                setColor(selected.accent)
            }
            previewAction.setTextColor(selected.onAccent)

            pageTabs.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(previewTileBg)
                setStroke(dp(1), previewStroke)
            }
            for (i in 0 until pageTabs.childCount) {
                val tab = pageTabs.getChildAt(i) as TextView
                val active = tab.text.toString() == previewPage
                tab.background = GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(if (active) selected.accentSoft(darkPreview) else Color.TRANSPARENT)
                }
                tab.setTextColor(if (active) selected.accent else previewMuted)
            }

            applyFooterButton?.let { btn ->
                btn.background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(selected.accent)
                }
                btn.setTextColor(selected.onAccent)
            }

            refreshPalettes()
        }

        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        renderPreview()
        return root
    }
}
