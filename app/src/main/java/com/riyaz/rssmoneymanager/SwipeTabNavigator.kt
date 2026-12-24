package com.riyaz.rssmoneymanager

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.NumberPicker
import android.widget.SeekBar
import androidx.recyclerview.widget.RecyclerView
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Activity-wide horizontal tab navigation.
 *
 * Events are observed after normal dispatch, so child clicks, vertical scrolling,
 * text entry, numeric keypads, sliders, dialogs/sheets, and nested horizontal scrollers
 * keep their normal touch handling.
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
                if (event.pointerCount > 1) {
                    state.ignore = true
                    return
                }
                if (!state.ignore && !state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    val slop = ViewConfiguration.get(activity).scaledTouchSlop * 1.6f
                    val minDistancePx = 40f * activity.resources.displayMetrics.density
                    state.crossedSlop = abs(dx) > maxOf(slop, minDistancePx) && abs(dx) > abs(dy) * 1.5f
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!state.ignore && state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    val minCommitPx = 44f * activity.resources.displayMetrics.density
                    if (abs(dx) >= minCommitPx && abs(dx) > abs(dy) * 1.4f) {
                        val target = selectedIndex + if (dx < 0f) 1 else -1
                        if (target in 0 until tabCount && target != selectedIndex) {
                            onTabSelected(target)
                        }
                    }
                }
                states.remove(activity)
            }
            MotionEvent.ACTION_CANCEL -> states.remove(activity)
        }
    }

    internal fun isViewInteractiveExcluded(view: View): Boolean {
        if (view is EditText || view is SeekBar || view is HorizontalScrollView ||
            view is CompoundButton || view is NumberPicker
        ) return true

        val tagStr = view.tag as? String
        if (tagStr != null && (
                tagStr.contains("keypad", ignoreCase = true) ||
                    tagStr.contains("keyboard", ignoreCase = true) ||
                    tagStr.contains("pin_lock", ignoreCase = true) ||
                    tagStr.contains("slider", ignoreCase = true)
                )
        ) return true

        if (view is RecyclerView) {
            val manager = view.layoutManager
            if (manager is androidx.recyclerview.widget.LinearLayoutManager &&
                manager.orientation == RecyclerView.HORIZONTAL
            ) return true
        }

        if (view !is ViewGroup && (view.canScrollHorizontally(-1) || view.canScrollHorizontally(1))) {
            return true
        }
        return false
    }

    private fun isGestureExcluded(activity: Activity, x: Float, y: Float): Boolean {
        val root = activity.window?.decorView ?: return true
        val target = findDeepestView(root, x, y) ?: return false
        val ancestors = generateSequence(target as? View) { it.parent as? View }.toList()
        if (ancestors.any { isViewInteractiveExcluded(it) }) return true
        if (ancestors.any { it is HorizontalScrollView || (it is RecyclerView && it.canScrollHorizontally(1)) }) {
            return true
        }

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
                val childX = x + view.scrollX - (child.left + child.translationX)
                val childY = y + view.scrollY - (child.top + child.translationY)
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
        val minCommitPx = 44f * view.resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var blocked = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    blocked = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) blocked = true
                }
                MotionEvent.ACTION_UP -> {
                    if (!blocked) {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (abs(dx) > maxOf(touchSlop * 2f, minCommitPx) && abs(dx) > abs(dy) * 1.45f) {
                            onSwipe(if (dx < 0f) 1 else -1)
                        }
                    }
                }
            }
            false
        }
    }
}
