package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Draws a compact day summary above the first transaction for each local calendar day.
 * Reuses cached Paint, RectF, Date, and Calendar objects so scrolling stays silky smooth
 * even with 10,000+ transactions.
 */
class TransactionDateHeaderDecoration(
    private val adapter: TransactionAdapter,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    private val headerHeightDp = 52
    private val dayNumberFormat = SimpleDateFormat("dd", Locale.getDefault())
    private val weekdayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    private val monthYearFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())

    private var cachedTransactions: List<Transaction>? = null
    private var cachedDayKeys: IntArray = IntArray(0)
    private var cachedDailyTotals: HashMap<Int, DailyTotals> = HashMap()

    private val reusableDate = Date()
    private val reusableRect = RectF()
    private var paintsInitialized = false
    private var lastSurfaceColor = 0
    private var lastPaletteName: String? = null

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
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinnedTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pinnedMonthPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class DailyTotals(var income: Long, var expenses: Long)

    private fun ensurePaints(context: Context) {
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val paletteName = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .getString("cfg_income_expense_colors", "Green/Red") ?: "Green/Red"
        if (paintsInitialized && lastSurfaceColor == surfaceColor && lastPaletteName == paletteName) {
            return
        }
        paintsInitialized = true
        lastSurfaceColor = surfaceColor
        lastPaletteName = paletteName

        val scaled = context.resources.displayMetrics.scaledDensity
        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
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
        dayPaint.textSize = 34f * scaled
        mutedPaint.color = mutedColor
        mutedPaint.textSize = 11f * scaled
        incomePaint.color = incomeColor
        incomePaint.textSize = 11f * scaled
        expensePaint.color = expenseColor
        expensePaint.textSize = 11f * scaled
        backgroundPaint.color = surfaceColor
        pinnedTitlePaint.color = textColor
        pinnedTitlePaint.textSize = 25f * scaled
        pinnedMonthPaint.color = mutedColor
        pinnedMonthPaint.textSize = 11f * scaled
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
        outRect.bottom = if (isLastTransactionOfDay(position)) (10 * dp).toInt() else 0
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        val dp = parent.resources.displayMetrics.density
        val width = parent.width - parent.paddingLeft - parent.paddingRight
        val headerHeight = headerHeightDp * dp
        val left = parent.paddingLeft.toFloat()
        val right = (parent.paddingLeft + width).toFloat()
        val radius = 12f * dp

        data class VisibleDay(val key: Int, var firstChild: View, var lastChild: View, val firstPosition: Int, var lastPosition: Int)
        val visibleDays = ArrayList<VisibleDay>(8)
        var currentDay: VisibleDay? = null

        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || position !in cachedDayKeys.indices) continue
            val key = cachedDayKeys[position]
            if (currentDay != null && currentDay.key == key) {
                currentDay.lastChild = child
                currentDay.lastPosition = position
            } else {
                val created = VisibleDay(key, child, child, position, position)
                visibleDays.add(created)
                currentDay = created
            }
        }

        for (i in 0 until visibleDays.size) {
            val day = visibleDays[i]
            val beginsDay = isFirstTransactionOfDay(day.firstPosition)
            val endsDay = isLastTransactionOfDay(day.lastPosition)
            val top = if (beginsDay) day.firstChild.top - headerHeight + 5f * dp else day.firstChild.top.toFloat()
            val bottom = day.lastChild.bottom + if (endsDay) 6f * dp else 0f
            reusableRect.set(left, top, right, bottom)
            if (beginsDay && endsDay) {
                canvas.drawRoundRect(reusableRect, radius, radius, backgroundPaint)
            } else if (beginsDay) {
                canvas.drawRoundRect(reusableRect, radius, radius, backgroundPaint)
                canvas.drawRect(left, bottom - radius, right, bottom, backgroundPaint)
            } else if (endsDay) {
                canvas.drawRoundRect(reusableRect, radius, radius, backgroundPaint)
                canvas.drawRect(left, top, right, top + radius, backgroundPaint)
            } else {
                canvas.drawRect(reusableRect, backgroundPaint)
            }

            if (beginsDay) {
                val transaction = adapter.getTransactionAt(day.firstPosition) ?: continue
                reusableDate.time = transaction.date
                val x = left + 14f * dp
                canvas.drawText(dayNumberFormat.format(reusableDate), x, top + 42f * dp, dayPaint)
                val dateX = x + 48f * dp
                canvas.drawText(weekdayFormat.format(reusableDate), dateX, top + 25f * dp, mutedPaint)
                canvas.drawText(monthYearFormat.format(reusableDate), dateX, top + 43f * dp, textPaint)
                val totals = cachedDailyTotals[day.key]
                val totalX = right - 14f * dp
                canvas.drawText("Income: ${formatAmount(totals?.income ?: 0L)}", totalX, top + 25f * dp, incomePaint)
                canvas.drawText("Expenses: ${formatAmount(totals?.expenses ?: 0L)}", totalX, top + 43f * dp, expensePaint)
            }
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        val layout = parent.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager ?: return
        val firstPosition = layout.findFirstVisibleItemPosition()
        if (firstPosition == RecyclerView.NO_POSITION || firstPosition !in cachedDayKeys.indices) return
        val transaction = adapter.getTransactionAt(firstPosition) ?: return
        ensurePaints(parent.context)

        val dp = parent.resources.displayMetrics.density
        val height = headerHeightDp * dp
        val left = parent.paddingLeft.toFloat()
        val right = (parent.width - parent.paddingRight).toFloat()
        var top = parent.paddingTop.toFloat()

        // Push the pinned day header upward cleanly once the next day's header approaches.
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position > firstPosition && isFirstTransactionOfDay(position)) {
                val incomingHeaderTop = child.top - height
                if (incomingHeaderTop < top + height) {
                    top = incomingHeaderTop - height
                }
                break
            }
        }

        reusableDate.time = transaction.date
        val key = cachedDayKeys[firstPosition]
        val totals = cachedDailyTotals[key]
        val save = canvas.save()
        canvas.clipRect(parent.paddingLeft, parent.paddingTop, parent.width - parent.paddingRight, parent.height - parent.paddingBottom)
        reusableRect.set(left, top, right, top + height)
        canvas.drawRoundRect(reusableRect, 10f * dp, 10f * dp, backgroundPaint)
        val x = left + 14f * dp
        canvas.drawText(dayNumberFormat.format(reusableDate), x, top + 35f * dp, pinnedTitlePaint)
        val dateX = x + 38f * dp
        canvas.drawText(weekdayFormat.format(reusableDate), dateX, top + 21f * dp, mutedPaint)
        canvas.drawText(monthYearFormat.format(reusableDate), dateX, top + 38f * dp, pinnedMonthPaint)
        val totalX = right - 12f * dp
        canvas.drawText("Income: ${formatAmount(totals?.income ?: 0L)}", totalX, top + 21f * dp, incomePaint)
        canvas.drawText("Expenses: ${formatAmount(totals?.expenses ?: 0L)}", totalX, top + 38f * dp, expensePaint)
        canvas.restoreToCount(save)
    }
}
