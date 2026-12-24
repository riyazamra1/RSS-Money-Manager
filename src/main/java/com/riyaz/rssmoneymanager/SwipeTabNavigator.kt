package com.riyaz.rssmoneymanager

import android.app.Activity
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.SeekBar
import androidx.recyclerview.widget.RecyclerView
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Activity-wide horizontal tab navigation.
 *
 * Events are observed after normal dispatch, so child clicks, vertical scrolling,
 * text entry and nested horizontal scrollers keep their normal touch handling.
 */
object SwipeTabNavigator {
    private data class GestureState(
        var downX: Float = 0f,
        var downY: Float = 0f,
        var ignore: Boolean = false,
        var crossedSlop: Boolean = false
    )

    private val states = WeakHashMap<Activity, GestureState>()

    fun onTouchEvent(
        activity: Activity,
        event: MotionEvent,
        selectedIndex: Int,
        tabCount: Int,
        enabled: Boolean = true,
        onTabSelected: (Int) -> Unit
    ) {
        if (tabCount < 2 || !enabled) {
            states.remove(activity)
            return
        }

        val state = states.getOrPut(activity) { GestureState() }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state.downX = event.rawX
                state.downY = event.rawY
                state.ignore = isGestureExcluded(activity, event.x, event.y)
                state.crossedSlop = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!state.ignore && !state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    val slop = ViewConfiguration.get(activity).scaledTouchSlop * 1.5f
                    state.crossedSlop = abs(dx) > slop && abs(dx) > abs(dy) * 1.4f
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!state.ignore && state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val target = selectedIndex + if (dx < 0f) 1 else -1
                    if (target in 0 until tabCount && target != selectedIndex) {
                        onTabSelected(target)
                    }
                }
                states.remove(activity)
            }
            MotionEvent.ACTION_CANCEL -> states.remove(activity)
        }
    }

    private fun isGestureExcluded(activity: Activity, x: Float, y: Float): Boolean {
        val root = activity.window?.decorView ?: return true
        val target = findDeepestView(root, x, y) ?: return false
        if (target is EditText || target is SeekBar || target is HorizontalScrollView) return true
        if (target is RecyclerView) {
            val manager = target.layoutManager
            if (manager is androidx.recyclerview.widget.LinearLayoutManager &&
                manager.orientation == RecyclerView.HORIZONTAL
            ) return true
        }
        val ancestors = generateSequence(target as? View) { it.parent as? View }.toList()
        if (ancestors.any { it is HorizontalScrollView }) return true
        val screenWidth = activity.resources.displayMetrics.widthPixels
        val controlHeight = (80f * activity.resources.displayMetrics.density).toInt()
        // Keep swipes on small buttons, chips and icon actions owned by their controls.
        // Large cards and page surfaces remain valid swipe-start areas.
        return ancestors.any { view ->
            view.isClickable && view.height in 1..controlHeight &&
                view.width in 1 until (screenWidth * 0.72f).toInt()
        }
    }

    private fun findDeepestView(view: View, x: Float, y: Float): View? {
        if (view.visibility != View.VISIBLE || x < 0f || y < 0f || x >= view.width || y >= view.height) return null
        if (view is ViewGroup) {
            for (index in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(index)
                val childX = x + view.scrollX - child.left
                val childY = y + view.scrollY - child.top
                val found = findDeepestView(child, childX, childY)
                if (found != null) return found
            }
        }
        return view
    }

    /**
     * Backwards-compatible view-scoped swipe listener for tabs hosted inside overlays.
     * Returns false so the view hierarchy continues handling normal taps and scrolling.
     */
    fun attach(view: View, tabCount: Int, onSwipe: (direction: Int) -> Unit) {
        if (tabCount < 2) return
        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (abs(dx) > touchSlop * 2 && abs(dx) > abs(dy) * 1.35f) {
                        onSwipe(if (dx < 0f) 1 else -1)
                    }
                }
            }
            false
        }
    }
}
