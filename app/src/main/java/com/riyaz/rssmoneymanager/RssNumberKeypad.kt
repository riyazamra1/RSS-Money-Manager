package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Collections
import java.util.WeakHashMap

/**
 * Shared RSS numeric keypad. It only attaches to EditTexts whose inputType is numeric;
 * ordinary text, email and password inputs retain the Android keyboard.
 */
object RssNumberKeypad {
    private data class Host(val panel: LinearLayout, var target: EditText? = null)
    private val hosts = WeakHashMap<ViewGroup, Host>()
    private val attached = Collections.newSetFromMap(WeakHashMap<EditText, Boolean>())

    fun install(activity: Activity) {
        if (activity is AddTransactionActivity || activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        decor.post {
            if (!activity.isFinishing && !activity.isDestroyed) scan(decor)
        }
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            if (!activity.isFinishing && !activity.isDestroyed) scan(decor)
        }
    }

    /** Explicit hook for numeric inputs created inside dialogs or bottom sheets. */
    fun attach(field: EditText) {
        if (!isNumeric(field) || !attached.add(field)) return
        field.showSoftInputOnFocus = false
        field.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) show(view as EditText)
        }
        field.setOnClickListener { show(field) }
    }

    private fun scan(view: View) {
        if (view is EditText) {
            attach(view)
        } else if (view is ViewGroup) {
            for (index in 0 until view.childCount) scan(view.getChildAt(index))
        }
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
        host.panel.visibility = View.VISIBLE
        host.panel.bringToFront()
    }

    private fun createHost(context: Context, decor: ViewGroup): Host {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 31, 43))
                cornerRadius = dp(context, 18).toFloat()
            }
            elevation = dp(context, 18).toFloat()
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }
        val header = TextView(context).apply {
            text = "RSS NUMBER KEYPAD"
            setTextColor(Color.rgb(190, 200, 215))
            textSize = 10f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(context, 5))
        }
        panel.addView(header, LinearLayout.LayoutParams(-1, dp(context, 20)))
        val rows = listOf(
            listOf("1", "2", "3", "⌫"),
            listOf("4", "5", "6", "−"),
            listOf("7", "8", "9", "."),
            listOf("Done", "0", "00", "✓")
        )
        rows.forEach { labels ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            labels.forEach { label ->
                val key = TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = if (label == "Done" || label == "✓") 13f else 18f
                    setTextColor(if (label == "Done" || label == "✓") Color.rgb(25, 31, 43) else Color.WHITE)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(context, 9).toFloat()
                        setColor(if (label == "Done" || label == "✓") Color.rgb(255, 205, 55) else Color.rgb(53, 63, 80))
                    }
                    isClickable = true
                    isFocusable = false
                    setOnClickListener {
                        val target = hosts[decor]?.target ?: return@setOnClickListener
                        when (label) {
                            "Done", "✓" -> hide(decor)
                            "⌫" -> deleteBeforeCursor(target)
                            "−" -> toggleMinus(target)
                            "." -> if (allowsDecimal(target) && !target.text.toString().contains('.')) insert(target, ".")
                            else -> insert(target, label)
                        }
                    }
                }
                val lp = LinearLayout.LayoutParams(0, dp(context, 43), 1f).apply {
                    marginStart = dp(context, 3); marginEnd = dp(context, 3)
                    topMargin = dp(context, 3); bottomMargin = dp(context, 3)
                }
                row.addView(key, lp)
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val params = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(context, 8); rightMargin = dp(context, 8)
            bottomMargin = dp(context, 8)
        }
        decor.addView(panel, params)
        return Host(panel)
    }

    private fun allowsDecimal(field: EditText): Boolean =
        (field.inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0

    private fun insert(field: EditText, value: String) {
        val start = field.selectionStart.coerceAtLeast(0)
        val end = field.selectionEnd.coerceAtLeast(start)
        field.text?.replace(start, end, value)
        field.setSelection((start + value.length).coerceAtMost(field.text?.length ?: 0))
    }

    private fun deleteBeforeCursor(field: EditText) {
        val start = field.selectionStart.coerceAtLeast(0)
        val end = field.selectionEnd.coerceAtLeast(start)
        if (start != end) {
            field.text?.delete(start, end)
            field.setSelection(start)
        } else if (start > 0) {
            field.text?.delete(start - 1, start)
            field.setSelection(start - 1)
        }
    }

    private fun toggleMinus(field: EditText) {
        if ((field.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED) == 0) return
        val current = field.text?.toString().orEmpty()
        if (current.startsWith("-")) {
            field.text?.delete(0, 1)
            field.setSelection(field.text?.length ?: 0)
        } else {
            field.text?.insert(0, "-")
            field.setSelection(field.text?.length ?: 0)
        }
    }

    private fun hide(decor: ViewGroup) {
        hosts[decor]?.panel?.visibility = View.GONE
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
