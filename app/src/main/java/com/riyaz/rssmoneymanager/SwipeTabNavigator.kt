package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.NumberPicker
import android.widget.SeekBar
import androidx.recyclerview.widget.RecyclerView
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Unified horizontal swipe navigation across activities, overlays, dialogs, and option bars.
 *
 * - Main screen swipes switch primary tabs while keeping middle-of-row swipe-to-edit/delete
 *   intact on Transaction History (`FastScrollRecyclerView`) and outer-edge tab switching active.
 * - Full-screen overlays register via [registerOverlaySwipe] so sub-tabs swipe reliably over
 *   ScrollViews and clickable cards.
 * - Dialogs register via [installDialogSwipe].
 */
object SwipeTabNavigator {
    const val EDGE_SWIPE_ZONE_DP = 36f
    const val TAG_SWIPE_OPTION_BAR = "swipe_option_bar"

    private data class GestureState(
        var downX: Float = 0f,
        var downY: Float = 0f,
        var ignore: Boolean = false,
        var crossedSlop: Boolean = false,
        var sentCancelToHost: Boolean = false
    )

    private data class OverlaySwipeConfig(
        val tabCount: Int,
        val selectedIndexProvider: () -> Int,
        val onTabSelected: (Int) -> Unit
    )

    private val states = WeakHashMap<Any, GestureState>()
    private val overlaySwipes = WeakHashMap<View, OverlaySwipeConfig>()

    fun registerOverlaySwipe(
        overlayRoot: View,
        tabCount: Int,
        selectedIndexProvider: () -> Int,
        onTabSelected: (Int) -> Unit
    ) {
        if (tabCount < 2) {
            overlaySwipes.remove(overlayRoot)
            return
        }
        overlaySwipes[overlayRoot] = OverlaySwipeConfig(
            tabCount = tabCount,
            selectedIndexProvider = selectedIndexProvider,
            onTabSelected = onTabSelected
        )
    }

