package com.riyaz.rssmoneymanager

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

/** Full-screen HSV colour wheel used by wallet and category editors. */
object ColorWheelPicker {
    fun show(activity: Activity, initialColor: Int, existingThemeId: String? = null, onApply: (Int) -> Unit) {
        showWithOptions(
            activity = activity,
            initialColor = initialColor,
            existingThemeId = existingThemeId,
            showNameInput = false,
            initialName = ""
        ) { color, _ -> onApply(color) }
    }

    fun showWithOptions(
        activity: Activity,
        initialColor: Int,
        existingThemeId: String? = null,
        showNameInput: Boolean = false,
        initialName: String = "",
        onApply: (Int, String) -> Unit
    ) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val page = FrameLayout(activity).apply {
            tag = "rss_fullscreen_color_wheel"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 140f
            isClickable = true
            isFocusable = true
        }
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
        var backCallback: OnBackPressedCallback? = null
        fun close() {
            backCallback?.remove()
            backCallback = null
            root.removeView(page)
        }

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(54))
        }
        header.addView(TextView(activity).apply {
            text = "‹"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(44), -1)
            setOnClickListener { close() }
        })
        header.addView(TextView(activity).apply {
            text = if (existingThemeId == null) "Custom Colour" else "Edit Custom Colour"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        column.addView(header)

        val pickerTheme = ThemeManager.getColorTheme(activity)
        val hsv = FloatArray(3)
        Color.colorToHSV(initialColor, hsv)
        var selectedColor = initialColor
        val preview = TextView(activity).apply {
            text = "Selected colour     #${Integer.toHexString(initialColor).uppercase().takeLast(6)}"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(if (ColorUtils.calculateLuminance(initialColor) < 0.45f) Color.WHITE else Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12); bottomMargin = dp(18) }
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(initialColor)
            }
        }
        column.addView(preview)

        var nameField: EditText? = null
        if (showNameInput) {
            column.addView(TextView(activity).apply {
                text = "Custom theme name"
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setPadding(0, 0, 0, dp(6))
            })
            nameField = EditText(activity).apply {
                tag = "color_wheel_theme_name_input"
                setSingleLine(true)
                hint = "e.g. Emerald Dusk"
                setText(initialName)
                textSize = 15f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(ContextCompat.getColor(activity, R.color.rss_surface))
                    setStroke(dp(1), ContextCompat.getColor(activity, R.color.rss_card_border))
                }
            }
            column.addView(nameField)
        }

        var wheel: ColorWheelView? = null
        var hexInput: EditText? = null
        val rgbInputs = mutableListOf<EditText>()
        var syncingInputs = false

        fun updateColor() {
            selectedColor = Color.HSVToColor(hsv)
            preview.text = "Selected colour     #${Integer.toHexString(selectedColor).uppercase().takeLast(6)}"
            preview.setTextColor(if (ColorUtils.calculateLuminance(selectedColor) < 0.45f) Color.WHITE else Color.BLACK)
            preview.background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(selectedColor)
            }
            syncingInputs = true
            hexInput?.let { input ->
                val formatted = String.format("#%06X", 0xFFFFFF and selectedColor)
                if (input.text.toString() != formatted) {
                    input.setText(formatted)
                    input.setSelection(input.text.length)
                }
            }
            val channels = listOf(Color.red(selectedColor), Color.green(selectedColor), Color.blue(selectedColor))
            rgbInputs.forEachIndexed { index, input ->
                val value = channels[index].toString()
                if (input.text.toString() != value) input.setText(value)
            }
            syncingInputs = false
            wheel?.setSelection(hsv[0], hsv[1], hsv[2])
        }

        val colorWheel = ColorWheelView(activity, hsv[0], hsv[1], hsv[2]) { hue, saturation ->
            hsv[0] = hue
            hsv[1] = saturation
            updateColor()
        }.apply {
            tag = "color_wheel_view"
        }
        wheel = colorWheel
        // Scale the picker for modern phone displays instead of forcing a small
        // fixed 292dp wheel. Keep enough side space for narrow devices.
        val wheelSize = minOf(dp(360), activity.resources.displayMetrics.widthPixels - dp(40))
            .coerceAtLeast(dp(240))
        column.addView(colorWheel, LinearLayout.LayoutParams(wheelSize, wheelSize).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(16)
        })

        column.addView(TextView(activity).apply {
            text = "Brightness"
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        val brightness = SeekBar(activity).apply {
            max = 100
            progress = (hsv[2] * 100).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(pickerTheme.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(pickerTheme.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    // Programmatic progress updates from HEX/RGB entry must not
                    // overwrite the colour currently being entered.
                    if (!fromUser) return
                    hsv[2] = (progress / 100f).coerceIn(0f, 1f)
                    updateColor()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        column.addView(brightness)

        column.addView(TextView(activity).apply {
            text = "HEX colour code"
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(0, dp(12), 0, dp(6))
        })
        val hexField = EditText(activity).apply {
            setSingleLine(true)
            hint = "#RRGGBB"
            setText(String.format("#%06X", 0xFFFFFF and initialColor))
            textSize = 16f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.rss_surface))
                setStroke(dp(1), ContextCompat.getColor(activity, R.color.rss_card_border))
            }
        }
        hexInput = hexField
        column.addView(hexField)
        hexField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (syncingInputs) return
                val value = s?.toString()?.trim()?.removePrefix("#") ?: return
                if (value.length == 6 && value.all { it.digitToIntOrNull(16) != null }) {
                    val parsed = runCatching { Color.parseColor("#$value") }.getOrNull() ?: return
                    Color.colorToHSV(parsed, hsv)
                    selectedColor = parsed
                    brightness.progress = (hsv[2] * 100).toInt()
                    updateColor()
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        column.addView(TextView(activity).apply {
            text = "RGB values"
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(0, dp(12), 0, dp(6))
        })
        val rgbRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("R", "G", "B").forEachIndexed { index, channel ->
            val field = EditText(activity).apply {
                hint = channel
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(ContextCompat.getColor(activity, R.color.rss_surface))
                    setStroke(dp(1), ContextCompat.getColor(activity, R.color.rss_card_border))
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    if (index > 0) marginStart = dp(8)
                }
            }
            rgbInputs.add(field)
            rgbRow.addView(field)
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (syncingInputs || rgbInputs.size != 3) return
                    val values = rgbInputs.map { it.text.toString().toIntOrNull() ?: return }
                    if (values.all { it in 0..255 }) {
                        selectedColor = Color.rgb(values[0], values[1], values[2])
                        Color.colorToHSV(selectedColor, hsv)
                        brightness.progress = (hsv[2] * 100).toInt()
                        updateColor()
                    }
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        column.addView(rgbRow)
        updateColor()

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(18) }
        }
        actions.addView(TextView(activity).apply {
            text = "Cancel"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            setOnClickListener { close() }
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(ContextCompat.getColor(activity, R.color.rss_surface)) }
        })
        actions.addView(TextView(activity).apply {
            text = if (showNameInput) "Save as New Theme" else "Apply"
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(10) }
            setOnClickListener {
                val raw = hexField.text.toString().trim().removePrefix("#")
                val finalColor = if (raw.length == 6 && raw.all { it.digitToIntOrNull(16) != null }) {
                    runCatching { Color.parseColor("#$raw") }.getOrDefault(selectedColor)
                } else selectedColor
                val enteredName = nameField?.text?.toString()?.trim().orEmpty()
                onApply(finalColor, enteredName)
                close()
            }
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(pickerTheme.accent) }
        })
        column.addView(actions)

        val scroll = android.widget.ScrollView(activity).apply { isFillViewport = true; addView(column) }
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        (activity as? AppCompatActivity)?.let { host ->
            backCallback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() { close() }
            }.also { host.onBackPressedDispatcher.addCallback(host, it) }
        }
    }

    private class ColorWheelView(
        context: Activity,
        hue: Float,
        saturation: Float,
        brightness: Float,
        private val onColorSelected: (Float, Float) -> Unit
    ) : View(context) {
        init { isClickable = true; isFocusable = true }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private var bitmap: Bitmap? = null
        private var selectedHue = hue
        private var selectedSaturation = saturation
        private var value = brightness
        private var wheelRect = RectF()

        fun setSelection(hue: Float, saturation: Float, brightness: Float) {
            val brightnessChanged = value != brightness
            selectedHue = hue
            selectedSaturation = saturation
            value = brightness
            if (brightnessChanged && width > 0 && height > 0) rebuildBitmap(bitmap?.width ?: min(width, height).coerceAtMost(420))
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val displaySize = min(w, h).coerceAtLeast(1)
            wheelRect = RectF((w - displaySize) / 2f, (h - displaySize) / 2f, (w + displaySize) / 2f, (h + displaySize) / 2f)
            rebuildBitmap(displaySize.coerceAtMost(420))
        }

        private fun rebuildBitmap(size: Int) {
            val pixels = IntArray(size * size)
            val center = (size - 1) / 2f
            val radius = center
            for (y in 0 until size) for (x in 0 until size) {
                val dx = x - center
                val dy = y - center
                val distance = sqrt(dx * dx + dy * dy)
                val index = y * size + x
                if (distance <= radius) {
                    val hue = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0 + 90.0) % 360.0).toFloat()
                    val sat = (distance / radius).coerceIn(0f, 1f)
                    pixels[index] = Color.HSVToColor(floatArrayOf(hue, sat, value))
                } else pixels[index] = Color.TRANSPARENT
            }
            bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (bitmap == null) rebuildBitmap(min(width, height).coerceAtLeast(1).coerceAtMost(420))
            bitmap?.let { canvas.drawBitmap(it, null, wheelRect, paint) }
            val centerX = wheelRect.centerX()
            val centerY = wheelRect.centerY()
            val radius = wheelRect.width() / 2f
            val angle = Math.toRadians((selectedHue - 90f).toDouble())
            val markerRadius = selectedSaturation * radius
            val x = centerX + kotlin.math.cos(angle).toFloat() * markerRadius
            val y = centerY + kotlin.math.sin(angle).toFloat() * markerRadius
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f * resources.displayMetrics.density
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, 10f * resources.displayMetrics.density, paint)
            paint.strokeWidth = 2f * resources.displayMetrics.density
            paint.color = Color.BLACK
            canvas.drawCircle(x, y, 10f * resources.displayMetrics.density, paint)
            paint.style = Paint.Style.FILL
        }

        private var trackingSelection = false

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val radius = wheelRect.width() / 2f
                    if (radius <= 0f) return false
                    // Capture the gesture anywhere inside the wheel's touch area.
                    // Clamp selection to the circular edge instead of ignoring a touch
                    // that lands a few pixels outside the bitmap.
                    trackingSelection = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    updateSelectionFromTouch(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!trackingSelection) return false
                    updateSelectionFromTouch(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (trackingSelection) updateSelectionFromTouch(event.x, event.y)
                    trackingSelection = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    trackingSelection = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                else -> return trackingSelection
            }
        }

        private fun updateSelectionFromTouch(touchX: Float, touchY: Float) {
            val radius = wheelRect.width() / 2f
            if (radius <= 0f) return
            val dx = touchX - wheelRect.centerX()
            val dy = touchY - wheelRect.centerY()
            val distance = sqrt(dx * dx + dy * dy)
            // Keep a drag that starts inside the wheel active at its edge rather
            // than dropping the final colour when the finger slips outside.
            val boundedDistance = distance.coerceAtMost(radius)
            val angle = atan2(dy.toDouble(), dx.toDouble())
            selectedHue = ((Math.toDegrees(angle) + 360.0 + 90.0) % 360.0).toFloat()
            selectedSaturation = (boundedDistance / radius).coerceIn(0f, 1f)
            onColorSelected(selectedHue, selectedSaturation)
            invalidate()
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
