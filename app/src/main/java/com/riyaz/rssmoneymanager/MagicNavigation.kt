package com.riyaz.rssmoneymanager

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * Ultra-fast, responsive animations for tab switches, hero card feedback,
 * and floating action button interactions.
 */
object MagicNavigation {

    fun showDestination(target: View, allDestinations: List<View>) {
        allDestinations.forEach { view ->
            if (view !== target) {
                view.animate().cancel()
                view.alpha = 1f
                view.translationY = 0f
                view.visibility = View.GONE
            }
        }
        if (target.visibility != View.VISIBLE) {
            target.animate().cancel()
            target.alpha = 0.82f
            target.translationY = 4f
            target.visibility = View.VISIBLE
            target.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(140L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    fun crossFadeView(target: View) {
        target.alpha = 0.82f
        target.translationY = 4f
        target.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(80L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun animateTabSelection(view: View) {
        pulseTab(view)
    }

    fun pulseTab(view: View) {
        val scaleX = ObjectAnimator.ofFloat(view, View.SCALE_X, 0.96f, 1.02f, 1.0f)
        val scaleY = ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.96f, 1.02f, 1.0f)
        AnimatorSet().apply {
            playTogether(scaleX, scaleY)
            duration = 95L
            interpolator = OvershootInterpolator(1.05f)
            start()
        }
    }

    fun animateFabPress(fab: View, onEnd: (() -> Unit)? = null) {
        bounceFab(fab, onEnd)
    }

    fun bounceFab(fab: View, onEnd: (() -> Unit)? = null) {
        fab.animate()
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(45L)
            .withEndAction {
                fab.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(65L)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .withEndAction { onEnd?.invoke() }
                    .start()
            }
            .start()
    }

    fun shimmerHeroCard(card: View) {
        card.animate()
            .scaleX(1.008f)
            .scaleY(1.008f)
            .setDuration(60L)
            .withEndAction {
                card.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(75L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            .start()
    }
}
