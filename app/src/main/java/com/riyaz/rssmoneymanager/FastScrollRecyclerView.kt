package com.riyaz.rssmoneymanager

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * Coordinates silky-smooth vertical scrolling between the home [StickyBalanceScrollView]
 * and the transaction history list (even with 10,000+ rows):
 * - For <= 100 items, measures full height and lets the parent ScrollView handle 100% native
 *   hardware-accelerated scrolling and fling momentum (never steals vertical gestures).
 * - For > 100 items, sizes the viewport strictly to the visible area below the pinned sticky
 *   header so bottom rows are never clipped off-screen, and preserves VelocityTracker fling
 *   momentum when handing off scrolling to/from the parent ScrollView.
 */
class FastScrollRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    private var lastTouchY = 0f
    private var lastTouchX = 0f
    private var horizontalSwipeLocked = false
    private var handedOffToParent = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    /** Callback set by MainActivity so bounded viewport matches exact space below sticky header. */
    var availableViewportHeightProvider: (() -> Int)? = null

    /** Callback invoked on every measure mode check so bottom padding stays sufficient. */
    private var lastBoundedMode: Boolean? = null

    private fun findParentScrollView(): ScrollView? {
        var current = parent
        while (current is View) {
            if (current is ScrollView) return current
            current = current.parent
        }
        return null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isBoundedMode(): Boolean = (adapter?.itemCount ?: 0) > 100

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val count = adapter?.itemCount ?: 0
        val expandedMeasure = count in 1..100
        val bounded = count > 100

        if (lastBoundedMode != bounded) {
            lastBoundedMode = bounded
            val bottomPad = if (bounded) dp(104) else dp(48)
            if (paddingBottom != bottomPad) {
                setPadding(paddingLeft, paddingTop, paddingRight, bottomPad)
            }
            isNestedScrollingEnabled = false
        }

        val measuredHeightSpec = when {
            expandedMeasure -> MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            bounded -> {
                val provided = availableViewportHeightProvider?.invoke() ?: 0
                val fallback = findParentScrollView()?.height?.takeIf { it > 0 }?.let { parentH ->
                    (parentH - dp(210)).coerceAtLeast(dp(320))
                } ?: (resources.displayMetrics.heightPixels * 0.62f).toInt().coerceAtLeast(dp(320))
                val viewportHeight = if (provided > dp(240)) provided else fallback
                MeasureSpec.makeMeasureSpec(viewportHeight, MeasureSpec.EXACTLY)
            }
            else -> heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, measuredHeightSpec)
    }

    private fun ensureVelocityTracker(event: MotionEvent) {
        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain()
        }
        velocityTracker?.addMovement(event)
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val bounded = isBoundedMode()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchY = event.rawY
                lastTouchX = event.rawX
                horizontalSwipeLocked = false
                handedOffToParent = false
                if (bounded) {
                    ensureVelocityTracker(event)
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.rawX - lastTouchX)
                val dy = abs(event.rawY - lastTouchY)
                if (dx > dy * 1.35f && dx > touchSlop) {
                    horizontalSwipeLocked = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (!bounded && dy > dx * 1.2f && dy > touchSlop) {
                    // For <= 100 items, let the outer StickyBalanceScrollView drive native
                    // smooth scrolling and fling inertia without interception stutter.
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return false
                }
                if (bounded) {
                    ensureVelocityTracker(event)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                horizontalSwipeLocked = false
                handedOffToParent = false
                recycleVelocityTracker()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bounded = isBoundedMode()
        if (!bounded) {
            // Expanded list: let ScrollView handle all vertical scrolling/flinging natively.
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return super.onTouchEvent(event)
        }

        val parentScroll = findParentScrollView()
        if (parentScroll != null && !horizontalSwipeLocked) {
            ensureVelocityTracker(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchY = event.rawY
                    lastTouchX = event.rawX
                    handedOffToParent = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (lastTouchY - event.rawY).toInt()
                    lastTouchY = event.rawY
                    // Dragging upward (dy > 0): finish scrolling parent until sticky header is pinned.
                    if (dy > 0 && parentScroll.canScrollVertically(1)) {
                        val before = parentScroll.scrollY
                        parentScroll.scrollBy(0, dy)
                        if (parentScroll.scrollY != before) {
                            handedOffToParent = true
                            return true
                        }
                    }
                    // Dragging downward (dy < 0) at top of RecyclerView: expand parent back up.
                    if (dy < 0 && !canScrollVertically(-1) && parentScroll.canScrollVertically(-1)) {
                        val before = parentScroll.scrollY
                        parentScroll.scrollBy(0, dy)
                        if (parentScroll.scrollY != before) {
                            handedOffToParent = true
                            return true
                        }
                    }
                    handedOffToParent = false
                }
                MotionEvent.ACTION_UP -> {
                    val vt = velocityTracker
                    var vy = 0f
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                        vy = vt.yVelocity
                    }
                    val wasHandedOff = handedOffToParent
                    handedOffToParent = false
                    recycleVelocityTracker()
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (wasHandedOff && abs(vy) > minFlingVelocity) {
                        parentScroll.fling((-vy).toInt())
                        return true
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handedOffToParent = false
                    recycleVelocityTracker()
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        } else if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            handedOffToParent = false
            recycleVelocityTracker()
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.onTouchEvent(event)
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        val boostedY = (velocityY * 1.05f).toInt().coerceIn(-maxFlingVelocity, maxFlingVelocity)
        return super.fling(velocityX, boostedY)
    }

    override fun onDetachedFromWindow() {
        recycleVelocityTracker()
        super.onDetachedFromWindow()
    }
}
