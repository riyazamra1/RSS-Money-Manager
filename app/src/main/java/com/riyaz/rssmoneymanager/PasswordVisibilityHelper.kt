package com.riyaz.rssmoneymanager

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.HideReturnsTransformationMethod
import android.text.method.TransformationMethod
import android.view.View
import android.widget.EditText
import android.widget.ImageView

/**
 * Password helper that:
 * 1. Supports toggling between hidden and visible password text via an eye button.
 * 2. When hidden, ALWAYS reveals the single most recently typed character until either
 *    the next character is typed OR [REVEAL_DURATION_MS] elapses (independent of system settings).
 */
class PasswordFieldController(
    private val editText: EditText,
    private val toggleButton: ImageView
) {
    private val handler = Handler(Looper.getMainLooper())
    private var isVisible = false
    private var revealedIndex = -1
    private var lastTextLength = 0
    private val maskRunnable = Runnable {
        if (revealedIndex != -1) {
            revealedIndex = -1
            refreshTransformation()
        }
    }

    private val transformationMethod = object : TransformationMethod {
        override fun getTransformation(source: CharSequence, view: View): CharSequence {
            return MaskedCharSequence(source)
        }

        override fun onFocusChanged(
            view: View?,
            sourceText: CharSequence?,
            focused: Boolean,
            direction: Int,
            previouslyFocusedRect: Rect?
        ) {
            if (!focused && revealedIndex != -1) {
                hideRevealedCharNow()
            }
        }
    }

    private inner class MaskedCharSequence(private val source: CharSequence) : CharSequence {
        override val length: Int get() = source.length

        override fun get(index: Int): Char {
            return if (index == revealedIndex && index in 0 until source.length) {
                source[index]
            } else {
                MASK_CHAR
            }
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
            val sb = StringBuilder(endIndex - startIndex)
            for (i in startIndex until endIndex) {
                sb.append(get(i))
            }
            return sb.toString()
        }

        override fun toString(): String = subSequence(0, length).toString()
    }

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (isVisible) {
                lastTextLength = s?.length ?: 0
                return
            }
            handler.removeCallbacks(maskRunnable)
            val previousRevealed = revealedIndex
            val newLen = s?.length ?: 0
            if (count == 1 && newLen > lastTextLength) {
                // Newly typed single character: reveal it immediately (masking any previous one)
                revealedIndex = start
                handler.postDelayed(maskRunnable, REVEAL_DURATION_MS)
            } else {
                // Deletion, paste of multiple characters, or clear: mask everything immediately
                revealedIndex = -1
            }
            lastTextLength = newLen
            if (previousRevealed != -1 && previousRevealed != revealedIndex) {
                editText.post {
                    if (!isVisible) refreshTransformation()
                }
            }
        }

        override fun afterTextChanged(s: Editable?) = Unit
    }

    init {
        // Keep password input flags without auto-suggest/autocorrect
        editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        editText.addTextChangedListener(watcher)
        applyVisibilityState()

        toggleButton.setOnClickListener {
            setPasswordVisible(!isVisible)
        }
    }

    fun isPasswordVisible(): Boolean = isVisible

    fun currentRevealedIndex(): Int = revealedIndex

    fun setPasswordVisible(visible: Boolean) {
        if (isVisible == visible) return
        isVisible = visible
        handler.removeCallbacks(maskRunnable)
        revealedIndex = -1
        applyVisibilityState()
    }

    fun resetToHidden() {
        isVisible = false
        handler.removeCallbacks(maskRunnable)
        revealedIndex = -1
        lastTextLength = editText.text?.length ?: 0
        applyVisibilityState()
    }

    fun hideRevealedCharNow() {
        handler.removeCallbacks(maskRunnable)
        if (revealedIndex != -1) {
            revealedIndex = -1
            refreshTransformation()
        }
    }

    fun release() {
        handler.removeCallbacks(maskRunnable)
        editText.removeTextChangedListener(watcher)
    }

    private fun applyVisibilityState() {
        val selStart = editText.selectionStart.coerceAtLeast(0)
        val selEnd = editText.selectionEnd.coerceAtLeast(0)
        val typeface = editText.typeface
        editText.transformationMethod = if (isVisible) {
            HideReturnsTransformationMethod.getInstance()
        } else {
            transformationMethod
        }
        editText.typeface = typeface
        val maxLen = editText.text?.length ?: 0
        editText.setSelection(selStart.coerceAtMost(maxLen), selEnd.coerceAtMost(maxLen))

        toggleButton.setImageResource(if (isVisible) R.drawable.ic_eye_off else R.drawable.ic_eye)
        toggleButton.contentDescription = if (isVisible) "Hide password" else "Show password"
    }

    private fun refreshTransformation() {
        if (isVisible) return
        val selStart = editText.selectionStart.coerceAtLeast(0)
        val selEnd = editText.selectionEnd.coerceAtLeast(0)
        val typeface = editText.typeface
        // Re-assign transformationMethod so TextView immediately re-renders the masked character
        editText.transformationMethod = null
        editText.transformationMethod = transformationMethod
        editText.typeface = typeface
        val maxLen = editText.text?.length ?: 0
        editText.setSelection(selStart.coerceAtMost(maxLen), selEnd.coerceAtMost(maxLen))
    }

    companion object {
        const val MASK_CHAR: Char = '\u2022'
        const val REVEAL_DURATION_MS: Long = 1500L
    }
}
