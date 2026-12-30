package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Window
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.util.Collections
import java.util.WeakHashMap

/** Shared numeric keypad matching the New Transaction keypad across the entire app. */
object RssNumberKeypad {
    private data class Host(
        val panel: LinearLayout,
        val preview: TextView,
        val signButton: TextView,
        var target: EditText? = null
    )
    private val hosts = WeakHashMap<ViewGroup, Host>()
    private val attached = Collections.newSetFromMap(WeakHashMap<EditText, Boolean>())
    private val observedRoots = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val wrappedWindows = Collections.newSetFromMap(WeakHashMap<Window, Boolean>())

    fun install(activity: Activity) {
        if (activity is AddTransactionActivity || activity.isFinishing || activity.isDestroyed) return
        val window = activity.window ?: return
        val decor = window.decorView as? ViewGroup ?: return
        if (wrappedWindows.add(window)) {
            val original = window.callback
            if (original != null) {
                window.callback = object : Window.Callback by original {
                    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                            val host = hosts[decor]
                            val target = host?.target
                            if (host?.panel?.visibility == View.VISIBLE && target != null) {
                                val panelBounds = android.graphics.Rect()
                                val targetBounds = android.graphics.Rect()
                                host.panel.getGlobalVisibleRect(panelBounds)
                                target.getGlobalVisibleRect(targetBounds)
                                val x = event.rawX.toInt()
                                val y = event.rawY.toInt()
                                if (!panelBounds.contains(x, y) && !targetBounds.contains(x, y)) {
                                    hide(decor)
                                }
                            }
                        }
                        return original.dispatchTouchEvent(event)
                    }
                }
            }
        }
        if (observedRoots.add(decor)) {
            decor.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
                val focused = newFocus as? EditText
                if (focused == null || !isNumeric(focused)) hide(decor)
            }
            decor.viewTreeObserver.addOnGlobalLayoutListener {
                if (!activity.isFinishing && !activity.isDestroyed) scan(decor)
            }
        }
        decor.post { if (!activity.isFinishing && !activity.isDestroyed) scan(decor) }
    }

    /** Explicit hook for numeric inputs created inside full-screen overlays, forms, or editors. */
    fun attach(field: EditText) {
        if (!isNumeric(field) || !attached.add(field)) return
        field.showSoftInputOnFocus = false
        field.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                show(view as EditText)
            } else {
                view.post {
                    val decor = view.rootView as? ViewGroup ?: return@post
                    val host = hosts[decor]
                    if (host?.target === view && !view.hasFocus()) hide(decor)
                }
            }
        }
        field.setOnClickListener { show(field) }
    }

    fun hide(view: View?) {
        val decor = (view?.rootView as? ViewGroup) ?: return
        hosts[decor]?.panel?.visibility = View.GONE
        hosts[decor]?.target = null
    }

    private fun scan(view: View) {
        if (view is EditText) attach(view)
        else if (view is ViewGroup) for (index in 0 until view.childCount) scan(view.getChildAt(index))
    }

    private fun isNumeric(field: EditText): Boolean =
        (field.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER

    private fun show(field: EditText) {
        val decor = field.rootView as? ViewGroup ?: return
        val host = hosts[decor] ?: createHost(field.context, decor).also { hosts[decor] = it }
        host.target = field
        field.showSoftInputOnFocus = false
        (field.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(field.windowToken, 0)
        if (!field.hasFocus()) field.requestFocus()
        refreshPreview(host, field)
        host.panel.visibility = View.VISIBLE
        host.panel.bringToFront()
    }

    private fun createHost(context: Context, decor: ViewGroup): Host {
        val theme = ThemeManager.getColorTheme(context)
        val dark = ThemeManager.isDarkActive(context)
        val panel = LinearLayout(context).apply {
            tag = "rss_shared_number_keypad"
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 7), dp(context, 7), dp(context, 7), dp(context, 5))
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 20).toFloat()
                setColor(if (dark) Color.rgb(31, 36, 47) else Color.rgb(242, 246, 252))
                setStroke(dp(context, 1), Color.argb(45, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)))
            }
            elevation = dp(context, 60).toFloat()
            visibility = View.GONE
            isClickable = true
            isFocusable = false
        }
        val preview = TextView(context).apply {
            text = "AMOUNT  •  0"
            textSize = 12.5f
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.rss_muted))
            setPadding(dp(context, 8), 0, dp(context, 8), dp(context, 5))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val signButton = TextView(context).apply {
            text = "±"
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(theme.accent)
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 10).toFloat()
                setColor(theme.accentSoft(dark))
            }
            layoutParams = LinearLayout.LayoutParams(dp(context, 38), dp(context, 28)).apply {
                marginEnd = dp(context, 6)
            }
            isClickable = true
            isFocusable = false
            visibility = View.GONE
            contentDescription = "Toggle negative sign"
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                val target = hosts[decor]?.target ?: return@setOnClickListener
                if (!allowsSigned(target)) return@setOnClickListener
                val current = target.text?.toString().orEmpty()
                if (current.startsWith("-")) {
                    target.setText(current.removePrefix("-"))
                } else {
                    target.setText("-$current")
                }
                target.setSelection(target.text?.length ?: 0)
                hosts[decor]?.let { refreshPreview(it, target) }
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 34)).apply {
                bottomMargin = dp(context, 5)
            }
            addView(signButton)
            addView(preview, LinearLayout.LayoutParams(0, dp(context, 32), 1f))
        }
        panel.addView(header)
        val rows = listOf(listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"), listOf(".", "0", "⌫"))
        rows.forEach { labels ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, dp(context, 46)).apply { bottomMargin = dp(context, 5) }
            }
            labels.forEachIndexed { index, label ->
                val delete = label == "⌫"
                val key = TextView(context).apply {
                    text = label
                    textSize = if (delete) 21f else 20f
                    setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
                    gravity = Gravity.CENTER
                    setTextColor(
                        if (delete) theme.accent
                        else ContextCompat.getColor(context, R.color.rss_text)
                    )
                    background = GradientDrawable().apply {
                        cornerRadius = dp(context, 14).toFloat()
                        setColor(when { delete -> theme.accentSoft(dark); dark -> Color.rgb(45, 51, 64); else -> Color.WHITE })
                        setStroke(dp(context, 1), Color.argb(28, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)))
                    }
                    isClickable = true
                    isFocusable = false
                    contentDescription = if (delete) "Delete last digit" else if (label == ".") "Decimal point" else label
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { if (index > 0) marginStart = dp(context, 7) }
                    setOnClickListener {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        animate().cancel()
                        scaleX = 0.96f
                        scaleY = 0.96f
                        animate().scaleX(1f).scaleY(1f).setDuration(105L).start()
                        val target = hosts[decor]?.target ?: return@setOnClickListener
                        when (label) {
                            "⌫" -> deleteAtCursor(target)
                            "." -> if (allowsDecimal(target) && !target.text.toString().contains('.')) insert(target, ".")
                            else -> insert(target, label)
                        }
                        hosts[decor]?.let { refreshPreview(it, target) }
                    }
                }
                row.addView(key)
            }
            panel.addView(row)
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, 40))
        }
        fun actionButton(label: String, primary: Boolean, action: () -> Unit) = TextView(context).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (primary) theme.onAccent else theme.accent)
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 12).toFloat()
                setColor(if (primary) theme.accent else theme.accentSoft(dark))
            }
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { if (!primary) marginEnd = dp(context, 7) }
            isClickable = true
            isFocusable = false
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                action()
            }
        }
        actions.addView(actionButton("Clear", false) {
            hosts[decor]?.target?.let { target ->
                target.text?.clear()
                refreshPreview(hosts[decor]!!, target)
            }
        })
        actions.addView(actionButton("Done", true) {
            val target = hosts[decor]?.target
            hide(decor)
            target?.clearFocus()
        })
        panel.addView(actions)
        decor.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(context, 8); rightMargin = dp(context, 8); bottomMargin = dp(context, 8)
        })
        return Host(panel, preview, signButton)
    }

    private fun refreshPreview(host: Host, field: EditText) {
        val label = field.hint?.toString()?.takeIf { it.isNotBlank() }
            ?: field.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: "AMOUNT"
        val raw = field.text?.toString().orEmpty()
        val display = when {
            isPassword(field) -> if (raw.isEmpty()) "••••" else "•".repeat(raw.length)
            else -> raw.ifBlank { "0" }
        }
        host.signButton.visibility = if (allowsSigned(field)) View.VISIBLE else View.GONE
        host.preview.text = "${label.uppercase()}  •  $display"
    }

    private fun allowsDecimal(field: EditText) =
        (field.inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0

    private fun allowsSigned(field: EditText) =
        (field.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED) != 0

    private fun isPassword(field: EditText) =
        (field.inputType and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD

    private fun insert(field: EditText, value: String) {
        val length = field.text?.length ?: 0
        val start = field.selectionStart.coerceIn(0, length)
        val end = field.selectionEnd.coerceIn(start, length)
        field.text?.replace(start, end, value)
        field.setSelection((start + value.length).coerceAtMost(field.text?.length ?: 0))
    }

    private fun deleteAtCursor(field: EditText) {
        val length = field.text?.length ?: 0
        val start = field.selectionStart.coerceIn(0, length)
        val end = field.selectionEnd.coerceIn(start, length)
        when {
            start != end -> field.text?.delete(start, end)
            start > 0 -> field.text?.delete(start - 1, start)
        }
        field.setSelection(if (start != end) start else (start - 1).coerceAtLeast(0))
    }

    private fun hide(decor: ViewGroup) {
        hosts[decor]?.panel?.visibility = View.GONE
        hosts[decor]?.target = null
    }

    private fun dp(context: Context, value: Int) =
        (value * context.resources.displayMetrics.density).toInt()
}