    fun installDialogSwipe(
        dialog: Dialog,
        tabCount: Int,
        selectedIndexProvider: () -> Int,
        enabled: () -> Boolean = { true },
        onTabSelected: (Int) -> Unit
    ) {
        if (tabCount < 2) return
        val window = dialog.window ?: return
        val existingCallback = window.callback ?: dialog
        window.callback = object : Window.Callback by existingCallback {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                val decor = window.decorView
                return dispatchWindowTouchEvent(
                    token = dialog,
                    decorView = decor,
                    density = dialog.context.resources.displayMetrics.density.coerceAtLeast(1f),
                    touchSlopPx = ViewConfiguration.get(dialog.context).scaledTouchSlop.toFloat(),
                    screenWidth = dialog.context.resources.displayMetrics.widthPixels,
                    event = event,
                    selectedIndex = selectedIndexProvider(),
                    tabCount = tabCount,
                    enabled = enabled(),
                    respectOptionBars = true,
                    superDispatch = { existingCallback.dispatchTouchEvent(it) },
                    onTabSelected = onTabSelected
                )
            }
        }
    }

    fun dispatchActivityTouchEvent(
        activity: Activity,
        event: MotionEvent,
        selectedIndex: Int,
        tabCount: Int,
        enabled: Boolean = true,
        topOverlay: View? = null,
        superDispatch: (MotionEvent) -> Boolean,
        onTabSelected: (Int) -> Unit
    ): Boolean {
        val overlayConfig = topOverlay?.let { overlaySwipes[it] }
        if (topOverlay != null && overlayConfig == null) {
            states.remove(activity)
            return superDispatch(event)
        }

        val effectiveSelectedIndex = overlayConfig?.selectedIndexProvider?.invoke() ?: selectedIndex
        val effectiveTabCount = overlayConfig?.tabCount ?: tabCount
        val effectiveOnTabSelected = overlayConfig?.onTabSelected ?: onTabSelected

        if (effectiveTabCount < 2 || !enabled) {
            states.remove(activity)
            return superDispatch(event)
        }

        val decor = activity.window?.decorView
        return dispatchWindowTouchEvent(
            token = activity,
            decorView = decor,
            density = activity.resources.displayMetrics.density.coerceAtLeast(1f),
            touchSlopPx = ViewConfiguration.get(activity).scaledTouchSlop.toFloat(),
            screenWidth = activity.resources.displayMetrics.widthPixels,
            event = event,
            selectedIndex = effectiveSelectedIndex,
            tabCount = effectiveTabCount,
            enabled = true,
            respectOptionBars = topOverlay == null,
            superDispatch = superDispatch,
            onTabSelected = effectiveOnTabSelected
        )
    }

    private fun dispatchWindowTouchEvent(
        token: Any,
        decorView: View?,
        density: Float,
        touchSlopPx: Float,
        screenWidth: Int,
        event: MotionEvent,
        selectedIndex: Int,
        tabCount: Int,
        enabled: Boolean,
        respectOptionBars: Boolean,
        superDispatch: (MotionEvent) -> Boolean,
        onTabSelected: (Int) -> Unit
    ): Boolean {
        if (tabCount < 2 || !enabled) {
            states.remove(token)
            return superDispatch(event)
        }

        val state = states.getOrPut(token) { GestureState() }
        val slop = touchSlopPx * 1.6f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state.downX = event.rawX
                state.downY = event.rawY
                state.crossedSlop = false
                state.sentCancelToHost = false
                val containerWidth = (decorView?.width ?: 0).let { if (it > 0) it else screenWidth }
                val checkX = if ((decorView?.width ?: 0) > 0) event.x else event.rawX
                val startedFromEdge = isEdgeSwipeCoordinate(checkX, containerWidth, density)
                state.ignore = isGestureExcludedInDecor(
                    decorView = decorView,
                    x = event.x,
                    y = event.y,
                    density = density,
                    screenWidth = screenWidth,
                    startedFromEdge = startedFromEdge,
                    respectOptionBars = respectOptionBars
                )
                return superDispatch(event)
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1) {
                    state.ignore = true
                    return superDispatch(event)
                }
                if (!state.ignore && !state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    if (abs(dy) > maxOf(slop, 24f * density) && abs(dy) > abs(dx) * 1.25f) {
                        state.ignore = true
                    } else {
                        val minDistancePx = 32f * density
                        state.crossedSlop = abs(dx) > maxOf(slop, minDistancePx) && abs(dx) > abs(dy) * 1.5f
                    }
                }
                if (!state.ignore && state.crossedSlop) {
                    if (!state.sentCancelToHost) {
                        state.sentCancelToHost = true
                        val cancelEvent = MotionEvent.obtain(event)
                        cancelEvent.action = MotionEvent.ACTION_CANCEL
                        superDispatch(cancelEvent)
                        cancelEvent.recycle()
                    }
                    return true
                }
                return superDispatch(event)
            }
            MotionEvent.ACTION_UP -> {
                val handledSwipe = if (!state.ignore && state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    val minCommitPx = 44f * density
                    if (abs(dx) >= minCommitPx && abs(dx) > abs(dy) * 1.4f) {
                        val target = selectedIndex + if (dx < 0f) 1 else -1
                        if (target in 0 until tabCount && target != selectedIndex) {
                            onTabSelected(target)
                            true
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                } else {
                    false
                }
                val wasSlopCrossed = !state.ignore && state.crossedSlop
                states.remove(token)
                if (wasSlopCrossed) {
                    return handledSwipe || true
                }
                return superDispatch(event)
            }
            MotionEvent.ACTION_CANCEL -> {
                states.remove(token)
                return superDispatch(event)
            }
            else -> return superDispatch(event)
        }
    }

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
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        val slop = ViewConfiguration.get(activity).scaledTouchSlop * 1.6f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state.downX = event.rawX
                state.downY = event.rawY
                state.ignore = isGestureExcluded(activity, event.x, event.y, isEdgeTouchForEvent(activity, event))
                state.crossedSlop = false
                state.sentCancelToHost = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1) {
                    state.ignore = true
                    return
                }
                if (!state.ignore && !state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    if (abs(dy) > maxOf(slop, 24f * density) && abs(dy) > abs(dx) * 1.25f) {
                        state.ignore = true
                    } else {
                        val minDistancePx = 40f * density
                        state.crossedSlop = abs(dx) > maxOf(slop, minDistancePx) && abs(dx) > abs(dy) * 1.5f
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!state.ignore && state.crossedSlop) {
                    val dx = event.rawX - state.downX
                    val dy = event.rawY - state.downY
                    val minCommitPx = 44f * density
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

    fun isEdgeTouch(view: View, rawX: Float): Boolean {
        val density = view.resources.displayMetrics.density.coerceAtLeast(1f)
        val metricsWidth = view.resources.displayMetrics.widthPixels
        val containerWidth = if (metricsWidth > 0) metricsWidth else view.width
        val checkX = if (metricsWidth > 0) rawX else {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            rawX - loc[0]
        }
        return isEdgeSwipeCoordinate(checkX, containerWidth, density)
    }

    internal fun isEdgeSwipeCoordinate(x: Float, containerWidth: Int, density: Float): Boolean {
        if (containerWidth <= 0) return false
        val edgePx = EDGE_SWIPE_ZONE_DP * density.coerceAtLeast(1f)
        return x <= edgePx || x >= (containerWidth - edgePx)
    }

    private fun isEdgeTouchForEvent(activity: Activity, event: MotionEvent): Boolean {
        val root = activity.window?.decorView
        val rootWidth = root?.width ?: 0
        val metricsWidth = activity.resources.displayMetrics.widthPixels
        val containerWidth = if (rootWidth > 0) rootWidth else metricsWidth
        val checkX = if (rootWidth > 0) event.x else event.rawX
        return isEdgeSwipeCoordinate(checkX, containerWidth, activity.resources.displayMetrics.density)
    }

    internal fun isViewEdgeSwipeOnly(view: View): Boolean {
        if (view is FastScrollRecyclerView) return true
        val tagStr = view.tag as? String
        return tagStr != null && (
            tagStr.contains("edge_swipe_only", ignoreCase = true) ||
                tagStr.contains("swipe_action_list", ignoreCase = true)
            )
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
                    tagStr.contains("slider", ignoreCase = true) ||
                    tagStr.contains("color_wheel", ignoreCase = true) ||
                    tagStr.contains("rss_fullscreen_color_wheel", ignoreCase = true) ||
                    tagStr.contains("no_tab_swipe", ignoreCase = true)
                )
        ) return true

        if (view.javaClass.simpleName.contains("ColorWheel")) return true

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

    internal fun isGestureExcluded(
        activity: Activity,
        x: Float,
        y: Float,
        startedFromEdge: Boolean = false
    ): Boolean {
        val root = activity.window?.decorView ?: return true
        return isGestureExcludedInDecor(
            decorView = root,
            x = x,
            y = y,
            density = activity.resources.displayMetrics.density,
            screenWidth = activity.resources.displayMetrics.widthPixels,
            startedFromEdge = startedFromEdge,
            respectOptionBars = true
        )
    }

    private fun isGestureExcludedInDecor(
        decorView: View?,
        x: Float,
        y: Float,
        density: Float,
        screenWidth: Int,
        startedFromEdge: Boolean,
        respectOptionBars: Boolean
    ): Boolean {
        val root = decorView ?: return true
        val target = findDeepestView(root, x, y) ?: return false
        val ancestors = generateSequence(target as? View) { it.parent as? View }.toList()
        if (ancestors.any { isViewInteractiveExcluded(it) }) return true
        if (ancestors.any { it is HorizontalScrollView || (it is RecyclerView && it.canScrollHorizontally(1)) }) {
            return true
        }
        if (respectOptionBars && ancestors.any {
                (it.tag as? String)?.contains(TAG_SWIPE_OPTION_BAR, ignoreCase = true) == true
            }
        ) {
            return true
        }
        if (ancestors.any { isViewEdgeSwipeOnly(it) } && !startedFromEdge) {
            return true
        }

        val controlHeight = (80f * density).toInt()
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
     * Attaches horizontal swipe switching directly to a horizontal option bar or sub-container.
     * Supports swipes even when child buttons are clickable inside an option bar.
     */
    fun attach(view: View, tabCount: Int, onSwipe: (direction: Int) -> Unit) {
        if (tabCount < 2) return
        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
        val minCommitPx = 36f * view.resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var blocked = false
        val listener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    blocked = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) blocked = true
                }
                MotionEvent.ACTION_UP -> {
                    if (!blocked) {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (abs(dx) > maxOf(touchSlop * 1.5f, minCommitPx) && abs(dx) > abs(dy) * 1.35f) {
                            onSwipe(if (dx < 0f) 1 else -1)
                            return@OnTouchListener true
                        }
                    }
                }
            }
            false
        }
        view.setOnTouchListener(listener)
    }

    /**
     * Attaches horizontal swipe switching onto an option-bar pill container whose children handle clicks.
     * Tagged with [TAG_SWIPE_OPTION_BAR] so outer Activity swipe ignores the option bar strip itself.
     */
    fun attachOptionBar(
        bar: ViewGroup,
        selectedIndexProvider: () -> Int,
        tabCount: Int,
        onTabSelected: (Int) -> Unit
    ) {
        if (tabCount < 2) return
        bar.tag = TAG_SWIPE_OPTION_BAR
        val touchSlop = ViewConfiguration.get(bar.context).scaledTouchSlop.toFloat()
        val minCommitPx = 32f * bar.resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var swiped = false
        val childListener = View.OnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    swiped = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = abs(event.rawX - downX)
                    val dy = abs(event.rawY - downY)
                    if (!swiped && dx > maxOf(touchSlop * 1.4f, minCommitPx) && dx > dy * 1.35f) {
                        swiped = true
                        v.isPressed = false
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (swiped) {
                        val dx = event.rawX - downX
                        val cur = selectedIndexProvider()
                        val target = (cur + if (dx < 0f) 1 else -1).coerceIn(0, tabCount - 1)
                        if (target != cur) onTabSelected(target)
                        swiped = false
                        v.isPressed = false
                        return@OnTouchListener true
                    }
                }
                MotionEvent.ACTION_CANCEL -> swiped = false
            }
            false
        }
        bar.setOnTouchListener(childListener)
        for (i in 0 until bar.childCount) {
            bar.getChildAt(i).setOnTouchListener(childListener)
        }
    }
}
