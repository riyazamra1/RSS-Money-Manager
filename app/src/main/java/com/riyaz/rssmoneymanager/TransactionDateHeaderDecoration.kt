package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Draws an independent rounded card for each transaction date with a clean two-column
 * header matching the requested daily card layout:
 *   Left:  Big day number (e.g. "27") + stacked weekday ("Sunday") & month/year ("December 2026")
 *   Right: Stacked "Income: ..." / "Expenses: ..." (plus "Transfer: ..." when present)
 * Zero per-frame heap allocations during scrolling.
 */
class TransactionDateHeaderDecoration(
    private val adapter: TransactionAdapter,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    private val baseHeaderHeightDp = 50
    private val transferHeaderHeightDp = 64
    private val dayGapDp = 8

    private val dayNumberFormat = SimpleDateFormat("dd", Locale.getDefault())
    private val weekdayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    private val monthYearFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())

    private var cachedTransactions: List<Transaction>? = null
    private var cachedDayKeys: IntArray = IntArray(0)
    private var cachedDailyTotals: HashMap<Int, DailyTotals> = HashMap()

    // Reusable buffers to keep onDraw/onDrawOver allocation-free at 60/120fps.
    private val visibleDaysMap = LinkedHashMap<Int, VisibleDay>(16)
    private val visibleDayPool = ArrayList<VisibleDay>(16)
    private val reusableDate = Date()
    private val reusableRect = RectF()
    private val reusablePath = Path()
    private val reusableRadii = FloatArray(8)
    private var paintsInitialized = false
    private var lastSurfaceColor = 0
    private var lastPaletteName: String? = null
    private var lastPaletteCheckMs = 0L

    private val dayNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val weekdayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val monthYearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val metricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }
    private val transferMetricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }
    private var incomeColor = Color.parseColor("#1D4ED8")
    private var expenseColor = Color.parseColor("#EA580C")
    private var transferColor = Color.parseColor("#2563EB")

    private val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val headerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private class DailyTotals(
        var income: Long,
        var expenses: Long,
        var transfer: Long,
        val dayNumber: String,
        val weekdayLabel: String,
        val monthYearLabel: String,
        var incomeLine: String = "",
        var expenseLine: String = "",
        var transferLine: String = ""
    )

    private class VisibleDay(
        var key: Int = 0,
        var top: Float = 0f,
        var bottom: Float = 0f,
        var hasFirst: Boolean = false,
        var hasLast: Boolean = false
    )

    private fun headerHeightDpForKey(key: Int): Int {
        val totals = cachedDailyTotals[key]
        return if (totals != null && totals.transfer > 0L) transferHeaderHeightDp else baseHeaderHeightDp
    }

    private fun ensurePaints(context: Context) {
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val nowMs = android.os.SystemClock.uptimeMillis()
        val paletteName = if (!paintsInitialized || nowMs - lastPaletteCheckMs > 2000L) {
            lastPaletteCheckMs = nowMs
            context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                .getString("cfg_income_expense_colors", "Green/Red") ?: "Green/Red"
        } else lastPaletteName ?: "Green/Red"
        if (paintsInitialized && lastSurfaceColor == surfaceColor && lastPaletteName == paletteName) return

        paintsInitialized = true
        lastSurfaceColor = surfaceColor
        lastPaletteName = paletteName
        val scaled = context.resources.displayMetrics.scaledDensity
        val dp = context.resources.displayMetrics.density
        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val softColor = ContextCompat.getColor(context, R.color.rss_surface_soft)
        val borderColor = ContextCompat.getColor(context, R.color.rss_card_border)
        val palette = when (paletteName) {
            "Blue/Orange" -> "#1D4ED8" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }

        incomeColor = Color.parseColor(palette.first)
        expenseColor = Color.parseColor(palette.second)
        transferColor = ContextCompat.getColor(context, R.color.rss_blue)

        dayNumberPaint.color = textColor
        dayNumberPaint.textSize = 25f * scaled
        weekdayPaint.color = mutedColor
        weekdayPaint.textSize = 12f * scaled
        monthYearPaint.color = textColor
        monthYearPaint.textSize = 11f * scaled
        metricPaint.textSize = 10.8f * scaled
        transferMetricPaint.textSize = 9.8f * scaled
        transferMetricPaint.color = transferColor

        cardFillPaint.color = surfaceColor
        headerFillPaint.color = ColorUtils.blendARGB(surfaceColor, softColor, 0.32f)
        borderPaint.color = borderColor
        borderPaint.strokeWidth = 0.9f * dp
        dividerPaint.color = ColorUtils.setAlphaComponent(borderColor, 150)
        dividerPaint.strokeWidth = 0.75f * dp
    }

    private fun ensureSummaryCache() {
        val items = adapter.currentList
        if (items === cachedTransactions) return
        val dayKeys = IntArray(items.size)
        val totals = HashMap<Int, DailyTotals>(minOf(items.size, 512))
        val calendar = Calendar.getInstance()

        for (i in items.indices) {
            val item = items[i]
            calendar.timeInMillis = item.date
            val year = calendar.get(Calendar.YEAR)
            val key = year * 1000 + calendar.get(Calendar.DAY_OF_YEAR)
            dayKeys[i] = key
            val amt = if (item.currencyCode.equals("LKR", true)) item.amount else item.lkrAmountMinor
            val total = totals[key]
            if (total == null) {
                reusableDate.time = item.date
                totals[key] = DailyTotals(
                    income = if (item.type == "Income") amt else 0L,
                    expenses = if (item.type == "Expense") amt else 0L,
                    transfer = if (item.type == "Transfer") amt else 0L,
                    dayNumber = dayNumberFormat.format(reusableDate),
                    weekdayLabel = weekdayFormat.format(reusableDate),
                    monthYearLabel = monthYearFormat.format(reusableDate)
                )
            } else {
                when (item.type) {
                    "Income" -> total.income += amt
                    "Expense" -> total.expenses += amt
                    "Transfer" -> total.transfer += amt
                }
            }
        }
        // Pre-format all labels once per list update to eliminate draw-time allocations.
        for (entry in totals.values) {
            entry.incomeLine = "Income: ${formatAmount(entry.income)}"
            entry.expenseLine = "Expenses: ${formatAmount(entry.expenses)}"
            entry.transferLine = if (entry.transfer > 0L) "Transfer: ${formatAmount(entry.transfer)}" else ""
        }
        cachedTransactions = items
        cachedDayKeys = dayKeys
        cachedDailyTotals = totals
    }

    fun isFirstTransactionOfDay(position: Int): Boolean {
        ensureSummaryCache()
        return position in cachedDayKeys.indices &&
            (position == 0 || cachedDayKeys[position] != cachedDayKeys[position - 1])
    }

    fun isLastTransactionOfDay(position: Int): Boolean {
        ensureSummaryCache()
        return position in cachedDayKeys.indices &&
            (position == cachedDayKeys.lastIndex || cachedDayKeys[position] != cachedDayKeys[position + 1])
    }

    override fun getItemOffsets(
        outRect: android.graphics.Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State
    ) {
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) return
        val dp = parent.resources.displayMetrics.density
        if (isFirstTransactionOfDay(position)) {
            val hDp = headerHeightDpForKey(cachedDayKeys[position])
            outRect.top = ((hDp + dayGapDp) * dp).toInt()
        } else {
            outRect.top = 0
        }
        outRect.bottom = if (isLastTransactionOfDay(position)) (dayGapDp * dp).toInt() else 0
    }

    private fun roundedCard(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        roundTop: Boolean,
        roundBottom: Boolean,
        paint: Paint
    ) {
        val top = if (roundTop) radius else 0f
        val bottom = if (roundBottom) radius else 0f
        reusableRadii[0] = top; reusableRadii[1] = top
        reusableRadii[2] = top; reusableRadii[3] = top
        reusableRadii[4] = bottom; reusableRadii[5] = bottom
        reusableRadii[6] = bottom; reusableRadii[7] = bottom
        reusablePath.reset()
        reusablePath.addRoundRect(rect, reusableRadii, Path.Direction.CW)
        canvas.drawPath(reusablePath, paint)
    }

    private fun collectVisibleDays(parent: RecyclerView) {
        visibleDaysMap.clear()
        val dp = parent.resources.displayMetrics.density
        var poolIndex = 0
        val count = parent.childCount
        for (i in 0 until count) {
            val child = parent.getChildAt(i)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || position !in cachedDayKeys.indices) continue
            val key = cachedDayKeys[position]
            val first = position == 0 || cachedDayKeys[position - 1] != key
            val last = position == cachedDayKeys.lastIndex || cachedDayKeys[position + 1] != key
            val headerPx = headerHeightDpForKey(key) * dp
            val top = if (first) child.top - headerPx else child.top.toFloat()
            val bottom = child.bottom.toFloat()
            val entry = visibleDaysMap[key]
            if (entry == null) {
                val pooled = if (poolIndex < visibleDayPool.size) {
                    visibleDayPool[poolIndex]
                } else {
                    VisibleDay().also { visibleDayPool.add(it) }
                }
                poolIndex++
                pooled.key = key
                pooled.top = top
                pooled.bottom = bottom
                pooled.hasFirst = first
                pooled.hasLast = last
                visibleDaysMap[key] = pooled
            } else {
                if (top < entry.top) entry.top = top
                if (bottom > entry.bottom) entry.bottom = bottom
                if (first) entry.hasFirst = true
                if (last) entry.hasLast = true
            }
        }
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        if (parent.childCount == 0 || cachedDayKeys.isEmpty()) return
        collectVisibleDays(parent)

        val dp = parent.resources.displayMetrics.density
        val left = parent.paddingLeft + 14f * dp
        val right = parent.width - parent.paddingRight - 14f * dp
        val radius = 16f * dp
        val leftPad = left + 14f * dp
        val rightPad = right - 14f * dp

        for (day in visibleDaysMap.values) {
            reusableRect.set(left, day.top, right, day.bottom)
            roundedCard(canvas, reusableRect, radius, day.hasFirst, day.hasLast, cardFillPaint)
            val borderInset = borderPaint.strokeWidth / 2f
            reusableRect.inset(borderInset, borderInset)
            roundedCard(canvas, reusableRect, radius, day.hasFirst, day.hasLast, borderPaint)

            if (day.hasFirst) {
                val totals = cachedDailyTotals[day.key] ?: continue
                val hasTransfer = totals.transferLine.isNotEmpty()
                val headerHeight = (if (hasTransfer) transferHeaderHeightDp else baseHeaderHeightDp) * dp
                reusableRect.set(left, day.top, right, day.top + headerHeight)
                roundedCard(canvas, reusableRect, radius, true, false, headerFillPaint)

                val centerY = day.top + headerHeight * 0.5f

                // Left: big bold day number (e.g. "27")
                val dayNumBaseline = centerY - (dayNumberPaint.descent() + dayNumberPaint.ascent()) * 0.5f
                canvas.drawText(totals.dayNumber, leftPad, dayNumBaseline, dayNumberPaint)

                // Beside big day number: weekday line 1, full month & year line 2
                val dayNumWidth = dayNumberPaint.measureText(totals.dayNumber)
                val dateTextX = leftPad + dayNumWidth + 10f * dp
                val weekdayBaseline = centerY - 2.5f * dp
                val monthYearBaseline = centerY + 12f * dp
                canvas.drawText(totals.weekdayLabel, dateTextX, weekdayBaseline, weekdayPaint)
                canvas.drawText(totals.monthYearLabel, dateTextX, monthYearBaseline, monthYearPaint)

                // Right: stacked "Income: ..." / "Expenses: ..." (and "Transfer: ..." when > 0)
                if (hasTransfer) {
                    val incY = day.top + 19f * dp
                    val expY = day.top + 36f * dp
                    val trY = day.top + 52f * dp
                    metricPaint.color = incomeColor
                    canvas.drawText(totals.incomeLine, rightPad, incY, metricPaint)
                    metricPaint.color = expenseColor
                    canvas.drawText(totals.expenseLine, rightPad, expY, metricPaint)
                    canvas.drawText(totals.transferLine, rightPad, trY, transferMetricPaint)
                } else {
                    val incY = centerY - 2.5f * dp
                    val expY = centerY + 12.5f * dp
                    metricPaint.color = incomeColor
                    canvas.drawText(totals.incomeLine, rightPad, incY, metricPaint)
                    metricPaint.color = expenseColor
                    canvas.drawText(totals.expenseLine, rightPad, expY, metricPaint)
                }

                canvas.drawLine(left, day.top + headerHeight, right, day.top + headerHeight, dividerPaint)
            }
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        if (parent.childCount == 0 || cachedDayKeys.isEmpty()) return
        val dp = parent.resources.displayMetrics.density
        val left = parent.paddingLeft + 14f * dp + 12f * dp
        val right = parent.width - parent.paddingRight - 14f * dp - 12f * dp
        val count = parent.childCount
        for (i in 0 until count) {
            val child = parent.getChildAt(i)
            val position = parent.getChildAdapterPosition(child)
            if (position <= 0 || position !in cachedDayKeys.indices) continue
            if (cachedDayKeys[position] == cachedDayKeys[position - 1]) {
                val y = child.top.toFloat()
                canvas.drawLine(left, y, right, y, dividerPaint)
            }
        }
    }
}
