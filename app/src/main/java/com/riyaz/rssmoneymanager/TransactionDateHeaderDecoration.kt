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
 * Draws an independent rounded card for each transaction date.
 * Each card owns its date/income/expense header and the transaction rows for that day.
 */
class TransactionDateHeaderDecoration(
    private val adapter: TransactionAdapter,
    private val formatAmount: (Long) -> String
) : RecyclerView.ItemDecoration() {
    private val headerHeightDp = 40
    private val dayGapDp = 8
    private val dayNumberFormat = SimpleDateFormat("dd", Locale.getDefault())
    private val weekdayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    private val monthYearFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())

    private var cachedTransactions: List<Transaction>? = null
    private var cachedDayKeys: IntArray = IntArray(0)
    private var cachedDailyTotals: HashMap<Int, DailyTotals> = HashMap()

    private val reusableDate = Date()
    private val reusableRect = RectF()
    private val reusablePath = Path()
    private val reusableRadii = FloatArray(8)
    private var paintsInitialized = false
    private var lastSurfaceColor = 0
    private var lastPaletteName: String? = null
    private var lastPaletteCheckMs = 0L

    private val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val incomePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }
    private val expensePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }
    private val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val headerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private data class DailyTotals(var income: Long, var expenses: Long)
    private data class VisibleDay(
        val key: Int,
        var top: Float,
        var bottom: Float,
        var hasFirst: Boolean,
        var hasLast: Boolean
    )

    private fun ensurePaints(context: Context) {
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val nowMs = android.os.SystemClock.uptimeMillis()
        val paletteName = if (!paintsInitialized || nowMs - lastPaletteCheckMs > 1000L) {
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
            "Blue/Orange" -> "#2563EB" to "#EA580C"
            "Emerald/Crimson" -> "#059669" to "#E11D48"
            else -> "#16A34A" to "#DC2626"
        }

        dayPaint.color = textColor
        dayPaint.textSize = 27f * scaled
        mutedPaint.color = mutedColor
        mutedPaint.textSize = 10.5f * scaled
        incomePaint.color = android.graphics.Color.parseColor(palette.first)
        incomePaint.textSize = 10.5f * scaled
        expensePaint.color = android.graphics.Color.parseColor(palette.second)
        expensePaint.textSize = 10.5f * scaled
        cardFillPaint.color = surfaceColor
        headerFillPaint.color = ColorUtils.blendARGB(surfaceColor, softColor, 0.58f)
        borderPaint.color = borderColor
        borderPaint.strokeWidth = 1f * dp
        dividerPaint.color = ColorUtils.setAlphaComponent(borderColor, 170)
        dividerPaint.strokeWidth = 0.8f * dp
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
            val key = calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR)
            dayKeys[i] = key
            val total = totals[key]
            if (total == null) {
                totals[key] = DailyTotals(
                    if (item.type == "Income") item.amount else 0L,
                    if (item.type == "Expense") item.amount else 0L
                )
            } else when (item.type) {
                "Income" -> total.income += item.amount
                "Expense" -> total.expenses += item.amount
            }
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

    override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        val dp = parent.resources.displayMetrics.density
        outRect.top = if (isFirstTransactionOfDay(position)) ((headerHeightDp + dayGapDp) * dp).toInt() else 0
        outRect.bottom = if (isLastTransactionOfDay(position)) (dayGapDp * dp).toInt() else 0
    }

    private fun roundedCard(canvas: Canvas, rect: RectF, radius: Float, roundTop: Boolean, roundBottom: Boolean, paint: Paint) {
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

    private fun visibleDays(parent: RecyclerView): LinkedHashMap<Int, VisibleDay> {
        val result = LinkedHashMap<Int, VisibleDay>()
        val header = headerHeightDp * parent.resources.displayMetrics.density
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            val position = parent.getChildAdapterPosition(child)
            if (position !in cachedDayKeys.indices) continue
            val key = cachedDayKeys[position]
            val top = if (isFirstTransactionOfDay(position)) child.top - header else child.top.toFloat()
            val last = isLastTransactionOfDay(position)
            val entry = result[key]
            if (entry == null) {
                result[key] = VisibleDay(key, top, child.bottom.toFloat(), isFirstTransactionOfDay(position), last)
            } else {
                entry.top = minOf(entry.top, top)
                entry.bottom = maxOf(entry.bottom, child.bottom.toFloat())
                entry.hasFirst = entry.hasFirst || isFirstTransactionOfDay(position)
                entry.hasLast = entry.hasLast || last
            }
        }
        return result
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        if (parent.childCount == 0 || cachedDayKeys.isEmpty()) return
        val dp = parent.resources.displayMetrics.density
        val left = parent.paddingLeft + 16f * dp
        val right = parent.width - parent.paddingRight - 16f * dp
        val radius = 14f * dp
        val headerHeight = headerHeightDp * dp

        for ((key, day) in visibleDays(parent)) {
            reusableRect.set(left, day.top, right, day.bottom)
            roundedCard(canvas, reusableRect, radius, day.hasFirst, day.hasLast, cardFillPaint)
            val borderInset = borderPaint.strokeWidth / 2f
            reusableRect.inset(borderInset, borderInset)
            roundedCard(canvas, reusableRect, radius, day.hasFirst, day.hasLast, borderPaint)

            if (day.hasFirst) {
                reusableRect.set(left, day.top, right, day.top + headerHeight)
                roundedCard(canvas, reusableRect, radius, true, false, headerFillPaint)
                val txPosition = (0 until parent.childCount).firstNotNullOfOrNull { index ->
                    val child = parent.getChildAt(index)
                    val pos = parent.getChildAdapterPosition(child)
                    if (pos != RecyclerView.NO_POSITION && pos in cachedDayKeys.indices &&
                        cachedDayKeys[pos] == key && isFirstTransactionOfDay(pos)
                    ) pos else null
                } ?: continue
                val transaction = adapter.getTransactionAt(txPosition) ?: continue
                reusableDate.time = transaction.date
                val x = left + 14f * dp
                canvas.drawText(dayNumberFormat.format(reusableDate), x, day.top + 31f * dp, dayPaint)
                val dateX = x + 40f * dp
                canvas.drawText(weekdayFormat.format(reusableDate), dateX, day.top + 17f * dp, mutedPaint)
                canvas.drawText(monthYearFormat.format(reusableDate), dateX, day.top + 32f * dp, mutedPaint)
                val totals = cachedDailyTotals[key]
                canvas.drawText("Income: ${formatAmount(totals?.income ?: 0L)}", right - 12f * dp, day.top + 17f * dp, incomePaint)
                canvas.drawText("Expenses: ${formatAmount(totals?.expenses ?: 0L)}", right - 12f * dp, day.top + 32f * dp, expensePaint)
                canvas.drawLine(left, day.top + headerHeight, right, day.top + headerHeight, dividerPaint)
            }
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureSummaryCache()
        ensurePaints(parent.context)
        if (parent.childCount == 0 || cachedDayKeys.isEmpty()) return
        val dp = parent.resources.displayMetrics.density
        val left = parent.paddingLeft + 16f * dp
        val right = parent.width - parent.paddingRight - 16f * dp
        for (day in visibleDays(parent).values) {
            for (i in 0 until parent.childCount) {
                val child = parent.getChildAt(i)
                val position = parent.getChildAdapterPosition(child)
                if (position == RecyclerView.NO_POSITION || position !in cachedDayKeys.indices ||
                    cachedDayKeys[position] != day.key || isFirstTransactionOfDay(position)
                ) continue
                canvas.drawLine(left + 12f * dp, child.top.toFloat(), right - 12f * dp, child.top.toFloat(), dividerPaint)
            }
        }
    }
}
