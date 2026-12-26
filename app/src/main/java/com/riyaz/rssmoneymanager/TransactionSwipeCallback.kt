package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

class TransactionSwipeCallback(
    private val context: Context,
    private val onSwipeLeftToEdit: (position: Int) -> Unit,
    private val onSwipeRightToDelete: (position: Int) -> Unit
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

    private val density = context.resources.displayMetrics.density
    private val scaledDensity = context.resources.displayMetrics.scaledDensity

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    override fun getMovementFlags(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder
    ): Int {
        if ((recyclerView as? FastScrollRecyclerView)?.isCurrentTouchFromScreenEdge() == true) {
            return 0
        }
        val position = viewHolder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return 0
        val transaction = (recyclerView.adapter as? TransactionAdapter)?.getTransactionAt(position)
        if (transaction?.id?.let { it < 0L } == true) return 0
        return super.getMovementFlags(recyclerView, viewHolder)
    }

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.36f

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean = false

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        val position = viewHolder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) {
            viewHolder.itemView.animate().cancel()
            viewHolder.itemView.translationX = 0f
            viewHolder.itemView.translationY = 0f
            viewHolder.itemView.alpha = 1f
            return
        }
        when (direction) {
            ItemTouchHelper.LEFT -> onSwipeLeftToEdit(position)
            ItemTouchHelper.RIGHT -> onSwipeRightToDelete(position)
        }
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        viewHolder.itemView.animate().cancel()
        viewHolder.itemView.translationX = 0f
        viewHolder.itemView.translationY = 0f
        viewHolder.itemView.alpha = 1f
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
            val itemView = viewHolder.itemView
            val cornerRadius = 20f * density
            val bottomInset = 8f * density

            val isEditSwipe = dX < 0f
            bgPaint.color = if (isEditSwipe) {
                ContextCompat.getColor(context, R.color.rss_income) // Green for Edit
            } else {
                ContextCompat.getColor(context, R.color.rss_expense) // Red for Delete
            }

            val bgRect = if (!isEditSwipe) {
                RectF(
                    itemView.left.toFloat(),
                    itemView.top.toFloat(),
                    (itemView.left + dX).coerceAtMost(itemView.right.toFloat()),
                    (itemView.bottom - bottomInset).coerceAtLeast(itemView.top.toFloat())
                )
            } else {
                RectF(
                    (itemView.right + dX).coerceAtLeast(itemView.left.toFloat()),
                    itemView.top.toFloat(),
                    itemView.right.toFloat(),
                    (itemView.bottom - bottomInset).coerceAtLeast(itemView.top.toFloat())
                )
            }

            if (bgRect.width() > 4f * density) {
                c.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)
                val label = if (isEditSwipe) "✏️ Edit" else "🗑 Delete"
                val textWidth = textPaint.measureText(label)
                val pad = 20f * density
                if (bgRect.width() > textWidth + pad * 1.5f) {
                    val textY = bgRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    val textX = if (!isEditSwipe) {
                        bgRect.left + pad
                    } else {
                        bgRect.right - pad - textWidth
                    }
                    c.drawText(label, textX, textY, textPaint)
                }
            }
        }

        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
    }
}
