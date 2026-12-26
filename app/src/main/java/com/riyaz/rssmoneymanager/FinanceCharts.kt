package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Clean line trend chart with dashed horizontal gridlines, average reference line,
 * orange line path, and hollow circular data points matching the Reports reference screen.
 */
class TrendLineChartView(context: Context) : View(context) {
    private var points: List<Pair<String, Double>> = emptyList()
    private var averageValue: Double = 0.0

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3E5D0")
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
    }
    private val baseAxisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2C98A")
        strokeWidth = dp(1.2f)
    }
    private val avgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6A23C")
        strokeWidth = dp(1.2f)
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E8832A")
        strokeWidth = dp(2.2f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E8832A")
        strokeWidth = dp(2f)
        style = Paint.Style.STROKE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A92A0")
        textSize = sp(11f)
    }

    fun setData(data: List<Pair<String, Double>>, avg: Double) {
        points = data
        averageValue = avg
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val theme = ThemeManager.getColorTheme(context)
        val isDark = ThemeManager.isDarkActive(context)
        gridPaint.color = ContextCompat.getColor(context, R.color.rss_card_border)
        baseAxisPaint.color = theme.accentSoft(isDark)
        avgPaint.color = theme.accent
        linePaint.color = theme.accentDark
        dotStrokePaint.color = theme.accentDark
        dotFillPaint.color = ContextCompat.getColor(context, R.color.rss_surface)
        labelPaint.color = ContextCompat.getColor(context, R.color.rss_muted)

        val padLeft = dp(40f)
        val padRight = dp(14f)
        val padTop = dp(14f)
        val padBottom = dp(24f)
        val chartW = (w - padLeft - padRight).coerceAtLeast(1f)
        val chartH = (h - padTop - padBottom).coerceAtLeast(1f)

        val rawMax = max(points.maxOfOrNull { it.second } ?: 0.0, averageValue)
        val maxVal = if (rawMax <= 0.0) 100.0 else rawMax * 1.18

        // Horizontal dashed grid lines + Y labels (5 steps)
        val steps = 4
        labelPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..steps) {
            val fraction = i.toFloat() / steps
            val y = padTop + chartH * (1f - fraction)
            val valAtLine = maxVal * fraction
            val text = if (valAtLine >= 1000) String.format("%.1fk", valAtLine / 1000.0) else valAtLine.toInt().toString()
            canvas.drawText(text, padLeft - dp(8f), y + dp(4f), labelPaint)
            if (i == 0) {
                canvas.drawLine(padLeft, y, w - padRight, y, baseAxisPaint)
            } else {
                canvas.drawLine(padLeft, y, w - padRight, y, gridPaint)
            }
        }

        if (points.isEmpty()) {
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("Add transactions to see daily trend", padLeft + chartW / 2f, padTop + chartH / 2f, labelPaint)
            return
        }

        // Average dashed line
        if (averageValue > 0.0) {
            val avgY = padTop + chartH * (1f - (averageValue / maxVal).toFloat()).coerceIn(0f, 1f)
            canvas.drawLine(padLeft, avgY, w - padRight, avgY, avgPaint)
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(String.format("%.2f", averageValue), padLeft + dp(2f), avgY - dp(4f), labelPaint)
        }

        // Line path + X labels
        val path = Path()
        val coords = mutableListOf<Pair<Float, Float>>()
        val n = points.size
        labelPaint.textAlign = Paint.Align.CENTER
        points.forEachIndexed { idx, (label, value) ->
            val x = if (n == 1) padLeft + chartW / 2f else padLeft + chartW * (idx.toFloat() / (n - 1))
            val y = padTop + chartH * (1f - (value / maxVal).toFloat()).coerceIn(0f, 1f)
            coords.add(x to y)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            canvas.drawText(label, x, h - dp(4f), labelPaint)
        }

        canvas.drawPath(path, linePaint)
        val radius = dp(3.5f)
        coords.forEach { (x, y) ->
            canvas.drawCircle(x, y, radius, dotFillPaint)
            canvas.drawCircle(x, y, radius, dotStrokePaint)
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}

