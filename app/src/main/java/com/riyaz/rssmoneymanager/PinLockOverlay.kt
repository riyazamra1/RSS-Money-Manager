package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Native Kotlin PIN lock screen UI; the reference guides styling only and is never embedded. */
object PinLockOverlay {
    const val TAG_APP_LOGO = "pin_lock_app_logo"
    const val TAG_BIOMETRIC_BADGE = "pin_lock_biometric_badge"
    const val TAG_COMPANY_LOGO = "pin_lock_company_logo"
    const val TAG_DATE_VIEW = "pin_lock_date_view"
    const val TAG_CLOCK_VIEW = "pin_lock_clock_view"
    const val TAG_PIN_CARD = "pin_lock_pin_card"
    const val TAG_FORGOT_PIN = "pin_lock_forgot_pin"

    fun show(
        context: Context,
        root: ViewGroup,
        titleText: String = "Enter Password",
        subtitleText: String = "",
        cancellable: Boolean = false,
        allowBiometric: Boolean = false,
        onBiometricAuthenticated: (() -> Unit)? = null,
        onPinEntered: (pin: String, dismiss: () -> Unit, showError: (String) -> Unit) -> Unit,
        onForgotPin: (() -> Unit)? = null
    ): View {
        val density = context.resources.displayMetrics.density
        val availableHeightDp = context.resources.displayMetrics.heightPixels / density
        val compact = availableHeightDp < 740f
        fun dp(value: Int) = (value * density).toInt()
        val cardInset = 0
        val cardPadding = if (compact) 14 else 18
        val logoWidth = if (compact) 230 else 270
        val logoHeight = if (compact) 78 else 96
        val pinDotSize = if (compact) 34 else 38
        val pinDotGap = if (compact) 16 else 20
        val keyRowHeight = if (compact) 54 else 66
        val utilityKeySize = keyRowHeight
        val entered = StringBuilder()

        val overlay = FrameLayout(context).apply {
            tag = "pin_lock_overlay_root"
            setBackgroundColor(Color.WHITE)
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(context).apply {
            tag = TAG_PIN_CARD
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            contentDescription = titleText
            setPadding(dp(cardPadding), dp(if (compact) 10 else 14), dp(cardPadding), dp(if (compact) 10 else 14))
            background = GradientDrawable().apply { setColor(Color.WHITE) }
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = 0
                rightMargin = 0
                topMargin = 0
                bottomMargin = 0
            }
        }

        fun textView(text: String, size: Float, color: Int = Color.BLACK, bold: Boolean = false): TextView =
            TextView(context).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
            }

        val dateView = textView("", 16f, Color.BLACK).apply {
            tag = TAG_DATE_VIEW
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val clockView = textView("", if (compact) 42f else 56f, Color.BLACK, true).apply {
            tag = TAG_CLOCK_VIEW
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            includeFontPadding = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(if (compact) 0 else 2) }
        }
        card.addView(dateView)
        card.addView(clockView)

