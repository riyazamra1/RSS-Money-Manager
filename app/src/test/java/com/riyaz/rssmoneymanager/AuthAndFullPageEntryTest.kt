package com.riyaz.rssmoneymanager

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthAndFullPageEntryTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("rss_auth_accounts", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun authAccountStoreHandlesRegistrationOtpVerificationAndReturningLogin() {
        val store = AuthAccountStore(context)
        assertFalse(store.isOnboardingCompleted())
        assertFalse(store.isSignedIn())

        val account = store.registerPendingAccount("Riyaz Razeen", "riyaz@example.com", "secret123")
        assertEquals("riyaz@example.com", account.email)
        assertFalse(account.verified)
        assertTrue(store.verifyPassword(account, "secret123"))
        assertFalse(store.verifyPassword(account, "wrongpass"))

        val otp = store.generateAndStoreOtp("riyaz@example.com", "register")
        assertEquals(6, otp.length)
        assertTrue(otp.all { it.isDigit() })

        val badResult = store.verifyOtp("riyaz@example.com", "000000")
        assertTrue(badResult is AuthAccountStore.OtpVerificationResult.Failure)

        val okResult = store.verifyOtp("riyaz@example.com", otp)
        assertTrue(okResult is AuthAccountStore.OtpVerificationResult.Success)

        val verified = store.markAccountVerifiedAndSignIn("riyaz@example.com")
        assertNotNull(verified)
        assertTrue(verified!!.verified)
        assertTrue(store.isSignedIn())
        assertEquals("Riyaz Razeen", store.currentDisplayName())

        store.signOut()
        assertFalse(store.isSignedIn())

        val returning = store.recordReturningSignIn("riyaz@example.com")
        assertNotNull(returning)
        assertTrue(store.isSignedIn())
    }

    @Test
    fun brandedEmailsContainAppLogoAndRssFooterBranding() {
        val otpHtml = AuthEmailService.buildOtpEmailHtml("Riyaz", "482910", isReturningLogin = false)
        assertTrue(otpHtml.contains("cid:rss-app-logo"))
        assertTrue(otpHtml.contains("border-radius:50%"))
        assertTrue(otpHtml.contains("RSS Money Manager Profile"))
        assertTrue(otpHtml.contains("482910"))
        assertTrue(otpHtml.contains("Razeen Smart Solution"))
        assertTrue(otpHtml.contains("www.rssapps.net"))
        assertTrue(otpHtml.contains("support@rssapps.net"))
        assertTrue(otpHtml.contains("Razeen Secure Solution &bull; Since 2015. All rights reserved."))

        val welcomeHtml = AuthEmailService.buildWelcomeEmailHtml("Riyaz")
        assertTrue(welcomeHtml.contains("cid:rss-app-logo"))
        assertTrue(welcomeHtml.contains("Congratulations"))
        assertTrue(welcomeHtml.contains("Riyaz"))
        assertTrue(welcomeHtml.contains("Razeen Smart Solution"))

        val welcomeBackHtml = AuthEmailService.buildWelcomeBackEmailHtml("Riyaz", "28 Nov 2026, 09:00 AM")
        assertTrue(welcomeBackHtml.contains("cid:rss-app-logo"))
        assertTrue(welcomeBackHtml.contains("Welcome Back, Riyaz!"))
        assertTrue(welcomeBackHtml.contains("28 Nov 2026, 09:00 AM"))
        assertTrue(welcomeBackHtml.contains("Razeen Smart Solution"))

        assertEquals(
            "RSS Money Manager <support@rssapps.net>",
            AuthEmailService.formatFromHeader("support@rssapps.net")
        )
        assertEquals(
            "RSS Money Manager <onboarding@resend.dev>",
            AuthEmailService.formatFromHeader("")
        )

        val encodedAvatar = AuthEmailService.encodeCircularProfileLogoBase64(context)
        assertNotNull(encodedAvatar)
        assertTrue(encodedAvatar!!.isNotEmpty())

        assertTrue(otpHtml.contains("cid:razeen-brand-logo"))
        val encodedBrandLogo = AuthEmailService.buildRazeenBrandLogoPngBase64(context)
        assertNotNull(encodedBrandLogo)
        assertTrue(encodedBrandLogo!!.isNotEmpty())
    }

    @Test
    fun splashRoutesToOnboardingThenAuthThenMain() {
        // 1. Fresh install -> stays on splash before 2800ms, then routes to OnboardingActivity
        val splash1 = Robolectric.buildActivity(SplashActivity::class.java).setup().get()
        assertEquals(
            "Razeen Smart Solution",
            splash1.findViewById<TextView>(R.id.splash_footer_brand).text.toString()
        )
        assertTrue(
            splash1.findViewById<TextView>(R.id.splash_footer_version).text.toString().contains("Version")
        )
        ShadowLooper.idleMainLooper(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
        // Must still be showing splash screen at 500ms (not just a few milliseconds)
        org.junit.Assert.assertNull(shadowOf(splash1).nextStartedActivity)

        ShadowLooper.idleMainLooper(SplashActivity.SPLASH_DURATION_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        val next1 = shadowOf(splash1).nextStartedActivity
        assertNotNull(next1)
        assertEquals(OnboardingActivity::class.java.name, next1.component?.className)

        // 2. Onboarding completed, not signed in -> AuthActivity
        val store = AuthAccountStore(context)
        store.setOnboardingCompleted(true)
        val splash2 = Robolectric.buildActivity(SplashActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(SplashActivity.SPLASH_DURATION_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        val next2 = shadowOf(splash2).nextStartedActivity
        assertNotNull(next2)
        assertEquals(AuthActivity::class.java.name, next2.component?.className)

        // 3. Signed in -> MainActivity
        store.registerPendingAccount("Riyaz", "riyaz@example.com", "secret123")
        store.markAccountVerifiedAndSignIn("riyaz@example.com")
        val splash3 = Robolectric.buildActivity(SplashActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(SplashActivity.SPLASH_DURATION_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        val next3 = shadowOf(splash3).nextStartedActivity
        assertNotNull(next3)
        assertEquals(MainActivity::class.java.name, next3.component?.className)
    }

    @Test
    fun onboardingFeaturesFlowShowsFourSlidesAndNavigatesToAuth() {
        val controller = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val activity = controller.get()
        val pager = activity.findViewById<ViewPager2>(R.id.onboarding_pager)
        assertEquals(4, pager.adapter?.itemCount)

        activity.findViewById<View>(R.id.onboarding_skip_button).performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(AuthActivity::class.java.name, started.component?.className)
        assertTrue(AuthAccountStore(context).isOnboardingCompleted())
        controller.pause().stop().destroy()
    }

    @Test
    fun authActivitySwitchesBetweenRegisterAndSignInModes() {
        val controller = Robolectric.buildActivity(AuthActivity::class.java).setup()
        val activity = controller.get()

        // Verify Razeen Smart Solution brand and app version on Login & Registration page
        val brandFooter = activity.findViewById<TextView>(R.id.auth_footer_brand)
        val versionFooter = activity.findViewById<TextView>(R.id.auth_footer_version)
        assertEquals("Razeen Smart Solution", brandFooter.text.toString())
        assertTrue(versionFooter.text.toString().contains("Version"))

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.auth_name_group).visibility)
        activity.findViewById<View>(R.id.auth_tab_login).performClick()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_name_group).visibility)
        assertEquals("Welcome Back", activity.findViewById<TextView>(R.id.auth_heading).text.toString())
        assertEquals("Razeen Smart Solution", brandFooter.text.toString())
        assertTrue(versionFooter.text.toString().contains("Version"))

        activity.findViewById<View>(R.id.auth_tab_register).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.auth_name_group).visibility)
        controller.pause().stop().destroy()
    }

    @Test
    fun fullPageAddTransactionCalculatesCountTimesAmountAndSavesToDatabase(): Unit = runBlocking {
        val db = AppDatabase.getInstance(context)
        val dao = db.transactionDao()
        dao.deleteAllTransactions()

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<EditText>(R.id.entry_count_input).setText("5")
        activity.findViewById<EditText>(R.id.entry_amount_input).setText("25")
        activity.findViewById<EditText>(R.id.entry_description_input).setText("eggs 🥚")

        // 5 * 25.00 = 125.00 -> 12500 minor units
        assertEquals(12500L, activity.calculateCurrentTotalMinor())

        activity.findViewById<View>(R.id.entry_save_button).performClick()

        val deadline = System.currentTimeMillis() + 3000L
        while (dao.getTransactionCount() < 1 && System.currentTimeMillis() < deadline) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(25L)
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(1, dao.getTransactionCount())
        dao.deleteAllTransactions()
        controller.pause().stop().destroy()
        Unit
    }
}
