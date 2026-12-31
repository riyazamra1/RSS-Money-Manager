package com.riyaz.rssmoneymanager

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Collections
import java.util.WeakHashMap

/**
 * Applies true full-screen edge-to-edge immersive mode across every Activity and Dialog window.
 * Hides status & navigation bars while keeping display cutouts and soft keyboard (IME) safe.
 */
object FullScreenHelper {

    private val registeredFocusViews: MutableSet<View> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val registeredInsetViews: MutableSet<View> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    fun apply(activity: Activity) {
        val window = activity.window ?: return
        val contentView = activity.findViewById<View>(android.R.id.content)
        applyToWindow(window, contentView ?: window.decorView)

        val decorView = window.decorView
        if (registeredFocusViews.add(decorView)) {
            decorView.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) {
                    applyToWindow(activity.window, activity.findViewById<View>(android.R.id.content) ?: decorView)
                }
            }
        }

        if (contentView != null && registeredInsetViews.add(contentView)) {
            ViewCompat.setOnApplyWindowInsetsListener(contentView) { view, insets ->
                val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                view.setPadding(0, 0, 0, ime.bottom)
                insets
            }
            ViewCompat.requestApplyInsets(contentView)
        }
    }

    fun applyToWindow(window: Window?, anchorView: View? = window?.decorView) {
        if (window == null) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val targetCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            val lp = window.attributes
            if (lp.layoutInDisplayCutoutMode != targetCutoutMode) {
                lp.layoutInDisplayCutoutMode = targetCutoutMode
                window.attributes = lp
            }
        }
        val target = anchorView ?: window.decorView
        runCatching {
            WindowInsetsControllerCompat(window, target).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
