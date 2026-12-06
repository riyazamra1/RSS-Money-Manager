package com.riyaz.rssmoneymanager

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Draws one daily date/Income/Expenses summary above each chronological transaction group. */
class TransactionDayHeaderDecoration(
    private val transactions: () -> List<Transaction>,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    var enabled: Boolean = true

    private val dayKeyFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
    private val weekdayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    private val monthFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())
    private val dayFormat = SimpleDateFormat("dd", Locale.getDefault())
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun key(timestamp: Long) = dayKeyFormat.format(Date(timestamp))
    private fun headerHeight(parent: RecyclerView) = (58f * parent.resources.displayMetrics.density).toInt()

    override fun getItemOffsets(outRect: Rect, view: android.view.View, parent: RecyclerView, state: RecyclerView.State) {
        if (!enabled) return
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) return
        val items = transactions()
        val current = items.getOrNull(position) ?: return
        val previous = items.getOrNull(position - 1)
        if (previous == null || key(previous.date) != key(current.date)) outRect.top = headerHeight(parent)
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (!enabled) return
        val items = transactions()
        if (items.isEmpty()) return
        val scale = parent.resources.displayMetrics.density
        val h = headerHeight(parent).toFloat()
        val left = 12f * scale
        val right = parent.width - 12f * scale
        val text = ContextCompat.getColor(parent.context, R.color.rss_text)
        val muted = ContextCompat.getColor(parent.context, R.color.rss_muted)
        backgroundPaint.color = ContextCompat.getColor(parent.context, R.color.rss_surface_soft)
        titlePaint.color = text
        titlePaint.textSize = 27f * scale
        subPaint.color = muted
        subPaint.textSize = 10.5f * scale
        totalPaint.textSize = 11f * scale
        val incomeColor = IncomeExpenseColorManager.colorFor(parent.context, "Income")
        val expenseColor = IncomeExpenseColorManager.colorFor(parent.context, "Expense")

        val totalsByDay = items.groupBy { key(it.date) }
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION) continue
            val current = items.getOrNull(position) ?: continue
            val previous = items.getOrNull(position - 1)
            if (previous != null && key(previous.date) == key(current.date)) continue

            val top = child.top - h
            canvas.drawRoundRect(left, top + 3f * scale, right, top + h - 3f * scale, 10f * scale, 10f * scale, backgroundPaint)
            val date = Date(current.date)
            canvas.drawText(dayFormat.format(date), left + 5f * scale, top + 37f * scale, titlePaint)
            canvas.drawText(weekdayFormat.format(date), left + 48f * scale, top + 23f * scale, subPaint)
            canvas.drawText(monthFormat.format(date), left + 48f * scale, top + 39f * scale, subPaint)

            val daily = totalsByDay[key(current.date)].orEmpty()
            val income = daily.filter { it.type == "Income" }.sumOf { it.amount }
            val expenses = daily.filter { it.type == "Expense" }.sumOf { it.amount }
            totalPaint.color = incomeColor
            canvas.drawText("Income: " + formatAmount(income), right - 5f * scale, top + 24f * scale, totalPaint)
            totalPaint.color = expenseColor
            canvas.drawText("Expenses: " + formatAmount(expenses), right - 5f * scale, top + 42f * scale, totalPaint)
        }
    }
}
