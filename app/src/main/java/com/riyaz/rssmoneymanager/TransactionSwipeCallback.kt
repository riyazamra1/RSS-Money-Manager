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
    private val onSwipeRightToEdit: (position: Int) -> Unit,
    private val onSwipeLeftToDelete: (position: Int) -> Unit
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

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean = false

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        val position = viewHolder.bindingAdapterPosition
        if (position != RecyclerView.NO_POSITION) {
            if (direction == ItemTouchHelper.RIGHT) {
                onSwipeRightToEdit(position)
            } else if (direction == ItemTouchHelper.LEFT) {
                onSwipeLeftToDelete(position)
            }
        }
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

            val isRightSwipe = dX > 0f
            bgPaint.color = if (isRightSwipe) {
                ContextCompat.getColor(context, R.color.rss_income) // Green for Edit
            } else {
                ContextCompat.getColor(context, R.color.rss_expense) // Red for Delete
            }

            val bgRect = if (isRightSwipe) {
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
                val label = if (isRightSwipe) "✏️ Edit" else "🗑 Delete"
                val textWidth = textPaint.measureText(label)
                val pad = 20f * density
                if (bgRect.width() > textWidth + pad * 1.5f) {
                    val textY = bgRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    val textX = if (isRightSwipe) {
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
