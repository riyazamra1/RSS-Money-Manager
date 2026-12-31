package com.riyaz.rssmoneymanager

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityCategoryManagerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * Full-screen Category Manager & Category Selector Activity.
 * - Default view is Colorful Grid; alternate views are Tree and Icon.
 * - Full-screen Create / Edit Category page with live auto-selected colorful icon & color as you type
 * - Full-screen categorized "Pick Icon" library
 */
class CategoryManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCategoryManagerBinding
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }

    private val defaultCategories = listOf(
        "Dining", "Beverages", "Transport", "House Expenses",
        "Bills", "Shopping", "Groceries", "Health",
        "Sports", "Digital", "Salary", "Other"
    )

    private val categories = mutableListOf<String>()
    private var selectMode: Boolean = false
    private var selectedCategoryName: String = ""
    private var viewMode: String = "GRID" // GRID, TREE, ICON
    private var densityMode: String = "full" // full | compact
    private var activeTypeTab: String = "EXPENSE" // category list is scoped by transaction type
    private var searchQuery: String = ""
    private var isReorderMode: Boolean = false
    private var isManageCategoriesMode: Boolean = false
    private var isEditorLocked: Boolean = false
    private lateinit var searchAction: TextView
    private lateinit var manageAction: TextView

    // Editor state
    private var editingOriginalName: String? = null
    private var editorEmoji: String = "🏷️"
    private var editorColor: Int = CategoryIconHelper.COLOR_PALETTE.first()
    private var editorType: String = "Expense"
    private var editorParent: String = ""
    private var userManuallyPickedIcon: Boolean = false
    private var userManuallyPickedColor: Boolean = false
    private var autoDetectOnlineEnabled: Boolean = true
    private var editorOnlineSearchJob: Job? = null
    private var pickerOnlineSearchJob: Job? = null
    private var pickerOnlineResults: List<OnlineIconSearchHelper.OnlineIconResult> = emptyList()
    private var pickerQuery: String = ""
    private val activeOverlays = mutableListOf<View>()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        return SwipeTabNavigator.dispatchActivityTouchEvent(
            activity = this,
            event = event,
            selectedIndex = if (activeTypeTab == "INCOME") 0 else 1,
            tabCount = 2,
            enabled = ::binding.isInitialized && binding.categoryMainPage.visibility == View.VISIBLE && !isManageCategoriesMode,
            superDispatch = { super.dispatchTouchEvent(it) }
        ) { nextIndex ->
            switchCategoryType(if (nextIndex == 0) "INCOME" else "EXPENSE", animate = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityCategoryManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        CategoryIconHelper.init(this)

        selectMode = intent.getBooleanExtra(EXTRA_SELECT_MODE, false)
        selectedCategoryName = intent.getStringExtra(EXTRA_SELECTED_CATEGORY).orEmpty()
        val requestedType = intent.getStringExtra(EXTRA_INITIAL_TYPE).orEmpty()
        val openCreateDirectly = intent.getBooleanExtra(EXTRA_OPEN_CREATE, false)
        val openEditName = intent.getStringExtra(EXTRA_EDIT_CATEGORY)

        viewMode = when (prefs.getString("category_view_mode", "grid")) {
            "tree" -> "TREE"
            "icon" -> "ICON"
            else -> "GRID"
        }
        densityMode = prefs.getString("category_density_mode", "full") ?: "full"
        if (requestedType.equals("Income", true)) {
            activeTypeTab = "INCOME"
        } else if (requestedType.equals("Expense", true)) {
            activeTypeTab = "EXPENSE"
        } else if (selectMode) {
            activeTypeTab = "EXPENSE"
        }

        binding.catPageTitle.text = if (selectMode) "Select Category" else "Categories"
        ThemeManager.applyAccentPill(binding.catAddTopButton)
        ThemeManager.applyAccentPill(binding.editorPickIconButton)

        loadCategories()
        setupBackHandling()
        setupCategoryToolbarActions()
        setupMainPageActions()
        setupEditorActions()
        setupIconPickerActions()
        updateTypeTabStyles()
        updateViewToggleLabel()
        updateCategoryViewModeButtons()
        (binding.catViewGridBtn.parent as? android.view.ViewGroup)?.let { viewSwitcherBar ->
            val modes = listOf("GRID", "TREE", "ICON")
            SwipeTabNavigator.attachOptionBar(
                bar = viewSwitcherBar,
                selectedIndexProvider = { modes.indexOf(viewMode).coerceAtLeast(0) },
                tabCount = modes.size
            ) { idx ->
                setCategoryViewMode(modes[idx])
            }
        }
        updateDensityToggle()
        renderCategories()

        if (openEditName != null) {
            activeTypeTab = if (requestedType.equals("Income", true)) "INCOME" else "EXPENSE"
            loadCategories()
            updateTypeTabStyles()
            openEditor(existingCategoryName = openEditName)
        } else if (openCreateDirectly) {
            openEditor(existingCategoryName = null)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && binding.categoryMainPage.visibility == View.VISIBLE) {
            loadCategories()
            updateTypeTabStyles()
            renderCategories()
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeOverlays.isNotEmpty()) {
                    val top = activeOverlays.removeAt(activeOverlays.lastIndex)
                    (top.parent as? android.view.ViewGroup)?.removeView(top)
                    return
                }
                when {
                    binding.categoryIconPickerPage.visibility == View.VISIBLE -> {
                        binding.categoryIconPickerPage.visibility = View.GONE
                        binding.categoryEditorPage.visibility = View.VISIBLE
                    }
                    binding.categoryEditorPage.visibility == View.VISIBLE -> {
                        binding.categoryEditorPage.visibility = View.GONE
                        binding.categoryMainPage.visibility = View.VISIBLE
                    }
                    isManageCategoriesMode -> {
                        isManageCategoriesMode = false
                        updateManageModeUi()
                        renderCategories()
                    }
                    else -> finish()
                }
            }
        })
    }

    private fun updateViewToggleLabel() {
        binding.catViewModeToggle.text = when (viewMode) {
            "TREE" -> "🌲 Tree"
            "ICON" -> "✿ Icons"
            else -> "⊞ Grid"
        }
    }

    private fun updateCategoryViewModeButtons() {
        fun style(button: TextView, mode: String, accentColor: Int) {
            val selected = viewMode == mode
            button.setTextColor(if (selected) accentColor else ContextCompat.getColor(this, R.color.rss_muted))
            button.background = GradientDrawable().apply {
                cornerRadius = dp(11).toFloat()
                setColor(if (selected) Color.argb(24, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                    else ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface))
                setStroke(dp(1), if (selected) accentColor else ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_card_border))
            }
            button.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        style(binding.catViewGridBtn, "GRID", ContextCompat.getColor(this, R.color.rss_blue))
        style(binding.catViewListBtn, "TREE", ContextCompat.getColor(this, R.color.rss_income))
        style(binding.catViewIconBtn, "ICON", Color.parseColor("#7C3AED"))
    }

    private fun updateDensityToggle() {
        binding.catDensityToggle.text = if (densityMode == "compact") "Compact" else "Full"
        binding.catDensityToggle.contentDescription = "Category display density: $densityMode. Tap to change."
        binding.catDensityToggle.setTextColor(ContextCompat.getColor(this, R.color.rss_text))
        binding.catDensityToggle.background = GradientDrawable().apply {
            cornerRadius = dp(11).toFloat()
            setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface))
            setStroke(dp(1), ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_card_border))
        }
    }

    private fun setCategoryViewMode(mode: String) {
        if (mode !in listOf("GRID", "TREE", "ICON")) return
        viewMode = mode
        prefs.edit().putString("category_view_mode", mode.lowercase()).apply()
        updateViewToggleLabel()
        updateCategoryViewModeButtons()
        renderCategories()
    }

    private fun toggleCategoryDensity() {
        densityMode = if (densityMode == "full") "compact" else "full"
        prefs.edit().putString("category_density_mode", densityMode).apply()
        updateDensityToggle()
        renderCategories()
    }

    private fun updateTypeTabStyles() {
        val activeColor = ContextCompat.getColor(this, if (activeTypeTab == "INCOME") R.color.rss_income else if (activeTypeTab == "EXPENSE") R.color.rss_expense else R.color.rss_blue)
        val muted = ContextCompat.getColor(this, R.color.rss_muted)
        binding.catTabIncome.setTextColor(if (activeTypeTab == "INCOME") ContextCompat.getColor(this, R.color.rss_income) else muted)
        binding.catTabIncome.setBackgroundColor(if (activeTypeTab == "INCOME") Color.argb(24, 16, 185, 129) else Color.TRANSPARENT)
        binding.catTabExpense.setTextColor(if (activeTypeTab == "EXPENSE") activeColor else muted)
        binding.catTabExpense.setBackgroundColor(if (activeTypeTab == "EXPENSE") Color.argb(24, 239, 68, 68) else Color.TRANSPARENT)
        binding.catTabAll.setTextColor(if (activeTypeTab == "ALL") ContextCompat.getColor(this, R.color.rss_text) else muted)
        binding.catTabAll.setBackgroundColor(if (activeTypeTab == "ALL") ContextCompat.getColor(this, R.color.rss_surface_soft) else Color.TRANSPARENT)
    }


    private fun setupCategoryToolbarActions() {
        val toolbar = binding.catViewModeToggle.parent as? LinearLayout ?: return
        binding.catViewModeToggle.visibility = View.GONE
        val index = toolbar.indexOfChild(binding.catAddTopButton)
        fun makeAction(symbol: String, description: String, tint: Int) = TextView(this).apply {
            text = symbol; textSize = 22f; gravity = Gravity.CENTER
            contentDescription = description; setTextColor(tint)
            isClickable = true; isFocusable = true
            setBackgroundResource(R.drawable.soft_pill)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(40)).apply {
                marginStart = dp(2); marginEnd = dp(2)
            }
        }
        searchAction = makeAction("⌕", "Search categories", ContextCompat.getColor(this, R.color.rss_blue))
        manageAction = makeAction("", "Manage categories", ContextCompat.getColor(this, R.color.rss_text)).apply {
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_settings_colorful, 0, 0, 0)
        }
        toolbar.addView(searchAction, index)
        toolbar.addView(manageAction, index + 1)
        searchAction.setOnClickListener {
            if (isManageCategoriesMode) {
                binding.catSearchInput.visibility = View.VISIBLE
                return@setOnClickListener
            }
            binding.catSearchInput.visibility = if (binding.catSearchInput.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (binding.catSearchInput.visibility == View.VISIBLE) binding.catSearchInput.requestFocus()
            else binding.catSearchInput.text?.clear()
        }
        manageAction.setOnClickListener {
            isManageCategoriesMode = !isManageCategoriesMode
            updateManageModeUi()
            renderCategories()
        }
        binding.catSearchInput.visibility = View.GONE
    }

    private fun updateManageModeUi() {
        binding.catPageTitle.text = if (isManageCategoriesMode) "Manage Categories" else if (selectMode) "Select Category" else "Categories"
        // Management keeps Income and Expense tabs available; the gear page manages both trees.
        binding.catTabIncome.visibility = View.VISIBLE
        binding.catTabExpense.visibility = View.VISIBLE
        binding.catAddTopButton.visibility = if (selectMode && !isManageCategoriesMode) View.GONE else View.VISIBLE
        binding.catReorderToggle.visibility = if (isManageCategoriesMode || selectMode) View.GONE else View.VISIBLE
        binding.catViewModeControls.visibility = if (isManageCategoriesMode) View.GONE else View.VISIBLE
        searchAction.visibility = View.VISIBLE
        manageAction.visibility = View.VISIBLE
        manageAction.text = if (isManageCategoriesMode) "←" else ""
        manageAction.setCompoundDrawablesWithIntrinsicBounds(if (isManageCategoriesMode) 0 else R.drawable.ic_settings_colorful, 0, 0, 0)
        manageAction.contentDescription = if (isManageCategoriesMode) "Back to categories" else "Manage categories"
        binding.catSearchInput.visibility = if (isManageCategoriesMode || searchQuery.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun switchCategoryType(nextType: String, animate: Boolean) {
        if (nextType == activeTypeTab) return
        val direction = if (nextType == "EXPENSE") -1f else 1f
        val content = binding.catItemsContainer
        if (!animate || content.width == 0) {
            activeTypeTab = nextType; loadCategories(); updateTypeTabStyles(); renderCategories()
            return
        }
        content.animate().cancel()
        content.animate().translationX(direction * dp(24)).alpha(0f).setDuration(90L).withEndAction {
            activeTypeTab = nextType; loadCategories(); updateTypeTabStyles(); renderCategories()
            content.translationX = -direction * dp(24)
            content.animate().translationX(0f).alpha(1f).setDuration(150L).start()
        }.start()
    }

    private fun setupMainPageActions() {
        binding.catSlideMenuButton.setOnClickListener {
            GlobalSlideMenuHelper.showSlideMenu(this, activeScreenKey = "categories")
        }
        binding.catBackButton.setOnClickListener { finish() }
        binding.catAddTopButton.setOnClickListener { openEditor(existingCategoryName = null) }
        if (selectMode) {
            binding.catViewModeToggle.visibility = View.GONE
            binding.catAddTopButton.visibility = View.GONE
            searchAction.visibility = View.VISIBLE
            manageAction.visibility = View.VISIBLE
            binding.catSearchInput.visibility = View.GONE
        }
        binding.catViewGridBtn.setOnClickListener { setCategoryViewMode("GRID") }
        binding.catViewListBtn.setOnClickListener { setCategoryViewMode("TREE") }
        binding.catViewIconBtn.setOnClickListener { setCategoryViewMode("ICON") }
        binding.catDensityToggle.setOnClickListener { toggleCategoryDensity() }
        binding.catReorderToggle.visibility = if (selectMode) View.GONE else View.VISIBLE
        binding.catReorderToggle.setOnClickListener {
            isReorderMode = !isReorderMode
            if (isReorderMode && viewMode == "TREE") {
                viewMode = "GRID"
                updateViewToggleLabel()
            }
            updateReorderUi()
            renderCategories()
        }
        binding.catTabIncome.setOnClickListener { switchCategoryType("INCOME", animate = true) }
        binding.catTabExpense.setOnClickListener { switchCategoryType("EXPENSE", animate = true) }
        binding.catTabAll.visibility = View.GONE
        binding.catSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                renderCategories()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        updateReorderUi()
    }

    private fun updateReorderUi() {
        binding.catReorderBanner.visibility = if (isReorderMode) View.VISIBLE else View.GONE
        if (isReorderMode) {
            ThemeManager.applyAccentPill(binding.catReorderToggle)
            binding.catReorderToggle.text = "✓ Done"
        } else {
            binding.catReorderToggle.setBackgroundResource(R.drawable.soft_pill)
            binding.catReorderToggle.setTextColor(ContextCompat.getColor(this, R.color.rss_text))
            binding.catReorderToggle.text = "⇅ Order"
        }
    }

    private fun updateEditorTypeTabs() {
        val incomeSelected = editorType.equals("Income", true)
        binding.editorTypeIncomeTab.setBackgroundResource(if (incomeSelected) R.drawable.yellow_pill else 0)
        binding.editorTypeExpenseTab.setBackgroundResource(if (!incomeSelected) R.drawable.yellow_pill else 0)
        binding.editorTypeIncomeTab.setTextColor(
            ContextCompat.getColor(this, if (incomeSelected) R.color.rss_income else R.color.rss_muted)
        )
        binding.editorTypeExpenseTab.setTextColor(
            ContextCompat.getColor(this, if (!incomeSelected) R.color.rss_expense else R.color.rss_muted)
        )
        val canSwitchType = editingOriginalName == null && !isEditorLocked
        binding.editorTypeIncomeTab.alpha = if (canSwitchType) 1f else 0.55f
        binding.editorTypeExpenseTab.alpha = if (canSwitchType) 1f else 0.55f
    }

    private fun setupEditorActions() {
        binding.editorBackButton.setOnClickListener {
            binding.categoryEditorPage.visibility = View.GONE
            binding.categoryMainPage.visibility = View.VISIBLE
        }
        binding.editorSaveButton.setOnClickListener { saveEditorCategory() }
        binding.editorPickIconButton.setOnClickListener {
            if (isEditorLocked) return@setOnClickListener
            binding.categoryEditorPage.visibility = View.GONE
            binding.categoryIconPickerPage.visibility = View.VISIBLE
            renderCategorizedIconPicker()
        }
        binding.editorLiveIconPreview.setOnClickListener {
            if (isEditorLocked) return@setOnClickListener
            binding.categoryEditorPage.visibility = View.GONE
            binding.categoryIconPickerPage.visibility = View.VISIBLE
            renderCategorizedIconPicker()
        }
        binding.editorDeleteButton.setOnClickListener {
            val target = editingOriginalName ?: return@setOnClickListener
            confirmDeleteCategory(target)
        }
        binding.editorTypeIncomeTab.setOnClickListener {
            if (editingOriginalName == null && !isEditorLocked) {
                editorType = "Income"
                editorParent = ""
                binding.editorParentSelector.text = "None (Top level) ▾"
                updateEditorTypeTabs()
            }
        }
        binding.editorTypeExpenseTab.setOnClickListener {
            if (editingOriginalName == null && !isEditorLocked) {
                editorType = "Expense"
                editorParent = ""
                binding.editorParentSelector.text = "None (Top level) ▾"
                updateEditorTypeTabs()
            }
        }
        binding.editorParentSelector.setOnClickListener {
            if (isEditorLocked) return@setOnClickListener
            val editorCategories = CategoryIconHelper.loadOrderedCategories(this, editorType)
            val topLevel = editorCategories.filter {
                !it.equals(editingOriginalName, true) && CategoryIconHelper.getParentCategory(this, it, editorType).isBlank()
            }
            val opts = listOf("None (Top level)") + topLevel
            val curIdx = if (editorParent.isBlank()) 0 else opts.indexOfFirst { it.equals(editorParent, true) }.coerceAtLeast(0)
            val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return@setOnClickListener
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = root,
                activeOverlays = activeOverlays,
                title = "Parent Category",
                items = opts,
                selectedIndex = curIdx,
                onSelected = { which ->
                    editorParent = if (which == 0) "" else opts[which]
                    binding.editorParentSelector.text = if (editorParent.isBlank()) "None (Top level) ▾" else "$editorParent ▾"
                }
            )
        }
        autoDetectOnlineEnabled = prefs.getBoolean(KEY_AUTO_DETECT_ONLINE, true)
        binding.editorAutoDetectSwitch.isChecked = autoDetectOnlineEnabled
        binding.editorAutoDetectSwitch.setOnCheckedChangeListener { _, isChecked ->
            autoDetectOnlineEnabled = isChecked
            prefs.edit().putBoolean(KEY_AUTO_DETECT_ONLINE, isChecked).apply()
            val typed = binding.editorNameInput.text.toString().trim()
            if (isChecked && typed.length >= 2) {
                userManuallyPickedIcon = false
                triggerOnlineAutoDetect(typed, immediate = true)
            } else if (!isChecked) {
                editorOnlineSearchJob?.cancel()
                binding.editorOnlineStatusText.text = "Manual icon selection mode"
            }
        }
        binding.editorSearchOnlineButton.setOnClickListener {
            val typed = binding.editorNameInput.text.toString().trim()
            if (typed.length < 2) {
                Snackbar.make(binding.root, "Type a category name first (e.g. Soap, Shoes, Veg)", Snackbar.LENGTH_SHORT).show()
            } else {
                userManuallyPickedIcon = false
                triggerOnlineAutoDetect(typed, immediate = true)
            }
        }
        binding.editorNameInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val typed = s?.toString()?.trim().orEmpty()
                binding.editorLiveNamePreview.text = typed.ifEmpty { "Category Preview" }
                if (typed.isNotEmpty()) {
                    val autoBadge = CategoryIconHelper.suggestBadgeForName(typed)
                    if (!userManuallyPickedIcon && autoDetectOnlineEnabled) {
                        editorEmoji = autoBadge.emoji
                    }
                    if (!userManuallyPickedColor) {
                        editorColor = autoBadge.accentColor
                    }
                    binding.editorAutoMatchStatus.text = if (!userManuallyPickedIcon && autoDetectOnlineEnabled) {
                        "✨ Auto-matched colorful icon for \"$typed\""
                    } else {
                        "✓ Custom icon & color selected"
                    }
                    updateEditorPreview()
                    renderColorPalette()
                    renderQuickIcons()
                    if (autoDetectOnlineEnabled && typed.length >= 2) {
                        triggerOnlineAutoDetect(typed, immediate = false)
                    } else {
                        editorOnlineSearchJob?.cancel()
                        binding.editorOnlineIconsContainer.visibility = View.GONE
                    }
                } else {
                    editorOnlineSearchJob?.cancel()
                    binding.editorOnlineIconsContainer.visibility = View.GONE
                    binding.editorOnlineStatusText.text = "✨ Instant local + online icon matches"
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun triggerOnlineAutoDetect(query: String, immediate: Boolean) {
        editorOnlineSearchJob?.cancel()
        val localMatches = CategoryIconHelper.searchLocalIcons(query, limit = 8)
        if (localMatches.isNotEmpty()) {
            renderEditorOnlineSuggestions(localMatches, "✨ Matching icons for \"$query\"")
        } else {
            binding.editorOnlineStatusText.text = "🌐 Searching online icons for \"$query\"..."
        }
        editorOnlineSearchJob = lifecycleScope.launch {
            if (!immediate) delay(420L)
            binding.editorOnlineStatusText.text = "🌐 Searching online icons for \"$query\"..."
            val online = OnlineIconSearchHelper.searchIconsOnline(query, limit = 12)
            val combined = linkedSetOf<String>()
            val localBadge = CategoryIconHelper.suggestBadgeForName(query)
            if (!CategoryIconHelper.isGenericFallbackBadge(localBadge)) {
                combined.add(localBadge.emoji)
            }
            online.forEach { combined.add(it.emoji) }
            localMatches.forEach { combined.add(it) }

            if (online.isNotEmpty()) {
                // If local had only generic tag fallback, auto-select top online result!
                if (!userManuallyPickedIcon && CategoryIconHelper.isGenericFallbackBadge(localBadge)) {
                    editorEmoji = online.first().emoji
                    binding.editorAutoMatchStatus.text = "🌐 Auto-detected online icon for \"$query\""
                    updateEditorPreview()
                    renderQuickIcons()
                }
                renderEditorOnlineSuggestions(
                    combined.take(12),
                    "🌐 Found ${online.size} online icon(s) for \"$query\" — tap to pick"
                )
            } else if (combined.isNotEmpty()) {
                renderEditorOnlineSuggestions(
                    combined.take(12),
                    "✨ Showing colorful built-in matches for \"$query\""
                )
            } else {
                binding.editorOnlineIconsContainer.visibility = View.GONE
                binding.editorOnlineStatusText.text = "No online matches yet — tap Pick Icon to browse all"
            }
        }
    }

    private fun renderEditorOnlineSuggestions(emojis: List<String>, statusText: String) {
        binding.editorOnlineStatusText.text = statusText
        binding.editorOnlineIconsContainer.removeAllViews()
        if (emojis.isEmpty()) {
            binding.editorOnlineIconsContainer.visibility = View.GONE
            return
        }
        binding.editorOnlineIconsContainer.visibility = View.VISIBLE
        emojis.chunked(6).forEach { rowEmojis ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
            }
            rowEmojis.forEach { emoji ->
                val isSelected = emoji == editorEmoji
                val cell = TextView(this).apply {
                    text = emoji
                    textSize = 22f
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                        setMargins(dp(3), dp(2), dp(3), dp(2))
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (isSelected) {
                            setColor(editorColor)
                        } else {
                            setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface_soft))
                        }
                    }
                    setOnClickListener {
                        editorEmoji = emoji
                        userManuallyPickedIcon = true
                        binding.editorAutoMatchStatus.text = "✓ Selected icon $emoji"
                        updateEditorPreview()
                        renderQuickIcons()
                        renderEditorOnlineSuggestions(emojis, statusText)
                    }
                }
                row.addView(cell)
            }
            repeat(6 - rowEmojis.size) {
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            }
            binding.editorOnlineIconsContainer.addView(row)
        }
    }

    private fun setupIconPickerActions() {
        val closePicker = View.OnClickListener {
            binding.categoryIconPickerPage.visibility = View.GONE
            binding.categoryEditorPage.visibility = View.VISIBLE
            updateEditorPreview()
            renderQuickIcons()
        }
        binding.iconPickerBackButton.setOnClickListener(closePicker)
        binding.iconPickerDoneButton.setOnClickListener(closePicker)

        binding.iconPickerSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                pickerQuery = s?.toString()?.trim().orEmpty()
                pickerOnlineResults = emptyList()
                renderCategorizedIconPicker()
                if (pickerQuery.length >= 2 && autoDetectOnlineEnabled) {
                    runPickerOnlineSearch(pickerQuery, immediate = false)
                } else {
                    pickerOnlineSearchJob?.cancel()
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.iconPickerOnlineButton.setOnClickListener {
            val q = binding.iconPickerSearchInput.text.toString().trim()
                .ifEmpty { binding.editorNameInput.text.toString().trim() }
            if (q.length < 2) {
                Snackbar.make(binding.root, "Enter a keyword to search icons online", Snackbar.LENGTH_SHORT).show()
            } else {
                pickerQuery = q
                if (binding.iconPickerSearchInput.text.toString().trim().isEmpty()) {
                    binding.iconPickerSearchInput.setText(q)
                }
                runPickerOnlineSearch(q, immediate = true)
            }
        }
    }

    private fun runPickerOnlineSearch(query: String, immediate: Boolean) {
        pickerOnlineSearchJob?.cancel()
        pickerOnlineSearchJob = lifecycleScope.launch {
            if (!immediate) delay(400L)
            val online = OnlineIconSearchHelper.searchIconsOnline(query, limit = 16)
            pickerOnlineResults = online
            renderCategorizedIconPicker()
        }
    }

    private fun openEditor(existingCategoryName: String?) {
        editingOriginalName = existingCategoryName
        isEditorLocked = existingCategoryName != null && CategoryIconHelper.isDefaultCategory(existingCategoryName)
        editorOnlineSearchJob?.cancel()
        binding.editorOnlineIconsContainer.visibility = View.GONE
        binding.editorOnlineStatusText.text = "✨ Instant local + online icon matches"
        if (existingCategoryName != null) {
            val badge = CategoryIconHelper.badgeForCategory(existingCategoryName, this, activeCategoryType())
            editorEmoji = badge.emoji
            editorColor = badge.accentColor
            editorType = activeCategoryType()
            editorParent = CategoryIconHelper.getParentCategory(this, existingCategoryName, activeCategoryType())
            userManuallyPickedIcon = true
            userManuallyPickedColor = true
            binding.editorPageTitle.text = if (isEditorLocked) "Default Category" else "Edit Category"
            binding.editorNameInput.setText(existingCategoryName)
            binding.editorLiveNamePreview.text = existingCategoryName
            binding.editorAutoMatchStatus.text = if (isEditorLocked) {
                "🔒 Built-in default category cannot be edited or deleted"
            } else {
                "Tap icon, color, or Find Online to customize"
            }
            binding.editorDeleteButton.visibility = if (isEditorLocked) View.GONE else View.VISIBLE
            binding.editorSaveButton.visibility = if (isEditorLocked) View.GONE else View.VISIBLE
            binding.editorDefaultLockedBanner.visibility = if (isEditorLocked) View.VISIBLE else View.GONE
        } else {
            isEditorLocked = false
            editorEmoji = "🏷️"
            editorColor = CategoryIconHelper.COLOR_PALETTE.first()
            editorType = if (activeTypeTab == "INCOME") "Income" else "Expense"
            editorParent = ""
            userManuallyPickedIcon = false
            userManuallyPickedColor = false
            binding.editorPageTitle.text = "New Category"
            binding.editorNameInput.setText("")
            binding.editorLiveNamePreview.text = "Category Preview"
            binding.editorAutoMatchStatus.text = "✨ Auto-detects colorful icon locally & online"
            binding.editorDeleteButton.visibility = View.GONE
            binding.editorSaveButton.visibility = View.VISIBLE
            binding.editorDefaultLockedBanner.visibility = View.GONE
        }

        val editable = !isEditorLocked
        binding.editorNameInput.isEnabled = editable
        binding.editorParentSelector.isEnabled = editable
        binding.editorAutoDetectSwitch.isEnabled = editable
        binding.editorSearchOnlineButton.isEnabled = editable
        binding.editorPickIconButton.isEnabled = editable
        binding.editorPickIconButton.alpha = if (editable) 1f else 0.45f
        binding.editorLiveIconPreview.isEnabled = editable

        val canSwitchType = editable && existingCategoryName == null
        binding.editorTypeIncomeTab.isEnabled = canSwitchType
        binding.editorTypeExpenseTab.isEnabled = canSwitchType
        updateEditorTypeTabs()
        binding.editorParentSelector.text = if (editorParent.isBlank()) "None (Top level) ▾" else "$editorParent ▾"

        updateEditorPreview()
        renderColorPalette()
        renderQuickIcons()

        binding.categoryMainPage.visibility = View.GONE
        binding.categoryIconPickerPage.visibility = View.GONE
        binding.categoryEditorPage.visibility = View.VISIBLE
        if (editable) binding.editorNameInput.requestFocus()
    }

    private fun updateEditorPreview() {
        binding.editorLiveIconPreview.text = editorEmoji
        binding.editorLiveIconPreview.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(editorColor)
        }
    }

    private fun renderColorPalette() {
        binding.editorColorPaletteContainer.removeAllViews()
        CategoryIconHelper.COLOR_PALETTE.chunked(8).forEach { rowColors ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            }
            rowColors.forEach { colorInt ->
                val isSelected = colorInt == editorColor
                val swatch = TextView(this).apply {
                    text = if (isSelected) "✓" else ""
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                        setMargins(dp(4), dp(2), dp(4), dp(2))
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(colorInt)
                        if (isSelected) {
                            setStroke(dp(3), ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                        }
                    }
                    setOnClickListener {
                        if (isEditorLocked) return@setOnClickListener
                        editorColor = colorInt
                        userManuallyPickedColor = true
                        updateEditorPreview()
                        renderColorPalette()
                        renderQuickIcons()
                    }
                }
                row.addView(swatch)
            }
            binding.editorColorPaletteContainer.addView(row)
        }
        binding.editorColorPaletteContainer.addView(TextView(this).apply {
            text = "＋ Custom colour wheel"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_blue))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_card_border))
                setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (isEditorLocked) return@setOnClickListener
                ColorWheelPicker.show(this@CategoryManagerActivity, editorColor) { color ->
                    editorColor = color
                    userManuallyPickedColor = true
                    updateEditorPreview()
                    renderColorPalette()
                    renderQuickIcons()
                }
            }
        })
    }

    private fun renderQuickIcons() {
        binding.editorQuickIconsContainer.removeAllViews()
        val quickEmojis = listOf(
            "🥦", "🍗", "🥤", "🧼", "✏️", "🚬",
            "👟", "👜", "🍽️", "🏠", "🚌", "⛽",
            "🛒", "💰", "💳", "🩺", "🎓", "📱"
        )
        quickEmojis.chunked(6).forEach { rowEmojis ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            }
            rowEmojis.forEach { emoji ->
                val isSelected = emoji == editorEmoji
                val cell = TextView(this).apply {
                    text = emoji
                    textSize = 22f
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                        setMargins(dp(3), dp(2), dp(3), dp(2))
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (isSelected) {
                            setColor(editorColor)
                        } else {
                            setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface_soft))
                        }
                    }
                    setOnClickListener {
                        if (isEditorLocked) return@setOnClickListener
                        editorEmoji = emoji
                        userManuallyPickedIcon = true
                        updateEditorPreview()
                        renderQuickIcons()
                    }
                }
                row.addView(cell)
            }
            binding.editorQuickIconsContainer.addView(row)
        }
    }

    private fun renderCategorizedIconPicker() {
        binding.iconPickerSectionsContainer.removeAllViews()

        val sectionsToShow = mutableListOf<IconSection>()
        if (pickerQuery.isNotBlank()) {
            val matchedEmojis = linkedSetOf<String>()
            CategoryIconHelper.searchLocalIcons(pickerQuery, limit = 16).forEach { matchedEmojis.add(it) }
            pickerOnlineResults.forEach { matchedEmojis.add(it.emoji) }
            if (matchedEmojis.isNotEmpty()) {
                val heading = if (pickerOnlineResults.isNotEmpty()) {
                    "🌐 Online & Smart Matches for \"$pickerQuery\""
                } else {
                    "✨ Smart Matches for \"$pickerQuery\""
                }
                sectionsToShow.add(IconSection(heading, matchedEmojis.toList()))
            }
            CategoryIconHelper.ICON_SECTIONS
                .filter { it.title.contains(pickerQuery, ignoreCase = true) }
                .forEach { sectionsToShow.add(it) }
        }
        if (sectionsToShow.isEmpty()) {
            sectionsToShow.addAll(CategoryIconHelper.ICON_SECTIONS)
        }

        sectionsToShow.forEach { section ->
            binding.iconPickerSectionsContainer.addView(TextView(this).apply {
                text = section.title
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER_HORIZONTAL
                setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                setPadding(0, dp(10), 0, dp(12))
            })

            section.emojis.chunked(4).forEach { rowEmojis ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
                }
                rowEmojis.forEach { emoji ->
                    val selected = emoji == editorEmoji
                    val holder = LinearLayout(this).apply {
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    val iconBtn = TextView(this).apply {
                        text = emoji
                        textSize = 26f
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (selected) {
                                setColor(editorColor)
                            } else {
                                setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface_soft))
                            }
                        }
                        setOnClickListener {
                            editorEmoji = emoji
                            userManuallyPickedIcon = true
                            renderCategorizedIconPicker()
                        }
                    }
                    holder.addView(iconBtn)
                    row.addView(holder)
                }
                repeat(4 - rowEmojis.size) {
                    row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                }
                binding.iconPickerSectionsContainer.addView(row)
            }
        }
    }

    private fun saveEditorCategory() {
        val original = editingOriginalName
        if (original != null && CategoryIconHelper.isDefaultCategory(original)) {
            Snackbar.make(binding.root, "Default categories cannot be edited or deleted", Snackbar.LENGTH_SHORT).show()
            return
        }
        val newName = binding.editorNameInput.text.toString().trim()
        if (newName.isEmpty()) {
            Snackbar.make(binding.root, "Please enter a category name", Snackbar.LENGTH_SHORT).show()
            return
        }
        if (original == null) {
            val targetCategories = CategoryIconHelper.loadOrderedCategories(this, editorType)
            if (targetCategories.any { it.equals(newName, true) }) {
                Snackbar.make(binding.root, "Category '$newName' already exists", Snackbar.LENGTH_SHORT).show()
                return
            }
            activeTypeTab = if (editorType.equals("Income", true)) "INCOME" else "EXPENSE"
            loadCategories()
            categories.add(newName)
            CategoryIconHelper.saveCustomStyle(this, newName, editorEmoji, editorColor, editorType)
            CategoryIconHelper.setCategoryType(this, newName, editorType, editorType)
            CategoryIconHelper.setParentCategory(this, newName, editorParent, editorType)
            persistCategories()
            if (selectMode) {
                returnSelectedCategory(newName)
                return
            }
            Snackbar.make(binding.root, "Created $editorEmoji $newName", Snackbar.LENGTH_SHORT).show()
        } else {
            if (categories.any { it.equals(newName, true) && !it.equals(original, true) }) {
                Snackbar.make(binding.root, "Category '$newName' already exists", Snackbar.LENGTH_SHORT).show()
                return
            }
            val idx = categories.indexOfFirst { it.equals(original, true) }
            if (idx >= 0) categories[idx] = newName
            if (!original.equals(newName, true)) {
                CategoryIconHelper.renameCustomStyle(this, original, newName, activeCategoryType())
                renameCategoryInDatabase(original, newName, activeCategoryType())
                // Preserve the hierarchy when a parent category is renamed.
                categories.filter {
                    CategoryIconHelper.getParentCategory(this, it, activeCategoryType()).equals(original, true)
                }.forEach { child ->
                    CategoryIconHelper.setParentCategory(this, child, newName, activeCategoryType())
                }
            }
            CategoryIconHelper.saveCustomStyle(this, newName, editorEmoji, editorColor, activeCategoryType())
            CategoryIconHelper.setCategoryType(this, newName, editorType, activeCategoryType())
            CategoryIconHelper.setParentCategory(this, newName, editorParent, activeCategoryType())
            persistCategories()
            Snackbar.make(binding.root, "Updated $editorEmoji $newName", Snackbar.LENGTH_SHORT).show()
        }

        activeTypeTab = if (editorType.equals("Income", true)) "INCOME" else "EXPENSE"
        loadCategories()
        updateTypeTabStyles()
        binding.categoryEditorPage.visibility = View.GONE
        binding.categoryMainPage.visibility = View.VISIBLE
        renderCategories()
    }

    private fun renameCategoryInDatabase(oldName: String, newName: String, categoryType: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val dao = AppDatabase.getInstance(applicationContext).transactionDao()
            val all = dao.getAllTransactionsSnapshot()
            all.filter { it.category.equals(oldName, true) && it.type.equals(categoryType, true) }.forEach { tx ->
                dao.updateTransaction(tx.copy(category = newName))
            }
        }
    }

    private fun renderCategories() {
        binding.catItemsContainer.removeAllViews()
        val filtered = if (searchQuery.isBlank()) categories.toList()
            else categories.filter { it.contains(searchQuery, ignoreCase = true) }

        if (isManageCategoriesMode) {
            renderManageCategories(filtered)
            return
        }

        if (filtered.isEmpty()) {
            binding.catItemsContainer.addView(TextView(this).apply {
                text = "No matching categories found. Tap + New to create one."
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
                setPadding(dp(16), dp(40), dp(16), dp(24))
            })
            return
        }

        when (viewMode) {
            "TREE" -> renderHierarchicalTree(filtered)
            "ICON" -> renderIconOnlyGrid(filtered)
            else -> renderColorfulGrid(filtered)
        }
    }


    /** Unified rounded tinted icon cards with white circle ring badges, matching Wallet icon view. */
    private fun renderIconOnlyGrid(filtered: List<String>) {
        val columns = if (densityMode == "compact") 4 else 3
        val surfaceColor = ContextCompat.getColor(this, R.color.rss_surface)
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        filtered.chunked(columns).forEach { names ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
            }
            names.forEachIndexed { colIdx, name ->
                val badge = CategoryIconHelper.badgeForCategory(name, this, activeCategoryType())
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(androidx.core.graphics.ColorUtils.blendARGB(surfaceColor, badge.accentColor, 0.06f))
                        setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(badge.accentColor, 70))
                    }
                    elevation = dp(1).toFloat()
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(6), dp(if (densityMode == "compact") 8 else 10), dp(6), dp(if (densityMode == "compact") 8 else 10))
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (colIdx > 0) marginStart = dp(7)
                    }
                    setOnClickListener {
                        if (selectMode) returnSelectedCategory(name) else openEditor(existingCategoryName = name)
                    }
                    attachCategoryReorderGesture(this, name)
                }
                val iconSize = if (densityMode == "compact") 36 else 42
                val iconRing = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.WHITE)
                        setStroke(dp(2), androidx.core.graphics.ColorUtils.setAlphaComponent(badge.accentColor, 180))
                    }
                    elevation = dp(1).toFloat()
                    layoutParams = LinearLayout.LayoutParams(dp(iconSize), dp(iconSize))
                }
                iconRing.addView(TextView(this).apply {
                    text = badge.emoji
                    textSize = if (densityMode == "compact") 17f else 20f
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER
                    )
                })
                item.addView(iconRing)
                item.addView(TextView(this).apply {
                    text = name
                    textSize = if (densityMode == "compact") 10.5f else 11.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) }
                })
                row.addView(item)
            }
            repeat(columns - names.size) {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(7) })
            }
            binding.catItemsContainer.addView(row)
        }
    }


    private fun renderManageCategories(filtered: List<String>) {
        val type = activeCategoryType()
        if (filtered.isEmpty()) {
            binding.catItemsContainer.addView(TextView(this).apply {
                text = "No matching categories found."
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
                setPadding(dp(16), dp(40), dp(16), dp(24))
            })
            return
        }
        // Keep a parent visible when search matches only one of its child categories.
        val visibleNames = linkedSetOf<String>()
        filtered.forEach { name ->
            visibleNames.add(name)
            val parent = CategoryIconHelper.getParentCategory(this, name, type)
            if (parent.isNotBlank() && categories.any { it.equals(parent, true) }) visibleNames.add(parent)
            if (parent.isBlank() && searchQuery.isNotBlank()) {
                categories.filter { CategoryIconHelper.getParentCategory(this, it, type).equals(name, true) }
                    .forEach { visibleNames.add(it) }
            }
        }
        val visible = categories.filter { candidate -> visibleNames.any { it.equals(candidate, true) } }
        val parents = visible.filter { CategoryIconHelper.getParentCategory(this, it, type).isBlank() }
        parents.forEach { parent ->
            addManageCategoryRow(parent, false)
            visible.filter { CategoryIconHelper.getParentCategory(this, it, type).equals(parent, true) }
                .forEach { addManageCategoryRow(it, true) }
        }
        visible.filter {
            val parent = CategoryIconHelper.getParentCategory(this, it, type)
            parent.isNotBlank() && categories.none { item -> item.equals(parent, true) }
        }.forEach { addManageCategoryRow(it, true) }
    }

    private fun addManageCategoryRow(name: String, child: Boolean) {
        val badge = CategoryIconHelper.badgeForCategory(name, this, activeCategoryType())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(if (child) 34 else 8), dp(4), dp(6), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(3) }
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface))
                setStroke(dp(1), ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_card_border))
            }
        }
        val handle = TextView(this).apply {
            text = "⠿"; textSize = 24f; gravity = Gravity.CENTER
            contentDescription = "Drag to reorder $name"
            setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(42))
        }
        val icon = TextView(this).apply {
            text = badge.emoji; textSize = 18f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(36)).apply { marginStart = dp(4); marginEnd = dp(8) }
            background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
        }
        val label = TextView(this).apply {
            text = name; textSize = if (child) 13f else 14.5f
            setTypeface(null, if (child) Typeface.NORMAL else Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val edit = TextView(this).apply {
            text = "✎"; textSize = 21f; gravity = Gravity.CENTER
            contentDescription = "Edit $name"
            setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_blue))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            setOnClickListener { openEditor(existingCategoryName = name) }
        }
        val delete = TextView(this).apply {
            text = "🗑"; textSize = 18f; gravity = Gravity.CENTER
            contentDescription = "Delete $name"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            setOnClickListener { confirmDeleteCategory(name) }
        }
        row.addView(handle); row.addView(icon); row.addView(label)
        if (!child) {
            row.addView(TextView(this).apply {
                text = "＋"
                textSize = 20f
                gravity = Gravity.CENTER
                contentDescription = "Manage child categories for $name"
                setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_income))
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(42))
                setOnClickListener { openChildCategoryManager(name) }
            })
        }
        row.addView(edit); row.addView(delete)
        attachManageDragHandle(handle, row, name)
        binding.catItemsContainer.addView(row)
    }

    private fun attachManageDragHandle(handle: View, row: View, name: String) {
        var downY = 0f
        var dragging = false
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        handle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = event.rawY; dragging = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && kotlin.math.abs(event.rawY - downY) > slop) {
                        dragging = true
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        view.startDragAndDrop(android.content.ClipData.newPlainText("rss-manage-category", name), View.DragShadowBuilder(row), name, 0)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; true }
                else -> true
            }
        }
        row.setOnDragListener { target, event ->
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.label == "rss-manage-category"
                android.view.DragEvent.ACTION_DRAG_ENTERED -> { target.alpha = 0.65f; true }
                android.view.DragEvent.ACTION_DRAG_EXITED -> { target.alpha = 1f; true }
                android.view.DragEvent.ACTION_DROP -> {
                    target.alpha = 1f
                    val source = event.localState as? String ?: return@setOnDragListener false
                    val from = categories.indexOfFirst { it.equals(source, true) }
                    val to = categories.indexOfFirst { it.equals(name, true) }
                    if (from >= 0 && to >= 0 && from != to) {
                        val moved = categories.removeAt(from)
                        categories.add(to.coerceIn(0, categories.size), moved)
                        persistCategories(); renderCategories()
                    }
                    true
                }
                android.view.DragEvent.ACTION_DRAG_ENDED -> { target.alpha = 1f; true }
                else -> true
            }
        }
    }

    private fun renderHierarchicalTree(filtered: List<String>) {
        // Parent groups + child items connected via dashed L/T tree connector lines (matching 003503)
        val childrenByParent = linkedMapOf<String, MutableList<String>>()
        val topLevel = mutableListOf<String>()

        val visibleNames = linkedSetOf<String>()
        filtered.forEach { cat ->
            visibleNames.add(cat)
            val parent = CategoryIconHelper.getParentCategory(this, cat, activeCategoryType())
            if (parent.isNotBlank() && categories.any { it.equals(parent, true) }) visibleNames.add(parent)
        }
        val visible = categories.filter { candidate -> visibleNames.any { it.equals(candidate, true) } }
        visible.forEach { cat ->
            val parent = CategoryIconHelper.getParentCategory(this, cat, activeCategoryType())
            if (parent.isNotBlank() && visible.any { it.equals(parent, true) }) {
                val canonicalParent = visible.first { it.equals(parent, true) }
                childrenByParent.getOrPut(canonicalParent) { mutableListOf() }.add(cat)
            } else {
                topLevel.add(cat)
            }
        }

        topLevel.forEach { parentCat ->
            val children = childrenByParent[parentCat].orEmpty()
            binding.catItemsContainer.addView(buildTreeRow(parentCat, isSubCategory = false, isLastChild = false))
            children.forEachIndexed { idx, childCat ->
                binding.catItemsContainer.addView(
                    buildTreeRow(childCat, isSubCategory = true, isLastChild = idx == children.lastIndex)
                )
            }
            binding.catItemsContainer.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(1); bottomMargin = dp(1) }
                setBackgroundColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_card_border))
            })
        }
    }

    private fun buildTreeRow(catName: String, isSubCategory: Boolean, isLastChild: Boolean): View {
        val badge = CategoryIconHelper.badgeForCategory(catName, this, activeCategoryType())
        val isSelected = selectMode && catName.equals(selectedCategoryName, true)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            // Tighter parent/child rhythm while keeping hierarchy readable.
            setPadding(dp(if (isSubCategory) 4 else 3), dp(if (densityMode == "compact") 0 else 1), dp(5), dp(if (densityMode == "compact") 0 else 1))
            layoutParams = LinearLayout.LayoutParams(-1, dp(if (densityMode == "compact") { if (isSubCategory) 30 else 34 } else { if (isSubCategory) 34 else 38 }))
            setOnClickListener {
                if (selectMode) returnSelectedCategory(catName)
                else openEditor(existingCategoryName = catName)
            }
            attachCategoryReorderGesture(this, catName)
        }

        if (isSubCategory) {
            row.addView(TreeBranchConnectorView(this, isLastChild).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), -1)
            })
        }

        val badgeSize = if (isSubCategory) dp(27) else dp(34)
        val iconCircle = TextView(this).apply {
            text = badge.emoji
            textSize = if (isSubCategory) 14f else 17f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(badgeSize, badgeSize).apply { marginEnd = dp(8) }
            background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
        }
        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        nameCol.addView(TextView(this).apply {
            text = catName
            textSize = if (densityMode == "compact") { if (isSubCategory) 11.5f else 13f } else { if (isSubCategory) 13f else 14.5f }
            setTypeface(null, if (isSubCategory) Typeface.NORMAL else Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
        })

        val isDefault = CategoryIconHelper.isDefaultCategory(catName)
        val trailing = TextView(this).apply {
            text = when {
                selectMode -> if (isSelected) "●" else "○"
                isDefault -> "🔒"
                else -> "✎"
            }
            textSize = if (selectMode) 20f else 15f
            gravity = Gravity.CENTER
            setTextColor(if (isSelected) Color.parseColor("#0D8BFF") else ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener {
                if (selectMode) returnSelectedCategory(catName)
                else openEditor(existingCategoryName = catName)
            }
        }

        row.addView(iconCircle)
        row.addView(nameCol)
        row.addView(trailing)
        return row
    }

    /**
     * A stationary long press opens category actions; moving after the long-press threshold
     * starts a drag instead. This keeps the two gestures distinct and persists drops immediately.
     */
    private fun attachCategoryReorderGesture(target: View, categoryName: String) {
        var downX = 0f
        var downY = 0f
        var downAt = 0L
        var dragging = false
        val touchSlop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        val longPressTimeout = android.view.ViewConfiguration.getLongPressTimeout().toLong()

        target.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downAt = android.os.SystemClock.uptimeMillis()
                    dragging = false
                    false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val elapsed = android.os.SystemClock.uptimeMillis() - downAt
                    val distance = kotlin.math.hypot(event.rawX - downX, event.rawY - downY)
                    if (!selectMode && !dragging && elapsed >= longPressTimeout && distance >= touchSlop * 1.5f) {
                        dragging = true
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        val clip = android.content.ClipData.newPlainText("rss-category", categoryName)
                        view.startDragAndDrop(clip, View.DragShadowBuilder(view), categoryName, 0)
                        true
                    } else {
                        dragging
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val elapsed = android.os.SystemClock.uptimeMillis() - downAt
                    if (!selectMode && !dragging && elapsed >= longPressTimeout) {
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        if (!isReorderMode) showCategoryLongPressActions(categoryName)
                        true
                    } else {
                        false
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> false
                else -> dragging
            }
        }

        target.setOnDragListener { view, event ->
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED ->
                    event.clipDescription?.label == "rss-category"
                android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                    view.alpha = 0.72f
                    true
                }
                android.view.DragEvent.ACTION_DRAG_EXITED -> {
                    view.alpha = 1f
                    true
                }
                android.view.DragEvent.ACTION_DROP -> {
                    view.alpha = 1f
                    val sourceName = event.localState as? String ?: return@setOnDragListener false
                    if (selectMode || sourceName.equals(categoryName, true)) return@setOnDragListener true
                    val from = categories.indexOfFirst { it.equals(sourceName, true) }
                    if (from >= 0) {
                        val moved = categories.removeAt(from)
                        val targetIndex = categories.indexOfFirst { it.equals(categoryName, true) }
                        if (targetIndex >= 0) {
                            categories.add(targetIndex, moved)
                            persistCategories()
                            renderCategories()
                        } else {
                            categories.add(from.coerceIn(0, categories.size), moved)
                        }
                    }
                    true
                }
                android.view.DragEvent.ACTION_DRAG_ENDED -> {
                    view.alpha = 1f
                    true
                }
                else -> true
            }
        }
    }

    private fun showCategoryLongPressActions(catName: String) {
        val isDefault = CategoryIconHelper.isDefaultCategory(catName)
        val badge = CategoryIconHelper.badgeForCategory(catName, this, activeCategoryType())
        val parent = CategoryIconHelper.getParentCategory(this, catName, activeCategoryType())
        val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
        IconColorPickerHelper.openOptionsOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = catName,
            options = listOf(
                "View" to {
                    IconColorPickerHelper.showActionInfo(
                        this,
                        badge.emoji,
                        catName,
                        listOf(
                            "Type: ${activeCategoryType()}",
                            "Parent: ${parent.ifBlank { "Top level" }}",
                            if (isDefault) "Built-in default category" else "Custom category"
                        ).joinToString("\n")
                    )
                },
                "Edit" to { openEditor(existingCategoryName = catName) },
                "Duplicate" to {
                    var copyName = "$catName (Copy)"
                    var suffix = 2
                    while (categories.any { it.equals(copyName, true) }) { copyName = "$catName (Copy $suffix)"; suffix++ }
                    val index = categories.indexOfFirst { it.equals(catName, true) }
                    categories.add((index + 1).coerceIn(0, categories.size), copyName)
                    CategoryIconHelper.setCategoryType(this, copyName, activeCategoryType())
                    if (parent.isNotBlank()) CategoryIconHelper.setParentCategory(this, copyName, parent)
                    persistCategories()
                    renderCategories()
                    android.widget.Toast.makeText(this, "Duplicated as $copyName", android.widget.Toast.LENGTH_SHORT).show()
                },
                "Delete" to { confirmDeleteCategory(catName) }
            )
        )
    }
    private fun moveCategoryInVisibleOrder(filtered: List<String>, catName: String, delta: Int) {
        val visibleIdx = filtered.indexOfFirst { it.equals(catName, true) }
        val targetVisibleIdx = visibleIdx + delta
        if (visibleIdx < 0 || targetVisibleIdx !in filtered.indices) return

        val neighborName = filtered[targetVisibleIdx]
        val masterIdxA = categories.indexOfFirst { it.equals(catName, true) }
        val masterIdxB = categories.indexOfFirst { it.equals(neighborName, true) }
        if (masterIdxA < 0 || masterIdxB < 0) return

        val tmp = categories[masterIdxA]
        categories[masterIdxA] = categories[masterIdxB]
        categories[masterIdxB] = tmp
        persistCategories()
        renderCategories()
    }

    private fun renderFlatList(filtered: List<String>) {
        filtered.forEachIndexed { idx, catName ->
            val badge = CategoryIconHelper.badgeForCategory(catName, this, activeCategoryType())
            val isSelected = selectMode && catName.equals(selectedCategoryName, true)
            val isDefault = CategoryIconHelper.isDefaultCategory(catName)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    if (isReorderMode) return@setOnClickListener
                    if (selectMode) returnSelectedCategory(catName)
                    else openEditor(existingCategoryName = catName)
                }
                attachCategoryReorderGesture(this, catName)
            }
            val iconCircle = TextView(this).apply {
                text = badge.emoji
                textSize = 22f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(14) }
                background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
            }
            val nameCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            nameCol.addView(TextView(this).apply {
                text = catName
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
            })
            val p = CategoryIconHelper.getParentCategory(this, catName, activeCategoryType())
            if (p.isNotBlank()) {
                nameCol.addView(TextView(this).apply {
                    text = "Subcategory of $p"
                    textSize = 11.5f
                    setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
                })
            }
            row.addView(iconCircle)
            row.addView(nameCol)
            if (!selectMode && p.isBlank()) {
                row.addView(TextView(this).apply {
                    text = "⠿"
                    textSize = 24f
                    gravity = Gravity.CENTER
                    contentDescription = "Manage child categories for $catName"
                    setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(42)).apply { marginEnd = dp(4) }
                    setOnClickListener { openChildCategoryManager(catName) }
                })
            }

            if (isReorderMode) {
                val upBtn = TextView(this).apply {
                    text = "↑"
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    isEnabled = idx > 0
                    alpha = if (idx > 0) 1f else 0.3f
                    setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                    setBackgroundResource(R.drawable.soft_pill)
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) }
                    contentDescription = "Move $catName up"
                    setOnClickListener { moveCategoryInVisibleOrder(filtered, catName, -1) }
                }
                val downBtn = TextView(this).apply {
                    text = "↓"
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    isEnabled = idx < filtered.lastIndex
                    alpha = if (idx < filtered.lastIndex) 1f else 0.3f
                    setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                    setBackgroundResource(R.drawable.soft_pill)
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                    contentDescription = "Move $catName down"
                    setOnClickListener { moveCategoryInVisibleOrder(filtered, catName, +1) }
                }
                row.addView(upBtn)
                row.addView(downBtn)
            } else {
                val trailingBtn = TextView(this).apply {
                    text = when {
                        selectMode -> if (isSelected) "●" else "○"
                        isDefault -> "Default 🔒"
                        else -> "Edit ✎"
                    }
                    textSize = if (selectMode) 20f else 12.5f
                    setTextColor(
                        if (isSelected) badge.accentColor
                        else if (!selectMode && !isDefault) ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_blue)
                        else ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted)
                    )
                    setPadding(dp(10), dp(6), dp(4), dp(6))
                    setOnClickListener {
                        if (selectMode) returnSelectedCategory(catName)
                        else openEditor(existingCategoryName = catName)
                    }
                }
                row.addView(trailingBtn)
            }
            binding.catItemsContainer.addView(row)
        }
    }

    private fun renderColorfulGrid(filtered: List<String>) {
        val columns = if (densityMode == "compact") 4 else 3
        filtered.chunked(columns).forEachIndexed { rowIdx, rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            }
            rowItems.forEachIndexed { colIdx, catName ->
                val globalIdx = filtered.indexOf(catName)
                val badge = CategoryIconHelper.badgeForCategory(catName, this, activeCategoryType())
                val isSelected = selectMode && catName.equals(selectedCategoryName, true)
                val isDefault = CategoryIconHelper.isDefaultCategory(catName)
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(if (densityMode == "compact") 5 else 8), dp(if (densityMode == "compact") 7 else 12), dp(if (densityMode == "compact") 5 else 8), dp(if (densityMode == "compact") 6 else 10))
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                        setMargins(dp(4), dp(2), dp(4), dp(2))
                    }
                    background = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_surface))
                        setStroke(
                            dp(if (isSelected) 2 else 1),
                            if (isSelected) badge.accentColor
                            else ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_card_border)
                        )
                    }
                    setOnClickListener {
                        if (isReorderMode) return@setOnClickListener
                        if (selectMode) returnSelectedCategory(catName)
                        else openEditor(existingCategoryName = catName)
                    }
                    attachCategoryReorderGesture(this, catName)
                }
                val iconCircle = TextView(this).apply {
                    text = badge.emoji
                    textSize = if (densityMode == "compact") 20f else 25f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(if (densityMode == "compact") 40 else 52), dp(if (densityMode == "compact") 40 else 52))
                    background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
                }
                val parentLabel = CategoryIconHelper.getParentCategory(this, catName, activeCategoryType())
                val label = TextView(this).apply {
                    text = if (isSelected) "✓ $catName" else catName
                    textSize = if (densityMode == "compact") 10.5f else 12.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                }
                card.addView(iconCircle)
                card.addView(label)
                if (parentLabel.isBlank() && !selectMode) {
                    card.addView(TextView(this).apply {
                        text = "⠿"
                        textSize = 20f
                        gravity = Gravity.CENTER
                        contentDescription = "Manage child categories for $catName"
                        setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(28)).apply { topMargin = dp(2) }
                        setOnClickListener { openChildCategoryManager(catName) }
                    })
                }

                if (parentLabel.isNotBlank() && !isReorderMode) {
                    card.addView(TextView(this).apply {
                        text = parentLabel
                        textSize = 10f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted))
                    })
                } else if (!selectMode && !isReorderMode) {
                    card.addView(TextView(this).apply {
                        text = if (isDefault) "Default" else "✎ Custom"
                        textSize = 10f
                        gravity = Gravity.CENTER
                        setTextColor(
                            if (isDefault) ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_muted)
                            else ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_blue)
                        )
                    })
                }

                if (isReorderMode) {
                    val moveRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
                    }
                    val leftBtn = TextView(this).apply {
                        text = "◀"
                        textSize = 13f
                        gravity = Gravity.CENTER
                        isEnabled = globalIdx > 0
                        alpha = if (globalIdx > 0) 1f else 0.3f
                        setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                        setBackgroundResource(R.drawable.soft_pill)
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(28)).apply { marginEnd = dp(6) }
                        contentDescription = "Move $catName earlier"
                        setOnClickListener { moveCategoryInVisibleOrder(filtered, catName, -1) }
                    }
                    val rightBtn = TextView(this).apply {
                        text = "▶"
                        textSize = 13f
                        gravity = Gravity.CENTER
                        isEnabled = globalIdx < filtered.lastIndex
                        alpha = if (globalIdx < filtered.lastIndex) 1f else 0.3f
                        setTextColor(ContextCompat.getColor(this@CategoryManagerActivity, R.color.rss_text))
                        setBackgroundResource(R.drawable.soft_pill)
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(28))
                        contentDescription = "Move $catName later"
                        setOnClickListener { moveCategoryInVisibleOrder(filtered, catName, +1) }
                    }
                    moveRow.addView(leftBtn)
                    moveRow.addView(rightBtn)
                    card.addView(moveRow)
                }

                row.addView(card)
            }
            repeat(columns - rowItems.size) {
                row.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
                })
            }
            binding.catItemsContainer.addView(row)
        }
    }

    /** Custom dashed L / T branch connector line for nested subcategories (003503). */
    private class TreeBranchConnectorView(
        context: android.content.Context,
        private val isLastChild: Boolean
    ) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 3f
            style = android.graphics.Paint.Style.STROKE
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 6f), 0f)
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.45f
            val cy = height * 0.5f
            val bottom = if (isLastChild) cy else height.toFloat()
            val vPath = android.graphics.Path().apply {
                moveTo(cx, 0f)
                lineTo(cx, bottom)
            }
            canvas.drawPath(vPath, paint)
            val hPath = android.graphics.Path().apply {
                moveTo(cx, cy)
                lineTo(width.toFloat(), cy)
            }
            canvas.drawPath(hPath, paint)
        }
    }

    private fun returnSelectedCategory(name: String) {
        setResult(RESULT_OK, Intent().putExtra(RESULT_CATEGORY_NAME, name))
        finish()
    }

    private fun openChildCategoryManager(parentName: String) {
        startActivity(Intent(this, CategoryChildManagerActivity::class.java).apply {
            putExtra(CategoryChildManagerActivity.EXTRA_PARENT, parentName)
            putExtra(CategoryChildManagerActivity.EXTRA_TYPE, activeCategoryType())
        })
    }

    private fun confirmDeleteCategory(parentName: String) {
        if (CategoryIconHelper.isDefaultCategory(parentName)) {
            Snackbar.make(binding.root, "Default categories cannot be deleted", Snackbar.LENGTH_SHORT).show()
            return
        }
        IconColorPickerHelper.showActionConfirm(
            context = this,
            icon = "🗑️",
            title = "Delete category?",
            message = "Delete '$parentName'? Any child categories will become top-level categories. Existing transactions will be preserved.",
            confirmLabel = "Delete",
            danger = true
        ) {
            lifecycleScope.launch {
                val type = activeCategoryType()
                val transactions = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                }
                if (transactions.any { it.category.equals(parentName, true) && it.type.equals(type, true) }) {
                    Snackbar.make(binding.root, "Cannot delete '$parentName': transactions use this category.", Snackbar.LENGTH_LONG).show()
                    return@launch
                }
                val children = categories.filter {
                    CategoryIconHelper.getParentCategory(this@CategoryManagerActivity, it, type).equals(parentName, true)
                }
                children.forEach { CategoryIconHelper.setParentCategory(this@CategoryManagerActivity, it, "", type) }
                categories.removeAll { it.equals(parentName, true) }
                CategoryIconHelper.deleteCustomStyle(this@CategoryManagerActivity, parentName, type)
                persistCategories()
                binding.categoryEditorPage.visibility = View.GONE
                binding.categoryMainPage.visibility = View.VISIBLE
                renderCategories()
                Snackbar.make(binding.root, "Deleted '$parentName'; " + children.size + " child categories promoted.", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun activeCategoryType(): String = if (activeTypeTab == "INCOME") "Income" else "Expense"

    private fun loadCategories() {
        categories.clear()
        categories.addAll(CategoryIconHelper.loadOrderedCategories(this, activeCategoryType()))
    }

    private fun persistCategories() {
        CategoryIconHelper.saveOrderedCategories(this, categories, activeCategoryType())
        RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_SELECT_MODE = "extra_select_mode"
        const val EXTRA_SELECTED_CATEGORY = "extra_selected_category"
        const val EXTRA_INITIAL_TYPE = "extra_initial_type"
        const val EXTRA_OPEN_CREATE = "extra_open_create"
        const val EXTRA_EDIT_CATEGORY = "extra_edit_category"
        const val RESULT_CATEGORY_NAME = "result_category_name"
        private const val KEY_AUTO_DETECT_ONLINE = "category_auto_detect_online_icons"
    }
}