/**
 * Multi-color pie chart with outer percentage callout labels matching Category Ranking reference.
 */
class CategoryPieChartView(context: Context) : View(context) {
    data class Slice(val label: String, val value: Double, val color: Int)

    private var slices: List<Slice> = emptyList()
    var onSliceClick: ((String) -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4B5563")
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#ECEEF2")
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    fun setSlices(data: List<Slice>) {
        slices = data.filter { it.value > 0.0 }
        isClickable = onSliceClick != null && slices.isNotEmpty()
        invalidate()
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        val listener = onSliceClick ?: return super.onTouchEvent(event)
        if (slices.isEmpty()) return super.onTouchEvent(event)
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }
            android.view.MotionEvent.ACTION_UP -> {
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (dx <= touchSlop && dy <= touchSlop) {
                    val cx = width / 2f
                    val cy = height / 2f
                    val radius = (min(width, height) / 2f) - dp(28f)
                    val dist = kotlin.math.hypot((event.x - cx).toDouble(), (event.y - cy).toDouble())
                    if (radius > 0f && dist <= radius) {
                        var deg = Math.toDegrees(kotlin.math.atan2((event.y - cy).toDouble(), (event.x - cx).toDouble()))
                        if (deg < 0) deg += 360.0
                        val total = slices.sumOf { it.value }
                        if (total > 0.0) {
                            var acc = 0.0
                            for (slice in slices) {
                                val sweep = (slice.value / total) * 360.0
                                if (deg >= acc && deg <= acc + sweep) {
                                    listener(slice.label)
                                    performClick()
                                    return true
                                }
                                acc += sweep
                            }
                        }
                    }
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (min(width, height) / 2f) - dp(28f)
        if (radius <= 0f) return

        textPaint.color = ContextCompat.getColor(context, R.color.rss_muted)
        emptyPaint.color = ContextCompat.getColor(context, R.color.rss_card_border)

        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        val total = slices.sumOf { it.value }
        if (total <= 0.0) {
            canvas.drawCircle(cx, cy, radius, emptyPaint)
            canvas.drawText("No data yet", cx, cy + dp(4f), textPaint)
            return
        }

        var startAngle = 0f
        slices.forEach { slice ->
            val sweep = ((slice.value / total) * 360.0).toFloat()
            slicePaint.color = slice.color
            canvas.drawArc(rect, startAngle, sweep, true, slicePaint)

            val pct = (slice.value / total) * 100.0
            if (pct >= 3.5) {
                val midRad = Math.toRadians((startAngle + sweep / 2f).toDouble())
                val labelR = radius + dp(18f)
                val lx = (cx + labelR * cos(midRad)).toFloat()
                val ly = (cy + labelR * sin(midRad)).toFloat() + dp(4f)
                canvas.drawText(String.format("%.1f%%", pct), lx, ly, textPaint)
            }
            startAngle += sweep
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}

/**
 * Circular budget progress ring matching Smart Budgets reference screen.
 */
class BudgetRingView(context: Context) : View(context) {
    private var percent: Int = 0
    private var centerText: String = "0%"
    private var progressColor: Int = Color.parseColor("#FFD93D")

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EFEFEF")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E1F22")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var isOverBudget: Boolean = false

    fun setProgress(pct: Int, label: String? = null, overBudget: Boolean = false) {
        percent = pct.coerceIn(0, 100)
        centerText = label ?: "$percent%"
        isOverBudget = overBudget
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val stroke = (size * 0.13f).coerceAtLeast(dp(5f))
        trackPaint.color = ContextCompat.getColor(context, R.color.rss_card_border)
        trackPaint.strokeWidth = stroke
        progressPaint.strokeWidth = stroke
        progressPaint.color = if (isOverBudget) {
            ContextCompat.getColor(context, R.color.rss_expense)
        } else {
            ThemeManager.getColorTheme(context).accent
        }
        textPaint.color = ContextCompat.getColor(context, R.color.rss_text)

        val pad = stroke / 2f + dp(2f)
        val rect = RectF(pad, pad, width - pad, height - pad)
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        val sweep = (percent / 100f) * 360f
        if (sweep > 0f) {
            canvas.drawArc(rect, -90f, sweep, false, progressPaint)
        }

        if (centerText.isNotEmpty()) {
            textPaint.textSize = (size * 0.21f).coerceIn(sp(11f), sp(18f))
            val y = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(centerText, width / 2f, y, textPaint)
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}

/**
 * Monthly vertical bar chart matching Smart Budgets bottom card.
 */
class BudgetBarChartView(context: Context) : View(context) {
    data class Bar(val label: String, val spent: Double, val limit: Double)

    private var bars: List<Bar> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3E5D0")
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
    }
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2C98A")
        strokeWidth = dp(1.2f)
    }
    private val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FEE8A6")
        style = Paint.Style.FILL
    }
    private val normalBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FBBF24")
        style = Paint.Style.FILL
    }
    private val overBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EA7C24")
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A92A0")
        textSize = sp(11f)
    }

