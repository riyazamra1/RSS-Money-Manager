package com.riyaz.rssmoneymanager

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Light-background branded SplashActivity that routes immediately for returning users
 * (0ms fixed delay, zero blank frame) and uses an ultra-brief first-install transition
 * after verifying AuthAccountStore / workspace setup readiness:
 * 1. Signed in, feature tour incomplete -> OnboardingActivity
 * 2. Signed in, workspace setup incomplete -> FirstTimeSetupActivity
 * 3. Signed-in verified customer -> MainActivity
 * 4. Signed out -> AuthActivity
 */
class SplashActivity : AppCompatActivity() {
    private var navigated = false
    private var isFirstInstallLaunch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        val launchPrefs = getSharedPreferences(SPLASH_PREFS, MODE_PRIVATE)
        isFirstInstallLaunch = !launchPrefs.getBoolean(KEY_HAS_SEEN_SPLASH, false)

        findViewById<TextView>(R.id.splash_footer_version)?.text =
            "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

        val logoCard = findViewById<View>(R.id.splash_logo_card) ?: findViewById(R.id.splash_logo_image)
        val title = findViewById<View>(R.id.splash_app_title)

        // Ensure logo and title are immediately opaque so no blank flash ever appears.
        logoCard?.alpha = 1f
        title?.alpha = 1f

        if (!isFirstInstallLaunch) {
            // Returning users open the destination immediately with zero artificial delay.
            routeNextScreen()
            return
        }

        // First install gets a subtle, non-blocking micro-scale settle without delaying startup.
        if (logoCard != null) {
            logoCard.scaleX = 0.96f
            logoCard.scaleY = 0.96f
            logoCard.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(FIRST_INSTALL_DURATION_MS)
                .withEndAction { routeNextScreen() }
                .start()
        } else {
            routeNextScreen()
        }
    }

    private fun routeNextScreen() {
        if (navigated || isFinishing || isDestroyed) return
        navigated = true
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
        // Preserved constant for existing Robolectric tests advancing the main looper.
        internal const val ENTRANCE_DURATION_MS = 650L
        internal const val FIRST_INSTALL_DURATION_MS = 160L
        internal const val RETURNING_DURATION_MS = 0L
    }
}
