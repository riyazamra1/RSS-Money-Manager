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
 * - For > 100 items, sizes the viewport strictly to the exact visible space below the pinned
 *   sticky header (no extra bottom empty gap), keeps sub-pixel remainder tracking so drags never
 *   stall or get swallowed, sends clean CANCEL/DOWN boundaries on handoff, and hands fling
 *   momentum cleanly to whichever scroll container owns the motion.
 */
class FastScrollRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    private var lastTouchY = 0f
    private var lastTouchX = 0f
    private var pendingDyRemainder = 0f
    private var horizontalSwipeLocked = false
    private var touchStartedInScreenEdge = false
    private var draggingParent = false
    private var sentCancelToSuper = false
    private var lastDragOrScrollDy = 0
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    /** Callback set by MainActivity so bounded viewport matches exact space below sticky header. */
    var availableViewportHeightProvider: (() -> Int)? = null
    var onDeepFastScrollToTop: ((savedPos: Int, savedOffsetPx: Int) -> Unit)? = null
    var onPullDownAtTop: (() -> Unit)? = null

    fun isCurrentTouchFromScreenEdge(): Boolean = touchStartedInScreenEdge

    private var lastBoundedMode: Boolean? = null

    init {
        addOnScrollListener(object : OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) {
                    lastDragOrScrollDy = dy
                    if (isBoundedMode() && dy < 0 && scrollState == SCROLL_STATE_SETTLING && !canScrollVertically(-1)) {
                        stopScroll()
                        expandParentToTopIfNeeded()
                    }
                }
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (isBoundedMode() && newState == SCROLL_STATE_IDLE && lastDragOrScrollDy < 0 && !draggingParent && !canScrollVertically(-1)) {
                    expandParentToTopIfNeeded()
                    lastDragOrScrollDy = 0
                }
            }
        })
    }

    private fun findParentScrollView(): ScrollView? {
        var current = parent
        while (current is View) {
            if (current is ScrollView) return current
            current = current.parent
        }
        return null
    }

    private fun expandParentToTopIfNeeded() {
        val parentScroll = findParentScrollView() ?: return
        if (parentScroll.scrollY > 0 && !canScrollVertically(-1)) {
            parentScroll.smoothScrollTo(0, 0)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isBoundedMode(): Boolean = (adapter?.itemCount ?: 0) > 100

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val count = adapter?.itemCount ?: 0
        val expandedMeasure = count in 1..100
        val bounded = count > 100

        if (lastBoundedMode != bounded) {
            lastBoundedMode = bounded
            // screen_container already reserves 70dp for the 66dp bottom navigation bar,
            // so only a light 12dp breathing pad is needed below the final transaction card.
            val bottomPad = dp(12)
            if (paddingBottom != bottomPad) {
                setPadding(paddingLeft, paddingTop, paddingRight, bottomPad)
            }
            isNestedScrollingEnabled = false
            overScrollMode = if (bounded) View.OVER_SCROLL_NEVER else View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }

        val measuredHeightSpec = when {
            expandedMeasure -> MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            bounded -> {
                val provided = availableViewportHeightProvider?.invoke() ?: 0
                val fallback = findParentScrollView()?.height?.takeIf { it > 0 }?.let { parentH ->
                    (parentH - dp(200)).coerceAtLeast(dp(300))
                } ?: (resources.displayMetrics.heightPixels * 0.68f).toInt().coerceAtLeast(dp(300))
                val viewportHeight = if (provided > dp(220)) provided else fallback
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

    private fun resetGestureState() {
        horizontalSwipeLocked = false
        draggingParent = false
        sentCancelToSuper = false
        pendingDyRemainder = 0f
        recycleVelocityTracker()
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private fun sendSyntheticEventToSuper(source: MotionEvent, action: Int) {
        val synthetic = MotionEvent.obtain(source)
        synthetic.action = action
        super.onTouchEvent(synthetic)
        synthetic.recycle()
    }

    private fun maxScrollOf(scrollView: ScrollView): Int {
        val child = scrollView.getChildAt(0) ?: return 0
        return (child.height - scrollView.height).coerceAtLeast(0)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val bounded = isBoundedMode()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchY = event.rawY
                lastTouchX = event.rawX
                pendingDyRemainder = 0f
                horizontalSwipeLocked = false
                touchStartedInScreenEdge = SwipeTabNavigator.isEdgeTouch(this, event.rawX)
                draggingParent = false
                sentCancelToSuper = false
                lastDragOrScrollDy = 0
                if (bounded) {
                    // Immediately stop lingering inertia so touch feels instantaneous.
                    stopScroll()
                    ensureVelocityTracker(event)
                    if (!touchStartedInScreenEdge) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.rawX - lastTouchX)
                val dy = abs(event.rawY - lastTouchY)
                if (touchStartedInScreenEdge && dx > dy * 1.25f && dx > touchSlop) {
                    // Edge swipes belong to outer tab navigation (SwipeTabNavigator).
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return false
                } else if (!touchStartedInScreenEdge && dx > dy * 1.35f && dx > touchSlop) {
                    horizontalSwipeLocked = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (!bounded && dy > dx * 1.2f && dy > touchSlop) {
                    // For <= 100 items, let the outer StickyBalanceScrollView drive native
                    // smooth scrolling and fling inertia without interception stutter.
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return false
                } else if (bounded && dy > touchSlop) {
                    ensureVelocityTracker(event)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                resetGestureState()
            }
            MotionEvent.ACTION_CANCEL -> {
                touchStartedInScreenEdge = false
                resetGestureState()
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bounded = isBoundedMode()
        if (!bounded) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return super.onTouchEvent(event)
        }

        val parentScroll = findParentScrollView()
        if (parentScroll == null || horizontalSwipeLocked) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                resetGestureState()
            }
            return super.onTouchEvent(event)
        }

        ensureVelocityTracker(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchY = event.rawY
                lastTouchX = event.rawX
                pendingDyRemainder = 0f
                draggingParent = false
                sentCancelToSuper = false
                lastDragOrScrollDy = 0
                if (!touchStartedInScreenEdge) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return super.onTouchEvent(event)
            }
            MotionEvent.ACTION_MOVE -> {
                val rawDy = (lastTouchY - event.rawY) + pendingDyRemainder
                lastTouchY = event.rawY
                val dy = rawDy.toInt()
                pendingDyRemainder = rawDy - dy

                if (dy == 0) return true
                lastDragOrScrollDy = dy

                val parentMax = maxScrollOf(parentScroll)
                val parentRemainingDown = (parentMax - parentScroll.scrollY).coerceAtLeast(0)

                // Dragging finger UP (dy > 0): pin parent header first, then seamlessly roll
                // any leftover delta directly into the RecyclerView with zero lost pixels.
                if (dy > 0 && parentRemainingDown > 0) {
                    if (!sentCancelToSuper) {
                        sendSyntheticEventToSuper(event, MotionEvent.ACTION_CANCEL)
                        sentCancelToSuper = true
                    }
                    draggingParent = true
                    val consumeByParent = minOf(dy, parentRemainingDown)
                    parentScroll.scrollBy(0, consumeByParent)
                    val remainder = dy - consumeByParent
                    if (remainder > 0 && canScrollVertically(1)) {
                        draggingParent = false
                        scrollBy(0, remainder)
                    }
                    return true
                }

                // Dragging finger DOWN (dy < 0) when RecyclerView is already at its top:
                // smoothly expand parent header back into view, carrying any remainder cleanly.
                if (dy < 0 && !canScrollVertically(-1) && parentScroll.scrollY > 0) {
                    if (!sentCancelToSuper) {
                        sendSyntheticEventToSuper(event, MotionEvent.ACTION_CANCEL)
                        sentCancelToSuper = true
                    }
                    draggingParent = true
                    val consumeByParent = -minOf(-dy, parentScroll.scrollY)
                    parentScroll.scrollBy(0, consumeByParent)
                    return true
                }

                // If we were dragging parent and just finished pinning/expanding, hand control
                // straight into RecyclerView scrollBy so there is never a dead/stuck frame.
                if (draggingParent || sentCancelToSuper) {
                    draggingParent = false
                    scrollBy(0, dy)
                    return true
                }

                return super.onTouchEvent(event)
            }
            MotionEvent.ACTION_UP -> {
                val vt = velocityTracker
                var vy = 0f
                if (vt != null) {
                    vt.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    vy = vt.yVelocity
                }
                val wasDraggingParent = draggingParent || sentCancelToSuper
                val wasReturningToTop = lastDragOrScrollDy < 0 || vy > 0f
                val parentMax = maxScrollOf(parentScroll)
                val parentRemainingDown = (parentMax - parentScroll.scrollY).coerceAtLeast(0)
                resetGestureState()

                if (wasDraggingParent) {
                    if (abs(vy) > minFlingVelocity) {
                        if (vy < 0f) {
                            // Flinging upward into transaction history: if header is almost pinned,
                            // glide header closed and hand full momentum straight to RecyclerView.
                            if (parentRemainingDown <= dp(72)) {
                                if (parentRemainingDown > 0) {
                                    parentScroll.smoothScrollTo(0, parentMax)
                                }
                                fling(0, (-vy).toInt())
                            } else {
                                parentScroll.fling((-vy).toInt())
                            }
                        } else {
                            // Flinging downward toward the top of the screen.
                            val lm = layoutManager as? androidx.recyclerview.widget.LinearLayoutManager
                            val firstPos = lm?.findFirstVisibleItemPosition() ?: 0
                            if (vy > minFlingVelocity * 3.0f && firstPos >= 6) {
                                val firstChild = lm?.findViewByPosition(firstPos)
                                val offset = firstChild?.top ?: 0
                                onDeepFastScrollToTop?.invoke(firstPos, offset)
                                return true
                            }
                            if (canScrollVertically(-1)) {
                                fling(0, (-vy).toInt())
                            } else if (parentScroll.scrollY > 0) {
                                parentScroll.smoothScrollTo(0, 0)
                            } else {
                                onPullDownAtTop?.invoke()
                            }
                        }
                    } else if (wasReturningToTop && !canScrollVertically(-1) && parentScroll.scrollY > 0) {
                        parentScroll.smoothScrollTo(0, 0)
                    }
                    return true
                }
                val handled = super.onTouchEvent(event)
                if (scrollState != SCROLL_STATE_SETTLING && wasReturningToTop && !canScrollVertically(-1) && parentScroll.scrollY > 0) {
                    parentScroll.smoothScrollTo(0, 0)
                }
                return handled
            }
            MotionEvent.ACTION_CANCEL -> {
                resetGestureState()
                return super.onTouchEvent(event)
            }
        }
        return super.onTouchEvent(event)
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        val boundedY = velocityY.coerceIn(-maxFlingVelocity, maxFlingVelocity)
        return super.fling(velocityX, boundedY)
    }

    override fun onDetachedFromWindow() {
        recycleVelocityTracker()
        super.onDetachedFromWindow()
    }
}
