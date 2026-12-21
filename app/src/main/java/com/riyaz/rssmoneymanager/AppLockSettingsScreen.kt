package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial

/** Full-screen Security > Lock App pages. */
object AppLockSettingsScreen {
    fun show(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        security: SecurityManager,
        onChoosePin: (onComplete: () -> Unit) -> Unit,
        onChangePin: (onComplete: () -> Unit) -> Unit,
        onPinLengthChange: (Int, onComplete: () -> Unit) -> Unit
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
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 24))
        }
        val toolbar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54))
        }
        val back = TextView(activity).apply {
            text = "‹"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            isClickable = true
            isFocusable = true
            setOnClickListener { close() }
        }
        val title = TextView(activity).apply {
            text = "Lock App"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        toolbar.addView(back)
        toolbar.addView(title)
        content.addView(toolbar)

        fun card(): MaterialCardView = MaterialCardView(activity).apply {
            radius = dp(activity, 18).toFloat()
            cardElevation = dp(activity, 1).toFloat()
            strokeWidth = dp(activity, 1)
            strokeColor = ContextCompat.getColor(activity, R.color.rss_card_border)
            setCardBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(activity, 12)
            }
        }
        fun cardContent(card: MaterialCardView): LinearLayout {
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16))
            }
            card.addView(box)
            content.addView(card)
            return box
        }
        fun label(text: String, size: Float = 15f, bold: Boolean = false): TextView =
            TextView(activity).apply {
                this.text = text
                textSize = size
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                if (bold) setTypeface(typeface, Typeface.BOLD)
            }
        fun toggleRow(titleText: String, checked: Boolean, onChanged: (Boolean, SwitchMaterial) -> Unit): LinearLayout {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            row.addView(label(titleText, 16f, true), LinearLayout.LayoutParams(0, -2, 1f))
            val toggle = SwitchMaterial(activity).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, value -> onChanged(value, this) }
            }
            row.addView(toggle)
            return row
        }
        val lockCard = card()
        val lockBox = cardContent(lockCard)
        var pinExists = security.hasPin()
        var pinLockOn = security.isPinEnabled()
        lateinit var pinButtons: LinearLayout
        lateinit var change: MaterialButton
        val lockSwitch = toggleRow("App Lock", pinLockOn) { enabled, switch ->
            if (enabled && !security.hasPin()) {
                // Never display App Lock as enabled until a real PIN has been saved.
                switch.isChecked = false
                pinLockOn = false
                security.setPinLockEnabled(false)
                onChoosePin {
                    pinExists = security.hasPin()
                    if (pinExists) {
                        security.setPinLockEnabled(true)
                        pinLockOn = true
                        switch.isChecked = true
                    }
                    pinButtons.visibility = if (pinLockOn) View.VISIBLE else View.GONE
                    page.findViewWithTag<View>("pin_length_row")?.visibility = if (pinLockOn) View.VISIBLE else View.GONE
                    page.findViewWithTag<View>("pin_length_options")?.visibility = if (pinLockOn) View.VISIBLE else View.GONE
                    change.isEnabled = pinExists
                    change.alpha = if (pinExists) 1f else 0.42f
                }
                return@toggleRow
            }
            pinLockOn = enabled
            security.setPinLockEnabled(enabled)
            if (!enabled) security.clearMinimized()
            pinButtons.visibility = if (enabled) View.VISIBLE else View.GONE
            pinButtons.isEnabled = enabled
            page.findViewWithTag<View>("pin_length_row")?.visibility = if (enabled) View.VISIBLE else View.GONE
            page.findViewWithTag<View>("pin_length_options")?.visibility = if (enabled) View.VISIBLE else View.GONE
        }
        lockBox.addView(lockSwitch)
        pinButtons = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (pinLockOn) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(activity, 14) }
        }
        val choose = MaterialButton(activity).apply {
            text = "Choose PIN"
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            cornerRadius = dp(activity, 14)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_blue))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 52))
            setOnClickListener {
                onChoosePin {
                    pinExists = security.hasPin()
                    change.isEnabled = pinExists
                    change.alpha = if (pinExists) 1f else 0.42f
                }
            }
        }
        change = MaterialButton(activity).apply {
            text = "Change PIN"
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            cornerRadius = dp(activity, 14)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_income))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 52)).apply {
                topMargin = dp(activity, 10)
            }
            isEnabled = pinExists
            alpha = if (pinExists) 1f else 0.42f
            setOnClickListener {
                onChangePin {
                    pinExists = security.hasPin()
                    isEnabled = pinExists
                    alpha = if (pinExists) 1f else 0.42f
                }
            }
        }
        pinButtons.addView(choose)
        pinButtons.addView(change)
        lockBox.addView(pinButtons)

        val pinLengthValue = label("${security.getPinLength()} Digits", 14f, true)
        val pinLengthRow = LinearLayout(activity).apply {
            tag = "pin_length_row"
            visibility = if (pinLockOn) View.VISIBLE else View.GONE
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply { topMargin = dp(activity, 12) }
        }
        pinLengthRow.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(label("PIN Length", 16f, true))
            addView(label("Choose 4, 5 or 6 digits", 12f).apply {
                setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                setPadding(0, dp(activity, 3), 0, 0)
            })
        })
        pinLengthRow.addView(pinLengthValue)
        lockBox.addView(pinLengthRow)
        val pinLengthOptions = LinearLayout(activity).apply {
            tag = "pin_length_options"
            visibility = if (pinLockOn) View.VISIBLE else View.GONE
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 46)).apply { topMargin = dp(activity, 6) }
        }
        val lengthButtons = mutableListOf<MaterialButton>()
        fun renderPinLengthOptions() {
            lengthButtons.forEach { button ->
                val selected = button.tag == security.getPinLength()
                button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(activity, if (selected) R.color.rss_blue else R.color.rss_surface_soft)
                )
                button.setTextColor(ContextCompat.getColor(activity, if (selected) R.color.rss_surface else R.color.rss_text))
            }
            pinLengthValue.text = "${security.getPinLength()} Digits"
        }
        listOf(4, 5, 6).forEach { length ->
            val button = MaterialButton(activity).apply {
                text = "$length"
                tag = length
                isAllCaps = false
                cornerRadius = dp(activity, 12)
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                    if (length > 4) marginStart = dp(activity, 8)
                }
                setOnClickListener {
                    if (length == security.getPinLength()) return@setOnClickListener
                    if (!security.hasPin()) {
                        security.setPinLength(length)
                        renderPinLengthOptions()
                    } else {
                        onPinLengthChange(length) { renderPinLengthOptions() }
                    }
                }
            }
            lengthButtons.add(button)
            pinLengthOptions.addView(button)
        }
        lockBox.addView(pinLengthOptions)
        renderPinLengthOptions()

        val biometricCard = card()
        val biometricBox = cardContent(biometricCard)
        val biometricSwitch = toggleRow("Unlock With Biometric", security.isBiometricEnabled()) { enabled, switch ->
            if (enabled && !security.isBiometricAvailableOnDevice()) {
                switch.isChecked = false
                android.widget.Toast.makeText(activity, "No enrolled biometric is available on this device.", android.widget.Toast.LENGTH_LONG).show()
            } else {
                security.setBiometricEnabled(enabled)
            }
        }
        biometricBox.addView(biometricSwitch)

        val intervalCard = card()
        val intervalBox = cardContent(intervalCard)
        val intervalValue = label(security.getLockIntervalLabel(), 14f, true)
        val intervalRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                showIntervals(activity, root, overlays, security) { selected -> intervalValue.text = selected }
            }
        }
        val intervalText = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        intervalText.addView(label("Lock Interval", 16f, true))
        intervalText.addView(label("Choose when the app locks again", 12f).apply {
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(0, dp(activity, 4), 0, 0)
        })
        intervalRow.addView(intervalText)
        intervalRow.addView(intervalValue)
        intervalRow.addView(label("›", 25f).apply { setPadding(dp(activity, 10), 0, 0, 0) })
        intervalBox.addView(intervalRow)

        val scroll = android.widget.ScrollView(activity).apply { isFillViewport = true }
        scroll.addView(content)
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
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
        val header = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)) }
        header.addView(TextView(activity).apply {
            text = "‹"; textSize = 34f; gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            setOnClickListener { close() }
        })
        header.addView(TextView(activity).apply {
            text = "Lock Interval"; textSize = 20f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        column.addView(header)
        column.addView(TextView(activity).apply {
            text = "Select when RSS Money Manager should lock after you leave the app."
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 16))
        })
        SecurityManager.LOCK_INTERVAL_OPTIONS.forEach { option ->
            val row = MaterialCardView(activity).apply {
                radius = dp(activity, 14).toFloat()
                cardElevation = 0f
                strokeWidth = dp(activity, 1)
                strokeColor = ContextCompat.getColor(activity, R.color.rss_card_border)
                setCardBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
                layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 58)).apply { bottomMargin = dp(activity, 9) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    security.setLockIntervalMillis(option.millis)
                    onSelected(option.label)
                    close()
                }
            }
            val rowContent = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 16), 0, dp(activity, 16), 0)
            }
            rowContent.addView(TextView(activity).apply {
                text = option.label; textSize = 15f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (option.millis == security.getLockIntervalMillis()) {
                rowContent.addView(TextView(activity).apply {
                    text = "✓"; textSize = 20f
                    setTextColor(ContextCompat.getColor(activity, R.color.rss_income))
                })
            }
            row.addView(rowContent, ViewGroup.LayoutParams(-1, -1))
            column.addView(row)
        }
        page.addView(android.widget.ScrollView(activity).apply { addView(column) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