        val handler = Handler(Looper.getMainLooper())
        val clockRunnable = object : Runnable {
            override fun run() {
                val now = Date()
                dateView.text = SimpleDateFormat("EEEE, MMMM dd", Locale.getDefault()).format(now)
                clockView.text = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(now)
                handler.postDelayed(this, 1000L)
            }
        }
        clockRunnable.run()
        overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(clockRunnable) }
        })

        if (cancellable) {
            val close = textView("×", 24f, Color.BLACK).apply {
                isClickable = true
                contentDescription = "Close lock screen"
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { gravity = Gravity.END }
                setOnClickListener { root.removeView(overlay) }
            }
            card.addView(close)
        }

        val appLogo = ImageView(context).apply {
            tag = TAG_APP_LOGO
            setImageResource(R.drawable.rss_money_manager_full_logo_transparent)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = context.getString(R.string.app_name)
            layoutParams = LinearLayout.LayoutParams(dp(logoWidth), dp(logoHeight)).apply {
                gravity = Gravity.CENTER
                bottomMargin = dp(if (compact) 4 else 8)
            }
        }
        card.addView(appLogo)

        val dotsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, dp(if (compact) 36 else 42)).apply { bottomMargin = dp(if (compact) 2 else 6) }
        }
        val dots = List(4) { index ->
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(pinDotSize), dp(pinDotSize)).apply {
                    if (index != 0) marginStart = dp(pinDotGap)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#F8FAFC"))
                    setStroke(dp(1), Color.parseColor("#DCE3EB"))
                }
                elevation = dp(3).toFloat()
            }
        }
        dots.forEach(dotsRow::addView)
        card.addView(dotsRow)

        val statusView = textView(
            subtitleText.ifBlank { "🔐 Enter 4 Digits Pin or Use Biometrics" },
            if (compact) 12f else 14f,
            Color.BLACK
        ).apply {
            tag = "pin_lock_status_view"
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(if (compact) 4 else 8) }
        }
        card.addView(statusView)

        fun updateDots() {
            dots.forEachIndexed { index, dot ->
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    setStroke(dp(2), if (index < entered.length) Color.parseColor("#1D4ED8") else Color.parseColor("#DCE3EB"))
                }
            }
        }

        var activeBiometricPrompt: BiometricPrompt? = null
        var biometricPromptStarted = false

        fun triggerBiometricPrompt() {
            if (!allowBiometric || onBiometricAuthenticated == null || biometricPromptStarted) return
            val activity = context as? AppCompatActivity ?: return
            biometricPromptStarted = true
            runCatching {
                val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            super.onAuthenticationSucceeded(result)
                            biometricPromptStarted = false
                            root.removeView(overlay)
                            onBiometricAuthenticated()
                        }
                        override fun onAuthenticationFailed() {
                            super.onAuthenticationFailed()
                            statusView.text = "Fingerprint not recognized. Try again or enter your PIN."
                            statusView.setTextColor(Color.parseColor("#B45309"))
                        }
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            super.onAuthenticationError(errorCode, errString)
                            biometricPromptStarted = false
                            statusView.setTextColor(Color.BLACK)
                            statusView.text = when (errorCode) {
                                BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_USER_CANCELED -> "Enter your PIN to unlock."
                                else -> "Fingerprint unavailable. Enter your PIN to unlock."
                            }
                        }
                    })
                activeBiometricPrompt = prompt
                prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock RSS Money Manager")
                    .setSubtitle("Touch the fingerprint sensor or use your PIN")
                    .setNegativeButtonText("Use PIN")
                    .build())
            }.onFailure {
                biometricPromptStarted = false
                statusView.text = "Fingerprint unavailable. Enter your PIN to unlock."
                statusView.setTextColor(Color.BLACK)
            }
        }

        val keypad = LinearLayout(context).apply {
            tag = "pin_lock_keypad"
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val keys = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("finger", "0", "delete"))
        keys.forEachIndexed { rowIndex, row ->
            val rowLayout = LinearLayout(context).apply {
                tag = "pin_lock_keypad_row_$rowIndex"
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, dp(if (rowIndex == 3) utilityKeySize else keyRowHeight)).apply {
                topMargin = dp(if (compact) 2 else 4)
                bottomMargin = dp(if (compact) 2 else 4)
            }
            }
            row.forEach { key ->
                val cell = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                        marginStart = dp(4); marginEnd = dp(4)
                    }
                }
                val keyView: View = when (key) {
                    "finger" -> FrameLayout(context).apply {
                        tag = TAG_BIOMETRIC_BADGE
                        background = GradientDrawable().apply {
                            setColor(Color.WHITE); cornerRadius = dp(20).toFloat()
                            setStroke(dp(1), Color.parseColor("#E5E7EB"))
                        }
                        elevation = dp(3).toFloat()
                        addView(ImageView(context).apply {
                            setImageResource(R.drawable.ic_fingerprint_white)
                            setColorFilter(Color.parseColor("#E89B22"))
                            layoutParams = FrameLayout.LayoutParams(dp(if (compact) 38 else 48), dp(if (compact) 38 else 48), Gravity.CENTER)
                            contentDescription = "Unlock with fingerprint"
                        })
                        isClickable = true
                        setOnClickListener { triggerBiometricPrompt() }
                    }
                    "delete" -> TextView(context).apply {
                        text = "✕"
                        textSize = 38f
                        setTextColor(Color.parseColor("#EF4444"))
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply {
                            setColor(Color.WHITE); cornerRadius = dp(18).toFloat()
                            setStroke(dp(1), Color.parseColor("#D1D5DB"))
                        }
                        elevation = dp(3).toFloat()
                        isClickable = true
                        contentDescription = "Delete PIN digit"
                        setOnClickListener {
                            if (entered.isNotEmpty()) { entered.deleteCharAt(entered.length - 1); updateDots() }
                        }
                    }
                    else -> textView(key, if (compact) 50f else 60f, Color.BLACK, true).apply {
                        background = GradientDrawable().apply {
                            setColor(Color.TRANSPARENT)
                            cornerRadius = dp(0).toFloat()
                            setStroke(0, Color.TRANSPARENT)
                        }
                        elevation = 0f
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Enter PIN digit $key"
                        setOnClickListener {
                            if (entered.length < 4) {
                                entered.append(key)
                                updateDots()
                                if (entered.length == 4) {
                                    onPinEntered(entered.toString(), { root.removeView(overlay) }, { error ->
                                        entered.clear()
                                        updateDots()
                                        statusView.text = error
                                        statusView.setTextColor(Color.parseColor("#D92D20"))
                                    })
                                }
                            }
                        }
                    }
                }
                cell.addView(keyView, FrameLayout.LayoutParams(
                    if (key == "finger" || key == "delete") dp(utilityKeySize) else -1,
                    if (key == "finger" || key == "delete") dp(utilityKeySize) else -1,
                    Gravity.CENTER
                ))
                rowLayout.addView(cell)
            }
            keypad.addView(rowLayout)
        }
        card.addView(keypad)

        if (onForgotPin != null) {
            val forgot = textView("FORGET PIN", 12f, Color.BLACK).apply {
                tag = TAG_FORGOT_PIN
                isClickable = true
                isFocusable = true
                contentDescription = "Recover forgotten PIN using RSS Core email verification"
                layoutParams = LinearLayout.LayoutParams(-1, dp(36)).apply {
                    topMargin = dp(2)
                }
                setOnClickListener { onForgotPin.invoke() }
            }
            card.addView(forgot)
        }

        card.addView(ImageView(context).apply {
            tag = TAG_COMPANY_LOGO
            setImageResource(R.drawable.img_razeen_brand_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = "Razeen Smart Solution"
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(42)).apply {
                gravity = Gravity.CENTER
                topMargin = dp(4)
            }
        })

        val scroll = ScrollView(context).apply {
            tag = "pin_lock_scroll_container"
            isFillViewport = true
            clipToPadding = false
            setPadding(0, 0, 0, 0)
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        content.addView(card)
        scroll.addView(content, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        overlay.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        scroll.post {
            content.minimumHeight = scroll.height.coerceAtLeast(0)
            content.gravity = Gravity.CENTER
        }
        val activity = context as? AppCompatActivity
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, overlay).hide(WindowInsetsCompat.Type.systemBars())
        }
        overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                activeBiometricPrompt?.cancelAuthentication()
                window?.let {
                    WindowInsetsControllerCompat(it, overlay).show(WindowInsetsCompat.Type.systemBars())
                    WindowCompat.setDecorFitsSystemWindows(it, true)
                }
            }
        })
        root.addView(overlay, ViewGroup.LayoutParams(-1, -1))
        if (allowBiometric && onBiometricAuthenticated != null) overlay.post { triggerBiometricPrompt() }
        return overlay
    }
}
