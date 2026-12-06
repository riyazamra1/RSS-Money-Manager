package com.riyaz.rssmoneymanager

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Light-background branded SplashActivity with balanced 124dp RSS logo,
 * smooth entrance animation, Razeen Smart Solution brand & version footer,
 * and a comfortable 2.8-second display duration before routing to:
 * 1. First launch -> OnboardingActivity (Full-page animated App Features Flow)
 * 2. Onboarding completed, signed out -> AuthActivity (Login / Register + Real Email OTP)
 * 3. Signed-in verified customer -> MainActivity (App Interface)
 */
class SplashActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var navigated = false

    private val proceedRunnable = Runnable { routeNextScreen() }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        findViewById<TextView>(R.id.splash_footer_version)?.text =
            "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

        val logoCard = findViewById<View>(R.id.splash_logo_card) ?: findViewById(R.id.splash_logo_image)
        val title = findViewById<View>(R.id.splash_app_title)

        val authStore = AuthAccountStore(this)
        val isReturningRun = authStore.isSignedIn() || authStore.isOnboardingCompleted()
        val animDuration = if (isReturningRun) 250L else 450L
        val splashDelay = if (isReturningRun) SPLASH_RETURN_DURATION_MS else SPLASH_DURATION_MS

        logoCard.alpha = 0f
        logoCard.scaleX = 0.88f
        logoCard.scaleY = 0.88f
        logoCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(animDuration)
            .start()

        title?.apply {
            alpha = 0f
            translationY = 10f
            animate().alpha(1f).translationY(0f).setStartDelay(if (isReturningRun) 60L else 120L).setDuration(animDuration).start()
        }

        handler.postDelayed(proceedRunnable, splashDelay)
    }

    private fun routeNextScreen() {
        if (navigated || isFinishing) return
        navigated = true
        handler.removeCallbacks(proceedRunnable)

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
        handler.removeCallbacks(proceedRunnable)
        super.onDestroy()
    }

    companion object {
        internal const val SPLASH_DURATION_MS = 1200L
        internal const val SPLASH_RETURN_DURATION_MS = 450L
    }
}
