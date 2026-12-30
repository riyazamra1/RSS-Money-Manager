package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Interactive Multi-Account Switcher & RSS Core Multi-Device Cloud Sync bottom sheet.
 * Allows the same signed-in user to create, switch, rename/customize, and delete multiple
 * independent financial accounts (e.g., Personal, Business, Family) and sync all accounts
 * across devices via RSS Core (`https://rsscore.cv`).
 */
object AccountBooksUiHelper {

    fun showAccountManagerSheet(
        activity: Activity,
        onAccountOrDataChanged: () -> Unit = {}
    ): Dialog {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val surfaceColor = ContextCompat.getColor(activity, R.color.rss_surface)
        val softSurfaceColor = ContextCompat.getColor(activity, R.color.rss_surface_soft)
        val textColor = ContextCompat.getColor(activity, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(activity, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(activity, R.color.rss_card_border)
        val incomeColor = ContextCompat.getColor(activity, R.color.rss_income)
        val expenseColor = ContextCompat.getColor(activity, R.color.rss_expense)
        val accentColor = ThemeManager.getColorTheme(activity).accentDark

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(24).toFloat(), dp(24).toFloat(),
                    dp(24).toFloat(), dp(24).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setColor(surfaceColor)
            }
        }

        // Top drag handle
        root.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(2).toFloat()
                setColor(borderColor)
            }
        })

        // Header row: title + signed-in user email + close button
        val authStore = AuthAccountStore(activity)
        val userName = authStore.currentDisplayName().ifBlank { "RSS Money Manager" }
        val userEmail = BackupRestoreManager.resolveCurrentUserEmail(activity)

        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleCol.addView(TextView(activity).apply {
            text = "Accounts & RSS Core Sync"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
        })
        titleCol.addView(TextView(activity).apply {
            text = if (userEmail.isNotBlank()) "$userName • $userEmail" else userName
            textSize = 12.5f
            setTextColor(mutedColor)
            setPadding(0, dp(2), 0, 0)
        })
        headerRow.addView(titleCol)
        headerRow.addView(TextView(activity).apply {
            text = "✕"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(textColor)
            contentDescription = "Close accounts sheet"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(softSurfaceColor)
            }
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(headerRow)

        // RSS Core Cloud Sync status card
        val syncCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(softSurfaceColor)
                setStroke(dp(1), borderColor)
            }
        }
        val syncTopRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val syncInfoCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) }
        }
        syncInfoCol.addView(TextView(activity).apply {
            text = "☁️ RSS Core Multi-Device Sync"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
        })
        val syncStatusText = TextView(activity).apply {
            text = RssCoreSyncManager.getLastSyncSummary(activity)
            textSize = 12f
            setTextColor(mutedColor)
            setPadding(0, dp(2), 0, 0)
        }
        syncInfoCol.addView(syncStatusText)
        syncTopRow.addView(syncInfoCol)

        val syncProgress = ProgressBar(activity).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) }
        }
        syncTopRow.addView(syncProgress)

        val syncNowBtn = TextView(activity).apply {
            text = "Sync Now"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Sync all accounts with RSS Core now"
            minimumHeight = dp(40)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            ThemeManager.applyAccentPill(this)
        }
        syncTopRow.addView(syncNowBtn)
        syncCard.addView(syncTopRow)

        val autoSyncRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        autoSyncRow.addView(TextView(activity).apply {
            text = "Auto-Sync Data Automatically"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val autoSyncToggle = androidx.appcompat.widget.SwitchCompat(activity).apply {
            isChecked = RssCoreSyncManager.isAutoSyncEnabled(activity)
            contentDescription = "Toggle automatic RSS Core data sync"
            setOnCheckedChangeListener { _, isChecked ->
                RssCoreSyncManager.setAutoSyncEnabled(activity, isChecked)
                syncStatusText.text = RssCoreSyncManager.getLastSyncSummary(activity)
                syncStatusText.setTextColor(if (isChecked) incomeColor else mutedColor)
            }
        }
        autoSyncRow.addView(autoSyncToggle)
        syncCard.addView(autoSyncRow)
        root.addView(syncCard)

        // Accounts list header
        val sectionTitle = TextView(activity).apply {
            text = "YOUR ACCOUNTS"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(mutedColor)
            setPadding(dp(2), 0, 0, dp(8))
        }
        root.addView(sectionTitle)

        val scrollView = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply {
                bottomMargin = dp(12)
            }
            isVerticalScrollBarEnabled = false
        }
        val accountsContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView.addView(accountsContainer)
        root.addView(scrollView)

        lateinit var renderAccountsList: () -> Unit

        renderAccountsList = {
            accountsContainer.removeAllViews()
            val accounts = AccountBookManager.getAllAccounts(activity)
            val activeId = AccountBookManager.getActiveAccountId(activity)
            sectionTitle.text = "YOUR ACCOUNTS (${accounts.size})"

            accounts.forEach { book ->
                val isActive = book.id == activeId
                val bookColor = runCatching { Color.parseColor(book.colorHex) }.getOrDefault(accentColor)
                val currencyInfo = CurrencyManager.findByCode(book.currencyCode)
                    ?: CurrencyManager.getSelectedCurrency(activity)
                val formattedBal = CurrencyManager.formatMinorWithCurrency(activity, book.balanceMinor, currencyInfo)

                val card = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    minimumHeight = dp(66)
                    setPadding(dp(12), dp(10), dp(10), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(16).toFloat()
                        setColor(if (isActive) CategoryIconHelper.softTintFromAccent(bookColor) else softSurfaceColor)
                        setStroke(
                            if (isActive) dp(2) else dp(1),
                            if (isActive) bookColor else borderColor
                        )
                    }
                    setOnClickListener {
                        if (!isActive) {
                            AccountBookManager.switchAccount(activity, book.id)
                                .onSuccess {
                                    onAccountOrDataChanged()
                                    Toast.makeText(activity, "Switched to ${book.name}", Toast.LENGTH_SHORT).show()
                                    dialog.dismiss()
                                }
                                .onFailure { err ->
                                    Toast.makeText(activity, err.localizedMessage ?: "Failed to switch account", Toast.LENGTH_SHORT).show()
                                }
                        } else {
                            dialog.dismiss()
                        }
                    }
                }

                // Icon badge
                card.addView(TextView(activity).apply {
                    text = book.icon
                    textSize = 20f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(bookColor)
                    }
                })

                // Info column
                val infoCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                val nameRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                nameRow.addView(TextView(activity).apply {
                    text = book.name
                    textSize = 15.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                })
                if (isActive) {
                    nameRow.addView(TextView(activity).apply {
                        text = "ACTIVE"
                        textSize = 10f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        setPadding(dp(7), dp(2), dp(7), dp(2))
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(8).toFloat()
                            setColor(incomeColor)
                        }
                    })
                }
                infoCol.addView(nameRow)
                infoCol.addView(TextView(activity).apply {
                    val txLabel = "${book.transactionCount} tx"
                    text = "${book.currencyCode} • $txLabel • $formattedBal"
                    textSize = 12.5f
                    setTextColor(mutedColor)
                    setPadding(0, dp(2), 0, 0)
                })
                card.addView(infoCol)

                // Edit button
                card.addView(TextView(activity).apply {
                    text = "✏️"
                    textSize = 15f
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Edit account ${book.name}"
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(4) }
                    setOnClickListener {
                        dialog.dismiss()
                        showCreateOrEditAccountDialog(
                            activity = activity,
                            existingBook = book
                        ) {
                            onAccountOrDataChanged()
                        }
                    }
                })

                // Delete button (only when more than 1 account exists)
                if (accounts.size > 1) {
                    card.addView(TextView(activity).apply {
                        text = "🗑️"
                        textSize = 15f
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Delete account ${book.name}"
                        layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                        setOnClickListener {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle("Delete Account \"${book.name}\"?")
                                .setMessage("All transactions, wallets, and budgets inside \"${book.name}\" will be removed. Your other accounts will not be affected.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ ->
                                    AccountBookManager.deleteAccount(activity, book.id)
                                        .onSuccess {
                                            renderAccountsList()
                                            onAccountOrDataChanged()
                                            Toast.makeText(activity, "Deleted account ${book.name}", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(activity, err.localizedMessage ?: "Cannot delete account", Toast.LENGTH_SHORT).show()
                                        }
                                }
                                .show()
                        }
                    })
                }

                accountsContainer.addView(card)
            }
        }

        // Wire Sync Now button
        syncNowBtn.setOnClickListener {
            syncNowBtn.isEnabled = false
            syncNowBtn.alpha = 0.6f
            syncProgress.visibility = View.VISIBLE
            syncStatusText.text = "Syncing all accounts with RSS Core..."
            syncStatusText.setTextColor(mutedColor)

            val scope: CoroutineScope = (activity as? AppCompatActivity)?.lifecycleScope
                ?: CoroutineScope(Dispatchers.Main)
            scope.launch {
                val res = RssCoreSyncManager.syncWithRssCore(activity, preferRemoteOnEmpty = true)
                if (!dialog.isShowing) return@launch
                syncNowBtn.isEnabled = true
                syncNowBtn.alpha = 1f
                syncProgress.visibility = View.GONE
                syncStatusText.text = res.message
                syncStatusText.setTextColor(if (res.ok) incomeColor else expenseColor)
                renderAccountsList()
                if (res.dataChangedLocally || res.ok) {
                    onAccountOrDataChanged()
                }
            }
        }

        // Bottom primary button: + Create New Account
        val createBtn = TextView(activity).apply {
            text = "+ Create New Account"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Create a new financial account"
            layoutParams = LinearLayout.LayoutParams(-1, dp(50))
            ThemeManager.applyAccentPill(this)
            setOnClickListener {
                dialog.dismiss()
                showCreateOrEditAccountDialog(activity = activity, existingBook = null) {
                    onAccountOrDataChanged()
                }
            }
        }
        root.addView(createBtn)

        renderAccountsList()

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
        return dialog
    }

    fun showCreateOrEditAccountDialog(
        activity: Activity,
        existingBook: UserAccountBook? = null,
        onSaved: (UserAccountBook) -> Unit = {}
    ) {
        val rootGroup = activity.window.decorView as? ViewGroup ?: return
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val textColor = ContextCompat.getColor(activity, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(activity, R.color.rss_muted)
        val softSurface = ContextCompat.getColor(activity, R.color.rss_surface_soft)

        var selectedIcon = existingBook?.icon ?: "💼"
        var selectedColorHex = existingBook?.colorHex ?: "#8B5CF6"
        var selectedCurrencyCode = existingBook?.currencyCode ?: CurrencyManager.getSelectedCurrency(activity).code

        val nameInput = IconColorPickerHelper.styledEditText(
            context = activity,
            hintText = "Account name (e.g., Business, Family, Personal)",
            initialValue = existingBook?.name.orEmpty(),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
        container.addView(nameInput)

        // Quick preset chips for creating new account
        val iconRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val colorRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

        lateinit var renderIcons: () -> Unit
        lateinit var renderColors: () -> Unit

        if (existingBook == null) {
            container.addView(TextView(activity).apply {
                text = "Quick presets"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(mutedColor)
                setPadding(0, 0, 0, dp(6))
            })
            val presetScroll = HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
            }
            val presetRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            AccountBookManager.ACCOUNT_PRESETS.forEach { (presetName, presetIcon, presetColor) ->
                presetRow.addView(TextView(activity).apply {
                    text = "$presetIcon $presetName"
                    textSize = 12.5f
                    setTextColor(textColor)
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(14).toFloat()
                        setColor(softSurface)
                    }
                    setOnClickListener {
                        nameInput.setText(presetName)
                        nameInput.setSelection(presetName.length)
                        selectedIcon = presetIcon
                        selectedColorHex = presetColor
                        renderIcons()
                        renderColors()
                    }
                })
            }
            presetScroll.addView(presetRow)
            container.addView(presetScroll)
        }

        // Icon selector
        container.addView(TextView(activity).apply {
            text = "Icon"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(mutedColor)
            setPadding(0, 0, 0, dp(6))
        })
        val iconScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        iconScroll.addView(iconRow)
        container.addView(iconScroll)

        // Color selector
        container.addView(TextView(activity).apply {
            text = "Color"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(mutedColor)
            setPadding(0, 0, 0, dp(6))
        })
        val colorScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        colorScroll.addView(colorRow)
        container.addView(colorScroll)

        renderIcons = {
            iconRow.removeAllViews()
            val accent = runCatching { Color.parseColor(selectedColorHex) }.getOrDefault(Color.parseColor("#0D8BFF"))
            AccountBookManager.ACCOUNT_ICONS.forEach { emoji ->
                val isPicked = emoji == selectedIcon
                iconRow.addView(TextView(activity).apply {
                    text = emoji
                    textSize = 20f
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Select icon $emoji"
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (isPicked) accent else softSurface)
                        if (isPicked) setStroke(dp(2), textColor)
                    }
                    setOnClickListener {
                        selectedIcon = emoji
                        renderIcons()
                    }
                })
            }
        }

        renderColors = {
            colorRow.removeAllViews()
            AccountBookManager.ACCOUNT_COLORS.forEach { hex ->
                val colorInt = runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor("#0D8BFF"))
                val isPicked = hex.equals(selectedColorHex, ignoreCase = true)
                colorRow.addView(TextView(activity).apply {
                    text = if (isPicked) "✓" else ""
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Select color $hex"
                    layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(colorInt)
                        if (isPicked) setStroke(dp(3), textColor)
                    }
                    setOnClickListener {
                        selectedColorHex = hex
                        renderColors()
                        renderIcons()
                    }
                })
            }
        }

        renderIcons()
        renderColors()

        // Currency & opening cash balance (only when creating a new account)
        var openingInput: EditText? = null
        if (existingBook == null) {
            val currencyRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                minimumHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(softSurface)
                }
            }
            currencyRow.addView(TextView(activity).apply {
                text = "Currency"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            val currencyValue = TextView(activity).apply {
                val info = CurrencyManager.findByCode(selectedCurrencyCode) ?: CurrencyManager.getSelectedCurrency(activity)
                text = "${info.code} (${info.symbol}) ▾"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ThemeManager.getColorTheme(activity).accentDark)
            }
            currencyRow.addView(currencyValue)
            currencyRow.setOnClickListener {
                val currencies = CurrencyManager.SUPPORTED_CURRENCIES
                val labels = currencies.map { "${it.code} (${it.symbol}) — ${it.name}" }
                val idx = currencies.indexOfFirst { it.code.equals(selectedCurrencyCode, true) }.coerceAtLeast(0)
                IconColorPickerHelper.openSingleChoiceOverlay(
                    context = activity,
                    root = rootGroup,
                    title = "Account Currency",
                    items = labels,
                    selectedIndex = idx,
                    onSelected = { which ->
                        val chosen = currencies[which]
                        selectedCurrencyCode = chosen.code
                        currencyValue.text = "${chosen.code} (${chosen.symbol}) ▾"
                    }
                )
            }
            container.addView(currencyRow)

            openingInput = IconColorPickerHelper.styledEditText(
                context = activity,
                hintText = "Starting Cash Balance (optional, e.g. 0.00)",
                initialValue = "",
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
            container.addView(openingInput)
        }

        val dialogTitle = if (existingBook == null) "Create New Account" else "Edit Account"
        val positiveLabel = if (existingBook == null) "Create & Switch" else "Save Changes"

        lateinit var overlayHandle: IconColorPickerHelper.FullScreenOverlayHandle
        overlayHandle = IconColorPickerHelper.openFullScreenOverlay(
            context = activity,
            root = rootGroup,
            title = dialogTitle,
            screenTag = "account_editor_fullscreen",
            bottomButtonLabel = positiveLabel,
            onBottomButton = {
                val enteredName = nameInput.text?.toString()?.trim().orEmpty()
                if (enteredName.isBlank()) {
                    Toast.makeText(activity, "Please enter an account name", Toast.LENGTH_SHORT).show()
                    return@openFullScreenOverlay
                }
                val result = if (existingBook == null) {
                    val openingMinor = CurrencyManager.parseMinor(openingInput?.text?.toString().orEmpty())
                    AccountBookManager.createAccount(
                        context = activity,
                        name = enteredName,
                        icon = selectedIcon,
                        colorHex = selectedColorHex,
                        currencyCode = selectedCurrencyCode,
                        openingCashMinor = openingMinor,
                        switchImmediately = true
                    )
                } else {
                    AccountBookManager.updateAccount(
                        context = activity,
                        accountId = existingBook.id,
                        newName = enteredName,
                        newIcon = selectedIcon,
                        newColorHex = selectedColorHex
                    )
                }
                result
                    .onSuccess { saved ->
                        Toast.makeText(
                            activity,
                            if (existingBook == null) "Created & switched to ${saved.name}" else "Updated ${saved.name}",
                            Toast.LENGTH_SHORT
                        ).show()
                        overlayHandle.dismiss()
                        onSaved(saved)
                    }
                    .onFailure { err ->
                        Toast.makeText(activity, err.localizedMessage ?: "Failed to save account", Toast.LENGTH_SHORT).show()
                    }
            },
            elevationDp = 42f
        )
        overlayHandle.content.addView(container)
    }
}
