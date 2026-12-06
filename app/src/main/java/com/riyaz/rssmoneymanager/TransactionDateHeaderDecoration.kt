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
 * The same decoration works in list and grid modes; the first item of each day spans
 * the full grid width so the date summary remains aligned with its transactions.
 */
class TransactionDateHeaderDecoration(
    private val adapter: TransactionAdapter,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    private val headerHeightDp = 62

    fun isFirstTransactionOfDay(position: Int): Boolean {
        val current = adapter.getTransactionAt(position) ?: return false
        if (position == 0) return true
        val previous = adapter.getTransactionAt(position - 1) ?: return true
        return dayKey(current.date) != dayKey(previous.date)
    }

    override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        val dp = parent.resources.displayMetrics.density
        outRect.top = if (isFirstTransactionOfDay(position)) (headerHeightDp * dp).toInt() else (6 * dp).toInt()
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val dp = parent.resources.displayMetrics.density
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(parent.context, R.color.rss_text)
            textSize = 11f * parent.resources.displayMetrics.scaledDensity
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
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

        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || !isFirstTransactionOfDay(position)) continue
            val transaction = adapter.getTransactionAt(position) ?: continue
            val date = Date(transaction.date)
            val top = child.top - headerHeight + 5f * dp
            val bottom = child.top - 4f * dp
            val left = parent.paddingLeft.toFloat()
            val right = (parent.paddingLeft + width).toFloat()
            canvas.drawRoundRect(RectF(left, top, right, bottom), 12f * dp, 12f * dp, backgroundPaint)

            val x = left + 14f * dp
            canvas.drawText(SimpleDateFormat("dd", Locale.getDefault()).format(date), x, top + 42f * dp, dayPaint)
            val dateX = x + 48f * dp
            canvas.drawText(SimpleDateFormat("EEEE", Locale.getDefault()).format(date), dateX, top + 25f * dp, mutedPaint)
            canvas.drawText(SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(date), dateX, top + 43f * dp, textPaint)

            val key = dayKey(transaction.date)
            var income = 0L
            var expenses = 0L
            for (itemIndex in 0 until adapter.itemCount) {
                val item = adapter.getTransactionAt(itemIndex) ?: continue
                if (dayKey(item.date) == key) {
                    if (item.type == "Income") income += item.amount
                    if (item.type == "Expense") expenses += item.amount
                }
            }
            val totalX = right - 14f * dp
            canvas.drawText("Income: ${formatAmount(income)}", totalX, top + 25f * dp, incomePaint.apply { textAlign = Paint.Align.RIGHT })
            canvas.drawText("Expenses: ${formatAmount(expenses)}", totalX, top + 43f * dp, expensePaint.apply { textAlign = Paint.Align.RIGHT })
        }
    }

    private fun dayKey(timestamp: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
        return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.DAY_OF_YEAR)}"
    }
}
