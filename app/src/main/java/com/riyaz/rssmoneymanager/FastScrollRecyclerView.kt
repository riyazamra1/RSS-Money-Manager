package com.riyaz.rssmoneymanager

import android.content.Context
import android.util.AttributeSet
import android.view.ViewConfiguration
import android.view.MotionEvent
import androidx.recyclerview.widget.RecyclerView

/**
 * Applies a modest fling boost to the transaction feed while respecting the
 * platform velocity ceiling and retaining RecyclerView's normal touch physics.
 */
class FastScrollRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    /**
     * Small transaction feeds (including the common 14-row case) expand fully inside
     * the dashboard's parent ScrollView, so the parent can scroll through every row.
     * Larger feeds keep RecyclerView's bounded viewport to avoid measuring hundreds
     * or thousands of row views at once and retain efficient recycling.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val count = adapter?.itemCount ?: 0
        val expandedMeasure = count in 1..100
        val measuredHeightSpec = when {
            expandedMeasure -> MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            count > 100 -> {
                // The RecyclerView is nested in the dashboard ScrollView. A wrap_content
                // list with an unspecified height can measure thousands of transaction rows.
                // Give large histories a bounded viewport so RecyclerView recycles off-screen rows.
                val viewportHeight = (resources.displayMetrics.heightPixels * 0.58f).toInt()
                    .coerceAtLeast((320f * resources.displayMetrics.density).toInt())
                MeasureSpec.makeMeasureSpec(viewportHeight, MeasureSpec.EXACTLY)
            }
            else -> heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, measuredHeightSpec)
    }

    // The history RecyclerView lives inside a legacy ScrollView. Claim the gesture
    // when it starts on a transaction row so the parent cannot steal vertical swipes
    // after the first few visible items; the RecyclerView then scrolls its own window.
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return handled
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        val maxVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
        val boostedY = (velocityY * 1.12f).toInt().coerceIn(-maxVelocity, maxVelocity)
        return super.fling(velocityX, boostedY)
    }
}
