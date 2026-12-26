package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Canvas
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
 * Renders all transaction days and rows inside ONE continuous rounded card:
 * - Zero gaps between day groups or transaction rows.
 * - Integrated date header bands with subtle tint and top/bottom hairline dividers.
 * - Crisp hairline dividers between rows inside the same day and a single outer border.
 */
class TransactionDateHeaderDecoration(
    private val adapter: TransactionAdapter,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    private val headerHeightDp = 34
    private val dayNumberFormat = SimpleDateFormat("dd", Locale.getDefault())
    private val weekdayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    private val monthYearFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())

    private var cachedTransactions: List<Transaction>? = null
    private var cachedDayKeys: IntArray = IntArray(0)
    private var cachedDailyTotals: HashMap<Int, DailyTotals> = HashMap()

    private val reusableDate = Date()
    private val reusableRect = RectF()
    private val reusablePath = Path()
    private var paintsInitialized = false
    private var lastSurfaceColor = 0
    private var lastPaletteName: String? = null
    private var lastPaletteCheckMs = 0L

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val incomePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
    }
    private val expensePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
    }
    private val headerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private data class DailyTotals(var income: Long, var expenses: Long)

    private fun ensurePaints(context: Context) {
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val nowMs = android.os.SystemClock.uptimeMillis()
        val paletteName = if (!paintsInitialized || nowMs - lastPaletteCheckMs > 1000L) {
            lastPaletteCheckMs = nowMs
            context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                .getString("cfg_income_expense_colors", "Green/Red") ?: "Green/Red"
        } else {
            lastPaletteName ?: "Green/Red"
        }
        if (paintsInitialized && lastSurfaceColor == surfaceColor && lastPaletteName == paletteName) {
            return
        }
        paintsInitialized = true
        lastSurfaceColor = surfaceColor
        lastPaletteName = paletteName

        val scaled = context.resources.displayMetrics.scaledDensity
        val dp = context.resources.displayMetrics.density
        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceSoftColor = ContextCompat.getColor(context, R.color.rss_surface_soft)
        val cardBorderColor = ContextCompat.getColor(context, R.color.rss_card_border)
        val palette = when (paletteName) {
            "Blue/Orange" -> "#2563EB" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }
        val incomeColor = android.graphics.Color.parseColor(palette.first)
        val expenseColor = android.graphics.Color.parseColor(palette.second)

        textPaint.color = textColor
        textPaint.textSize = 11f * scaled
        dayPaint.color = textColor
        dayPaint.textSize = 28f * scaled
        mutedPaint.color = mutedColor
        mutedPaint.textSize = 11f * scaled
        incomePaint.color = incomeColor
        incomePaint.textSize = 11f * scaled
        expensePaint.color = expenseColor
        expensePaint.textSize = 11f * scaled
        headerFillPaint.color = ColorUtils.blendARGB(surfaceColor, surfaceSoftColor, 0.65f)
        borderPaint.color = cardBorderColor
        borderPaint.strokeWidth = 1f * dp
        dividerPaint.color = ColorUtils.setAlphaComponent(cardBorderColor, 180)
        dividerPaint.strokeWidth = 0.85f * dp
    }

    private fun ensureSummaryCache() {
        val items = adapter.currentList
        if (items === cachedTransactions) return

        val size = items.size
        val dayKeys = IntArray(size)
        val totals = HashMap<Int, DailyTotals>(minOf(size, 512))
        val calendar = Calendar.getInstance()
        for (i in 0 until size) {
            val item = items[i]
            calendar.timeInMillis = item.date
            val key = calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR)
            dayKeys[i] = key
            val existing = totals[key]
            if (existing == null) {
                val inc = if (item.type == "Income") item.amount else 0L
                val exp = if (item.type == "Expense") item.amount else 0L
                totals[key] = DailyTotals(inc, exp)
            } else {
                when (item.type) {
                    "Income" -> existing.income += item.amount
                    "Expense" -> existing.expenses += item.amount
                }
            }
        }

        cachedTransactions = items
        cachedDayKeys = dayKeys
        cachedDailyTotals = totals
    }

    fun isFirstTransactionOfDay(position: Int): Boolean {
        ensureSummaryCache()
        if (position !in cachedDayKeys.indices) return false
        return position == 0 || cachedDayKeys[position] != cachedDayKeys[position - 1]
    }

    fun isLastTransactionOfDay(position: Int): Boolean {
        ensureSummaryCache()
        if (position !in cachedDayKeys.indices) return false
        return position == cachedDayKeys.lastIndex || cachedDayKeys[position] != cachedDayKeys[position + 1]
    }

    override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        val dp = parent.resources.displayMetrics.density
        outRect.top = if (isFirstTransactionOfDay(position)) (headerHeightDp * dp).toInt() else 0
        outRect.bottom = 0
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        val dp = parent.resources.displayMetrics.density
        val width = parent.width - parent.paddingLeft - parent.paddingRight
        val headerHeight = headerHeightDp * dp
        val cardLeft = parent.paddingLeft.toFloat()
        val cardRight = (parent.paddingLeft + width).toFloat()
        val radius = 14f * dp

        val seenDays = HashSet<Int>(8)
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || position !in cachedDayKeys.indices) continue
            val key = cachedDayKeys[position]
            if (!seenDays.add(key) || !isFirstTransactionOfDay(position)) continue

            val top = child.top - headerHeight
            val bottom = child.top.toFloat()
            reusableRect.set(cardLeft, top, cardRight, bottom)

            if (position == 0) {
                reusablePath.reset()
                reusablePath.addRoundRect(
                    reusableRect,
                    floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f),
                    Path.Direction.CW
                )
                canvas.drawPath(reusablePath, headerFillPaint)
            } else {
                canvas.drawRect(reusableRect, headerFillPaint)
            }

            val transaction = adapter.getTransactionAt(position) ?: continue
            reusableDate.time = transaction.date
            val x = cardLeft + 14f * dp
            canvas.drawText(dayNumberFormat.format(reusableDate), x, top + 32f * dp, dayPaint)
            val dateX = x + 42f * dp
            canvas.drawText(weekdayFormat.format(reusableDate), dateX, top + 19f * dp, mutedPaint)
            canvas.drawText(monthYearFormat.format(reusableDate), dateX, top + 34f * dp, textPaint)
            val totals = cachedDailyTotals[key]
            val totalX = cardRight - 14f * dp
            canvas.drawText("Income: ${formatAmount(totals?.income ?: 0L)}", totalX, top + 19f * dp, incomePaint)
            canvas.drawText("Expenses: ${formatAmount(totals?.expenses ?: 0L)}", totalX, top + 34f * dp, expensePaint)
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        if (parent.childCount == 0 || cachedDayKeys.isEmpty()) return

        val dp = parent.resources.displayMetrics.density
        val width = parent.width - parent.paddingLeft - parent.paddingRight
        val headerHeight = headerHeightDp * dp
        val cardLeft = parent.paddingLeft.toFloat()
        val cardRight = (parent.paddingLeft + width).toFloat()
        val radius = 14f * dp
        val lastAdapterPos = cachedDayKeys.lastIndex

        var cardTop = Float.MAX_VALUE
        var cardBottom = Float.MIN_VALUE
        var hasTopCap = false
        var hasBottomCap = false

        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || position !in cachedDayKeys.indices) continue

            val firstOfDay = isFirstTransactionOfDay(position)
            val rowSpanTop = if (firstOfDay) child.top - headerHeight else child.top.toFloat()
            val rowSpanBottom = child.bottom.toFloat()
            if (rowSpanTop < cardTop) cardTop = rowSpanTop
            if (rowSpanBottom > cardBottom) cardBottom = rowSpanBottom
            if (position == 0) hasTopCap = true
            if (position == lastAdapterPos) hasBottomCap = true

            if (firstOfDay) {
                if (position > 0) {
                    canvas.drawLine(cardLeft, rowSpanTop, cardRight, rowSpanTop, dividerPaint)
                }
                canvas.drawLine(cardLeft, child.top.toFloat(), cardRight, child.top.toFloat(), dividerPaint)
            } else {
                canvas.drawLine(
                    cardLeft + 14f * dp,
                    child.top.toFloat(),
                    cardRight - 14f * dp,
                    child.top.toFloat(),
                    dividerPaint
                )
            }
        }

        if (cardTop < cardBottom) {
            val inset = borderPaint.strokeWidth * 0.5f
            val rLeft = cardLeft + inset
            val rRight = cardRight - inset
            val rTop = if (hasTopCap) cardTop + inset else cardTop - dp * 2f
            val rBottom = if (hasBottomCap) cardBottom - inset else cardBottom + dp * 2f
            val topR = if (hasTopCap) radius else 0f
            val botR = if (hasBottomCap) radius else 0f
            reusableRect.set(rLeft, rTop, rRight, rBottom)
            reusablePath.reset()
            reusablePath.addRoundRect(
                reusableRect,
                floatArrayOf(topR, topR, topR, topR, botR, botR, botR, botR),
                Path.Direction.CW
            )
            canvas.drawPath(reusablePath, borderPaint)
        }
    }
}
