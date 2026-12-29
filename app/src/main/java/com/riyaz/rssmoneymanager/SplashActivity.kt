package com.riyaz.rssmoneymanager

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Branded SplashActivity using the full-screen RSS Money Manager splash artwork.
 * Shows a smooth minimum splash time with a determinate progress bar below the logo
 * for returning users, and a longer setup duration for new users only.
 */
class SplashActivity : AppCompatActivity() {
    private var navigated = false
    private var isFirstInstallLaunch = false
    private var progressAnimator: ValueAnimator? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val routeRunnable = Runnable { routeNextScreen() }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        val launchPrefs = getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE)
        isFirstInstallLaunch = !launchPrefs.getBoolean(KEY_HAS_SEEN_SPLASH, false)

        val durationMs = if (isFirstInstallLaunch) {
            FIRST_INSTALL_DURATION_MS
        } else {
            RETURNING_DURATION_MS
        }

        // Keep the branded artwork in the Activity window on every launch. The
        // returning-user route is intentionally immediate, but must never expose
        // the plain post-system-splash theme as an empty page.
        setContentView(R.layout.activity_splash)
        findViewById<TextView>(R.id.splash_footer_version)?.text =
            "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        val progressBar = findViewById<ProgressBar>(R.id.splash_progress)
        val statusText = findViewById<TextView>(R.id.splash_status_text)
        if (isFirstInstallLaunch) {
            statusText?.visibility = View.VISIBLE
            progressBar?.visibility = View.VISIBLE
            progressBar?.max = 100
            progressBar?.progress = 0
            progressAnimator = ValueAnimator.ofInt(0, 100).apply {
                duration = durationMs
                interpolator = DecelerateInterpolator(1.25f)
                addUpdateListener { anim ->
                    progressBar?.progress = anim.animatedValue as Int
                }
                start()
            }
        } else {
            statusText?.visibility = View.GONE
            progressBar?.visibility = View.GONE
        }

        // Guarantee routing after the minimum display time even if animations are disabled.
        mainHandler.postDelayed(routeRunnable, durationMs)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(routeRunnable)
        progressAnimator?.cancel()
        progressAnimator = null
        super.onDestroy()
    }

    private fun routeNextScreen() {
        if (navigated || isFinishing || isDestroyed) return
        navigated = true
        mainHandler.removeCallbacks(routeRunnable)
        getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HAS_SEEN_SPLASH, true)
            .apply()
        val authStore = AuthAccountStore(this)
        val nextIntent = when {
            authStore.isSignedIn() && !authStore.isFeatureTourCompleted() ->
                Intent(this, OnboardingActivity::class.java)
            authStore.isSignedIn() && !CurrencyManager.isFirstTimeWorkspaceSetupCompleted(this) ->
                Intent(this, FirstTimeSetupActivity::class.java).apply {
                    putExtra(FirstTimeSetupActivity.EXTRA_INITIAL_LAUNCH, true)
                }
            authStore.isSignedIn() -> Intent(this, MainActivity::class.java)
            authStore.isOnboardingCompleted() -> Intent(this, AuthActivity::class.java).apply {
                putExtra(AuthActivity.EXTRA_INITIAL_MODE, AuthActivity.MODE_LOGIN)
            }
            else -> Intent(this, AuthActivity::class.java).apply {
                putExtra(AuthActivity.EXTRA_INITIAL_MODE, AuthActivity.MODE_REGISTER)
            }
        }
        startActivity(nextIntent)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
    }

    companion object {
        private const val SPLASH_PREFS = "rss_splash"
        private const val KEY_HAS_SEEN_SPLASH = "has_seen_splash"
        // Instant next-tick splash routing for returning users (> 0L preserved for tests).
        internal const val RETURNING_DURATION_MS = 1L
        // Minimal branded welcome duration shown only on first launch for new users.
        internal const val FIRST_INSTALL_DURATION_MS = 80L
        // Preserved constant synced to the longest launch duration for Robolectric tests.
        internal const val ENTRANCE_DURATION_MS = FIRST_INSTALL_DURATION_MS
    }
}
