package com.riyaz.rssmoneymanager

import android.content.Context
import android.util.AttributeSet
import android.view.ViewConfiguration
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

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        val maxVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
        val boostedY = (velocityY * 1.12f).toInt().coerceIn(-maxVelocity, maxVelocity)
        return super.fling(velocityX, boostedY)
    }
}