    fun setBars(data: List<Bar>) {
        bars = data
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val theme = ThemeManager.getColorTheme(context)
        val isDark = ThemeManager.isDarkActive(context)
        gridPaint.color = ContextCompat.getColor(context, R.color.rss_card_border)
        basePaint.color = ContextCompat.getColor(context, R.color.rss_card_border)
        limitPaint.color = theme.accentSoft(isDark)
        normalBarPaint.color = theme.accent
        overBarPaint.color = ContextCompat.getColor(context, R.color.rss_expense)
        labelPaint.color = ContextCompat.getColor(context, R.color.rss_muted)

        val padLeft = dp(42f)
        val padRight = dp(12f)
        val padTop = dp(12f)
        val padBottom = dp(24f)
        val chartW = (w - padLeft - padRight).coerceAtLeast(1f)
        val chartH = (h - padTop - padBottom).coerceAtLeast(1f)

        val maxVal = max(bars.maxOfOrNull { max(it.spent, it.limit) } ?: 0.0, 100.0) * 1.15

        labelPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..4) {
            val frac = i / 4f
            val y = padTop + chartH * (1f - frac)
            val v = (maxVal * frac).toInt()
            canvas.drawText(v.toString(), padLeft - dp(8f), y + dp(4f), labelPaint)
            if (i == 0) canvas.drawLine(padLeft, y, w - padRight, y, basePaint)
            else canvas.drawLine(padLeft, y, w - padRight, y, gridPaint)
        }

        if (bars.isEmpty()) return
        val slotW = chartW / bars.size
        val barW = min(dp(18f), slotW * 0.48f)
        val corner = dp(5f)
        val bottomY = padTop + chartH

