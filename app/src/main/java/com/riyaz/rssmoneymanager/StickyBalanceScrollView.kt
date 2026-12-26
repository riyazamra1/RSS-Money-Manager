package com.riyaz.rssmoneymanager

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.ScrollView
import kotlin.math.abs

class StickyBalanceScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ScrollView(context, attrs, defStyleAttr) {

    var onScrollYChanged: ((Int) -> Unit)? = null
    var onDeepFlingUpwards: ((fromY: Int) -> Unit)? = null
    var onDoublePullDownAtTop: (() -> Unit)? = null

    private var touchStartY = 0f
    private var pullDownCount = 0
    private var lastPullDownMs = 0L
    private var velocityTracker: VelocityTracker? = null
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScrollYChanged?.invoke(t)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStartY = ev.rawY
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(ev)
                velocityTracker?.computeCurrentVelocity(1000, maxFling.toFloat())
                val vy = velocityTracker?.yVelocity ?: 0f
                val dy = ev.rawY - touchStartY
                velocityTracker?.recycle()
                velocityTracker = null

                // Strong downward swipe/fling while scrolled deep -> jump suddenly to top
                if (scrollY > dp(360) && (vy > minFling * 2.8f || dy > dp(160))) {
                    val fromY = scrollY
                    onDeepFlingUpwards?.invoke(fromY)
                }

                // Pull down twice when already at the top (scrollY <= 4)
                if (scrollY <= dp(4) && dy > dp(32)) {
                    val now = System.currentTimeMillis()
                    if (now - lastPullDownMs < 900L) {
                        pullDownCount++
                        if (pullDownCount >= 2) {
                            pullDownCount = 0
                            onDoublePullDownAtTop?.invoke()
                        }
                    } else {
                        pullDownCount = 1
                        lastPullDownMs = now
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

