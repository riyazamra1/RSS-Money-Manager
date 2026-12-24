package com.riyaz.rssmoneymanager

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

/** Full-page theme selection with an isolated preview until Apply is pressed. */
object ThemeStudioScreen {
    fun show(activity: Activity, onClose: (View) -> Unit): View {
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        val original = ThemeManager.getColorTheme(activity)
        var selected = original
        val appearance = ThemeManager.getAppearanceMode(activity)
        var previewPage = "Home"
        var renderPreview: () -> Unit = {}
        var editCustomButton: TextView? = null
        var applyFooterButton: TextView? = null
        val root = FrameLayout(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            elevation = 100f
            isFocusableInTouchMode = true
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(14))
        }
        fun label(text: String, size: Float = 14f, bold: Boolean = false) = TextView(activity).apply {
            this.text = text
            textSize = size
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = label("‹", 32f).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(52))
            setOnClickListener { onClose(root) }
        }
        header.addView(back)
        header.addView(label("Theme Studio", 21f, true), LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(header)

        val scrollContent = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val paletteContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(8))
        }
        val previewCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            }
        }
        val previewTitle = label("Live preview • Home", 11.5f, true)
        previewCard.addView(previewTitle)
        val balance = TextView(activity).apply {
            text = "TOTAL BALANCE\n••••••••"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(6), dp(3), dp(6), dp(3))
        }
        previewCard.addView(balance, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(4) })
        val metrics = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun metric(title: String, value: String, color: Int) = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface))
            }
            setPadding(dp(5), dp(4), dp(5), dp(4))
            addView(label(title, 10.5f))
            addView(TextView(activity).apply {
                text = value; textSize = 11.5f; setTypeface(typeface, Typeface.BOLD); setTextColor(color)
            })
        }
        metrics.addView(metric("INCOME", "••••••", Color.rgb(22,163,74)), LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(View(activity), LinearLayout.LayoutParams(dp(8), 1))
        metrics.addView(metric("EXPENSE", "••••••", Color.rgb(239,68,68)), LinearLayout.LayoutParams(0, -2, 1f))
        previewCard.addView(metrics, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        val action = TextView(activity).apply {
            text = "＋  New Transaction"
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(7), dp(3), dp(7), dp(3))
            setOnClickListener { }
        }
        previewCard.addView(action, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        val pageTabs = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Home", "Wallets", "Transactions").forEach { page ->
            val tab = label(page, 10.5f, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(3), dp(4), dp(3))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener {
                    previewPage = page
                    previewTitle.text = "Live preview • $page"
                    renderPreview()
                }
            }
            pageTabs.addView(tab)
        }
        previewCard.addView(pageTabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        renderPreview = {
            val darkPreview = when (appearance) {
                ThemeManager.APPEARANCE_DARK -> true
                ThemeManager.APPEARANCE_LIGHT -> false
                else -> ThemeManager.isDarkActive(activity)
            }
            val pageSurface = if (darkPreview) Color.rgb(25, 29, 38) else Color.WHITE
            val cardSurface = if (darkPreview) Color.rgb(36, 42, 54) else Color.rgb(245, 247, 251)
            previewCard.background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(cardSurface)
                setStroke(dp(1), if (darkPreview) Color.rgb(55, 63, 78) else Color.rgb(230, 234, 241))
            }
            balance.background = GradientDrawable().apply {
                cornerRadius = dp(15).toFloat()
                setColor(if (darkPreview) selected.accentDark else selected.accent)
            }
            balance.setTextColor(selected.onAccent)
            balance.text = when (previewPage) {
                "Wallets" -> "MY WALLETS\n••••••••"
                "Transactions" -> "TRANSACTIONS\n••••••••"
                else -> "TOTAL BALANCE\n••••••••"
            }
            action.text = when (previewPage) {
                "Wallets" -> "＋  Add Wallet"
                "Transactions" -> "＋  New Transaction"
                else -> "＋  Quick Action"
            }
            action.background = GradientDrawable().apply {
                cornerRadius = dp(13).toFloat()
                setColor(selected.accent)
            }
            action.setTextColor(selected.onAccent)
            previewTitle.setTextColor(if (darkPreview) Color.WHITE else Color.rgb(35, 42, 54))
            for (i in 0 until metrics.childCount) {
                val metricCard = metrics.getChildAt(i) as? LinearLayout ?: continue
                metricCard.background = GradientDrawable().apply {
                    cornerRadius = dp(13).toFloat()
                    setColor(pageSurface)
                    setStroke(dp(1), if (darkPreview) Color.rgb(55, 63, 78) else Color.rgb(230, 234, 241))
                }
                for (j in 0 until metricCard.childCount) {
                    val item = metricCard.getChildAt(j) as? TextView ?: continue
                    item.setTextColor(when {
                        j == 0 && darkPreview -> Color.LTGRAY
                        j == 0 -> Color.DKGRAY
                        i == 0 -> Color.rgb(22, 163, 74)
                        else -> Color.rgb(239, 68, 68)
                    })
                }
            }
            for (i in 0 until pageTabs.childCount) {
                val tab = pageTabs.getChildAt(i) as TextView
                val active = tab.text.toString() == previewPage
                tab.background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (active) selected.accentSoft(darkPreview) else Color.TRANSPARENT)
                }
                tab.setTextColor(if (active) selected.accent else if (darkPreview) Color.LTGRAY else Color.DKGRAY)
            }
            applyFooterButton?.let { applyBtn ->
                applyBtn.background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(selected.accent)
                }
                applyBtn.setTextColor(selected.onAccent)
            }
            previewTitle.text = "Live preview • $previewPage"
        }
        val grid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val savedCustomGrid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        fun confirmAndDeleteCustomTheme(theme: AppColorTheme, onRefreshRows: () -> Unit) {
            androidx.appcompat.app.AlertDialog.Builder(activity)
                .setTitle("Delete saved colour?")
                .setMessage("\"${theme.displayName}\" will be removed. Built-in themes will not be affected.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ ->
                    ThemeManager.deleteCustomTheme(activity, theme.id)
                    if (selected.id == theme.id) selected = ThemeManager.getColorTheme(activity)
                    onRefreshRows()
                    editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                    renderPreview()
                }.show()
        }

        fun renderThemeRows(target: LinearLayout, themes: List<AppColorTheme>, customThemes: Boolean) {
            target.removeAllViews()
            if (customThemes && themes.isEmpty()) {
                target.addView(TextView(activity).apply {
                    text = "No custom themes saved yet."
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                    setPadding(dp(2), dp(4), dp(2), dp(4))
                })
                return
            }
            val refreshAllRows = {
                renderThemeRows(grid, ThemeManager.AVAILABLE_THEMES, customThemes = false)
                renderThemeRows(savedCustomGrid, ThemeManager.getSavedCustomThemes(activity), customThemes = true)
            }
            themes.chunked(2).forEach { pair ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, dp(64)).apply { topMargin = dp(6) }
                }
                pair.forEach { theme ->
                    val dark = appearance == ThemeManager.APPEARANCE_DARK ||
                        (appearance == ThemeManager.APPEARANCE_SYSTEM && ThemeManager.isDarkActive(activity))
                    val tile = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(8), dp(5), dp(8), dp(5))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(12).toFloat()
                            setColor(if (theme.id == selected.id) theme.accentSoft(dark) else ContextCompat.getColor(activity, R.color.rss_surface_soft))
                            setStroke(dp(if (theme.id == selected.id) 2 else 1), theme.accent)
                        }
                        layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(6) }
                        setOnClickListener {
                            selected = theme
                            refreshAllRows()
                            editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                            renderPreview()
                        }
                        if (customThemes) setOnLongClickListener {
                            confirmAndDeleteCustomTheme(theme, refreshAllRows)
                            true
                        }
                    }
                    val swatches = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf(theme.accent, theme.accentDark, theme.accentSoftLightHex, theme.accentSoftDarkHex).forEach { value ->
                        val color = when (value) {
                            is Int -> value
                            is String -> Color.parseColor(value)
                            else -> theme.accent
                        }
                        swatches.addView(View(activity).apply {
                            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(3).toFloat() }
                            layoutParams = LinearLayout.LayoutParams(0, dp(10), 1f).apply { marginEnd = dp(3) }
                        })
                    }
                    tile.addView(swatches, LinearLayout.LayoutParams(-1, dp(10)))
                    val labelRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    labelRow.addView(TextView(activity).apply {
                        text = (if (selected.id == theme.id) "✓  " else "") + theme.displayName
                        textSize = 12.5f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                    }, LinearLayout.LayoutParams(0, -1, 1f))
                    if (customThemes) {
                        labelRow.addView(TextView(activity).apply {
                            tag = "delete_custom_theme_${theme.id}"
                            text = "✕"
                            textSize = 12f
                            gravity = Gravity.CENTER
                            contentDescription = "Delete ${theme.displayName}"
                            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                            setOnClickListener {
                                confirmAndDeleteCustomTheme(theme, refreshAllRows)
                            }
                        })
                    }
                    tile.addView(labelRow, LinearLayout.LayoutParams(-1, 0, 1f))
                    row.addView(tile)
                }
                if (pair.size == 1) row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                target.addView(row)
            }
        }

        fun addThemeRows() {
            renderThemeRows(grid, ThemeManager.AVAILABLE_THEMES, customThemes = false)
            renderThemeRows(savedCustomGrid, ThemeManager.getSavedCustomThemes(activity), customThemes = true)
        }

        paletteContainer.addView(label("BUILT-IN THEMES", 12f, true))
        paletteContainer.addView(grid)
        paletteContainer.addView(label("SAVED CUSTOM THEMES", 12f, true).apply {
            setPadding(0, dp(12), 0, dp(2))
        })
        paletteContainer.addView(savedCustomGrid)
        addThemeRows()
        val custom = TextView(activity).apply {
            text = "＋  Create custom colour with colour wheel"
            gravity = Gravity.CENTER
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_blue))
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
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
                    addThemeRows()
                    editCustomButton?.visibility = View.VISIBLE
                    renderPreview()
                }
            }
        }
        paletteContainer.addView(custom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val editCustomView = TextView(activity).apply {
            text = "✎  Edit selected custom colour"
            gravity = Gravity.CENTER
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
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
                    addThemeRows()
                    renderPreview()
                    editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                }
            }
        }
        editCustomButton = editCustomView
        paletteContainer.addView(editCustomView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        scrollContent.addView(paletteContainer)
        scrollContent.addView(label("Preview updates here only. Your current theme stays unchanged until you tap Apply.", 12f).apply {
            setPadding(0, dp(8), 0, dp(8))
        })
        scrollContent.addView(previewCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val scroller = ScrollView(activity).apply { isFillViewport = true; addView(scrollContent) }
        column.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun footerButton(text: String, accent: Boolean, onClick: () -> Unit) = TextView(activity).apply {
            this.text = text; gravity = Gravity.CENTER; textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(5); marginEnd = dp(5) }
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (accent) selected.accent else ContextCompat.getColor(activity, R.color.rss_surface_soft))
            }
            setTextColor(if (accent) selected.onAccent else ContextCompat.getColor(activity, R.color.rss_text))
            setOnClickListener { onClick() }
        }
        footer.addView(footerButton("Cancel", false) { onClose(root) })
        val applyBtn = footerButton("Apply", true) {
            ThemeManager.setColorTheme(activity, selected.id)
            onClose(root)
            activity.recreate()
        }
        applyFooterButton = applyBtn
        footer.addView(applyBtn)
        column.addView(footer)
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        renderPreview()
        return root
    }

    private fun LinearLayout.childrenTint(color: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i) as? TextView ?: continue
            child.setTextColor(color)
        }
    }
}
