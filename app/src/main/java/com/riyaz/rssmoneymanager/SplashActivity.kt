package com.riyaz.rssmoneymanager

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Light-background branded SplashActivity with balanced 124dp RSS logo,
 * smooth entrance animation, Razeen Smart Solution brand & version footer,
 * with a longer first-install display and a near-instant returning launch before routing to:
 * 1. First launch -> OnboardingActivity (Full-page animated App Features Flow)
 * 2. Onboarding completed, signed out -> AuthActivity (Login / Register + Real Email OTP)
 * 3. Signed-in verified customer -> MainActivity (App Interface)
 */
class SplashActivity : AppCompatActivity() {
    private var navigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        findViewById<TextView>(R.id.splash_footer_version)?.text =
            "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

        val logoCard = findViewById<View>(R.id.splash_logo_card) ?: findViewById(R.id.splash_logo_image)
        val title = findViewById<View>(R.id.splash_app_title)

        // Route as soon as the short branded entrance finishes. There is no
        // first-install hold or returning-user timer; destination screens perform
        // their own required initialization.
        logoCard.alpha = 0f
        logoCard.scaleX = 0.94f
        logoCard.scaleY = 0.94f
        logoCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(ENTRANCE_DURATION_MS)
            .withEndAction { routeNextScreen() }
            .start()

        title?.apply {
            alpha = 0f
            translationY = 6f
            animate().alpha(1f).translationY(0f).setDuration(ENTRANCE_DURATION_MS).start()
        }
    }

    private fun routeNextScreen() {
        if (navigated || isFinishing || isDestroyed) return
        navigated = true
        val authStore = AuthAccountStore(this)
        val nextIntent = when {
            // First-ever launch must complete RSS Core registration before the feature tour
            // or any normal finance-app screen can be opened.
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
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    companion object {
        internal const val ENTRANCE_DURATION_MS = 180L
    }
}
