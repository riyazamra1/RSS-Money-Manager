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
        invalidate()
    }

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
