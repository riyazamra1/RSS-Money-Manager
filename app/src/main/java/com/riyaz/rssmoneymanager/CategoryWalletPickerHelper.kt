package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.widget.PopupWindow
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.text.Editable
import android.text.TextWatcher
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray

/** Shared, data-backed selectors for categories and wallets. */
object CategoryWalletPickerHelper {
    private data class WalletOption(
        val name: String,
        val type: String,
        val icon: String,
        val color: Int,
        val bankLogoId: String = "",
        val payLaterEnabled: Boolean = false
    )
    private data class PickerSurface(val content: LinearLayout, val dismiss: () -> Unit)

    private fun createSurface(
        context: Context,
        root: ViewGroup,
        activeOverlays: MutableList<View>,
        title: String,
        screenTag: String,
        slideMenuKey: String,
        anchor: View? = null,
        showBackButton: Boolean = false,
        toolbarActions: List<Pair<String, () -> Unit>> = emptyList()
    ): PickerSurface {
        val selectorPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val selectorKey = if (screenTag.contains("wallet", ignoreCase = true)) "wallet_selector_full_screen" else "category_selector_full_screen"
        val fullScreen = selectorPrefs.getBoolean(selectorKey, selectorPrefs.getBoolean("selector_full_screen", true))
        if (fullScreen) {
            // Host full-screen selectors at the Activity window root. Callers may pass
            // a nested content container; attaching to the decor root guarantees the
            // overlay is above every screen layer and discoverable by window-level
            // back handling and accessibility traversal.
            val activity = context as? Activity
            // Keep the overlay inside the Activity content root so it remains
            // part of the screen hierarchy used by navigation, accessibility and
            // existing selector callers/tests. The content root fills the window.
            val overlayRoot = activity?.findViewById<ViewGroup>(android.R.id.content)
                ?: root
            val handle = IconColorPickerHelper.openFullScreenOverlay(
                context, overlayRoot, activeOverlays, title, screenTag, slideMenuKey,
                elevationDp = 48f, showBackButton = showBackButton,
                toolbarActions = toolbarActions
            )
            return PickerSurface(handle.content, handle.dismiss)
        }

        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_surface))
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 12))
        }
        var dismissSurface: () -> Unit = {}
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 4), dp(context, 4), 0, dp(context, 10))
        }
        header.addView(TextView(context).apply {
            text = title; textSize = 18f; setTypeface(null, Typeface.BOLD)
            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        header.addView(TextView(context).apply {
            text = "✕"; textSize = 20f; gravity = Gravity.CENTER
            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_muted))
            contentDescription = "Close selector"; isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
            setOnClickListener { dismissSurface() }
        })
        toolbarActions.forEachIndexed { index, action ->
            header.addView(TextView(context).apply {
                text = if (action.first == "⚙") "" else action.first
                textSize = if (index == 0) 25f else 21f
                gravity = Gravity.CENTER
                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
                if (action.first == "⚙") {
                    setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_settings_colorful, 0, 0, 0)
                }
                contentDescription = if (index == 0) "Search" else "Manage categories"
                isClickable = true
                isFocusable = true
                setBackgroundResource(R.drawable.soft_pill)
                layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 44)).apply {
                    marginStart = dp(context, 3)
                }
                setOnClickListener { action.second.invoke() }
            })
        }
        outer.addView(header)
        val scroll = ScrollView(context).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(context, 2), 0, dp(context, 8))
        }
        scroll.addView(content)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val height = (context.resources.displayMetrics.heightPixels * 0.72f).toInt().coerceAtLeast(dp(context, 300))
        if (anchor != null) {
            val popup = PopupWindow(outer, anchor.width.coerceAtLeast(dp(context, 280)), height, true).apply {
                isOutsideTouchable = true
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                elevation = dp(context, 12).toFloat()
                inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
                softInputMode = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
            dismissSurface = { popup.dismiss() }
            popup.showAsDropDown(anchor)
            return PickerSurface(content) { popup.dismiss() }
        }
        val dialog = Dialog(context)
        dialog.setContentView(outer)
        dialog.show()
        dialog.window?.setLayout(-1, height)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dismissSurface = { dialog.dismiss() }
        return PickerSurface(content) { dialog.dismiss() }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun showCategoryPicker(context: Context, root: ViewGroup, activeOverlays: MutableList<View>,
        type: String, selected: String, includeOverall: Boolean = false, anchor: View? = null,
        allowedTypes: List<String> = listOf("Income", "Expense"),
        onTypeChanged: ((String) -> Unit)? = null,
        onSelected: (String) -> Unit) {
        CategoryIconHelper.init(context)
        val selectorPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        var mode = selectorPrefs.getString("category_view_mode", selectorPrefs.getString("category_selector_view_mode", "tree"))
            ?.uppercase()?.takeIf { it in setOf("GRID", "TREE", "ICON") } ?: "TREE"
        var densityMode = selectorPrefs.getString("category_density_mode", "full") ?: "full"
        var query = ""
        var activeType = if (type.equals("Income", true)) "Income" else "Expense"
        var categories = (if (includeOverall) listOf("Overall") else emptyList()) +
            CategoryIconHelper.loadOrderedCategories(context, activeType)
        val search = EditText(context).apply {
            hint = "Search categories"
            setSingleLine(true)
            textSize = 16f
            visibility = View.GONE
            setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 8))
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(dp(context, 1), androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
            }
        }
        lateinit var surface: PickerSurface
        lateinit var renderPicker: () -> Unit
        surface = createSurface(
            context, root, activeOverlays, "Select Category", "shared_category_picker", "",
            anchor, showBackButton = true,
            toolbarActions = listOf(
                "⌕" to {
                    search.visibility = if (search.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    if (search.visibility == View.VISIBLE) {
                        search.requestFocus()
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                        imm?.showSoftInput(search, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                    }
                },
                "⚙" to {
                    surface.dismiss()
                    context.startActivity(Intent(context, CategoryManagerActivity::class.java).apply {
                        putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, false)
                        putExtra(CategoryManagerActivity.EXTRA_INITIAL_TYPE, activeType)
                    })
                }
            )
        )
        val typeTabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val viewControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 6))
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 12))
        }
        surface.content.addView(typeTabs, LinearLayout.LayoutParams(-1, dp(context, 56)))
        surface.content.addView(viewControls, LinearLayout.LayoutParams(-1, dp(context, 44)))
        surface.content.addView(search, LinearLayout.LayoutParams(-1, dp(context, 48)))
        surface.content.addView(list)

        val theme = ThemeManager.getColorTheme(context)
        val textColor = androidx.core.content.ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = androidx.core.content.ContextCompat.getColor(context, R.color.rss_muted)
        val gridAccent = Color.parseColor("#2563EB")
        val listAccent = Color.parseColor("#16A34A")
        val iconAccent = Color.parseColor("#7C3AED")
        fun refreshViewControls() {
            viewControls.removeAllViews()
            listOf(Triple("GRID", "Grid", gridAccent), Triple("TREE", "List", listAccent), Triple("ICON", "Icons", iconAccent))
                .forEach { (key, label, accent) ->
                    viewControls.addView(TextView(context).apply {
                        text = label
                        gravity = Gravity.CENTER
                        textSize = 11f
                        setTypeface(null, if (mode == key) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(if (mode == key) accent else mutedColor)
                        background = GradientDrawable().apply {
                            cornerRadius = dp(context, 10).toFloat()
                            setColor(if (mode == key) Color.argb(22, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.TRANSPARENT)
                            setStroke(dp(context, 1), if (mode == key) accent else androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
                        }
                        layoutParams = LinearLayout.LayoutParams(0, dp(context, 34), 1f).apply { marginEnd = dp(context, 4) }
                        setOnClickListener {
                            mode = key
                            selectorPrefs.edit().putString("category_view_mode", mode.lowercase())
                                .putString("category_selector_view_mode", mode).apply()
                            renderPicker()
                        }
                    })
                }
            viewControls.addView(TextView(context).apply {
                text = if (densityMode == "compact") "Compact" else "Full"
                gravity = Gravity.CENTER
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                background = GradientDrawable().apply {
                    cornerRadius = dp(context, 10).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(context, 1), androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
                }
                layoutParams = LinearLayout.LayoutParams(dp(context, 70), dp(context, 34))
                contentDescription = "Toggle category density"
                setOnClickListener {
                    densityMode = if (densityMode == "full") "compact" else "full"
                    selectorPrefs.edit().putString("category_density_mode", densityMode).apply()
                    renderPicker()
                }
            })
        }

        fun selectCategory(name: String) {
            surface.dismiss()
            onSelected(name)
        }

        fun addParentRow(name: String, childCount: Int) {
            val badge = if (name.equals("Overall", true))
                CategoryBadge("📊", theme.accent, theme.accentSoft(ThemeManager.isDarkActive(context)))
            else CategoryIconHelper.badgeForCategory(name, context, activeType)
            val chosen = name.equals(selected, true)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, if (densityMode == "compact") 66 else 84)
                setPadding(dp(context, 2), dp(context, 8), dp(context, 8), dp(context, 8))
                isClickable = true
                isFocusable = true
                contentDescription = name
                tag = "shared_category_option"
                setOnClickListener { selectCategory(name) }
            }
            row.addView(TextView(context).apply {
                text = badge.emoji
                textSize = if (densityMode == "compact") 22f else 27f
                gravity = Gravity.CENTER
                background = CategoryIconHelper.colorfulBadgeDrawable(badge, true)
                layoutParams = LinearLayout.LayoutParams(dp(context, if (densityMode == "compact") 46 else 58), dp(context, if (densityMode == "compact") 46 else 58)).apply {
                    marginEnd = dp(context, 16)
                }
            })
            row.addView(TextView(context).apply {
                text = name
                textSize = if (densityMode == "compact") 16f else 19f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (chosen) theme.accent else textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(context).apply {
                text = if (chosen) "◉" else "○"
                textSize = 25f
                gravity = Gravity.CENTER
                setTextColor(if (chosen) theme.accent else androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
                contentDescription = if (chosen) "Selected" else "Not selected"
                layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 48))
            })
            list.addView(row)
        }

        fun addChildRow(name: String, parent: String, first: Boolean, last: Boolean) {
            val parentBadge = CategoryIconHelper.badgeForCategory(parent, context, activeType)
            val chosen = name.equals(selected, true)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, if (densityMode == "compact") 78 else 104)
                setPadding(0, 0, dp(context, 8), 0)
                isClickable = true
                isFocusable = true
                contentDescription = name
                tag = "shared_category_option"
                setOnClickListener { selectCategory(name) }
            }
            row.addView(CategoryTreeConnectorView(context, parentBadge.accentColor, first, last),
                LinearLayout.LayoutParams(dp(context, if (densityMode == "compact") 60 else 78), -1))
            row.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(parentBadge.accentColor)
                }
            }, LinearLayout.LayoutParams(dp(context, if (densityMode == "compact") 11 else 14), dp(context, if (densityMode == "compact") 11 else 14)).apply {
                marginEnd = dp(context, if (densityMode == "compact") 20 else 28)
            })
            row.addView(TextView(context).apply {
                text = name
                textSize = if (densityMode == "compact") 15f else 18f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (chosen) theme.accent else textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(context).apply {
                text = if (chosen) "◉" else "○"
                textSize = 25f
                gravity = Gravity.CENTER
                setTextColor(if (chosen) theme.accent else androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
                contentDescription = if (chosen) "Selected" else "Not selected"
                layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 48))
            })
            list.addView(row)
        }

        fun render() {
            typeTabs.removeAllViews()
            list.removeAllViews()
            if (allowedTypes.size > 1) {
                allowedTypes.forEach { tabType ->
                    val selectedTab = activeType.equals(tabType, true)
                    val tab = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                        setOnClickListener {
                            if (!activeType.equals(tabType, true)) {
                                activeType = tabType
                                categories = (if (includeOverall) listOf("Overall") else emptyList()) +
                                    CategoryIconHelper.loadOrderedCategories(context, activeType)
                                search.setText("")
                                onTypeChanged?.invoke(activeType)
                                render()
                            }
                        }
                    }
                    tab.addView(TextView(context).apply {
                        text = if (tabType.equals("Income", true)) "INCOME" else "EXPENSE"
                        textSize = 14f
                        gravity = Gravity.CENTER
                        setTypeface(null, if (selectedTab) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(if (selectedTab) textColor else mutedColor)
                        layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
                    })
                    tab.addView(View(context).apply {
                        setBackgroundColor(if (selectedTab) theme.accent else Color.TRANSPARENT)
                        layoutParams = LinearLayout.LayoutParams(-1, dp(context, 2))
                    })
                    typeTabs.addView(tab)
                }
            } else {
                typeTabs.visibility = View.GONE
            }

            refreshViewControls()
            val visible = categories.filter { it.contains(query, ignoreCase = true) }
            if (mode == "GRID" || mode == "ICON") {
                val isIconMode = mode == "ICON"
                val columns = when (mode) {
                    "ICON" -> if (densityMode == "compact") 4 else 3
                    else -> if (densityMode == "compact") 4 else 3
                }
                val surfaceColor = androidx.core.content.ContextCompat.getColor(context, R.color.rss_surface)
                visible.chunked(columns).forEach { chunk ->
                    val line = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, if (isIconMode) 7 else 2) }
                    }
                    chunk.forEachIndexed { colIdx, name ->
                        val badge = if (name.equals("Overall", true))
                            CategoryBadge("📊", theme.accent, theme.accentSoft(ThemeManager.isDarkActive(context)))
                        else CategoryIconHelper.badgeForCategory(name, context, activeType)
                        val chosen = name.equals(selected, true)
                        line.addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            if (isIconMode) {
                                setPadding(dp(context, 6), dp(context, if (densityMode == "compact") 8 else 10), dp(context, 6), dp(context, if (densityMode == "compact") 8 else 10))
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                                    if (colIdx > 0) marginStart = dp(context, 7)
                                }
                                background = GradientDrawable().apply {
                                    cornerRadius = dp(context, 16).toFloat()
                                    setColor(androidx.core.graphics.ColorUtils.blendARGB(surfaceColor, badge.accentColor, if (chosen) 0.14f else 0.06f))
                                    setStroke(
                                        dp(context, if (chosen) 2 else 1),
                                        if (chosen) theme.accent else androidx.core.graphics.ColorUtils.setAlphaComponent(badge.accentColor, 70)
                                    )
                                }
                                elevation = dp(context, 1).toFloat()
                                val ringSize = if (densityMode == "compact") 36 else 42
                                addView(FrameLayout(context).apply {
                                    background = GradientDrawable().apply {
                                        shape = GradientDrawable.OVAL
                                        setColor(Color.WHITE)
                                        setStroke(dp(context, 2), androidx.core.graphics.ColorUtils.setAlphaComponent(badge.accentColor, 180))
                                    }
                                    elevation = dp(context, 1).toFloat()
                                    layoutParams = LinearLayout.LayoutParams(dp(context, ringSize), dp(context, ringSize))
                                    addView(TextView(context).apply {
                                        text = badge.emoji
                                        textSize = if (densityMode == "compact") 17f else 20f
                                        gravity = Gravity.CENTER
                                        layoutParams = FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            Gravity.CENTER
                                        )
                                    })
                                })
                                addView(TextView(context).apply {
                                    text = name
                                    textSize = if (densityMode == "compact") 10.5f else 11.5f
                                    gravity = Gravity.CENTER
                                    maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                    setTextColor(textColor)
                                    setTypeface(null, Typeface.BOLD)
                                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 5) }
                                })
                            } else {
                                setPadding(dp(context, 6), dp(context, if (densityMode == "compact") 6 else 10), dp(context, 6), dp(context, if (densityMode == "compact") 6 else 10))
                                layoutParams = LinearLayout.LayoutParams(0, dp(context, if (densityMode == "compact") 98 else 126), 1f)
                                addView(TextView(context).apply {
                                    text = badge.emoji
                                    textSize = if (densityMode == "compact") 22f else 29f
                                    gravity = Gravity.CENTER
                                    background = CategoryIconHelper.colorfulBadgeDrawable(badge, true)
                                    layoutParams = LinearLayout.LayoutParams(dp(context, if (densityMode == "compact") 44 else 58), dp(context, if (densityMode == "compact") 44 else 58))
                                })
                                addView(TextView(context).apply {
                                    text = name
                                    textSize = if (densityMode == "compact") 11f else 14f
                                    gravity = Gravity.CENTER
                                    maxLines = 2
                                    setTextColor(textColor)
                                    setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                                })
                            }
                            isClickable = true
                            isFocusable = true
                            contentDescription = name
                            tag = "shared_category_option"
                            setOnClickListener { selectCategory(name) }
                        })
                    }
                    repeat(columns - chunk.size) {
                        line.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (isIconMode) marginStart = dp(context, 7)
                        })
                    }
                    list.addView(line)
                }
            } else {
                val parents = categories.filter {
                    CategoryIconHelper.getParentCategory(context, it, activeType).isBlank()
                }
                parents.forEach { parent ->
                    val children = categories.filter {
                        CategoryIconHelper.getParentCategory(context, it, activeType).equals(parent, true)
                    }
                    val parentMatches = parent.contains(query, true)
                    val matchingChildren = if (parentMatches || query.isBlank()) children
                        else children.filter { it.contains(query, true) }
                    if (!parentMatches && matchingChildren.isEmpty()) return@forEach
                    addParentRow(parent, matchingChildren.size)
                    matchingChildren.forEachIndexed { index, child ->
                        addChildRow(child, parent, index == 0, index == matchingChildren.lastIndex)
                    }
                }
            }

            if (visible.isEmpty()) {
                list.addView(TextView(context).apply {
                    text = "No matching categories. Try another search."
                    textSize = 14f
                    setTextColor(mutedColor)
                    setPadding(dp(context, 14), dp(context, 24), dp(context, 14), dp(context, 24))
                })
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                query = s?.toString().orEmpty()
                render()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        renderPicker = { render() }
        refreshViewControls()
        renderPicker()
    }

    fun showWalletPicker(context: Context, root: ViewGroup, activeOverlays: MutableList<View>,
        selected: String, walletLabel: ((String) -> String)? = null, excludePayLater: Boolean = false, onSplitMode: (() -> Unit)? = null, onManageWallet: (() -> Unit)? = null, anchor: View? = null, onSelected: (String) -> Unit) {
        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        // Keep the picker in sync with transaction entry: prefer the canonical JSON key,
        // but fall back to the legacy key whenever the preferred value is empty or invalid.
        val raw = listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
            .firstOrNull { candidate ->
                !candidate.isNullOrBlank() && runCatching { JSONArray(candidate).length() > 0 }.getOrDefault(false)
            }
        val wallets = runCatching {
            val array = JSONArray(raw ?: "[]")
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val payLaterEnabled = obj.optBoolean("payLaterEnabled", false)
                    if (name.isNotEmpty() && (!excludePayLater || !payLaterEnabled)) {
                        val fallback = CategoryIconHelper.badgeForWallet(name)
                        // Legacy bank-wallet entries can contain ARGB 0, which is
                        // fully transparent and makes their icon badge appear missing.
                        val savedIcon = obj.optString("icon").trim()
                        val savedColor = obj.optInt("color", 0)
                        add(WalletOption(
                            name = name,
                            type = obj.optString("type").ifBlank { "Other" },
                            icon = savedIcon.ifBlank { fallback.emoji },
                            color = savedColor.takeIf { it != Color.TRANSPARENT } ?: fallback.accentColor,
                            bankLogoId = obj.optString("bankLogoId", "").trim(),
                            payLaterEnabled = payLaterEnabled
                        ))
                    }
                }
            }
        }.getOrDefault(emptyList())
        var mode = prefs.getString("wallet_selector_view_mode", "GRID")?.takeIf { it in setOf("GRID", "TREE", "ICON") } ?: "GRID"
        var query = ""
        val surface = createSurface(context, root, activeOverlays, "Select Wallet", "shared_wallet_picker", "wallets", anchor)
        val search = EditText(context).apply { hint = "Search wallets"; setSingleLine(true); textSize = 14f }
        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        surface.content.addView(search, LinearLayout.LayoutParams(-1, dp(context, 52))); surface.content.addView(controls); surface.content.addView(list)
        val theme = ThemeManager.getColorTheme(context)
        fun render() {
            controls.removeAllViews(); list.removeAllViews()
            listOf("GRID" to "⊞ Grid", "TREE" to "🌲 Tree View", "ICON" to "◉ Icon").forEach { (key, label) ->
                controls.addView(TextView(context).apply {
                    text = label; gravity = Gravity.CENTER; textSize = 13f
                    setTypeface(null, if (mode == key) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (mode == key) theme.onAccent else Color.GRAY)
                    background = GradientDrawable().apply { cornerRadius = 12f; setColor(if (mode == key) theme.accent else Color.TRANSPARENT) }
                    setPadding(18, 12, 18, 12)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 6 }
                    setOnClickListener { mode = key; prefs.edit().putString("wallet_selector_view_mode", mode).apply(); render() }
                })
            }
            val visibleWallets = wallets.filter { it.name.contains(query, ignoreCase = true) || it.type.contains(query, ignoreCase = true) }
            if (visibleWallets.isEmpty()) {
                list.addView(TextView(context).apply {
                    text = if (wallets.isEmpty()) "No wallets created yet. Add a wallet to continue." else "No matching wallets. Try another search."
                    textSize = 14f
                    setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_muted))
                    setPadding(16, 24, 16, 24)
                })
            } else if (mode == "GRID" || mode == "ICON") {
                val isIconMode = mode == "ICON"
                val columns = if (isIconMode) 3 else 2
                val surfaceColor = androidx.core.content.ContextCompat.getColor(context, R.color.rss_surface)
                val textColor = androidx.core.content.ContextCompat.getColor(context, R.color.rss_text)
                visibleWallets.chunked(columns).forEach { chunk ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, if (isIconMode) 7 else 4) }
                    }
                    chunk.forEachIndexed { colIdx, wallet ->
                        val chosen = wallet.name.equals(selected, true)
                        val accent = if (wallet.color != Color.TRANSPARENT) wallet.color else theme.accent
                        val rawCustomLabel = walletLabel?.invoke(wallet.name)?.trim().orEmpty()
                        val balanceSubtitle = when {
                            rawCustomLabel.isEmpty() -> ""
                            rawCustomLabel.equals(wallet.name, ignoreCase = true) -> ""
                            rawCustomLabel.startsWith(wallet.name, ignoreCase = true) ->
                                rawCustomLabel.substring(wallet.name.length).trim().trimStart('•', '·', '-', ':', ' ')
                            else -> rawCustomLabel
                        }
                        if (isIconMode) {
                            val tile = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER_HORIZONTAL
                                setPadding(dp(context, 6), dp(context, 10), dp(context, 6), dp(context, 10))
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                                    if (colIdx > 0) marginStart = dp(context, 7)
                                }
                                background = GradientDrawable().apply {
                                    cornerRadius = dp(context, 16).toFloat()
                                    setColor(androidx.core.graphics.ColorUtils.blendARGB(surfaceColor, accent, if (chosen) 0.14f else 0.06f))
                                    setStroke(
                                        dp(context, if (chosen) 2 else 1),
                                        if (chosen) theme.accent else androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 70)
                                    )
                                }
                                elevation = dp(context, 1).toFloat()
                                isClickable = true
                                isFocusable = true
                                tag = "shared_wallet_option"
                                contentDescription = "Select ${wallet.name}, ${wallet.type}"
                                setOnClickListener { surface.dismiss(); onSelected(wallet.name) }
                            }
                            tile.addView(
                                WalletIconHelper.createWalletIconView(
                                    context = context,
                                    walletName = wallet.name,
                                    walletType = wallet.type,
                                    icon = wallet.icon,
                                    color = wallet.color,
                                    bankLogoId = wallet.bankLogoId,
                                    sizeDp = 42,
                                    forceWhiteCircle = true
                                )
                            )
                            tile.addView(TextView(context).apply {
                                text = wallet.name
                                textSize = 11.5f
                                gravity = Gravity.CENTER
                                maxLines = 1
                                ellipsize = android.text.TextUtils.TruncateAt.END
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(if (chosen) theme.accent else textColor)
                                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 5) }
                            })
                            if (balanceSubtitle.isNotEmpty()) {
                                val isNegOrDue = balanceSubtitle.contains("Due", ignoreCase = true) || balanceSubtitle.contains("-")
                                tile.addView(TextView(context).apply {
                                    text = balanceSubtitle
                                    textSize = 9.5f
                                    gravity = Gravity.CENTER
                                    maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(
                                        if (isNegOrDue) androidx.core.content.ContextCompat.getColor(context, R.color.rss_expense)
                                        else androidx.core.content.ContextCompat.getColor(context, R.color.rss_muted)
                                    )
                                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 2) }
                                })
                            }
                            row.addView(tile)
                        } else {
                            val tile = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                minimumHeight = dp(context, 162)
                                setPadding(dp(context, 10), dp(context, 12), dp(context, 10), dp(context, 12))
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                                    setMargins(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4))
                                }
                                background = GradientDrawable().apply {
                                    cornerRadius = dp(context, 18).toFloat()
                                    setColor(if (chosen) theme.accentSoft(ThemeManager.isDarkActive(context)) else surfaceColor)
                                    if (chosen) setStroke(dp(context, 2), theme.accent)
                                    else setStroke(dp(context, 1), androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
                                }
                                isClickable = true
                                isFocusable = true
                                tag = "shared_wallet_option"
                                contentDescription = "Select ${wallet.name}, ${wallet.type}"
                                setOnClickListener { surface.dismiss(); onSelected(wallet.name) }
                            }
                            tile.addView(
                                WalletIconHelper.createWalletIconView(
                                    context = context,
                                    walletName = wallet.name,
                                    walletType = wallet.type,
                                    icon = wallet.icon,
                                    color = wallet.color,
                                    bankLogoId = wallet.bankLogoId,
                                    sizeDp = 60
                                )
                            )
                            tile.addView(TextView(context).apply {
                                text = wallet.name
                                textSize = 15f
                                gravity = Gravity.CENTER
                                maxLines = 2
                                ellipsize = android.text.TextUtils.TruncateAt.END
                                setTypeface(if (chosen) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL))
                                setTextColor(if (chosen) theme.accent else textColor)
                                setPadding(0, dp(context, 8), 0, 0)
                            })
                            if (balanceSubtitle.isNotEmpty()) {
                                val isNegOrDue = balanceSubtitle.contains("Due", ignoreCase = true) || balanceSubtitle.contains("-")
                                tile.addView(TextView(context).apply {
                                    text = balanceSubtitle
                                    textSize = 12f
                                    gravity = Gravity.CENTER
                                    maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                    setTypeface(null, Typeface.BOLD)
                                    setTextColor(
                                        if (isNegOrDue) androidx.core.content.ContextCompat.getColor(context, R.color.rss_expense)
                                        else textColor
                                    )
                                    setPadding(0, dp(context, 3), 0, 0)
                                })
                            }
                            tile.addView(TextView(context).apply {
                                text = if (wallet.payLaterEnabled) "${wallet.type} • Pay Later" else wallet.type
                                textSize = 10.5f
                                gravity = Gravity.CENTER
                                maxLines = 1
                                setTextColor(
                                    if (wallet.payLaterEnabled) androidx.core.content.ContextCompat.getColor(context, R.color.rss_orange)
                                    else androidx.core.content.ContextCompat.getColor(context, R.color.rss_muted)
                                )
                                setPadding(0, dp(context, 2), 0, 0)
                            })
                            row.addView(tile)
                        }
                    }
                    repeat(columns - chunk.size) {
                        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (isIconMode) marginStart = dp(context, 7)
                        })
                    }
                    list.addView(row)
                }
            } else {
                visibleWallets.groupBy { it.type.ifBlank { "Other" } }.forEach { (walletType, groupedWallets) ->
                    list.addView(TextView(context).apply {
                        text = walletType.uppercase()
                        textSize = 12f
                        setTypeface(null, Typeface.BOLD)
                        letterSpacing = 0.08f
                        setTextColor(theme.accent)
                        setPadding(dp(context, 5), dp(context, 12), dp(context, 5), dp(context, 7))
                    })
                    groupedWallets.forEach { wallet ->
                        val chosen = wallet.name.equals(selected, true)
                        list.addView(LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                            background = GradientDrawable().apply {
                                cornerRadius = dp(context, 14).toFloat()
                                setColor(if (chosen) theme.accentSoft(ThemeManager.isDarkActive(context)) else androidx.core.content.ContextCompat.getColor(context, R.color.rss_surface))
                                if (chosen) setStroke(dp(context, 2), theme.accent)
                                else setStroke(dp(context, 1), androidx.core.content.ContextCompat.getColor(context, R.color.rss_card_border))
                            }
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 8) }
                            val iconView = WalletIconHelper.createWalletIconView(
                                context = context,
                                walletName = wallet.name,
                                walletType = wallet.type,
                                icon = wallet.icon,
                                color = wallet.color,
                                bankLogoId = wallet.bankLogoId,
                                sizeDp = 52
                            ).apply {
                                (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(context, 12)
                            }
                            addView(iconView)
                            addView(TextView(context).apply {
                                val baseLabel = walletLabel?.invoke(wallet.name) ?: wallet.name
                                text = if (wallet.payLaterEnabled) "$baseLabel  •  Pay Later" else baseLabel
                                textSize = 15f
                                setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
                                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.rss_text))
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                            })
                            addView(TextView(context).apply { text = if (chosen) "✓" else "○"; textSize = 18f; setTextColor(theme.accent) })
                            isClickable = true; isFocusable = true
                            tag = "shared_wallet_option"
                            contentDescription = "Select " + wallet.name + ", " + wallet.type
                            setOnClickListener { surface.dismiss(); onSelected(wallet.name) }
                        })
                    }
                }
            }
        }
        search.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {} override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s?.toString().orEmpty(); render() } override fun afterTextChanged(s: Editable?) {} })
        render()
        if (onSplitMode != null) surface.content.addView(TextView(context).apply {
            text = "🔀  Split across multiple wallets"; textSize = 14f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.accent); setPadding(14, 16, 14, 16); isClickable = true
            setOnClickListener { surface.dismiss(); onSplitMode() }
        })
        surface.content.addView(TextView(context).apply {
            text = "＋  Add / Manage Wallet"; textSize = 14f; setTypeface(null, Typeface.BOLD)
            setTextColor(theme.accent); setPadding(14, 16, 14, 16); isClickable = true
            setOnClickListener {
                surface.dismiss()
                if (onManageWallet != null) onManageWallet()
                else context.startActivity(Intent(context, AddWalletActivity::class.java))
            }
        })
    }
}

/** Draws a continuous dashed parent-to-child branch, matching the reference tree selector. */
private class CategoryTreeConnectorView(
    context: Context,
    color: Int,
    private val first: Boolean,
    private val last: Boolean
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 1.5f * density
        this.color = android.graphics.Color.rgb(205, 205, 205)
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f * density, 4f * density), 0f)
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val x = width - 20f * density
        val centerY = height / 2f
        val top = if (first) centerY else 0f
        val bottom = if (last) centerY else height.toFloat()
        canvas.drawLine(x, top, x, bottom, paint)
        canvas.drawLine(x, centerY, width.toFloat(), centerY, paint)
    }
}
