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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Native Android recreation of the approved 1080 x 2400 RSS Money Manager
 * lock-screen layout. Canva is used only as the geometry/style reference;
 * the two brand marks and fingerprint drawable remain repository assets.
 */
object PinLockOverlay {
    const val TAG_APP_LOGO = "pin_lock_app_logo"
    const val TAG_BIOMETRIC_BADGE = "pin_lock_biometric_badge"
    const val TAG_COMPANY_LOGO = "pin_lock_company_logo"
    const val TAG_DATE_VIEW = "pin_lock_date_view"
    const val TAG_CLOCK_VIEW = "pin_lock_clock_view"
    const val TAG_PIN_CARD = "pin_lock_pin_card"
    const val TAG_FORGOT_PIN = "pin_lock_forgot_pin"
    const val TAG_KEYPAD = "pin_lock_keypad"

    private const val DESIGN_WIDTH = 1080f
    private const val DESIGN_HEIGHT = 2400f

    fun show(
        context: Context,
        root: ViewGroup,
        titleText: String = "Enter Password",
        subtitleText: String = "",
        cancellable: Boolean = false,
        allowBiometric: Boolean = false,
        onBiometricAuthenticated: (() -> Unit)? = null,
        onPinEntered: (pin: String, dismiss: () -> Unit, showError: (String) -> Unit) -> Unit,
        onPinEnteredWithPrompt: ((pin: String, dismiss: () -> Unit, showError: (String) -> Unit, showPrompt: (String) -> Unit) -> Unit)? = null,
        onForgotPin: (() -> Unit)? = null,
        pinLength: Int = SecurityManager.getInstance(context).getPinLength()
    ): View {
        val requiredPinLength = pinLength.coerceIn(4, 6)
        // Draw edge-to-edge before measuring the design canvas so the footer is
        // included in the usable screen area rather than pushed below a scroll view.
        val activity = context as? AppCompatActivity
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, root).hide(WindowInsetsCompat.Type.systemBars())
        }

        val metrics = context.resources.displayMetrics
        val screenWidthPx = metrics.widthPixels.toFloat()
        val screenHeightPx = metrics.heightPixels.toFloat()
        // Uniformly scale the approved 1080x2400 artwork to fit BOTH dimensions.
        // This prevents a scroll range and keeps the company footer on-screen.
        // Fill the entire edge-to-edge window. Independent axis scaling removes
        // the letterbox bands that appeared when the device aspect ratio differed
        // slightly from the original Canva artboard.
        val designScaleX = screenWidthPx / DESIGN_WIDTH
        val designScaleY = screenHeightPx / DESIGN_HEIGHT
        val designScalePx = minOf(designScaleX, designScaleY)
        fun dpDesignX(value: Float): Int = (value * designScaleX).toInt().coerceAtLeast(1)
        fun dpDesignY(value: Float): Int = (value * designScaleY).toInt().coerceAtLeast(1)
        fun pxDesign(value: Float): Float = value * designScalePx
        // Preserve the original uniform design-unit conversion for strokes and
        // keypad key dimensions while the main layout uses independent axes.
        fun dpDesign(value: Float): Int = pxDesign(value).toInt().coerceAtLeast(1)

        val entered = StringBuilder(requiredPinLength)
        val pinTheme = ThemeManager.getColorTheme(context)
        val pinDark = ThemeManager.isDarkActive(context)
        val pinSurface = ContextCompat.getColor(context, R.color.rss_surface)
        val pinText = ContextCompat.getColor(context, R.color.rss_text)
        val overlay = FrameLayout(context).apply {
            tag = "pin_lock_overlay_root"
            setBackgroundColor(pinSurface)
            isClickable = true
            isFocusable = true
        }

        val designCanvas = FrameLayout(context).apply {
            tag = TAG_PIN_CARD
            setBackgroundColor(pinSurface)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.TOP or Gravity.START
            )
            contentDescription = titleText
        }

        fun place(view: View, left: Float, top: Float, width: Float, height: Float) {
            designCanvas.addView(view, FrameLayout.LayoutParams(
                dpDesignX(width), dpDesignY(height)
            ).apply {
                leftMargin = dpDesignX(left)
                topMargin = dpDesignY(top)
            })
        }

        fun textView(
            text: String,
            fontPx: Float,
            color: Int = Color.BLACK,
            bold: Boolean = false,
            align: Int = Gravity.CENTER
        ): TextView = TextView(context).apply {
            this.text = text
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, pxDesign(fontPx))
            setTextColor(color)
            gravity = align
            includeFontPadding = true
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setLineSpacing(0f, 1f)
        }

        val dateView = textView("", 66.6667f, Color.BLACK, true, Gravity.CENTER).apply {
            tag = TAG_DATE_VIEW
            maxLines = 1
        }
        place(dateView, 196f, 108f, 688f, 80f)

        val clockView = textView("", 173.333f, Color.BLACK, true, Gravity.CENTER).apply {
            tag = TAG_CLOCK_VIEW
            maxLines = 1
        }
        place(clockView, 193f, 187f, 694f, 207f)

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
            override fun onViewDetachedFromWindow(v: View) {
                handler.removeCallbacks(clockRunnable)
            }
        })

        val appLogo = ImageView(context).apply {
            tag = TAG_APP_LOGO
            setImageResource(R.drawable.rss_money_manager_full_logo_transparent)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = context.getString(R.string.app_name)
        }
        place(appLogo, 251f, 470f, 578f, 212f)

        val dots = List(requiredPinLength) { index ->
            View(context).apply {
                tag = "pin_lock_dot_$index"
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    setStroke(dpDesign(4f), Color.parseColor("#D9DEE7"))
                }
                elevation = pxDesign(5f)
                contentDescription = "PIN digit ${index + 1}, empty"
            }
        }
        val dotSize = 93.9f
        val dotGap = if (requiredPinLength == 4) 72f else 48f
        val totalDotsWidth = dotSize * requiredPinLength + dotGap * (requiredPinLength - 1)
        val dotStart = (DESIGN_WIDTH - totalDotsWidth) / 2f
        dots.forEachIndexed { index, dot ->
            place(dot, dotStart + index * (dotSize + dotGap), 716.7f, dotSize, dotSize)
        }

        val statusView = textView(
            subtitleText.ifBlank { "🔐 Enter $requiredPinLength Digits Pin or use Biometrics" },
            33.3333f,
            Color.BLACK,
            true,
            Gravity.CENTER
        ).apply {
            tag = "pin_lock_status_view"
            maxLines = 1
            contentDescription = "Enter $requiredPinLength digit PIN or use biometrics"
        }
        place(statusView, 234.9f, 831.4f, 610.2f, 52f)
        fun updateDots() {
            dots.forEachIndexed { index, dot ->
                val filled = index < entered.length
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (filled) Color.parseColor("#1D4ED8") else Color.WHITE)
                    setStroke(dpDesign(4f), if (filled) Color.parseColor("#1D4ED8") else Color.parseColor("#D9DEE7"))
                }
                dot.contentDescription = "PIN digit ${index + 1}, ${if (filled) "entered" else "empty"}"
            }
        }

        var activeBiometricPrompt: BiometricPrompt? = null
        var biometricPromptStarted = false

        fun triggerBiometricPrompt() {
            if (!allowBiometric || onBiometricAuthenticated == null || biometricPromptStarted) return
            val activity = context as? AppCompatActivity ?: return
            biometricPromptStarted = true
            runCatching {
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(activity),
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
                            statusView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, pxDesign(29f))
                            statusView.setTextColor(Color.parseColor("#B45309"))
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            super.onAuthenticationError(errorCode, errString)
                            biometricPromptStarted = false
                            statusView.setTextColor(Color.BLACK)
                            statusView.text = when (errorCode) {
                                BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                                BiometricPrompt.ERROR_USER_CANCELED -> "Enter your PIN to unlock."
                                else -> "Fingerprint unavailable. Enter your PIN to unlock."
                            }
                        }
                    }
                )
                activeBiometricPrompt = prompt
                prompt.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle("PIN UNLOCK")
                        .setSubtitle("Touch the fingerprint sensor or use your PIN")
                        .setNegativeButtonText("Use PIN")
                        .build()
                )
            }.onFailure {
                biometricPromptStarted = false
                statusView.text = "Fingerprint unavailable. Enter your PIN to unlock."
                statusView.setTextColor(Color.BLACK)
            }
        }

        if (allowBiometric && onBiometricAuthenticated != null) {
            val biometricButton = ImageView(context).apply {
                tag = TAG_BIOMETRIC_BADGE
                setImageResource(R.drawable.ic_fingerprint_white)
                setColorFilter(pinTheme.accent)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Unlock with fingerprint"
                isClickable = true
                isFocusable = true
                setOnClickListener { triggerBiometricPrompt() }
            }
            place(biometricButton, 890f, 804f, 100f, 100f)
        }

        val keypad = LinearLayout(context).apply {
            tag = TAG_KEYPAD
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val keypadFrame = FrameLayout(context).apply {
            tag = "pin_lock_keypad_frame"
            addView(keypad, FrameLayout.LayoutParams(-1, -1))
        }
        place(keypadFrame, 0f, 914.8f, DESIGN_WIDTH, 1164.8f)

        val keys = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("delete", "0", "enter")
        )
        keys.forEachIndexed { rowIndex, row ->
            val rowLayout = LinearLayout(context).apply {
                tag = "pin_lock_keypad_row_$rowIndex"
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            }
            row.forEach { key ->
                val cell = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                }
                val keyView: View = when (key) {
                    "enter" -> textView("↵", 78f, pinTheme.onAccent, true).apply {
                        contentDescription = "Submit PIN"
                        background = GradientDrawable().apply { cornerRadius = dpDesign(28f).toFloat(); setColor(pinTheme.accent) }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            if (entered.length == requiredPinLength) {
                                val dismiss: () -> Unit = { root.removeView(overlay) }
                                val showError: (String) -> Unit = { error -> entered.clear(); updateDots(); statusView.text = error; statusView.setTextColor(Color.parseColor("#D92D20")) }
                                val showPrompt: (String) -> Unit = { prompt -> entered.clear(); updateDots(); statusView.text = prompt; statusView.setTextColor(pinText); statusView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, pxDesign(33.3333f)) }
                                if (onPinEnteredWithPrompt != null) onPinEnteredWithPrompt(entered.toString(), dismiss, showError, showPrompt)
                                else onPinEntered(entered.toString(), dismiss, showError)
                            } else statusView.text = "Enter all $requiredPinLength digits first."
                        }
                    }
                    "delete" -> textView("⌫", 70f, pinTheme.accent, true).apply {
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (pinDark) Color.rgb(42, 48, 60) else Color.WHITE); setStroke(dpDesign(2f), pinTheme.accentSoft(pinDark)) }
                        contentDescription = "Delete PIN digit"
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            if (entered.isNotEmpty()) {
                                entered.deleteCharAt(entered.length - 1)
                                updateDots()
                            }
                        }
                    }
                    else -> textView(key, 104f, pinText, false).apply {
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (pinDark) Color.rgb(42, 48, 60) else Color.WHITE); setStroke(dpDesign(2f), pinTheme.accentSoft(pinDark)) }
                        contentDescription = "Enter PIN digit $key"
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            if (entered.length < requiredPinLength) {
                                entered.append(key)
                                updateDots()

                            }
                        }
                    }
                }
                cell.addView(keyView, FrameLayout.LayoutParams(
                    if (key == "finger") dpDesign(126f) else if (key == "delete") dpDesign(126f) else -1,
                    if (key == "finger") dpDesign(153f) else if (key == "delete") dpDesign(126f) else -1,
                    Gravity.CENTER
                ))
                rowLayout.addView(cell)
            }
            keypad.addView(rowLayout)
        }

        val forgotPin = textView("FORGOT PIN", 36f, Color.parseColor("#26A700"), true).apply {
            tag = TAG_FORGOT_PIN
            isClickable = onForgotPin != null
            isFocusable = onForgotPin != null
            contentDescription = "Forgot PIN recovery using RSS Core email verification"
            setOnClickListener { onForgotPin?.invoke() }
        }
        place(forgotPin, 392.4f, 2114.6f, 301.7f, 52f)

        val companyLogo = ImageView(context).apply {
            tag = TAG_COMPANY_LOGO
            setImageResource(R.drawable.img_razeen_brand_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = "Razeen Smart Solution"
        }
        place(companyLogo, 385.9f, 2267.6f, 308.2f, 109.4f)

        // No ScrollView: the complete lock artwork is scaled into the available
        // display bounds and centered directly in the full-screen overlay.
        overlay.addView(designCanvas, designCanvas.layoutParams as FrameLayout.LayoutParams)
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
        if (allowBiometric && onBiometricAuthenticated != null) {
            overlay.post { triggerBiometricPrompt() }
        }
        return overlay
    }
}
