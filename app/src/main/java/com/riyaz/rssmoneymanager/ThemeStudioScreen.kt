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
        var appearance = ThemeManager.getAppearanceMode(activity)
        var previewPage = "Home"
        var renderPreview: () -> Unit = {}
        var updateModeButtons: () -> Unit = {}
        var editCustom: TextView? = null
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
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            }
        }
        val previewTitle = label("Live preview • Home", 14f, true)
        previewCard.addView(previewTitle)
        val balance = TextView(activity).apply {
            text = "TOTAL BALANCE\n••••••••"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(18), dp(10), dp(18))
        }
        previewCard.addView(balance, LinearLayout.LayoutParams(-1, dp(104)).apply { topMargin = dp(10) })
        val metrics = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun metric(title: String, value: String, color: Int) = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface))
            }
            setPadding(dp(8), dp(12), dp(8), dp(12))
            addView(label(title, 12f))
            addView(TextView(activity).apply {
                text = value; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(color)
            })
        }
        metrics.addView(metric("INCOME", "••••••", Color.rgb(22,163,74)), LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(View(activity), LinearLayout.LayoutParams(dp(8), 1))
        metrics.addView(metric("EXPENSE", "••••••", Color.rgb(239,68,68)), LinearLayout.LayoutParams(0, -2, 1f))
        previewCard.addView(metrics, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val action = TextView(activity).apply {
            text = "＋  New Transaction"
            gravity = Gravity.CENTER
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            setOnClickListener { }
        }
        previewCard.addView(action, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val pageTabs = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Home", "Wallets", "Transactions").forEach { page ->
            val tab = label(page, 12f, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener {
                    previewPage = page
                    previewTitle.text = "Live preview • $page"
                    renderPreview()
                    pageTabs.childrenTint(selected.accent)
                }
            }
            pageTabs.addView(tab)
        }
        previewCard.addView(pageTabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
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
            previewTitle.text = "Live preview • $previewPage"
        }
        paletteContainer.addView(label("COLOR THEMES", 12f, true))
        val grid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var editCustomButton: TextView? = null
        fun addThemeRows() {
            grid.removeAllViews()
            val themes = ThemeManager.getAllThemes(activity)
            themes.chunked(2).forEach { pair ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, dp(58)).apply { topMargin = dp(7) }
                }
                pair.forEach { theme ->
                    val tile = TextView(activity).apply {
                        text = (if (selected.id == theme.id) "✓  " else "") + theme.displayName
                        textSize = 13f
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setTextColor(if (theme.id == selected.id) theme.onAccent else ContextCompat.getColor(activity, R.color.rss_text))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(12).toFloat()
                            setColor(if (theme.id == selected.id) theme.accent else ContextCompat.getColor(activity, R.color.rss_surface_soft))
                            if (theme.id != selected.id) setStroke(dp(1), theme.accent)
                        }
                        layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(6) }
                        setOnClickListener { selected = theme; addThemeRows(); editCustomButton?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE; renderPreview() }
                        if (theme.id.startsWith("custom_")) setOnLongClickListener {
                            androidx.appcompat.app.AlertDialog.Builder(activity)
                                .setTitle("Delete custom colour?")
                                .setMessage("This saved custom theme will be removed.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ ->
                                    ThemeManager.deleteCustomTheme(activity, theme.id)
                                    if (selected.id == theme.id) selected = ThemeManager.getColorTheme(activity)
                                    addThemeRows()
                                    editCustom?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                                    renderPreview()
                                }.show()
                            true
                        }
                    }
                    row.addView(tile)
                }
                if (pair.size == 1) row.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                grid.addView(row)
            }
        }
        addThemeRows()
        paletteContainer.addView(grid)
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
                ColorWheelPicker.show(activity, selected.accent, null) { color ->
                    selected = ThemeManager.saveCustomTheme(activity, color)
                    addThemeRows()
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
                ColorWheelPicker.show(activity, selected.accent, editingId) { color ->
                    selected = ThemeManager.saveCustomTheme(activity, color, editingId)
                    addThemeRows()
                    renderPreview()
                    editCustom?.visibility = if (selected.id.startsWith("custom_")) View.VISIBLE else View.GONE
                }
            }
        }
        editCustom = editCustomView
        editCustomButton = editCustomView
        paletteContainer.addView(editCustomView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        scrollContent.addView(paletteContainer)
        scrollContent.addView(label("APPEARANCE", 12f, true).apply { setPadding(0, dp(14), 0, dp(8)) })
        val modes = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Light" to "light", "Dark" to "dark", "System" to "system").forEach { (title, value) ->
            val b = label(title, 14f, true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) }
                setOnClickListener { appearance = value; renderPreview(); updateModeButtons() }
            }
            modes.addView(b)
        }
        updateModeButtons = {
            for (i in 0 until modes.childCount) {
                val child = modes.getChildAt(i) as TextView
                val value = listOf("light", "dark", "system")[i]
                child.background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (appearance == value) selected.accent else ContextCompat.getColor(activity, R.color.rss_surface_soft))
                }
                child.setTextColor(if (appearance == value) selected.onAccent else ContextCompat.getColor(activity, R.color.rss_text))
            }
        }
        scrollContent.addView(modes)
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
        footer.addView(footerButton("Apply", true) {
            ThemeManager.setColorTheme(activity, selected.id)
            ThemeManager.setAppearanceMode(activity, appearance)
            onClose(root)
            activity.recreate()
        })
        column.addView(footer)
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        renderPreview()
        updateModeButtons()
        return root
    }

    private fun LinearLayout.childrenTint(color: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i) as? TextView ?: continue
            child.setTextColor(color)
        }
    }
}
