package com.riyaz.rssmoneymanager

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Horizontal tab navigation that leaves vertical scrolling and child click handling intact.
 * direction is +1 for the next tab and -1 for the previous tab.
 */
object SwipeTabNavigator {
    fun attach(view: View, tabCount: Int, onSwipe: (direction: Int) -> Unit) {
        if (tabCount < 2) return
        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var handled = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    handled = false
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!handled && abs(dx) > touchSlop * 2 && abs(dx) > abs(dy) * 1.35f) {
                        handled = true
                        onSwipe(if (dx < 0f) 1 else -1)
                    }
                }
                MotionEvent.ACTION_CANCEL -> handled = false
            }
            false
        }
    }
}
