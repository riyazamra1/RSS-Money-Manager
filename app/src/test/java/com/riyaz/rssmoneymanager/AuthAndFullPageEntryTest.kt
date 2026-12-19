package com.riyaz.rssmoneymanager

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import androidx.viewpager2.widget.ViewPager2
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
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
        val application = context as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "Application database initialization did not finish before test setup"
        }
        // Close any Room singleton left by another Robolectric test and start this
        // class with an isolated on-disk database. This prevents SQLITE_BUSY leaks
        // between activity/database tests.
        AppDatabase.closeForTests()
        context.deleteDatabase("rss_money_manager.db")
        context.getSharedPreferences("rss_auth_accounts", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        AppDatabase.closeForTests()
    }

    @Test
    fun authAccountStoreHandlesRegistrationOtpVerificationAndReturningLogin() {
        val store = AuthAccountStore(context)
        assertFalse(store.isOnboardingCompleted())
        assertFalse(store.isSignedIn())

        val account = store.registerPendingAccount("Riyaz Razeen", "riyaz@example.com", "secret123")
        assertEquals("riyaz@example.com", account.email)
        assertFalse(account.verified)
        assertEquals("", account.passwordHash)
        assertEquals("", account.salt)
        assertFalse(store.verifyPassword(account, "secret123"))

        // OTP is generated and verified by RSS Core, never by the Android account store.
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
    fun otpOnlyAccountRecoveryClearsLegacyPasswordMetadataWithoutSavingANewPassword() {
        val store = AuthAccountStore(context)
        store.registerPendingAccount("Riyaz", "riyaz@example.com", "legacyPassword123")

        val recovered = store.resetPassword("riyaz@example.com", "ignoredNewPassword")

        assertNotNull(recovered)
        assertTrue(recovered!!.verified)
        assertEquals("", recovered.passwordHash)
        assertEquals("", recovered.salt)
        assertFalse(store.verifyPassword(recovered, "ignoredNewPassword"))
    }

    @Test
    fun rssCoreLookupAndRestoreAllowsSignInAfterReinstallWithoutReRegistering() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress(0), 0)
        server.createContext("/api/v1/license/verification-status") { exchange ->
            val rawQuery = exchange.requestURI.rawQuery.orEmpty()
            val query = exchange.requestURI.query.orEmpty()
            val body = if (rawQuery.contains("riyazzamra%40gmail.com") || query.contains("riyazzamra@gmail.com")) {
                """
                {
                  "registered": true,
                  "email_verified": true,
                  "email": "riyazzamra@gmail.com",
                  "display_name": "Riyaz Razeen",
                  "app_key": "rss_app_key_123",
                  "customer_id": "cust_001"
                }
                """.trimIndent()
            } else {
                """{"registered":false,"email_verified":false}"""
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/v1/license/session") { exchange ->
            val body = """{"ok":true,"email_verified":true,"app_key":"rss_app_key_123"}"""
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = RssKitAccountClient(context, baseUrl)

            // Fresh install: no local accounts stored yet
            val store = AuthAccountStore(context)
            org.junit.Assert.assertNull(store.findAccount("riyazzamra@gmail.com"))

            // Query RSS Core by email
            val remote = client.lookupAccount("riyazzamra@gmail.com")
            assertTrue(remote.registered)
            assertTrue(remote.verified)
            assertEquals("Riyaz Razeen", remote.displayName)
            assertEquals("rss_app_key_123", client.appKey())

            // Restore account identity only; RSS Core login OTP is the authentication proof.
            val restored = store.restoreOrSyncAccount(
                email = remote.email,
                displayName = remote.displayName,
                verified = remote.verified
            )
            assertEquals("Riyaz Razeen", restored.displayName)
            assertTrue(restored.verified)
            assertEquals("", restored.passwordHash)
            assertEquals("", restored.salt)

            // RSS Core session succeeds
            val session = client.createSession()
            assertTrue(session.ok)
            assertTrue(session.verified)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rssCoreRequestOtpEnforcesTermsAcceptedForRegisterAndSendsProjectKey() {
        var lastSendPayload = ""
        var lastVerifyPayload = ""
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress(0), 0)
        server.createContext("/api/v1/money-manager/otp/send") { exchange ->
            lastSendPayload = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val body = """{"ok":true,"sent":true,"message":"Verification code sent"}"""
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/v1/money-manager/otp/verify") { exchange ->
            lastVerifyPayload = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val body = """{"ok":true,"verified":true,"message":"Email verified"}"""
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = RssKitAccountClient(context, baseUrl)

            // 1. Register OTP without termsAccepted=true must fail client-side before sending
            val blocked = client.requestOtp("riyaz@example.com", "Riyaz", "register", termsAccepted = false)
            assertFalse(blocked.ok)
            assertEquals("", lastSendPayload)

            // 2. Register OTP with termsAccepted=true sends terms_accepted:true and project_key
            val registerSend = client.requestOtp("riyaz@example.com", "Riyaz", "register", termsAccepted = true)
            assertTrue(registerSend.ok)
            val sendJson = org.json.JSONObject(lastSendPayload)
            assertEquals("riyaz@example.com", sendJson.optString("email"))
            assertEquals("register", sendJson.optString("purpose"))
            assertTrue(sendJson.optBoolean("terms_accepted", false))
            assertEquals("rss-money-manager", sendJson.optString("project_key"))

            // 3. Login and reset_password OTP requests succeed without termsAccepted
            val loginSend = client.requestOtp("riyaz@example.com", "Riyaz", "login", termsAccepted = false)
            assertTrue(loginSend.ok)
            assertEquals("login", org.json.JSONObject(lastSendPayload).optString("purpose"))

            val resetSend = client.requestOtp("riyaz@example.com", "Riyaz", "reset_password", termsAccepted = false)
            assertTrue(resetSend.ok)
            assertEquals("reset_password", org.json.JSONObject(lastSendPayload).optString("purpose"))

            // 4. Verify OTP sends project_key and purpose
            val verified = client.verifyOtp("riyaz@example.com", "123456", "login")
            assertTrue(verified.ok)
            val verifyJson = org.json.JSONObject(lastVerifyPayload)
            assertEquals("123456", verifyJson.optString("otp"))
            assertEquals("login", verifyJson.optString("purpose"))
            assertEquals("rss-money-manager", verifyJson.optString("project_key"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun brandedEmailsContainAppLogoAndRssFooterBranding() {
        val otpHtml = AuthEmailService.buildOtpEmailHtml("Riyaz", "482910", isReturningLogin = false)
        assertTrue(otpHtml.contains("cid:rss-app-logo"))
        assertTrue(otpHtml.contains("border-radius:14px"))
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
            "RSS Money Manager <verify@rssapps.net>",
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
        // 1. Fresh install -> stays on splash before 2800ms, then routes to AuthActivity in register mode
        val splash1 = Robolectric.buildActivity(SplashActivity::class.java).setup().get()
        assertNotNull(
            splash1.findViewById<ImageView>(R.id.splash_footer_brand_logo)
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
        assertEquals(AuthActivity::class.java.name, next1.component?.className)
        assertEquals(AuthActivity.MODE_REGISTER, next1.getStringExtra(AuthActivity.EXTRA_INITIAL_MODE))

        // 2. Onboarding completed, not signed in -> AuthActivity
        val store = AuthAccountStore(context)
        store.setOnboardingCompleted(true)
        val splash2 = Robolectric.buildActivity(SplashActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(SplashActivity.SPLASH_DURATION_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        val next2 = shadowOf(splash2).nextStartedActivity
        assertNotNull(next2)
        assertEquals(AuthActivity::class.java.name, next2.component?.className)

        // 3. Signed in with the post-registration feature tour completed -> MainActivity
        store.registerPendingAccount("Riyaz", "riyaz@example.com", "secret123")
        store.markAccountVerifiedAndSignIn("riyaz@example.com")
        CurrencyManager.setFirstTimeWorkspaceSetupCompleted(context, true)
        store.setFeatureTourCompleted(true)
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

        val container = activity.findViewById<android.widget.LinearLayout>(R.id.auth_credentials_container)
        assertNotNull(container)
        assertEquals(android.view.Gravity.CENTER, container.gravity)

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.auth_name_group).visibility)
        activity.findViewById<View>(R.id.auth_tab_login).performClick()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_name_group).visibility)
        assertEquals("Welcome Back", activity.findViewById<TextView>(R.id.auth_heading).text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.auth_forgot_password_button).visibility)
        assertEquals("Razeen Smart Solution", brandFooter.text.toString())
        assertTrue(versionFooter.text.toString().contains("Version"))

        activity.findViewById<View>(R.id.auth_tab_register).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.auth_name_group).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_confirm_password_group).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_password_label).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_password_frame).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_forgot_password_button).visibility)
        controller.pause().stop().destroy()
    }

    @Test
    fun moneyManagerAuthDoesNotRequireOrPersistDeviceLocalPasswords() {
        val store = AuthAccountStore(context)
        val account = store.registerPendingAccount("Riyaz", "riyaz@example.com", "legacyLocalPass123")
        assertEquals("", account.passwordHash)
        assertEquals("", account.salt)
        assertFalse(store.verifyPassword(account, "legacyLocalPass123"))

        val controller = Robolectric.buildActivity(AuthActivity::class.java).setup()
        val activity = controller.get()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_password_label).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_password_frame).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_confirm_password_group).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_forgot_password_button).visibility)

        activity.findViewById<View>(R.id.auth_tab_login).performClick()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.auth_password_label).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.auth_forgot_password_button).visibility)
        controller.pause().stop().destroy()
    }

    @Test
    fun fullPageAddTransactionCalculatesCountTimesAmountAndSavesToDatabase(): Unit = runBlocking {
        val db = AppDatabase.getInstance(context)
        val dao = db.transactionDao()
        dao.deleteAllTransactions()
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit()
            .putString("wallets_json", JSONArray().put(JSONObject().apply {
                put("name", "Cash"); put("type", "Cash"); put("openingMinor", 0L)
            }).toString()).commit()

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<View>(R.id.entry_category_dropdown).performClick()
        val categoryPicker = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
            .findViewWithTag<View>("shared_category_picker")
        assertNotNull("Full-screen category picker should open", categoryPicker)
        val firstCategory = categoryPicker!!.findViewWithTag<View>("shared_category_option")
        assertNotNull("A selectable category must be available", firstCategory)
        firstCategory!!.performClick()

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

    @Test
    fun newTransactionDateUsesDayMonthYearDisplay() {
        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        val dateText = activity.findViewById<TextView>(R.id.entry_date_picker_button).text.toString()

        assertTrue(dateText.matches(Regex("""\d{2}-[A-Z][a-z]{2}-\d{4}""")))

        controller.pause().stop().destroy()
    }

    @Test
    fun loginPageShowsOriginalLogoWithoutCircleFrame() {
        val controller = Robolectric.buildActivity(AuthActivity::class.java).setup()
        val activity = controller.get()

        val logoView = activity.findViewById<ImageView>(R.id.auth_logo_image)
        assertNotNull(logoView)
        // Logo is no longer wrapped in a circular background FrameLayout
        org.junit.Assert.assertNull(logoView.background)
        val footerLogo = activity.findViewById<ImageView>(R.id.auth_footer_brand_logo)
        assertNotNull(footerLogo)

        controller.pause().stop().destroy()
    }

    @Test
    fun addTransactionSupportsMultiplyAndDivideToggleAndEditableLineItems() {
        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()

        val amountInput = activity.findViewById<EditText>(R.id.entry_amount_input)
        val countInput = activity.findViewById<EditText>(R.id.entry_count_input)
        val opButton = activity.findViewById<TextView>(R.id.entry_calc_operator_button)

        // Default is Multiply (×): 500 * 4 = 2000.00 -> 200000 minor units
        assertEquals("×", opButton.text.toString())
        amountInput.setText("500")
        countInput.setText("4")
        assertEquals(200000L, activity.calculateCurrentTotalMinor())

        // Toggle to Divide (÷): 500 / 4 = 125.00 -> 12500 minor units
        opButton.performClick()
        assertEquals("÷", opButton.text.toString())
        assertEquals(12500L, activity.calculateCurrentTotalMinor())

        // Add a line item and then edit it in place
        activity.findViewById<View>(R.id.entry_add_item_toggle).performClick()
        activity.findViewById<EditText>(R.id.item_name_input).setText("Soap")
        activity.findViewById<EditText>(R.id.item_price_input).setText("120")
        activity.findViewById<EditText>(R.id.item_qty_input).setText("2")
        activity.findViewById<View>(R.id.item_confirm_button).performClick()
        // 2 * 120.00 = 240.00 -> 24000 minor units
        assertEquals(24000L, activity.calculateCurrentTotalMinor())

        // Tap the first rendered line item row (index 1, after header at index 0) to edit it
        val container = activity.findViewById<android.widget.LinearLayout>(R.id.entry_items_section)
        assertEquals(2, container.childCount)
        container.getChildAt(1).performClick()

        activity.findViewById<EditText>(R.id.item_name_input).setText("Bath Soap")
        activity.findViewById<EditText>(R.id.item_price_input).setText("150")
        activity.findViewById<EditText>(R.id.item_qty_input).setText("3")
        activity.findViewById<View>(R.id.item_confirm_button).performClick()
        // Updated to 3 * 150.00 = 450.00 -> 45000 minor units and still 1 item (+ header = 2 children)
        assertEquals(2, container.childCount)
        assertEquals(45000L, activity.calculateCurrentTotalMinor())

        controller.pause().stop().destroy()
    }

    @Test
    fun serverVerifiedReturningLoginMarksRestoredLocalAccountVerified() {
        val store = AuthAccountStore(context)
        val restored = store.restoreOrSyncAccount(
            email = "legacy.customer@example.com",
            displayName = "Legacy Customer",
            verified = false
        )
        assertFalse(restored.verified)
        assertEquals("", restored.passwordHash)
        assertEquals("", restored.salt)

        // The caller invokes recordReturningSignIn only after RSS Core verifies login OTP.
        val signedIn = store.recordReturningSignIn("legacy.customer@example.com")
        assertNotNull(signedIn)
        assertTrue(signedIn!!.verified)
        assertTrue(store.isSignedIn())
    }

}

