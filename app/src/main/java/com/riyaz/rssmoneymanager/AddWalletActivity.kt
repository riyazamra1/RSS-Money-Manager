package com.riyaz.rssmoneymanager

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.riyaz.rssmoneymanager.databinding.ActivityAddWalletBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/**
 * Full-screen Add / Edit Wallet Activity with:
 * - Live colorful wallet preview card
 * - Wallet Name, Account Type chips, and exact Opening Balance
 * - Full Icon Picker (wallet icons + expandable all-icons catalog)
 * - Vibrant Color Palette Picker
 * - Global Slide Menu access from the top bar
 */
class AddWalletActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddWalletBinding
    private val prefs by lazy { getSharedPreferences("money_manager", MODE_PRIVATE) }

    private val accountTypes = listOf("Cash", "Bank", "Card", "Savings", "Credit", "Investment", "Other")

    private var editingOriginalName: String? = null
    private var selectedType: String = "Bank"
    private var selectedIcon: String = "🏦"
    private var selectedBankLogoId: String = ""
    private var selectedColor: Int = Color.parseColor("#03A9F4")
    private var selectedCurrencyCode: String = ""
    private var isExcludedWallet: Boolean = false
    private var isPayLaterWallet: Boolean = false
    private var initialPayLaterWallet: Boolean = false
    private var userManuallyPickedIcon: Boolean = false
    private var userManuallyPickedColor: Boolean = false
    private var visibleWalletIconCount: Int = 48
    private var visibleBankCount: Int = 12
    private var walletIconQuery: String = ""
    private var walletOnlineResults: List<OnlineIconSearchHelper.OnlineIconResult> = emptyList()
    private var walletOnlineSearchJob: Job? = null
    private var isSavingWallet: Boolean = false
    private val activeOverlays = mutableListOf<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityAddWalletBinding.inflate(layoutInflater)
        setContentView(binding.root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeOverlays.isNotEmpty()) {
                    val top = activeOverlays.removeAt(activeOverlays.lastIndex)
                    (top.parent as? android.view.ViewGroup)?.removeView(top)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        CategoryIconHelper.init(this)

        val defaultCurrency = CurrencyManager.getSelectedCurrency(this)
        selectedCurrencyCode = defaultCurrency.code

        editingOriginalName = intent.getStringExtra(EXTRA_WALLET_NAME)?.takeIf { it.isNotBlank() }
        val isPrimaryCash = editingOriginalName?.let { isPrimaryCashWallet(it) } == true
        if (editingOriginalName != null) {
            binding.walletPageTitle.text = "Edit Wallet"
            binding.walletBottomSaveButton.text = "Update Wallet"
            loadExistingWallet(editingOriginalName!!)
            binding.walletDeleteButton.visibility =
                if (isPrimaryCash) View.GONE else View.VISIBLE
        } else {
            val defaultBadge = CategoryIconHelper.badgeForWallet("Bank")
            selectedIcon = defaultBadge.emoji
            selectedColor = defaultBadge.accentColor
        }
        if (isPrimaryCash) {
            isPayLaterWallet = false
            binding.walletPayLaterCard.visibility = View.GONE
        }

        val activeCur = CurrencyManager.findByCode(selectedCurrencyCode) ?: defaultCurrency
        binding.walletCurrencyPrefix.text = activeCur.symbol
        binding.walletCurrencyValue.text = "${activeCur.code} - ${activeCur.symbol}"
        binding.walletExcludeSwitch.isChecked = isExcludedWallet
        binding.walletPayLaterSwitch.isChecked = isPayLaterWallet
        applyPayLaterInputState()

        ThemeManager.applyAccentPill(binding.walletTopSaveButton)
        ThemeManager.applyAccentPill(binding.walletBottomSaveButton)

        setupControls()
        renderTypeChips()
        renderColorPalette()
        renderIconGrid()
        updateLivePreview()
    }

    private fun loadExistingWallet(targetName: String) {
        val raw = prefs.getString("wallets", prefs.getString("wallets_json", null)) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optString("name").equals(targetName, ignoreCase = true)) {
                    binding.walletNameInput.setText(obj.optString("name"))
                    selectedType = obj.optString("type", "Bank").ifBlank { "Bank" }
                    isExcludedWallet = obj.optBoolean("excluded", false)
                    isPayLaterWallet = obj.optBoolean("payLaterEnabled", false)
                    initialPayLaterWallet = isPayLaterWallet
                    val cur = obj.optString("currencyCode", "")
                    if (cur.isNotBlank()) selectedCurrencyCode = cur
                    val openingMinor = if (isPayLaterWallet) 0L else obj.optLong("openingMinor", 0L)
                    if (openingMinor != 0L) {
                        binding.walletOpeningInput.setText(BigDecimal.valueOf(openingMinor, 2).toPlainString())
                    }
                    val savedIcon = obj.optString("icon", "")
                    val savedColor = obj.optInt("color", 0)
                    val savedBankLogoId = obj.optString("bankLogoId", "")
                    selectedBankLogoId = if (WalletPolicy.supportsBankLogo(selectedType)) savedBankLogoId else ""
                    val iconForBadge = if (savedBankLogoId.isNotBlank() && selectedBankLogoId.isBlank()) "" else savedIcon
                    val resolved = CategoryIconHelper.badgeForWallet(
                        obj.optString("name").ifBlank { selectedType },
                        iconForBadge,
                        savedColor
                    )
                    selectedIcon = resolved.emoji
                    selectedColor = resolved.accentColor
                    userManuallyPickedIcon = iconForBadge.isNotBlank()
                    userManuallyPickedColor = savedColor != 0
                    break
                }
            }
        }
    }

    private fun setupControls() {
        binding.walletSlideMenuButton.setOnClickListener {
            GlobalSlideMenuHelper.showSlideMenu(this, activeScreenKey = "add_wallet")
        }
        binding.walletBackButton.setOnClickListener { finish() }
        binding.walletTopSaveButton.setOnClickListener { saveWallet() }
        binding.walletBottomSaveButton.setOnClickListener { saveWallet() }
        binding.walletDeleteButton.setOnClickListener { confirmDeleteWallet() }

        binding.walletMoreIconsToggle.setOnClickListener {
            val totalIcons = (CategoryIconHelper.WALLET_ICONS + CategoryIconHelper.AVAILABLE_EMOJIS).distinct().size
            visibleWalletIconCount = if (visibleWalletIconCount >= totalIcons) 48 else (visibleWalletIconCount + 48).coerceAtMost(totalIcons)
            rerenderIconGridKeepingScroll()
        }

        binding.walletCurrencySelectorRow.setOnClickListener {
            val all = CurrencyManager.SUPPORTED_CURRENCIES
            val labels = all.map { "${it.code} (${it.symbol}) — ${it.name}" }
            val curIdx = all.indexOfFirst { it.code.equals(selectedCurrencyCode, true) }.coerceAtLeast(0)
            IconColorPickerHelper.openSingleChoiceOverlay(
                context = this,
                root = findViewById(android.R.id.content),
                activeOverlays = activeOverlays,
                title = "Wallet Currency",
                items = labels,
                selectedIndex = curIdx,
                onSelected = { which ->
                    val picked = all[which]
                    selectedCurrencyCode = picked.code
                    binding.walletCurrencyPrefix.text = picked.symbol
                    binding.walletCurrencyValue.text = "${picked.code} - ${picked.symbol}"
                    updateLivePreview()
                }
            )
        }

        binding.walletExcludeSwitch.setOnCheckedChangeListener { _, checked ->
            isExcludedWallet = checked
            updateLivePreview()
        }

        binding.walletPayLaterSwitch.setOnCheckedChangeListener { _, checked ->
            isPayLaterWallet = checked
            applyPayLaterInputState()
            updateLivePreview()
        }

        binding.walletNameInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val text = s?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() && (!userManuallyPickedIcon || !userManuallyPickedColor)) {
                    val suggested = CategoryIconHelper.badgeForWallet(text)
                    if (!userManuallyPickedIcon) selectedIcon = suggested.emoji
                    if (!userManuallyPickedColor) selectedColor = suggested.accentColor
                    renderColorPalette()
                    renderIconGrid()
                }
                updateLivePreview()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.walletOpeningInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateLivePreview()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun renderTypeChips() {
        binding.walletTypeChipsContainer.removeAllViews()
        val mutedText = ContextCompat.getColor(this, R.color.rss_muted)
        val navyText = ContextCompat.getColor(this, R.color.rss_navy)

        val primaryCashLocked = editingOriginalName?.let { isPrimaryCashWallet(it) } == true
        accountTypes.forEach { type ->
            val selected = type.equals(selectedType, ignoreCase = true)
            val chip = TextView(this).apply {
                text = type
                textSize = 13f
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                isClickable = !(primaryCashLocked && !type.equals("Cash", ignoreCase = true))
                isFocusable = isClickable
                alpha = if (isClickable) 1f else 0.45f
                setPadding(dp(16), dp(9), dp(16), dp(9))
                layoutParams = LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(8) }
                if (selected) {
                    setBackgroundResource(R.drawable.yellow_pill)
                    setTextColor(navyText)
                    ThemeManager.applyAccentPill(this)
                } else {
                    setBackgroundResource(R.drawable.soft_pill)
                    setTextColor(mutedText)
                }
                setOnClickListener {
                    if (primaryCashLocked && !type.equals("Cash", ignoreCase = true)) return@setOnClickListener
                    selectedType = type
                    if (!WalletPolicy.supportsBankLogo(type) && selectedBankLogoId.isNotBlank()) {
                        selectedBankLogoId = ""
                        userManuallyPickedIcon = false
                    }
                    if (!userManuallyPickedIcon || !userManuallyPickedColor) {
                        val badge = CategoryIconHelper.badgeForWallet(type)
                        if (!userManuallyPickedIcon) selectedIcon = badge.emoji
                        if (!userManuallyPickedColor) selectedColor = badge.accentColor
                        renderColorPalette()
                        renderIconGrid()
                    }
                    renderTypeChips()
                    updateLivePreview()
                }
            }
            binding.walletTypeChipsContainer.addView(chip)
        }
    }

    private fun renderColorPalette() {
        binding.walletColorPaletteContainer.removeAllViews()
        val strokeColor = ContextCompat.getColor(this, R.color.rss_text)
        CategoryIconHelper.COLOR_PALETTE.chunked(8).forEach { rowColors ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            }
            rowColors.forEach { colorInt ->
                val isSelected = colorInt == selectedColor
                val swatchHolder = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val swatch = TextView(this).apply {
                    text = if (isSelected) "✓" else ""
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Select wallet color"
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(colorInt)
                        if (isSelected) {
                            setStroke(dp(3), strokeColor)
                        }
                    }
                    setOnClickListener {
                        selectedColor = colorInt
                        userManuallyPickedColor = true
                        renderColorPalette()
                        renderIconGrid()
                        updateLivePreview()
                    }
                }
                swatchHolder.addView(swatch)
                row.addView(swatchHolder)
            }
            repeat(8 - rowColors.size) {
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            }
            binding.walletColorPaletteContainer.addView(row)
        }
        binding.walletColorPaletteContainer.addView(TextView(this).apply {
            text = "＋ Custom colour wheel"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_blue))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), ContextCompat.getColor(this@AddWalletActivity, R.color.rss_card_border))
                setColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_surface))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                ColorWheelPicker.show(this@AddWalletActivity, selectedColor) { color ->
                    selectedColor = color
                    userManuallyPickedColor = true
                    renderColorPalette()
                    renderIconGrid()
                    updateLivePreview()
                }
            }
        })
    }

    private fun rerenderIconGridKeepingScroll() {
        // Rebuild the icon catalog in-place. Do not restart or finish AddWalletActivity:
        // both the bank-logo "More Bank Icons" row and the wallet "More Icons" control
        // must keep the user on this form with the current selection intact.
        if (isFinishing || isDestroyed) return
        val scroll = binding.walletFormScroll
        val scrollY = scroll.scrollY
        runCatching {
            renderIconGrid()
        }
        scroll.post {
            if (!isFinishing && !isDestroyed) scroll.scrollTo(0, scrollY)
        }
    }

    private fun renderIconGrid() {
        if (isFinishing || isDestroyed) return
        binding.walletIconGridContainer.removeAllViews()
        val strokeColor = ContextCompat.getColor(this, R.color.rss_text)
        val softSurface = ContextCompat.getColor(this, R.color.rss_surface_soft)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)

        if (WalletPolicy.supportsBankLogo(selectedType)) {
            binding.walletIconGridContainer.addView(TextView(this).apply {
                text = "Sri Lankan Banks (${SriLankanBankCatalog.banks.size})"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_text))
                setPadding(0, dp(4), 0, dp(10))
            })

            val totalBanks = SriLankanBankCatalog.banks.size
            val availableBanks = SriLankanBankCatalog.banks.take(visibleBankCount.coerceIn(12, totalBanks))
            binding.walletIconGridContainer.addView(TextView(this).apply {
                text = if (availableBanks.size >= totalBanks) "Show Fewer Banks ▴" else "More Bank Icons (${totalBanks - availableBanks.size} more) ▾"
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ThemeManager.getColorTheme(this@AddWalletActivity).accent)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(ThemeManager.getColorTheme(this@AddWalletActivity).accentSoft(ThemeManager.isDarkActive(this@AddWalletActivity)))
                    setStroke(dp(1), ThemeManager.getColorTheme(this@AddWalletActivity).accent)
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    visibleBankCount = if (visibleBankCount >= totalBanks) 12 else (visibleBankCount + 12).coerceAtMost(totalBanks)
                    rerenderIconGridKeepingScroll()
                }
            })
            availableBanks.chunked(3).forEach { bankRow ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                }
                bankRow.forEachIndexed { colIdx, bank ->
                    val selected = selectedBankLogoId == bank.id
                    val selectBankAction = View.OnClickListener {
                        selectedBankLogoId = bank.id
                        selectedIcon = "🏦"
                        userManuallyPickedIcon = true
                        rerenderIconGridKeepingScroll()
                        updateLivePreview()
                    }
                    val cell = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Select ${bank.name}"
                        setPadding(dp(6), dp(8), dp(6), dp(8))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(14).toFloat()
                            setColor(if (selected) ThemeManager.getColorTheme(this@AddWalletActivity).accentSoft(ThemeManager.isDarkActive(this@AddWalletActivity)) else softSurface)
                            setStroke(dp(if (selected) 2 else 1), if (selected) strokeColor else borderColor)
                        }
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (colIdx > 0) marginStart = dp(6)
                        }
                        setOnClickListener(selectBankAction)
                    }
                    val logoFrame = FrameLayout(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(50), dp(50))
                        clipChildren = true
                        clipToPadding = true
                        clipToOutline = true
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.WHITE)
                            setStroke(dp(if (selected) 3 else 1), if (selected) strokeColor else borderColor)
                        }
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Select ${bank.name}"
                        setOnClickListener(selectBankAction)
                    }
                    if (bank.imageUrl != null) {
                        val logo = ImageView(this).apply {
                            scaleType = ImageView.ScaleType.CENTER_INSIDE
                            adjustViewBounds = true
                            setPadding(dp(7), dp(7), dp(7), dp(7))
                            layoutParams = FrameLayout.LayoutParams(-1, -1)
                        }
                        logoFrame.addView(logo)
                        runCatching {
                            BankLogoImageLoader.load(this@AddWalletActivity, logo, bank.id, bank.imageUrl)
                        }
                    } else {
                        logoFrame.addView(TextView(this).apply {
                            text = "Logo\nN/A"
                            textSize = 8f
                            gravity = Gravity.CENTER
                            setTextColor(Color.DKGRAY)
                            layoutParams = FrameLayout.LayoutParams(-1, -1)
                        })
                    }
                    cell.addView(logoFrame)
                    cell.addView(TextView(this).apply {
                        text = bank.name
                        textSize = 9f
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_text))
                        setPadding(0, dp(4), 0, 0)
                        layoutParams = LinearLayout.LayoutParams(-1, -2)
                    })
                    row.addView(cell)
                }
                repeat(3 - bankRow.size) {
                    row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) } })
                }
                binding.walletIconGridContainer.addView(row)
            }
        }

        binding.walletIconGridContainer.addView(TextView(this).apply {
            text = "Other Wallet Icons"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_text))
            setPadding(0, dp(10), 0, dp(10))
        })

        val allWalletIcons = (CategoryIconHelper.WALLET_ICONS + CategoryIconHelper.AVAILABLE_EMOJIS).distinct()
        binding.walletIconGridContainer.addView(EditText(this).apply {
            hint = "Search emojis online"
            textSize = 13f
            setSingleLine(true)
            setTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_text))
            setHintTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_muted))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(softSurface)
                setStroke(dp(1), ContextCompat.getColor(this@AddWalletActivity, R.color.rss_card_border))
            }
            setText(walletIconQuery)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    walletIconQuery = s?.toString().orEmpty()
                    walletOnlineSearchJob?.cancel()
                    if (walletIconQuery.trim().length < 2) {
                        walletOnlineResults = emptyList()
                        renderIconGrid()
                        return
                    }
                    walletOnlineSearchJob = lifecycleScope.launch {
                        delay(420L)
                        val query = walletIconQuery.trim()
                        val results = OnlineIconSearchHelper.searchIconsOnline(query, limit = 48)
                        if (query.equals(walletIconQuery.trim(), ignoreCase = true)) {
                            walletOnlineResults = results
                            renderIconGrid()
                        }
                    }
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val onlineIcons = walletOnlineResults.map { it.emoji }.distinct()
        val icons = if (walletIconQuery.trim().length >= 2 && onlineIcons.isNotEmpty()) onlineIcons else allWalletIcons.take(visibleWalletIconCount)
        if (walletIconQuery.trim().length >= 2) {
            binding.walletIconGridContainer.addView(TextView(this).apply {
                text = if (onlineIcons.isNotEmpty()) "🌐 Online emoji results (${onlineIcons.size})" else "Searching online…"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@AddWalletActivity, R.color.rss_muted))
                setPadding(0, 0, 0, dp(8))
            })
        }
        binding.walletMoreIconsToggle.text = when {
            visibleWalletIconCount >= allWalletIcons.size -> "Show Fewer ▴"
            visibleWalletIconCount > 48 -> "More Icons (" + (allWalletIcons.size - visibleWalletIconCount) + " left) ▾"
            else -> "More Icons ▾"
        }
        icons.chunked(6).forEach { rowIcons ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            }
            rowIcons.forEach { emoji ->
                val isSelected = selectedBankLogoId.isBlank() && emoji == selectedIcon
                val cell = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val iconView = TextView(this).apply {
                    text = emoji
                    textSize = 22f
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Select icon $emoji"
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (isSelected) {
                            setColor(selectedColor)
                            setStroke(dp(3), strokeColor)
                        } else {
                            setColor(softSurface)
                        }
                    }
                    setOnClickListener {
                        selectedIcon = emoji
                        selectedBankLogoId = ""
                        userManuallyPickedIcon = true
                        renderIconGrid()
                        updateLivePreview()
                    }
                }
                cell.addView(iconView)
                row.addView(cell)
            }
            repeat(6 - rowIcons.size) {
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            }
            binding.walletIconGridContainer.addView(row)
        }
    }

    private fun applyPayLaterInputState() {
        binding.walletOpeningInput.isEnabled = !isPayLaterWallet
        binding.walletOpeningInput.alpha = if (isPayLaterWallet) 0.45f else 1f
        if (isPayLaterWallet) {
            binding.walletOpeningInput.setText("")
            binding.walletOpeningInput.hint = "0.00 (Payable account)"
            binding.walletPayLaterSubtitle.text =
                "Active: Tracks unpaid supplier/credit obligations without holding spendable cash"
        } else {
            binding.walletOpeningInput.hint = "0.00"
            binding.walletPayLaterSubtitle.text =
                "Make this a Payable Wallet for credit bills & supplier obligations (not a spendable cash wallet)"
        }
    }

    private fun updateLivePreview() {
        val rawName = binding.walletNameInput.text?.toString()?.trim().orEmpty()
        binding.walletPreviewName.text = rawName.ifBlank { "New Wallet" }
        val payLaterNote = if (isPayLaterWallet) " • Pay Later" else ""
        val exclNote = if (isExcludedWallet) " • Excluded" else ""
        binding.walletPreviewType.text = "$selectedType Account$payLaterNote$exclNote"
        val selectedBank = if (WalletPolicy.supportsBankLogo(selectedType) && selectedBankLogoId.isNotBlank()) {
            SriLankanBankCatalog.banks.firstOrNull { it.id == selectedBankLogoId }
        } else null
        if (selectedBank != null && !selectedBank.imageUrl.isNullOrBlank()) {
            binding.walletPreviewIcon.visibility = View.GONE
            binding.walletPreviewBankLogo.visibility = View.VISIBLE
            binding.walletPreviewBankLogo.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(1), ContextCompat.getColor(this@AddWalletActivity, R.color.rss_card_border))
            }
            BankLogoImageLoader.load(
                this,
                binding.walletPreviewBankLogo,
                selectedBank.id,
                selectedBank.imageUrl
            )
        } else {
            binding.walletPreviewBankLogo.tag = null
            binding.walletPreviewBankLogo.setImageDrawable(null)
            binding.walletPreviewBankLogo.visibility = View.GONE
            binding.walletPreviewIcon.visibility = View.VISIBLE
            binding.walletPreviewIcon.text = selectedIcon
            binding.walletPreviewIcon.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(selectedColor)
            }
        }
        val openingMinor = parseSignedMinor(binding.walletOpeningInput.text?.toString().orEmpty())
        val activeCur = CurrencyManager.findByCode(selectedCurrencyCode)
        binding.walletPreviewBalance.text = if (activeCur != null) {
            CurrencyManager.formatMinorWithCurrency(this, openingMinor, activeCur)
        } else {
            CurrencyManager.formatMinor(this, openingMinor)
        }
    }

    private fun parseSignedMinor(raw: String): Long {
        val clean = raw.trim().replace(",", "")
        if (clean.isEmpty() || clean == "-" || clean == ".") return 0L
        return runCatching {
            BigDecimal(clean).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
        }.getOrDefault(0L)
    }

    private fun saveWallet() {
        if (isSavingWallet) return
        val newName = binding.walletNameInput.text?.toString()?.trim().orEmpty()
        if (newName.isEmpty()) {
            Snackbar.make(binding.root, "Please enter a wallet name", Snackbar.LENGTH_SHORT).show()
            return
        }
        val openingMinor = if (isPayLaterWallet) 0L else parseSignedMinor(binding.walletOpeningInput.text?.toString().orEmpty())

        val arr = loadWalletsArray()
        var existingIdx = -1
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val wName = obj.optString("name")
            if (editingOriginalName != null && wName.equals(editingOriginalName, ignoreCase = true)) {
                existingIdx = i
            } else if (wName.equals(newName, ignoreCase = true)) {
                Snackbar.make(binding.root, "A wallet with that name already exists", Snackbar.LENGTH_SHORT).show()
                return
            }
        }
        val originalName = editingOriginalName
        if (originalName != null && initialPayLaterWallet && !isPayLaterWallet) {
            val payableMgr = PayableManager.getInstance(applicationContext)
            if (payableMgr.hasPaymentsForPayableWallet(originalName)) {
                Snackbar.make(
                    binding.root,
                    "Cannot disable Pay Later while this wallet has recorded payable payments",
                    Snackbar.LENGTH_LONG
                ).show()
                return
            }
        }

        isSavingWallet = true
        binding.walletTopSaveButton.isEnabled = false
        binding.walletBottomSaveButton.isEnabled = false
        try {
        val entry = JSONObject().apply {
            put("name", newName)
            put("type", selectedType)
            put("openingMinor", openingMinor)
            put("icon", selectedIcon)
            if (WalletPolicy.supportsBankLogo(selectedType) && selectedBankLogoId.isNotBlank()) {
                put("bankLogoId", selectedBankLogoId)
            }
            put("color", selectedColor)
            put("excluded", isExcludedWallet)
            put("payLaterEnabled", isPayLaterWallet)
            if (selectedCurrencyCode.isNotBlank()) put("currencyCode", selectedCurrencyCode)
        }

        if (existingIdx >= 0) {
            val previousWallet = arr.optJSONObject(existingIdx)
            val history = previousWallet?.optJSONArray("initialAmountHistory") ?: JSONArray()
            val previousOpening = previousWallet?.optLong("openingMinor", openingMinor) ?: openingMinor
            if (previousOpening != openingMinor) {
                history.put(JSONObject().apply {
                    put("previousMinor", previousOpening)
                    put("newMinor", openingMinor)
                    put("timestampMillis", System.currentTimeMillis())
                })
            }
            entry.put("initialAmountHistory", history)
            arr.put(existingIdx, entry)
            val oldName = editingOriginalName!!
            if (!oldName.equals(newName, ignoreCase = false)) {
                renameWalletReferences(oldName, newName)
            }
        } else {
            entry.put("initialAmountHistory", JSONArray())
            arr.put(entry)
        }

        prefs.edit().putString("wallets", arr.toString()).putString("wallets_json", arr.toString()).apply()
        PayableManager.getInstance(applicationContext).reloadFromPrefs()
        WidgetDataHelper.refreshAllWidgetsAsync(this)
        RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)

        setResult(RESULT_OK, Intent().putExtra(RESULT_WALLET_NAME, newName))
        finish()
        } catch (_: Exception) {
            isSavingWallet = false
            binding.walletTopSaveButton.isEnabled = true
            binding.walletBottomSaveButton.isEnabled = true
            Snackbar.make(binding.root, "Couldn't save wallet. Please try again.", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun isPrimaryCashWallet(targetName: String): Boolean {
        val arr = loadWalletsArray()
        val walletPairs = (0 until arr.length()).mapNotNull { index ->
            arr.optJSONObject(index)?.let { it.optString("name").trim() to it.optString("type", "") }
        }
        return WalletPolicy.isPrimaryCashWallet(walletPairs, targetName)
    }

    private fun confirmDeleteWallet() {
        val targetName = editingOriginalName ?: return
        if (isPrimaryCashWallet(targetName)) {
            Snackbar.make(binding.root, "The default Cash wallet cannot be deleted.", Snackbar.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            val inUse = withContext(Dispatchers.IO) {
                val roomTransactions = runCatching {
                    AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                }.getOrDefault(emptyList())
                val preferenceTransactions = runCatching {
                    val array = JSONArray(prefs.getString("transactions", null) ?: "[]")
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let { obj ->
                            Triple(obj.optString("type"), obj.optString("wallet"), obj.optString("walletSplitsJson"))
                        }
                    }
                }.getOrDefault(emptyList())
                val hasPayablePayments = PayableManager.getInstance(applicationContext).hasPaymentsForWallet(targetName)
                hasPayablePayments || roomTransactions.any { tx ->
                    WalletSplitHelper.matchesWallet(tx.type, targetName, tx.wallet, tx.walletSplitsJson)
                } || preferenceTransactions.any { tx ->
                    WalletSplitHelper.matchesWallet(tx.first, targetName, tx.second, tx.third)
                }
            }
            if (inUse) {
                IconColorPickerHelper.showActionInfo(
                    context = this@AddWalletActivity,
                    icon = "🔒",
                    title = "Wallet is in use",
                    message = "\"$targetName\" has transaction history, a split allocation, or a transfer reference. Move or remove those transactions before deleting this wallet."
                )
                return@launch
            }
            IconColorPickerHelper.showActionConfirm(
                context = this@AddWalletActivity,
                icon = "🗑️",
                title = "Delete Wallet",
                message = "Delete \"$targetName\"? This wallet has no linked transactions.",
                confirmLabel = "Delete",
                danger = true
            ) {
                val arr = loadWalletsArray()
                val kept = JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    if (!obj.optString("name").equals(targetName, ignoreCase = true)) kept.put(obj)
                }
                if (kept.length() == 0) {
                    kept.put(JSONObject().apply {
                        put("name", "Cash"); put("type", "Cash"); put("openingMinor", 0L)
                        put("icon", "💵"); put("color", Color.parseColor("#FF5722"))
                    })
                }
                prefs.edit().putString("wallets", kept.toString()).putString("wallets_json", kept.toString()).apply()
                WidgetDataHelper.refreshAllWidgetsAsync(this@AddWalletActivity)
                RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
                setResult(RESULT_OK)
                finish()
            }
        }
    }

    private fun renameWalletReferences(oldName: String, newName: String) {
        PayableManager.getInstance(applicationContext).renameWallet(oldName, newName)
        // Update SharedPreferences mirror transactions
        val rawTx = prefs.getString("transactions", null)
        if (!rawTx.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(rawTx)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val w = obj.optString("wallet")
                    val type = obj.optString("type")
                    val rawSplits = obj.optString("walletSplitsJson", "")
                    if (type == "Transfer") {
                        obj.put("wallet", w.replace("$oldName → ", "$newName → ").replace(" → $oldName", " → $newName"))
                    } else {
                        val updatedSplits = WalletSplitHelper.renameWalletInSplitsJson(rawSplits, oldName, newName)
                        if (updatedSplits != rawSplits) {
                            obj.put("walletSplitsJson", updatedSplits)
                            obj.put("wallet", WalletSplitHelper.displayWalletLabel(WalletSplitHelper.parseExplicitSplits(updatedSplits), w))
                        } else if (w.equals(oldName, ignoreCase = true)) {
                            obj.put("wallet", newName)
                        }
                    }
                }
                prefs.edit().putString("transactions", arr.toString()).apply()
            }
        }
        // Update Room database transactions
        lifecycleScope.launch(Dispatchers.IO) {
            val dao = AppDatabase.getInstance(applicationContext).transactionDao()
            val all = dao.getAllTransactionsSnapshot()
            all.forEach { tx ->
                var updatedWallet = tx.wallet
                var updatedSplits = tx.walletSplitsJson
                if (tx.type == "Transfer") {
                    updatedWallet = tx.wallet.replace("$oldName → ", "$newName → ").replace(" → $oldName", " → $newName")
                } else {
                    val renamedSplits = WalletSplitHelper.renameWalletInSplitsJson(tx.walletSplitsJson, oldName, newName)
                    if (renamedSplits != tx.walletSplitsJson) {
                        updatedSplits = renamedSplits
                        updatedWallet = WalletSplitHelper.displayWalletLabel(WalletSplitHelper.parseExplicitSplits(renamedSplits), tx.wallet)
                    } else if (tx.wallet.equals(oldName, ignoreCase = true)) {
                        updatedWallet = newName
                    }
                }
                if (updatedWallet != tx.wallet || updatedSplits != tx.walletSplitsJson) {
                    dao.updateTransaction(tx.copy(wallet = updatedWallet, walletSplitsJson = updatedSplits))
                }
            }
        }
    }

    private fun loadWalletsArray(): JSONArray {
        val raw = prefs.getString("wallets", prefs.getString("wallets_json", null))
        if (!raw.isNullOrBlank()) {
            runCatching { return JSONArray(raw) }
        }
        return JSONArray().apply {
            put(JSONObject().apply { put("name", "Cash"); put("type", "Cash"); put("openingMinor", 0L) })
            put(JSONObject().apply { put("name", "Bank card"); put("type", "Bank"); put("openingMinor", 0L) })
            put(JSONObject().apply { put("name", "Savings"); put("type", "Savings"); put("openingMinor", 0L) })
            put(JSONObject().apply { put("name", "Credit card"); put("type", "Card"); put("openingMinor", 0L) })
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_WALLET_NAME = "extra_wallet_name"
        const val RESULT_WALLET_NAME = "result_wallet_name"
    }
}
