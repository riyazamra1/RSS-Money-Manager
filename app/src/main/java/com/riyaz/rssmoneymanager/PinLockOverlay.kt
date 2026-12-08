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
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen PIN Lock & Biometric Fingerprint overlay:
 * - Perfectly centered vertically and horizontally across all devices and screen sizes
 * - Original crisp RSS Money Manager app logo (no circular crop) + brand label at the top
 * - Lock title ("Enter Password" / "Set 4-Digit PIN") & status text
 * - 4 circular PIN status dots
 * - Centered blue circular Biometric Fingerprint / Lock badge
 * - Clean 3x4 numeric keypad with biometric key and backspace
 */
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
        fun dp(v: Int) = (v * density).toInt()

        val entered = StringBuilder()

        val overlay = FrameLayout(context).apply {
            tag = "pin_lock_overlay_root"
            setBackgroundColor(Color.WHITE)
            elevation = 40f
            isClickable = true
            isFocusable = true
        }

        // Centered container box
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(18), dp(18), dp(18))
            minimumHeight = (context.resources.displayMetrics.heightPixels - dp(96)).coerceAtLeast(dp(520))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Screenshot-matched top date + live digital clock.
        val dateTimeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(14)
                gravity = Gravity.CENTER
            }
        }
        val dateView = TextView(context).apply {
            tag = TAG_DATE_VIEW
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#667085"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val clockView = TextView(context).apply {
            tag = TAG_CLOCK_VIEW
            textSize = 23f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        dateTimeRow.addView(dateView)
        dateTimeRow.addView(clockView)
        container.addView(dateTimeRow)
        val clockHandler = Handler(Looper.getMainLooper())
        val clockUpdate = object : Runnable {
            override fun run() {
                val now = Date()
                dateView.text = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now)
                clockView.text = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(now)
                clockHandler.postDelayed(this, 1000L)
            }
        }
        clockUpdate.run()
        overlay.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { clockHandler.removeCallbacks(clockUpdate) }
        })

        if (cancellable) {
            val closeRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            val closeBtn = TextView(context).apply {
                text = "✕"
                textSize = 22f
                setTextColor(Color.parseColor("#667085"))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                isClickable = true
                isFocusable = true
                contentDescription = "Close lock screen"
                setOnClickListener { root.removeView(overlay) }
            }
            closeRow.addView(closeBtn)
            container.addView(closeRow)
        }

        // Original crisp App Logo (no circular crop, exact aspect ratio preserved)
        val appLogo = ImageView(context).apply {
            tag = TAG_APP_LOGO
            setImageResource(R.drawable.rss_money_manager_full_logo_transparent)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = context.getString(R.string.app_name)
            layoutParams = LinearLayout.LayoutParams(dp(190), dp(96)).apply {
                bottomMargin = dp(6)
                gravity = Gravity.CENTER
            }
        }
        container.addView(appLogo)

        val companyLogo = ImageView(context).apply {
            tag = TAG_COMPANY_LOGO
            setImageResource(R.drawable.img_razeen_brand_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = "Razeen Smart Solution"
            layoutParams = LinearLayout.LayoutParams(dp(142), dp(42)).apply {
                bottomMargin = dp(12)
                gravity = Gravity.CENTER
            }
        }
        container.addView(companyLogo)

        // Brand name under app logo
        val brandTitle = TextView(context).apply {
            text = context.getString(R.string.app_name)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_blue))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                bottomMargin = dp(10)
                gravity = Gravity.CENTER
            }
        }
        // The full app logo already contains the product wordmark; avoid duplicating it.

        val titleView = TextView(context).apply {
            text = titleText
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER
            }
        }
        container.addView(titleView)

        val statusView = TextView(context).apply {
            text = subtitleText
            textSize = 13f
            setTextColor(Color.parseColor("#667085"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(10))
            visibility = if (subtitleText.isBlank()) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER
            }
        }
        container.addView(statusView)

        // 4 circular PIN dots
        val dotsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                bottomMargin = dp(16)
                gravity = Gravity.CENTER
            }
        }
        val dotViews = List(4) { idx ->
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginStart = if (idx == 0) 0 else dp(18)
                }
            }
        }
        dotViews.forEach { dotsRow.addView(it) }
        val pinCard = LinearLayout(context).apply {
            tag = TAG_PIN_CARD
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#E5EAF3"))
            }
            elevation = dp(5).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(14)
                gravity = Gravity.CENTER
            }
        }
        pinCard.addView(dotsRow)
        container.addView(pinCard)

        fun updateDots() {
            val activeColor = ContextCompat.getColor(context, R.color.rss_blue)
            val emptyColor = Color.parseColor("#DCE3F0")
            dotViews.forEachIndexed { idx, dot ->
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (idx < entered.length) activeColor else emptyColor)
                }
            }
        }
        updateDots()

        fun triggerBiometricPrompt() {
            if (!allowBiometric || onBiometricAuthenticated == null) return
            val activity = context as? AppCompatActivity ?: return
            runCatching {
                val executor = ContextCompat.getMainExecutor(activity)
                val prompt = BiometricPrompt(
                    activity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            super.onAuthenticationSucceeded(result)
                            root.removeView(overlay)
                            onBiometricAuthenticated()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            super.onAuthenticationError(errorCode, errString)
                            if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                                errorCode != BiometricPrompt.ERROR_USER_CANCELED
                            ) {
                                statusView.text = errString.toString()
                            }
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("PIN UNLOCK")
                    .setSubtitle("Use your fingerprint or biometric credential")
                    .setNegativeButtonText("Use PIN")
                    .build()
                prompt.authenticate(info)
            }
        }

        // Centered blue circular fingerprint/biometric badge
        val badge = FrameLayout(context).apply {
            tag = TAG_BIOMETRIC_BADGE
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(50)).apply {
                bottomMargin = dp(4)
                gravity = Gravity.CENTER
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.rss_blue))
            }
            isClickable = true
            isFocusable = true
            contentDescription = "Unlock with biometric fingerprint"
            setOnClickListener { triggerBiometricPrompt() }
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_fingerprint_white)
                layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
                contentDescription = "Biometric fingerprint icon"
            })
        }
        container.addView(badge)

        val bioHint = TextView(context).apply {
            text = if (allowBiometric) "Tap fingerprint icon for Biometric Unlock" else ""
            textSize = 12f
            setTextColor(Color.parseColor("#667085"))
            gravity = Gravity.CENTER
            visibility = if (allowBiometric) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                bottomMargin = dp(8)
                gravity = Gravity.CENTER
            }
        }
        container.addView(bioHint)

        // 3x4 clean numeric keypad centered
        val keypad = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                gravity = Gravity.CENTER
            }
        }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf(if (allowBiometric) "👆" else "", "0", "⌫")
        )
        rows.forEach { rowKeys ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, dp(72))
            }
            rowKeys.forEach { key ->
                val keyView = TextView(context).apply {
                    text = key
                    textSize = if (key == "⌫" || key == "👆") 23f else 27f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#111827"))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(22).toFloat()
                        setColor(Color.WHITE)
                        setStroke(dp(1), Color.parseColor("#E5EAF3"))
                    }
                    elevation = dp(2).toFloat()
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                        gravity = Gravity.CENTER
                        marginStart = dp(5)
                        marginEnd = dp(5)
                        topMargin = dp(3)
                        bottomMargin = dp(3)
                    }
                    if (key.isNotEmpty()) {
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            when {
                                key == "👆" -> triggerBiometricPrompt()
                                key == "⌫" -> {
                                    if (entered.isNotEmpty()) {
                                        entered.deleteCharAt(entered.length - 1)
                                        updateDots()
                                    }
                                }
                                entered.length < 4 -> {
                                    entered.append(key)
                                    updateDots()
                                    if (entered.length == 4) {
                                        val pin = entered.toString()
                                        onPinEntered(
                                            pin,
                                            { root.removeView(overlay) },
                                            { err ->
                                                entered.clear()
                                                updateDots()
                                                statusView.text = err
                                                statusView.setTextColor(Color.parseColor("#D92D20"))
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                rowLayout.addView(keyView)
            }
            keypad.addView(rowLayout)
        }
        container.addView(keypad)

        if (onForgotPin != null) {
            val forgotPin = TextView(context).apply {
                tag = TAG_FORGOT_PIN
                text = "FORGET PIN"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#111827"))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isClickable = true
                isFocusable = true
                contentDescription = "Recover forgotten PIN using RSS Core email verification"
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = Gravity.CENTER
                    topMargin = dp(4)
                }
                setOnClickListener { onForgotPin.invoke() }
            }
            container.addView(forgotPin)
        }

        val scroll = android.widget.ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(container, ViewGroup.LayoutParams(-1, -2))
        }
        overlay.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, ViewGroup.LayoutParams(-1, -1))

        if (allowBiometric) {
            overlay.post { triggerBiometricPrompt() }
        }
        return overlay
    }
}
