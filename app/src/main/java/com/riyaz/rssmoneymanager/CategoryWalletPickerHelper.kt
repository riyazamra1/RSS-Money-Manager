package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray

/** Shared, data-backed selectors for categories and wallets. */
object CategoryWalletPickerHelper {
    private data class WalletOption(val name: String, val icon: String, val color: Int)

    fun showCategoryPicker(context: Context, root: ViewGroup, activeOverlays: MutableList<View>,
        type: String, selected: String, includeOverall: Boolean = false, onSelected: (String) -> Unit) {
        CategoryIconHelper.init(context)
        var mode = "GRID"
        val categories = (if (includeOverall) listOf("Overall") else emptyList()) + CategoryIconHelper.loadOrderedCategories(context, type)
        val handle = IconColorPickerHelper.openFullScreenOverlay(context, root, activeOverlays,
            "Select $type Category", "shared_category_picker", "categories", elevationDp = 48f)
        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        handle.content.addView(controls)
        handle.content.addView(list)
        fun render() {
            controls.removeAllViews(); list.removeAllViews()
            val theme = ThemeManager.getColorTheme(context)
            listOf("GRID" to "⊞ Grid View", "TREE" to "🌲 Tree View").forEach { (key, label) ->
                controls.addView(TextView(context).apply {
                    text = label; gravity = Gravity.CENTER; textSize = 13f
                    setTypeface(null, if (mode == key) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (mode == key) theme.onAccent else Color.GRAY)
                    background = GradientDrawable().apply { cornerRadius = 12f; setColor(if (mode == key) theme.accent else Color.TRANSPARENT) }
                    setPadding(18, 12, 18, 12)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 6 }
                    setOnClickListener { mode = key; render() }
                })
            }
            if (mode == "GRID") {
                categories.chunked(3).forEach { chunk ->
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    chunk.forEach { name ->
                        val badge = if (name.equals("Overall", true)) CategoryBadge("📊", ThemeManager.getColorTheme(context).accent, ThemeManager.getColorTheme(context).accentSoft(ThemeManager.isDarkActive(context))) else CategoryIconHelper.badgeForCategory(name, context, type)
                        val chosen = name.equals(selected, true)
                        row.addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(4, 8, 4, 8)
                            layoutParams = LinearLayout.LayoutParams(0, 92, 1f).apply { setMargins(3, 3, 3, 3) }
                            background = GradientDrawable().apply {
                                cornerRadius = 14f
                                setColor(if (chosen) theme.accentSoft(ThemeManager.isDarkActive(context)) else Color.TRANSPARENT)
                                if (chosen) setStroke(2, theme.accent)
                            }
                            addView(TextView(context).apply {
                                text = badge.emoji; textSize = 23f; gravity = Gravity.CENTER
                                background = CategoryIconHelper.colorfulBadgeDrawable(badge, true)
                                layoutParams = LinearLayout.LayoutParams(46, 46)
                            })
                            addView(TextView(context).apply {
                                text = name; textSize = 11.5f; gravity = Gravity.CENTER; maxLines = 2
                                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
                                setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                            })
                            isClickable = true
                            tag = "shared_category_option"
                            tag = "shared_category_option"
                        setOnClickListener { handle.dismiss(); onSelected(name) }
                        })
                    }
                    repeat(3 - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
                    list.addView(row)
                }
            } else {
                categories.forEach { name ->
                    val parent = CategoryIconHelper.getParentCategory(context, name, type)
                    val badge = CategoryIconHelper.badgeForCategory(name, context, type)
                    list.addView(TextView(context).apply {
                        text = if (parent.isBlank()) "${badge.emoji}  $name" else "   └─ $name  •  $parent"
                        textSize = 14f
                        setTypeface(null, if (name.equals(selected, true)) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(if (name.equals(selected, true)) theme.accent else androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
                        setPadding(14, 13, 14, 13); isClickable = true
                        setOnClickListener { handle.dismiss(); onSelected(name) }
                    })
                }
            }
            list.addView(TextView(context).apply {
                text = "＋  Add / Manage Category"; textSize = 14f; setTypeface(null, Typeface.BOLD)
                setTextColor(theme.accent); setPadding(14, 16, 14, 16); isClickable = true
                setOnClickListener { context.startActivity(Intent(context, CategoryManagerActivity::class.java).apply {
                    putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, true)
                    putExtra(CategoryManagerActivity.EXTRA_INITIAL_TYPE, type)
                }) }
            })
        }
        render()
    }

    fun showWalletPicker(context: Context, root: ViewGroup, activeOverlays: MutableList<View>,
        selected: String, walletLabel: ((String) -> String)? = null, onSplitMode: (() -> Unit)? = null, onManageWallet: (() -> Unit)? = null, onSelected: (String) -> Unit) {
        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val raw = prefs.getString("wallets", prefs.getString("wallets_json", null))
        val wallets = runCatching {
            val array = JSONArray(raw ?: "[]")
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isNotEmpty()) {
                        val fallback = CategoryIconHelper.badgeForWallet(name)
                        add(WalletOption(name, obj.optString("icon").ifBlank { fallback.emoji }, obj.optInt("color", fallback.accentColor)))
                    }
                }
            }
        }.getOrDefault(emptyList())
        var mode = "GRID"
        val handle = IconColorPickerHelper.openFullScreenOverlay(context, root, activeOverlays,
            "Select Wallet", "shared_wallet_picker", "wallets", elevationDp = 48f)
        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        handle.content.addView(controls); handle.content.addView(list)
        val theme = ThemeManager.getColorTheme(context)
        fun render() {
            controls.removeAllViews(); list.removeAllViews()
            listOf("GRID" to "⊞ Grid View", "TREE" to "🌲 Tree View").forEach { (key, label) ->
                controls.addView(TextView(context).apply {
                    text = label; gravity = Gravity.CENTER; textSize = 13f
                    setTypeface(null, if (mode == key) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (mode == key) theme.onAccent else Color.GRAY)
                    background = GradientDrawable().apply { cornerRadius = 12f; setColor(if (mode == key) theme.accent else Color.TRANSPARENT) }
                    setPadding(18, 12, 18, 12)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 6 }
                    setOnClickListener { mode = key; render() }
                })
            }
            if (wallets.isEmpty()) {
                list.addView(TextView(context).apply {
                    text = "No wallets created yet. Add a wallet to continue."; textSize = 14f
                    setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_muted))
                    setPadding(16, 24, 16, 24)
                })
            } else if (mode == "GRID") {
                wallets.chunked(3).forEach { chunk ->
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    chunk.forEach { wallet ->
                        val chosen = wallet.name.equals(selected, true)
                        row.addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(4, 8, 4, 8)
                            layoutParams = LinearLayout.LayoutParams(0, 104, 1f).apply { setMargins(3, 3, 3, 3) }
                            background = GradientDrawable().apply {
                                cornerRadius = 14f
                                setColor(if (chosen) theme.accentSoft(ThemeManager.isDarkActive(context)) else Color.TRANSPARENT)
                                if (chosen) setStroke(2, theme.accent)
                            }
                            addView(TextView(context).apply {
                                text = wallet.icon; textSize = 23f; gravity = Gravity.CENTER
                                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(wallet.color) }
                                layoutParams = LinearLayout.LayoutParams(46, 46)
                            })
                            addView(TextView(context).apply {
                                text = wallet.name; textSize = 11.5f; gravity = Gravity.CENTER; maxLines = 2
                                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
                                setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                            })
                            isClickable = true; isFocusable = true
                            setOnClickListener { handle.dismiss(); onSelected(wallet.name) }
                        })
                    }
                    repeat(3 - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
                    list.addView(row)
                }
            } else {
                wallets.forEach { wallet ->
                    val chosen = wallet.name.equals(selected, true)
                    list.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(12, 10, 12, 10)
                        background = GradientDrawable().apply {
                            cornerRadius = 14f
                            setColor(if (chosen) theme.accentSoft(ThemeManager.isDarkActive(context)) else Color.TRANSPARENT)
                            if (chosen) setStroke(2, theme.accent)
                        }
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 6 }
                        addView(TextView(context).apply {
                            text = wallet.icon; textSize = 22f; gravity = Gravity.CENTER
                            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(wallet.color) }
                            layoutParams = LinearLayout.LayoutParams(46, 46).apply { marginEnd = 12 }
                        })
                        addView(TextView(context).apply {
                            text = walletLabel?.invoke(wallet.name) ?: wallet.name; textSize = 14f
                            setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        addView(TextView(context).apply { text = if (chosen) "✓" else "○"; textSize = 18f; setTextColor(theme.accent) })
                        isClickable = true; isFocusable = true
                        setOnClickListener { handle.dismiss(); onSelected(wallet.name) }
                    })
                }
            }
        }
        render()
        if (onSplitMode != null) handle.content.addView(TextView(context).apply {
            text = "🔀  Split across multiple wallets"; textSize = 14f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.accent); setPadding(14, 16, 14, 16); isClickable = true
            setOnClickListener { handle.dismiss(); onSplitMode() }
        })
        handle.content.addView(TextView(context).apply {
            text = "＋  Add / Manage Wallet"; textSize = 14f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.accent); setPadding(14, 16, 14, 16); isClickable = true
            setOnClickListener {
                handle.dismiss()
                if (onManageWallet != null) onManageWallet()
                else context.startActivity(Intent(context, AddWalletActivity::class.java))
            }
        })
    }
}
