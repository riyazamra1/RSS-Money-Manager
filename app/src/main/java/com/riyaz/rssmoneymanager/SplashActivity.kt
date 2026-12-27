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
        setContentView(R.layout.activity_splash)

        val launchPrefs = getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE)
        isFirstInstallLaunch = !launchPrefs.getBoolean(KEY_HAS_SEEN_SPLASH, false)

        findViewById<TextView>(R.id.splash_footer_version)?.text =
            "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

        val statusText = findViewById<TextView>(R.id.splash_status_text)
        statusText?.visibility = if (isFirstInstallLaunch) View.VISIBLE else View.GONE

        val durationMs = if (isFirstInstallLaunch) {
            FIRST_INSTALL_DURATION_MS
        } else {
            RETURNING_DURATION_MS
        }

        val progressBar = findViewById<ProgressBar>(R.id.splash_progress)
        progressBar?.max = 100
        progressBar?.progress = 0

        if (isFirstInstallLaunch) {
            progressAnimator = ValueAnimator.ofInt(0, 100).apply {
                duration = durationMs
                interpolator = DecelerateInterpolator(1.25f)
                addUpdateListener { anim ->
                    progressBar?.progress = anim.animatedValue as Int
                }
                start()
            }
        } else {
            progressBar?.progress = 100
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
        // Minimum splash display time for returning users (near-instant launch).
        internal const val RETURNING_DURATION_MS = 120L
        // Minimal branded welcome duration shown only on first launch for new users.
        internal const val FIRST_INSTALL_DURATION_MS = 450L
        // Preserved constant synced to the longest launch duration for Robolectric tests.
        internal const val ENTRANCE_DURATION_MS = FIRST_INSTALL_DURATION_MS
    }
}