        labelPaint.textAlign = Paint.Align.CENTER
        bars.forEachIndexed { idx, bar ->
            val cx = padLeft + slotW * idx + slotW / 2f
            val left = cx - barW / 2f
            val right = cx + barW / 2f

            if (bar.limit > 0.0) {
                val limitH = ((bar.limit / maxVal).toFloat().coerceIn(0f, 1f)) * chartH
                canvas.drawRoundRect(RectF(left, bottomY - limitH, right, bottomY), corner, corner, limitPaint)
            }
            if (bar.spent > 0.0) {
                val spentH = ((bar.spent / maxVal).toFloat().coerceIn(0f, 1f)) * chartH
                val paint = if (bar.limit > 0.0 && bar.spent >= bar.limit) overBarPaint else normalBarPaint
                canvas.drawRoundRect(RectF(left, bottomY - spentH, right, bottomY), corner, corner, paint)
            }
            canvas.drawText(bar.label, cx, h - dp(4f), labelPaint)
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}

/**
 * Hollow Donut Chart with center summary text ("Expense" / "-Rs ...") and optional outer
 * radial callout leader lines matching Structure & Statistic screenshots.
 */
class DonutChartView(context: Context) : View(context) {
    private var slices: List<CategoryPieChartView.Slice> = emptyList()
    private var centerTitle: String = "Expense"
    private var centerAmount: String = "Rs 0"
    private var showCallouts: Boolean = false

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val leaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.4f)
        strokeCap = Paint.Cap.ROUND
    }
    private val calloutTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(11.5f)
        isFakeBoldText = false
    }
    private val centerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val centerAmountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val rect = RectF()

    fun setData(
        data: List<CategoryPieChartView.Slice>,
        title: String,
        amountLabel: String,
        withCallouts: Boolean = false
    ) {
        slices = data.filter { it.value > 0.0 }
        centerTitle = title
        centerAmount = amountLabel
        showCallouts = withCallouts
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(context, R.color.rss_card_border)

        holePaint.color = surfaceColor
        trackPaint.color = borderColor

        val cx = w / 2f
        val cy = h / 2f
        val margin = if (showCallouts) dp(54f) else dp(8f)
        val outerR = ((min(w, h) / 2f) - margin).coerceAtLeast(dp(36f))
        val innerR = outerR * 0.62f

        rect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        val total = slices.sumOf { it.value }

        if (total <= 0.0) {
            canvas.drawCircle(cx, cy, outerR, trackPaint)
            canvas.drawCircle(cx, cy, innerR, holePaint)
        } else {
            var startAngle = -90f
            val placedLabelYsRight = mutableListOf<Float>()
            val placedLabelYsLeft = mutableListOf<Float>()

            slices.forEachIndexed { idx, slice ->
                val sweep = ((slice.value / total) * 360.0).toFloat()
                arcPaint.color = slice.color
                canvas.drawArc(rect, startAngle, sweep, true, arcPaint)

                val pct = (slice.value / total) * 100.0
                if (showCallouts && (pct >= 1.5 || idx < 6)) {
                    val midDeg = startAngle + sweep / 2f
                    val midRad = Math.toRadians(midDeg.toDouble())
                    val cosA = cos(midRad).toFloat()
                    val sinA = sin(midRad).toFloat()
                    val dotR = outerR + dp(4f)
                    val dotX = cx + dotR * cosA
                    val dotY = cy + dotR * sinA

                    val elbowR = outerR + dp(16f)
                    val elbowX = cx + elbowR * cosA
                    var elbowY = cy + elbowR * sinA

                    val isRight = cosA >= 0f
                    val existing = if (isRight) placedLabelYsRight else placedLabelYsLeft
                    val minGap = sp(13f)
                    while (existing.any { kotlin.math.abs(it - elbowY) < minGap }) {
                        elbowY += if (elbowY < cy) -minGap else minGap
                    }
                    existing.add(elbowY)

                    val endX = if (isRight) elbowX + dp(14f) else elbowX - dp(14f)
                    leaderPaint.color = slice.color
                    arcPaint.color = slice.color
                    canvas.drawCircle(dotX, dotY, dp(2.4f), arcPaint)
                    canvas.drawLine(dotX, dotY, elbowX, elbowY, leaderPaint)
                    canvas.drawLine(elbowX, elbowY, endX, elbowY, leaderPaint)

                    calloutTextPaint.color = slice.color
                    calloutTextPaint.textAlign = if (isRight) Paint.Align.LEFT else Paint.Align.RIGHT
                    val textX = if (isRight) endX + dp(4f) else endX - dp(4f)
                    val textY = elbowY + sp(4f)
                    canvas.drawText(String.format("%.1f%%", pct), textX, textY, calloutTextPaint)
                }

                startAngle += sweep
            }
            canvas.drawCircle(cx, cy, innerR, holePaint)
        }

        centerTitlePaint.color = mutedColor
        centerTitlePaint.textSize = (innerR * 0.24f).coerceIn(sp(11f), sp(14f))
        centerAmountPaint.color = textColor
        var amtSize = (innerR * 0.27f).coerceIn(sp(12f), sp(16f))
        centerAmountPaint.textSize = amtSize
        val maxTextWidth = innerR * 1.75f
        while (centerAmountPaint.measureText(centerAmount) > maxTextWidth && amtSize > sp(9.5f)) {
            amtSize -= sp(0.8f)
            centerAmountPaint.textSize = amtSize
        }

        canvas.drawText(centerTitle, cx, cy - dp(4f), centerTitlePaint)
        canvas.drawText(centerAmount, cx, cy + amtSize + dp(2f), centerAmountPaint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}

/**
 * Compact circular goal progress ring ("0%", "70%", "93%") matching the Wallet hub GOAL list.
 */
class CircularPercentRingView(context: Context) : View(context) {
    private var percent: Int = 0
    private var ringColor: Int = Color.parseColor("#0D8BFF")

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    fun setPercent(pct: Int, accentColor: Int = Color.parseColor("#0D8BFF")) {
        percent = pct.coerceIn(0, 100)
        ringColor = accentColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val stroke = dp(3.5f)
        trackPaint.strokeWidth = stroke
        trackPaint.color = Color.parseColor("#E5E7EB")
        arcPaint.strokeWidth = stroke
        arcPaint.color = ringColor

        val pad = stroke / 2f + dp(2f)
        val rect = RectF(pad, pad, width - pad, height - pad)
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        if (percent > 0) {
            canvas.drawArc(rect, -90f, (percent / 100f) * 360f, false, arcPaint)
        }
        textPaint.color = ringColor
        textPaint.textSize = (size * 0.27f).coerceIn(sp(10f), sp(13f))
        val y = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("$percent%", width / 2f, y, textPaint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}

/**
 * Clean vector empty-search illustration (analytics card + pie + bars + magnifying glass)
 * matching Search empty state screenshot.
 */
class EmptySearchIllustrationView(context: Context) : View(context) {
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F3F5") }
    private val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E1F22")
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val unit = min(w, h) / 140f

        canvas.drawCircle(cx, cy, 56f * unit, blobPaint)

        // Document / dashboard card
        val cardRect = RectF(cx - 46f * unit, cy - 34f * unit, cx + 44f * unit, cy + 28f * unit)
        canvas.drawRoundRect(cardRect, 8f * unit, 8f * unit, cardFillPaint)
        canvas.drawRoundRect(cardRect, 8f * unit, 8f * unit, strokePaint)

        // Pie circle inside card
        val pieRect = RectF(cx - 38f * unit, cy - 18f * unit, cx - 2f * unit, cy + 18f * unit)
        fillPaint.color = Color.parseColor("#FB8C00")
        canvas.drawArc(pieRect, 90f, 180f, true, fillPaint)
        fillPaint.color = Color.parseColor("#EF5350")
        canvas.drawArc(pieRect, 270f, 90f, true, fillPaint)
        fillPaint.color = Color.parseColor("#1E88E5")
        canvas.drawArc(pieRect, 0f, 90f, true, fillPaint)
        canvas.drawArc(pieRect, 90f, 180f, true, strokePaint)
        canvas.drawArc(pieRect, 270f, 90f, true, strokePaint)
        canvas.drawArc(pieRect, 0f, 90f, true, strokePaint)

        // Mini bars top right
        val barColors = listOf("#E53935", "#E53935", "#E53935", "#E53935")
        for (i in 0 until 4) {
            val bx = cx + (6f + i * 7.5f) * unit
            val bh = (10f + ((i * 5) % 14)) * unit
            val bRect = RectF(bx, cy - 6f * unit - bh, bx + 5f * unit, cy - 6f * unit)
            fillPaint.color = Color.parseColor(barColors[i])
            canvas.drawRect(bRect, fillPaint)
            canvas.drawRect(bRect, strokePaint)
        }

        // Magnifying glass bottom right
        val gx = cx + 28f * unit
        val gy = cy + 6f * unit
        val gr = 17f * unit
        fillPaint.color = Color.parseColor("#FFE0B2")
        canvas.drawCircle(gx, gy, gr, fillPaint)
        canvas.drawCircle(gx, gy, gr, strokePaint)
        val handlePaint = Paint(strokePaint).apply {
            color = Color.parseColor("#009688")
            strokeWidth = 6f * unit
        }
        canvas.drawLine(gx + gr * 0.72f, gy + gr * 0.72f, gx + 34f * unit, gy + 36f * unit, handlePaint)
        canvas.drawLine(gx + gr * 0.72f, gy + gr * 0.72f, gx + 34f * unit, gy + 36f * unit, strokePaint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
}

