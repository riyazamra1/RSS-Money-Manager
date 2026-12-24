package com.riyaz.rssmoneymanager

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * Coordinates smooth vertical scrolling between the home [StickyBalanceScrollView]
 * and the transaction history list (even with 10,000+ rows) so dragging inside
 * the transaction feed pins and compacts the sticky header before internal list scrolling.
 */
class FastScrollRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    private var lastTouchY = 0f
    private var lastTouchX = 0f
    private var horizontalSwipeLocked = false

    private fun findParentScrollView(): ScrollView? {
        var current = parent
        while (current is View) {
            if (current is ScrollView) return current
            current = current.parent
        }
        return null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val count = adapter?.itemCount ?: 0
        val expandedMeasure = count in 1..100
        val measuredHeightSpec = when {
            expandedMeasure -> MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            count > 100 -> {
                // Bounded viewport for 100+ items so RecyclerView recycles off-screen rows
                // while filling the screen below the compact sticky balance header.
                val viewportHeight = (resources.displayMetrics.heightPixels * 0.78f).toInt()
                    .coerceAtLeast((360f * resources.displayMetrics.density).toInt())
                MeasureSpec.makeMeasureSpec(viewportHeight, MeasureSpec.EXACTLY)
            }
            else -> heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, measuredHeightSpec)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchY = event.rawY
                lastTouchX = event.rawX
                horizontalSwipeLocked = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.rawX - lastTouchX)
                val dy = abs(event.rawY - lastTouchY)
                if (dx > dy * 1.4f && dx > ViewConfiguration.get(context).scaledTouchSlop) {
                    horizontalSwipeLocked = true
                }
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val parentScroll = findParentScrollView()
        if (parentScroll != null && !horizontalSwipeLocked) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchY = event.rawY
                    lastTouchX = event.rawX
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (lastTouchY - event.rawY).toInt()
                    lastTouchY = event.rawY
                    // Dragging finger upward (dy > 0): scroll parent down first until sticky
                    // header is pinned & compact (~maxScrollY reached), then scroll list.
                    if (dy > 0 && parentScroll.canScrollVertically(1)) {
                        val before = parentScroll.scrollY
                        parentScroll.scrollBy(0, dy)
                        val consumed = parentScroll.scrollY - before
                        if (consumed > 0) {
                            return true
                        }
                    }
                    // Dragging finger downward (dy < 0) when list is already at top:
                    // scroll parent back up to reveal full expanded balance & period header.
                    if (dy < 0 && !canScrollVertically(-1) && parentScroll.canScrollVertically(-1)) {
                        val before = parentScroll.scrollY
                        parentScroll.scrollBy(0, dy)
                        val consumed = parentScroll.scrollY - before
                        if (consumed != 0) {
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        } else if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.onTouchEvent(event)
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        val maxVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
        val boostedY = (velocityY * 1.12f).toInt().coerceIn(-maxVelocity, maxVelocity)
        return super.fling(velocityX, boostedY)
    }
}
