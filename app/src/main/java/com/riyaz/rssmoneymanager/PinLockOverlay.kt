package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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

/**
 * Clean full-screen PIN Lock & Biometric Fingerprint overlay matching the "Secure and Private" screen:
 * "Enter Password" title, 4 circular status dots, centered blue circular fingerprint/lock badge
 * (tapping triggers BiometricPrompt when enabled), and a clean 3x4 numeric keypad with backspace.
 */
object PinLockOverlay {

    fun show(
        context: Context,
        root: ViewGroup,
        titleText: String = "Enter Password",
        subtitleText: String = "",
        cancellable: Boolean = false,
        allowBiometric: Boolean = false,
        onBiometricAuthenticated: (() -> Unit)? = null,
        onPinEntered: (pin: String, dismiss: () -> Unit, showError: (String) -> Unit) -> Unit
    ): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val entered = StringBuilder()

        val overlay = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.rss_surface))
            elevation = 40f
            isClickable = true
            isFocusable = true
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(42), dp(28), dp(28))
        }

        if (cancellable) {
            val closeRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            val closeBtn = TextView(context).apply {
                text = "✕"
                textSize = 22f
                setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
                setPadding(dp(12), dp(4), dp(4), dp(8))
                isClickable = true
                setOnClickListener { root.removeView(overlay) }
            }
            closeRow.addView(closeBtn)
            container.addView(closeRow)
        } else {
            container.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(28)) })
        }

        val titleView = TextView(context).apply {
            text = titleText
            textSize = 22f
            setTypeface(typeface, Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(context, R.color.rss_text))
            gravity = Gravity.CENTER
        }
        container.addView(titleView)

        val statusView = TextView(context).apply {
            text = subtitleText
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(22))
        }
        container.addView(statusView)

        // 4 circular PIN dots
        val dotsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(44) }
        }
        val dotViews = List(4) { idx ->
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                    marginStart = if (idx == 0) 0 else dp(22)
                }
            }
        }
        dotViews.forEach { dotsRow.addView(it) }
        container.addView(dotsRow)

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
                    .setTitle("Unlock RSS Money Manager")
                    .setSubtitle("Use your fingerprint or biometric credential")
                    .setNegativeButtonText("Use PIN")
                    .build()
                prompt.authenticate(info)
            }
        }

        // Centered blue circular fingerprint/lock badge
        val badge = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(12) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.rss_blue))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { triggerBiometricPrompt() }
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_fingerprint_white)
                layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                contentDescription = "Unlock with biometric fingerprint"
            })
        }
        container.addView(badge)

        val bioHint = TextView(context).apply {
            text = if (allowBiometric) "Tap fingerprint icon for Biometric Unlock" else ""
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            gravity = Gravity.CENTER
            visibility = if (allowBiometric) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(28) }
        }
        container.addView(bioHint)

        // Spacer to push keypad gracefully down
        container.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        })

        // 3x4 clean numeric keypad
        val keypad = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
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
                layoutParams = LinearLayout.LayoutParams(-1, dp(64))
            }
            rowKeys.forEach { key ->
                val keyView = TextView(context).apply {
                    text = key
                    textSize = if (key == "⌫" || key == "👆") 20f else 24f
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(context, R.color.rss_text))
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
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
                                                statusView.setTextColor(ContextCompat.getColor(context, R.color.rss_expense))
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

        overlay.addView(container, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, ViewGroup.LayoutParams(-1, -1))

        if (allowBiometric) {
            overlay.post { triggerBiometricPrompt() }
        }
        return overlay
    }
}
