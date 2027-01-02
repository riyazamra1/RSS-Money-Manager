package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class FullScreenFeaturesAndLockLogoTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        val application = appContext as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "Application database initialization did not finish before test setup"
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("rss_auth_accounts", Context.MODE_PRIVATE).edit().clear().apply()
    }

    @Test
    fun lockScreenHasFourEqualKeypadRowsAndFingerprintStartsDirectly() {
        val controller = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity = controller.get()
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val overlay = PinLockOverlay.show(context = activity, root = root, allowBiometric = true,
                onBiometricAuthenticated = {}, onPinEntered = { _, _, _ -> })
            val keypad = overlay.findViewWithTag<ViewGroup>("pin_lock_keypad")
            assertNotNull("PIN keypad must exist", keypad)
            assertEquals("Keypad must use four evenly sized rows", 4, keypad!!.childCount)
            val rowHeights = (0 until keypad.childCount).map {
                (keypad.getChildAt(it).layoutParams as ViewGroup.MarginLayoutParams).height
            }
            assertTrue("All keypad rows must have equal height", rowHeights.distinct().size == 1)
            val fingerprint = overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE)
            assertNotNull("Fingerprint shortcut must be available", fingerprint)
            fingerprint!!.performClick()
            ShadowLooper.idleMainLooper()
            assertEquals("No custom fingerprint redirect panel should appear", null,
                overlay.findViewWithTag<View>("pin_lock_biometric_panel"))
            assertNotNull("PIN keypad remains available", overlay.findViewWithTag<View>("pin_lock_keypad"))
        } finally {
            ShadowLooper.idleMainLooper()
            controller.pause().stop()
            ShadowLooper.idleMainLooper()
            controller.destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun lockScreenUsesCanvaCoordinatesAndOriginalBrandAssets() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val overlay = PinLockOverlay.show(
                context = activity,
                root = root,
                allowBiometric = true,
                onBiometricAuthenticated = {},
                onPinEntered = { _, _, _ -> }
            ) as ViewGroup

            val canvas = overlay.findViewWithTag<ViewGroup>(PinLockOverlay.TAG_PIN_CARD)
            val date = overlay.findViewWithTag<TextView>(PinLockOverlay.TAG_DATE_VIEW)
            val clock = overlay.findViewWithTag<TextView>(PinLockOverlay.TAG_CLOCK_VIEW)
            val appLogo = overlay.findViewWithTag<ImageView>(PinLockOverlay.TAG_APP_LOGO)
            val companyLogo = overlay.findViewWithTag<ImageView>(PinLockOverlay.TAG_COMPANY_LOGO)
            assertNotNull(canvas)
            assertNotNull(date)
            assertNotNull(clock)
            assertNotNull(appLogo)
            assertNotNull(companyLogo)
            val metrics = activity.resources.displayMetrics
            val designScale = minOf(metrics.widthPixels.toFloat() / 1080f, metrics.heightPixels.toFloat() / 2400f) / metrics.density
            assertEquals("Date must use the Canva top coordinate", (108f * designScale).toInt(), (date!!.layoutParams as android.widget.FrameLayout.LayoutParams).topMargin)
            assertEquals("Clock must follow the date", (187f * designScale).toInt(), (clock!!.layoutParams as android.widget.FrameLayout.LayoutParams).topMargin)
            assertEquals("App logo must sit below the clock", (470f * designScale).toInt(), (appLogo!!.layoutParams as android.widget.FrameLayout.LayoutParams).topMargin)
            assertEquals("Company logo must retain the Canva footer position", (2267.6f * designScale).toInt(), (companyLogo!!.layoutParams as android.widget.FrameLayout.LayoutParams).topMargin)
            assertTrue("Original RSS Money Manager logo resource must be used", appLogo.drawable != null)
            assertTrue("Original Razeen company logo resource must be used", companyLogo.drawable != null)

            val status = overlay.findViewWithTag<TextView>("pin_lock_status_view")
            assertEquals("🔐 Enter 4 Digits Pin or use Biometrics", status?.text.toString())
            val keypad = overlay.findViewWithTag<ViewGroup>(PinLockOverlay.TAG_KEYPAD)
            assertNotNull(keypad)
            assertEquals("Keypad must have four rows", 4, keypad!!.childCount)
            val fingerprint = overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE)
            assertNotNull(fingerprint)
            assertNotNull("Original PIN delete key must be available", findTextViewByText(overlay, "×"))
            assertNotNull("Original fingerprint shortcut must remain in the bottom keypad row", overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE))
            assertNull("Approved lock-screen preview has no oversized Enter key", findTextViewByText(overlay, "↵"))
            assertEquals(Color.WHITE, (canvas!!.background as ColorDrawable).color)
        } finally {
            controller.pause().stop()
            ShadowLooper.idleMainLooper()
            controller.destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun debtRecurringAndTemplatePersistIconAndColor() {
        val customColor = Color.parseColor("#EC4899")

        val debtManager = DebtManager(appContext)
        debtManager.addDebt(
            Debt(
                personName = "Razeen",
                type = "Lent",
                initialMinor = 50000L,
                remainingMinor = 50000L,
                icon = "🚗",
                color = customColor
            )
        )
        val reloadedDebts = DebtManager(appContext).getAllDebts()
        assertEquals(1, reloadedDebts.size)
        assertEquals("🚗", reloadedDebts.first().icon)
        assertEquals(customColor, reloadedDebts.first().color)

        val recManager = RecurringTransactionManager(appContext)
        recManager.add(
            RecurringSchedule(
                description = "Fiber Internet",
                type = "Expense",
                unitMinor = 450000L,
                totalMinor = 450000L,
                category = "Bills",
                wallet = "Bank card",
                frequency = "Monthly",
                nextDueDateMillis = System.currentTimeMillis(),
                icon = "📶",
                color = customColor
            )
        )
        val reloadedSchedules = RecurringTransactionManager(appContext).getAll()
        assertEquals(1, reloadedSchedules.size)
        assertEquals("📶", reloadedSchedules.first().icon)
        assertEquals(customColor, reloadedSchedules.first().color)

        TransactionTemplateManager.add(
            appContext,
            TransactionTemplate(
                title = "Morning Coffee",
                amountMinor = 25000L,
                icon = "☕",
                color = customColor
            )
        )
        val reloadedTemplates = TransactionTemplateManager.getAll(appContext)
        assertEquals(1, reloadedTemplates.size)
        assertEquals("☕", reloadedTemplates.first().icon)
        assertEquals(customColor, reloadedTemplates.first().color)
    }

    @Test
    fun pinAndBiometricLockScreenDisplaysAppLogoAndAcceptsPin() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)

        var capturedPin = ""
        var forgotPinTapped = false
        val overlay = PinLockOverlay.show(
            context = activity,
            root = root,
            titleText = "Enter Password",
            subtitleText = "",
            cancellable = true,
            allowBiometric = true,
            onBiometricAuthenticated = {},
            onPinEntered = { pin, dismiss, _ ->
                capturedPin = pin
                dismiss()
            },
            onForgotPin = { forgotPinTapped = true }
        )

        assertEquals(Color.WHITE, (overlay.background as android.graphics.drawable.ColorDrawable).color)
        assertNotNull("Top date must be visible", overlay.findViewWithTag<View>(PinLockOverlay.TAG_DATE_VIEW))
        assertNotNull("Live digital clock must be visible", overlay.findViewWithTag<View>(PinLockOverlay.TAG_CLOCK_VIEW))
        assertNotNull("Razeen Smart Solution brand logo must be shown", overlay.findViewWithTag<View>(PinLockOverlay.TAG_COMPANY_LOGO))
        assertNotNull("PIN dots must be in the rounded card", overlay.findViewWithTag<View>(PinLockOverlay.TAG_PIN_CARD))
        assertEquals("The reference lock screen does not show a separate title",
            null, overlay.findViewWithTag<TextView>("pin_lock_title"))
        assertEquals("🔐 Enter 4 Digits Pin or use Biometrics",
            overlay.findViewWithTag<TextView>("pin_lock_status_view")?.text.toString())
        val firstDigit = findTextViewByText(overlay, "1")
        assertEquals("Enter PIN digit 1", firstDigit?.contentDescription)
        val forgotPin = overlay.findViewWithTag<TextView>(PinLockOverlay.TAG_FORGOT_PIN)
        assertNotNull("FORGOT PIN action must be visible", forgotPin)
        assertEquals("FORGOT PIN", forgotPin!!.text.toString())
        assertEquals("Forgot PIN recovery using RSS Core email verification", forgotPin.contentDescription)
        forgotPin.performClick()
        assertTrue("FORGOT PIN must invoke the recovery callback", forgotPinTapped)

        val logo = overlay.findViewWithTag<View>(PinLockOverlay.TAG_APP_LOGO)
        assertNotNull("PIN & Biometric lock screen must show app logo", logo)
        assertTrue(logo is ImageView)
        assertEquals(View.VISIBLE, logo.visibility)

        val bioBadge = overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE)
        assertNotNull("Biometric badge must be present on lock screen", bioBadge)
        assertEquals(View.VISIBLE, bioBadge.visibility)

        // Tap 1-2-3-4 on numeric keypad
        listOf("1", "2", "3", "4").forEach { digit ->
            val key = findTextViewByText(overlay, digit)
            assertNotNull("Keypad key $digit should exist", key)
            key!!.performClick()
        }
        assertEquals("PIN should unlock automatically after the final digit, as in the approved preview", "1234", capturedPin)
    }

    @Test
    fun fingerprintUnlockUsesSystemPromptWithoutIntermediateRedirectScreen() {
        val controller = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity = controller.get()
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val overlay = PinLockOverlay.show(context = activity, root = root, allowBiometric = true,
                onBiometricAuthenticated = {}, onPinEntered = { _, _, _ -> })
            ShadowLooper.idleMainLooper()
            assertEquals("No custom fingerprint redirect panel should be shown", null,
                overlay.findViewWithTag<View>("pin_lock_biometric_panel"))
            assertNotNull("PIN keypad must remain visible", overlay.findViewWithTag<View>("pin_lock_keypad"))
            assertNotNull("Fingerprint shortcut must remain available",
                overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE))
        } finally {
            ShadowLooper.idleMainLooper()
            controller.pause().stop()
            ShadowLooper.idleMainLooper()
            controller.destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun forgotPinRecoveryUsesFullScreenAndLocksEmailToTheDeviceRegisteredAccount() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val accountStore = AuthAccountStore(activity)
        accountStore.restoreOrSyncAccount("User@Example.com", "Example User", verified = true)
        accountStore.markAccountVerifiedAndSignIn("user@example.com")

        val recoveryMethod = MainActivity::class.java.getDeclaredMethod("startForgotPinRecovery")
        recoveryMethod.isAccessible = true
        recoveryMethod.invoke(activity)

        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val recoveryPage = root.findViewWithTag<View>("pin_recovery_fullscreen")
        assertNotNull("PIN recovery must open as a full-screen page, not a popup", recoveryPage)
        assertTrue("PIN recovery must not display an AlertDialog", ShadowDialog.getLatestDialog() == null)

        val emailInput = recoveryPage.findViewWithTag<EditText>("forgot_pin_email_input")
        assertNotNull("Recovery must provide an editable email field", emailInput)
        assertEquals("The registered email must not be pre-filled", "", emailInput!!.text.toString())
        assertEquals("The field must ask for an email address", "Enter your registered email", emailInput.hint.toString())
        activity.finish()
    }

    @Test
    fun goalsDebtRecurringAndBudgetsOpenFullScreenWithIconAndColorPickers() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        ShadowLooper.idleMainLooper()

        // 1. Savings Goals -> Full-screen list -> Full-screen Set Goal editor with icon & color pickers
        activity.findViewById<View>(R.id.savings_goals_button).performClick()
        ShadowLooper.idleMainLooper()
        val goalsScreen = root.findViewWithTag<View>("savings_goals_fullscreen")
        assertNotNull("Savings Goals must open full-screen", goalsScreen)
        goalsScreen.findViewWithTag<View>("savings_goals_add_button").performClick()
        ShadowLooper.idleMainLooper()
        val goalEditor = root.findViewWithTag<View>("goal_editor_fullscreen")
        assertNotNull("Set Goal editor must open full-screen", goalEditor)
        assertNotNull(goalEditor.findViewWithTag<View>("icon_color_picker_color_section"))
        assertNotNull(goalEditor.findViewWithTag<View>("icon_color_picker_icon_section"))
        goalEditor.findViewWithTag<View>("goal_editor_fullscreen_back_button").performClick()
        goalsScreen.findViewWithTag<View>("savings_goals_fullscreen_back_button").performClick()

        // 2. Debt Tracking -> Full-screen list -> Full-screen Add Debt editor with icon & color pickers
        activity.findViewById<View>(R.id.debt_tracking_button).performClick()
        ShadowLooper.idleMainLooper()
        val debtScreen = root.findViewWithTag<View>("debt_tracking_fullscreen")
        assertNotNull("Debt Tracking must open full-screen", debtScreen)
        debtScreen.findViewWithTag<View>("debt_tracking_add_button").performClick()
        ShadowLooper.idleMainLooper()
        val debtEditor = root.findViewWithTag<View>("debt_editor_fullscreen")
        assertNotNull("Add Debt editor must open full-screen", debtEditor)
        assertNotNull(debtEditor.findViewWithTag<View>("icon_color_picker_color_section"))
        assertNotNull(debtEditor.findViewWithTag<View>("icon_color_picker_icon_section"))
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertNull("Android Back should close the debt editor", root.findViewWithTag<View>("debt_editor_fullscreen"))
        assertNotNull("Android Back should return to the debt list", root.findViewWithTag<View>("debt_tracking_fullscreen"))
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertNull("Android Back should close the debt list", root.findViewWithTag<View>("debt_tracking_fullscreen"))

        // 3. Recurring Schedules -> Full-screen list -> Full-screen Add Recurring editor with icon & color pickers
        activity.findViewById<View>(R.id.recurring_button).performClick()
        ShadowLooper.idleMainLooper()
        val recScreen = root.findViewWithTag<View>("recurring_schedules_fullscreen")
        assertNotNull("Recurring Schedules must open full-screen", recScreen)
        recScreen.findViewWithTag<View>("recurring_schedules_add_button").performClick()
        ShadowLooper.idleMainLooper()
        val recEditor = root.findViewWithTag<View>("recurring_editor_fullscreen")
        assertNotNull("Add Recurring editor must open full-screen", recEditor)
        assertNotNull(recEditor.findViewWithTag<View>("icon_color_picker_color_section"))
        assertNotNull(recEditor.findViewWithTag<View>("icon_color_picker_icon_section"))
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertNull("Android Back should close the recurring editor", root.findViewWithTag<View>("recurring_editor_fullscreen"))
        assertNotNull("Android Back should return to recurring schedules", root.findViewWithTag<View>("recurring_schedules_fullscreen"))
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertNull("Android Back should close recurring schedules", root.findViewWithTag<View>("recurring_schedules_fullscreen"))

        // 4. Smart Budgets -> Full-screen list -> Full-screen Add Budget editor with icon & color pickers
        activity.findViewById<View>(R.id.budgets_button).performClick()
        ShadowLooper.idleMainLooper()
        val budgetsScreen = root.findViewWithTag<View>("smart_budgets_fullscreen")
        assertNotNull("Smart Budgets must open full-screen", budgetsScreen)
        budgetsScreen.findViewWithTag<View>("smart_budgets_add_button").performClick()
        ShadowLooper.idleMainLooper()
        val budgetEditor = root.findViewWithTag<View>("budget_editor_fullscreen")
        assertNotNull("Add Budget editor must open full-screen", budgetEditor)
        assertNotNull(budgetEditor.findViewWithTag<View>("icon_color_picker_color_section"))
        assertNotNull(budgetEditor.findViewWithTag<View>("icon_color_picker_icon_section"))
    }

    @Test
    fun templatesScreenAndEditorOpenFullScreenWithIconAndColorPickers() {
        val activity = Robolectric.buildActivity(AddTransactionActivity::class.java).setup().get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        ShadowLooper.idleMainLooper()

        activity.findViewById<View>(R.id.entry_templates_fab).performClick()
        ShadowLooper.idleMainLooper()
        val templatesScreen = root.findViewWithTag<View>("templates_fullscreen")
        assertNotNull("Templates screen must open full-screen", templatesScreen)

        templatesScreen.findViewWithTag<View>("templates_add_button").performClick()
        ShadowLooper.idleMainLooper()
        val templateEditor = root.findViewWithTag<View>("template_editor_fullscreen")
        assertNotNull("Template editor must open full-screen", templateEditor)
        assertNotNull(templateEditor.findViewWithTag<View>("icon_color_picker_color_section"))
        assertNotNull(templateEditor.findViewWithTag<View>("icon_color_picker_icon_section"))
    }

    @Test
    fun accountManagerAndPickersUseFullScreenOverlaysWithoutPopups() {
        val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val mainActivity = mainController.get()
        try {
            ShadowLooper.idleMainLooper()
            FullScreenHelper.apply(mainActivity)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val expectedCutoutMode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                assertEquals(
                    expectedCutoutMode,
                    mainActivity.window.attributes.layoutInDisplayCutoutMode
                )
            }

            val booksDialog = AccountBooksUiHelper.showAccountManagerSheet(mainActivity) {}
            try {
                assertTrue("Account manager dialog should be showing", booksDialog.isShowing)
                val attrs = booksDialog.window?.attributes
                assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attrs?.width)
                assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attrs?.height)
            } finally {
                booksDialog.dismiss()
            }
        } finally {
            mainController.pause().stop()
            ShadowLooper.idleMainLooper()
            mainController.destroy()
            ShadowLooper.idleMainLooper()
        }

        val walletController = Robolectric.buildActivity(AddWalletActivity::class.java).setup()
        val walletActivity = walletController.get()
        try {
            ShadowLooper.idleMainLooper()
            walletActivity.findViewById<View>(R.id.wallet_currency_selector_row).performClick()
            ShadowLooper.idleMainLooper()
            val root = walletActivity.findViewById<ViewGroup>(android.R.id.content)
            assertNotNull(
                "Wallet currency picker must open full-screen single-choice overlay",
                root.findViewWithTag<View>("single_choice_fullscreen")
            )
            assertTrue("Wallet currency picker must not open an AlertDialog", ShadowDialog.getShownDialogs().none { it.isShowing })
            walletActivity.onBackPressedDispatcher.onBackPressed()
            ShadowLooper.idleMainLooper()
            assertNull(
                "Back press must dismiss full-screen currency overlay",
                root.findViewWithTag<View>("single_choice_fullscreen")
            )
        } finally {
            walletController.pause().stop()
            ShadowLooper.idleMainLooper()
            walletController.destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    private fun findEditText(root: View): EditText? {
        if (root is EditText) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findEditText(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun findTextViewByText(root: View, target: String): TextView? {
        if (root is TextView && root.text?.toString() == target) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findTextViewByText(root.getChildAt(i), target)
                if (found != null) return found
            }
        }
        return null
    }
}
