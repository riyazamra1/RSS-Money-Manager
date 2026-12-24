package com.riyaz.rssmoneymanager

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
 */
class TransactionDateHeaderDecoration(
    private val adapter: TransactionAdapter,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    private val headerHeightDp = 52
    private val dayNumberFormat = SimpleDateFormat("dd", Locale.getDefault())
    private val weekdayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    private val monthYearFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())

    // ListAdapter publishes immutable list snapshots. Cache date keys and daily totals
    // against that snapshot so drawing/offset callbacks never rescan the full history.
    private var cachedTransactions: List<Transaction>? = null
    private var cachedDayKeys: List<String> = emptyList()
    private var cachedDailyTotals: Map<String, DailyTotals> = emptyMap()

    private data class DailyTotals(val income: Long, val expenses: Long)

    private fun ensureSummaryCache() {
        val items = adapter.currentList
        if (items === cachedTransactions) return

        val dayKeys = ArrayList<String>(items.size)
        val totals = LinkedHashMap<String, Pair<Long, Long>>()
        items.forEach { item ->
            val key = dayKey(item.date)
            dayKeys += key
            val previous = totals[key] ?: (0L to 0L)
            totals[key] = when (item.type) {
                "Income" -> (previous.first + item.amount) to previous.second
                "Expense" -> previous.first to (previous.second + item.amount)
                else -> previous
            }
        }

        cachedTransactions = items
        cachedDayKeys = dayKeys
        cachedDailyTotals = totals.mapValues { (_, value) -> DailyTotals(value.first, value.second) }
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
        val dp = parent.resources.displayMetrics.density
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_text)
            textSize = 11f * parent.resources.displayMetrics.scaledDensity
        }
        val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_text)
            textSize = 34f * parent.resources.displayMetrics.scaledDensity
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val mutedPaint = Paint(textPaint).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_muted)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val prefs = parent.context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
        val palette = when (prefs.getString("cfg_income_expense_colors", "Green/Red")) {
            "Blue/Orange" -> "#2563EB" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }
        val incomePaint = Paint(textPaint).apply { color = android.graphics.Color.parseColor(palette.first); typeface = Typeface.DEFAULT_BOLD }
        val expensePaint = Paint(textPaint).apply { color = android.graphics.Color.parseColor(palette.second); typeface = Typeface.DEFAULT_BOLD }
        val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_surface)
        }
        val width = parent.width - parent.paddingLeft - parent.paddingRight
        val headerHeight = headerHeightDp * dp

        // Paint one continuous rounded container behind every transaction belonging to a day.
        // Each transaction remains independently clickable/swipeable inside the shared day card.
        data class VisibleDay(var firstChild: View, var lastChild: View, var firstPosition: Int, var lastPosition: Int)
        val visibleDays = LinkedHashMap<String, VisibleDay>()
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || position !in cachedDayKeys.indices) continue
            val key = cachedDayKeys[position]
            val existing = visibleDays[key]
            if (existing == null) {
                visibleDays[key] = VisibleDay(child, child, position, position)
            } else {
                existing.lastChild = child
                existing.lastPosition = position
            }
        }

        for ((key, day) in visibleDays) {
            val beginsDay = isFirstTransactionOfDay(day.firstPosition)
            val endsDay = isLastTransactionOfDay(day.lastPosition)
            val top = if (beginsDay) day.firstChild.top - headerHeight + 5f * dp else day.firstChild.top.toFloat()
            val bottom = day.lastChild.bottom + if (endsDay) 6f * dp else 0f
            val left = parent.paddingLeft.toFloat()
            val right = (parent.paddingLeft + width).toFloat()
            val radius = 12f * dp
            val rect = RectF(left, top, right, bottom)
            if (beginsDay && endsDay) {
                canvas.drawRoundRect(rect, radius, radius, backgroundPaint)
            } else if (beginsDay) {
                canvas.drawRoundRect(rect, radius, radius, backgroundPaint)
                canvas.drawRect(left, bottom - radius, right, bottom, backgroundPaint)
            } else if (endsDay) {
                canvas.drawRoundRect(rect, radius, radius, backgroundPaint)
                canvas.drawRect(left, top, right, top + radius, backgroundPaint)
            } else {
                canvas.drawRect(rect, backgroundPaint)
            }

            if (beginsDay) {
                val transaction = adapter.getTransactionAt(day.firstPosition) ?: continue
                val date = Date(transaction.date)
                val x = left + 14f * dp
                canvas.drawText(dayNumberFormat.format(date), x, top + 42f * dp, dayPaint)
                val dateX = x + 48f * dp
                canvas.drawText(weekdayFormat.format(date), dateX, top + 25f * dp, mutedPaint)
                canvas.drawText(monthYearFormat.format(date), dateX, top + 43f * dp, textPaint)
                val totals = cachedDailyTotals[key] ?: DailyTotals(0L, 0L)
                val totalX = right - 14f * dp
                incomePaint.textAlign = Paint.Align.RIGHT
                expensePaint.textAlign = Paint.Align.RIGHT
                canvas.drawText("Income: ${formatAmount(totals.income)}", totalX, top + 25f * dp, incomePaint)
                canvas.drawText("Expenses: ${formatAmount(totals.expenses)}", totalX, top + 43f * dp, expensePaint)
            }
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        val layout = parent.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager ?: return
        val firstPosition = layout.findFirstVisibleItemPosition()
        if (firstPosition == RecyclerView.NO_POSITION || firstPosition !in cachedDayKeys.indices) return
        val transaction = adapter.getTransactionAt(firstPosition) ?: return

        val dp = parent.resources.displayMetrics.density
        val scaled = parent.resources.displayMetrics.scaledDensity
        val height = headerHeightDp * dp
        val left = parent.paddingLeft.toFloat()
        val right = (parent.width - parent.paddingRight).toFloat()
        var top = parent.paddingTop.toFloat()

        // Push the pinned header away as the next day's header approaches.
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position > firstPosition && isFirstTransactionOfDay(position)) {
                top = minOf(top, child.top - height)
                break
            }
        }

        val prefs = parent.context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
        val palette = when (prefs.getString("cfg_income_expense_colors", "Green/Red")) {
            "Blue/Orange" -> "#2563EB" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_surface)
        }
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_text)
            textSize = 25f * scaled
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val weekday = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_muted)
            textSize = 11f * scaled
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val month = Paint(weekday).apply { typeface = Typeface.DEFAULT }
        val income = Paint(weekday).apply {
            color = android.graphics.Color.parseColor(palette.first)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.RIGHT
        }
        val expense = Paint(weekday).apply {
            color = android.graphics.Color.parseColor(palette.second)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.RIGHT
        }

        val date = Date(transaction.date)
        val key = cachedDayKeys[firstPosition]
        val totals = cachedDailyTotals[key] ?: DailyTotals(0L, 0L)
        val save = canvas.save()
        canvas.clipRect(parent.paddingLeft, parent.paddingTop, parent.width - parent.paddingRight, parent.height - parent.paddingBottom)
        val rect = RectF(left, top, right, top + height)
        canvas.drawRoundRect(rect, 10f * dp, 10f * dp, background)
        val x = left + 14f * dp
        canvas.drawText(dayNumberFormat.format(date), x, top + 35f * dp, title)
        val dateX = x + 38f * dp
        canvas.drawText(weekdayFormat.format(date), dateX, top + 21f * dp, weekday)
        canvas.drawText(monthYearFormat.format(date), dateX, top + 38f * dp, month)
        val totalX = right - 12f * dp
        canvas.drawText("Income: ${formatAmount(totals.income)}", totalX, top + 21f * dp, income)
        canvas.drawText("Expenses: ${formatAmount(totals.expenses)}", totalX, top + 38f * dp, expense)
        canvas.restoreToCount(save)
    }

    private fun dayKey(timestamp: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
        return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.DAY_OF_YEAR)}"
    }
}
