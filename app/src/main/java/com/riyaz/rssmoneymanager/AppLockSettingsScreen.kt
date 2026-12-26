package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

/** Full-screen Security > Lock App settings using the app theme surface. */
object AppLockSettingsScreen {
    fun show(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        security: SecurityManager,
        onChoosePin: (Int, () -> Unit) -> Unit,
        onChangePin: (() -> Unit) -> Unit,
        onPinLengthChange: (Int, () -> Unit) -> Unit
    ) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        WindowInsetsControllerCompat(activity.window, root).hide(WindowInsetsCompat.Type.systemBars())

        val page = FrameLayout(activity).apply {
            tag = "app_lock_settings_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 40f
            isClickable = true
            isFocusable = true
        }
        fun close() {
            overlays.remove(page)
            root.removeView(page)
            WindowInsetsControllerCompat(activity.window, root).show(WindowInsetsCompat.Type.systemBars())
            WindowCompat.setDecorFitsSystemWindows(activity.window, true)
        }
        fun label(value: String, size: Float = 15f, bold: Boolean = false) =
            TextView(activity).apply {
                text = value
                textSize = size
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                if (bold) setTypeface(typeface, Typeface.BOLD)
            }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 24))
        }
        val toolbar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54))
        }
        toolbar.addView(TextView(activity).apply {
            text = "‹"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            setOnClickListener { close() }
        })
        toolbar.addView(label("Lock App", 20f, true))
        content.addView(toolbar)

        fun sectionDivider() = View(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_card_border))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 1)).apply {
                topMargin = dp(activity, 14)
                bottomMargin = dp(activity, 14)
            }
        }
        fun settingRow(title: String, subtitle: String): LinearLayout {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setPadding(0, dp(activity, 8), 0, dp(activity, 8))
            }
            val texts = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            texts.addView(label(title, 16f, true))
            texts.addView(label(subtitle, 12f).apply {
                setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                setPadding(0, dp(activity, 4), 0, 0)
            })
            row.addView(texts)
            return row
        }

        var lockEnabled = security.isPinLockSwitchOn()
        var hasPin = security.hasPin()
        var selectedLength = security.getPinLength()
        lateinit var lockSwitch: SwitchMaterial
        val appLockRow = settingRow("App Lock", "Require your PIN to open RSS Money Manager")
        lockSwitch = SwitchMaterial(activity).apply {
            isChecked = lockEnabled
        }
        appLockRow.addView(lockSwitch)
        content.addView(appLockRow)
        content.addView(sectionDivider())

        val pinSection = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val pinLengthRow = settingRow("PIN Length", "Choose a numeric PIN with 4, 5 or 6 digits")
        val lengthChoices = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 46)).apply {
                topMargin = dp(activity, 8)
            }
        }
        val lengthButtons = mutableListOf<MaterialButton>()
        fun renderLength() {
            lengthButtons.forEach { button ->
                val active = button.tag == selectedLength
                button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(activity, if (active) R.color.rss_blue else R.color.rss_surface)
                )
                button.setTextColor(ContextCompat.getColor(activity, if (active) R.color.rss_surface else R.color.rss_text))
            }
        }
        listOf(4, 5, 6).forEach { length ->
            val button = MaterialButton(activity).apply {
                text = "$length"
                tag = length
                isAllCaps = false
                cornerRadius = dp(activity, 12)
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                    if (length != 4) marginStart = dp(activity, 8)
                }
                setOnClickListener {
                    if (length == selectedLength) return@setOnClickListener
                    if (hasPin) {
                        onPinLengthChange(length) {
                            selectedLength = length
                            renderLength()
                        }
                    } else {
                        selectedLength = length
                        renderLength()
                    }
                }
            }
            lengthButtons.add(button)
            lengthChoices.addView(button)
        }
        pinSection.addView(pinLengthRow)
        pinSection.addView(lengthChoices)

        val changePin = MaterialButton(activity).apply {
            text = "Change PIN"
            isAllCaps = false
            textSize = 15f
            cornerRadius = dp(activity, 12)
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.rss_blue)
            )
            setTextColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 50)).apply {
                topMargin = dp(activity, 12)
            }
            setOnClickListener { onChangePin { selectedLength = security.getPinLength(); renderLength() } }
        }
        val choosePin = MaterialButton(activity).apply {
            text = "Choose PIN"
            isAllCaps = false
            textSize = 15f
            cornerRadius = dp(activity, 12)
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.rss_blue)
            )
            setTextColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 50)).apply {
                topMargin = dp(activity, 12)
            }
        }
        pinSection.addView(choosePin)
        pinSection.addView(changePin)
        content.addView(pinSection)
        content.addView(sectionDivider())

        choosePin.setOnClickListener {
            if (lockEnabled && !hasPin) {
                onChoosePin(selectedLength) {
                    hasPin = security.hasPin()
                    choosePin.isEnabled = !hasPin
                    changePin.isEnabled = hasPin
                }
            }
        }
        changePin.isEnabled = hasPin
        changePin.setOnClickListener {
            if (lockEnabled && hasPin) {
                onChangePin {
                    hasPin = security.hasPin()
                    choosePin.isEnabled = !hasPin
                    changePin.isEnabled = hasPin
                }
            }
        }

        val intervalValue = label(security.getLockIntervalLabel(), 14f, true)
        val intervalRow = settingRow("Lock Interval", "Choose when the app locks after leaving it")
        intervalRow.addView(intervalValue)
        intervalRow.addView(label("›", 24f).apply { setPadding(dp(activity, 10), 0, 0, 0) })
        intervalRow.isClickable = true
        intervalRow.isFocusable = true
        intervalRow.setOnClickListener {
            if (lockEnabled) showIntervals(activity, root, overlays, security) { intervalValue.text = it }
        }
        content.addView(intervalRow)
        content.addView(sectionDivider())

        val biometricRow = settingRow("Biometric Unlock", "Use fingerprint or face unlock")
        val biometricSwitch = SwitchMaterial(activity).apply {
            isChecked = security.isBiometricEnabled()
        }
        biometricRow.addView(biometricSwitch)
        biometricSwitch.setOnCheckedChangeListener { _, enabled ->
            if (!lockEnabled) {
                biometricSwitch.isChecked = false
            } else if (enabled && !security.isBiometricAvailableOnDevice()) {
                biometricSwitch.isChecked = false
                android.widget.Toast.makeText(
                    activity,
                    "No enrolled biometric is available on this device.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            } else {
                security.setBiometricEnabled(enabled)
            }
        }
        content.addView(biometricRow)

        fun applyEnabledState(enabled: Boolean) {
            lockEnabled = enabled
            pinSection.visibility = if (enabled) View.VISIBLE else View.GONE
            pinSection.isEnabled = enabled
            pinSection.alpha = 1f
            lengthChoices.isEnabled = enabled
            lengthButtons.forEach { it.isEnabled = enabled }
            choosePin.isEnabled = enabled && !hasPin
            changePin.isEnabled = enabled && hasPin
            intervalRow.isEnabled = enabled
            intervalRow.isClickable = enabled
            intervalRow.isFocusable = enabled
            intervalRow.alpha = if (enabled) 1f else 0.38f
            // Biometric preference is independent of the App Lock switch.
            biometricRow.isEnabled = true
            biometricRow.alpha = 1f
            biometricSwitch.isEnabled = true
        }
        var suppressLockSwitchListener = false
        lockSwitch.setOnCheckedChangeListener { _, enabled ->
            if (suppressLockSwitchListener) return@setOnCheckedChangeListener
            if (!enabled) {
                security.setPinLockEnabled(false)
                security.clearMinimized()
                applyEnabledState(false)
                return@setOnCheckedChangeListener
            }
            security.setPinLockEnabled(true)
            lockEnabled = true
            applyEnabledState(true)
            renderLength()
        }
        renderLength()
        applyEnabledState(lockEnabled)

        page.addView(android.widget.ScrollView(activity).apply {
            isFillViewport = true
            addView(content)
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    private fun showPinLengthSetup(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        initialLength: Int,
        onContinue: (Int) -> Unit
    ) {
        val page = FrameLayout(activity).apply {
            tag = "pin_setup_length_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 48f
            isClickable = true
        }
        fun close() { overlays.remove(page); root.removeView(page) }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 24), dp(activity, 24), dp(activity, 24), dp(activity, 24))
        }
        column.addView(TextView(activity).apply {
            text = "Choose PIN Length"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        column.addView(TextView(activity).apply {
            text = "Select how many numbers your app unlock PIN will contain."
            textSize = 14f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 10), 0, dp(activity, 22))
        })
        var selected = initialLength
        val choices = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 52))
        }
        val buttons = mutableListOf<MaterialButton>()
        fun render() {
            buttons.forEach { button ->
                val active = button.tag == selected
                button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(activity, if (active) R.color.rss_blue else R.color.rss_surface)
                )
                button.setTextColor(ContextCompat.getColor(activity, if (active) R.color.rss_surface else R.color.rss_text))
            }
        }
        listOf(4, 5, 6).forEach { length ->
            val button = MaterialButton(activity).apply {
                text = "$length Digits"
                tag = length
                isAllCaps = false
                cornerRadius = dp(activity, 12)
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                    if (length != 4) marginStart = dp(activity, 8)
                }
                setOnClickListener { selected = length; render() }
            }
            buttons.add(button)
            choices.addView(button)
        }
        column.addView(choices)
        column.addView(MaterialButton(activity).apply {
            text = "Continue"
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 52)).apply {
                topMargin = dp(activity, 20)
            }
            setOnClickListener {
                close()
                onContinue(selected)
            }
        })
        column.addView(TextView(activity).apply {
            text = "Cancel"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(0, dp(activity, 18), 0, dp(activity, 12))
            setOnClickListener { close() }
        })
        page.addView(column, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    private fun showIntervals(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        security: SecurityManager,
        onSelected: (String) -> Unit
    ) {
        val page = FrameLayout(activity).apply {
            tag = "lock_interval_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 48f
            isClickable = true
        }
        fun close() { overlays.remove(page); root.removeView(page) }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 24))
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54))
        }
        header.addView(TextView(activity).apply {
            text = "‹"; textSize = 34f; gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            setOnClickListener { close() }
        })
        header.addView(TextView(activity).apply {
            text = "Lock Interval"; textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        column.addView(header)
        SecurityManager.LOCK_INTERVAL_OPTIONS.forEach { option ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
                layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply {
                    bottomMargin = dp(activity, 8)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    security.setLockIntervalMillis(option.millis)
                    onSelected(option.label)
                    close()
                }
            }
            row.addView(TextView(activity).apply {
                text = option.label; textSize = 15f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (option.millis == security.getLockIntervalMillis()) {
                row.addView(TextView(activity).apply {
                    text = "✓"; textSize = 20f
                    setTextColor(ContextCompat.getColor(activity, R.color.rss_income))
                })
            }
            column.addView(row)
        }
        page.addView(android.widget.ScrollView(activity).apply { addView(column) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
