package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("rss_auth_accounts", Context.MODE_PRIVATE).edit().clear().apply()
    }

    @Test
    fun lockScreenCardHasEqualKeypadRowsAndBiometricPopupHasPinFallback() {
        val controller = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity = controller.get()
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val overlay = PinLockOverlay.show(
                context = activity,
                root = root,
                allowBiometric = true,
                onBiometricAuthenticated = {},
                onPinEntered = { _, _, _ -> }
            )

            val keypad = overlay.findViewWithTag<ViewGroup>("pin_lock_keypad")
            assertNotNull("PIN keypad must exist", keypad)
            assertEquals("Keypad must use four evenly sized rows", 4, keypad!!.childCount)
            assertEquals("🔐 Enter 4 Digits Pin or Use Biometrics",
                overlay.findViewWithTag<TextView>("pin_lock_status_view")?.text.toString())
            val pinCard = overlay.findViewWithTag<View>(PinLockOverlay.TAG_PIN_CARD)
            assertTrue("PIN content must use the rounded reference card",
                pinCard?.background is android.graphics.drawable.GradientDrawable)
            assertTrue("PIN card must have a raised shadow", (pinCard?.elevation ?: 0f) > 0f)
            val rowHeights = (0 until keypad.childCount).map {
                (keypad.getChildAt(it).layoutParams as ViewGroup.MarginLayoutParams).height
            }
            assertTrue("All keypad rows must have equal height", rowHeights.distinct().size == 1)

            overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE).performClick()
            ShadowLooper.idleMainLooper()
            val biometricPanel = overlay.findViewWithTag<ViewGroup>("pin_lock_biometric_panel")
            assertNotNull("Biometric popup should open before system prompt", biometricPanel)
            val biometricCard = biometricPanel!!.findViewWithTag<View>("pin_lock_biometric_card")
            assertTrue("Biometric popup must be a rounded card",
                biometricCard?.background is android.graphics.drawable.GradientDrawable)
            assertTrue("Biometric popup must be anchored to the bottom",
                (((biometricCard?.layoutParams as? android.widget.FrameLayout.LayoutParams)?.gravity
                    ?: 0) and android.view.Gravity.BOTTOM) != 0)
            assertNotNull("Fingerprint action should be available on the custom stage",
                biometricPanel.findViewWithTag<View>("pin_lock_biometric_fingerprint_action"))
            val pinUnlock = biometricPanel.findViewWithTag<View>("pin_lock_biometric_pin_unlock")
            assertNotNull("PIN UNLOCK fallback must be visible", pinUnlock)
            pinUnlock!!.performClick()
            ShadowLooper.idleMainLooper()
            assertEquals("PIN UNLOCK should return to keypad stage", null,
                overlay.findViewWithTag<View>("pin_lock_biometric_panel"))
        } finally {
            ShadowLooper.idleMainLooper()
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
            subtitleText = "Unlock with PIN or Biometric",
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
        assertEquals("Unlock with PIN or Biometric",
            overlay.findViewWithTag<TextView>("pin_lock_status_view")?.text.toString())
        val firstDigit = findTextViewByText(overlay, "1")
        assertEquals("Enter PIN digit 1", firstDigit?.contentDescription)
        val forgotPin = overlay.findViewWithTag<TextView>(PinLockOverlay.TAG_FORGOT_PIN)
        assertNotNull("FORGET PIN action must be visible", forgotPin)
        forgotPin!!.performClick()
        assertTrue("FORGET PIN must invoke the recovery callback", forgotPinTapped)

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
        assertEquals("1234", capturedPin)
    }

    @Test
    fun fingerprintPopupMatchesReferenceCopyAndOffersPinFallback() {
        val controller = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity = controller.get()
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val overlay = PinLockOverlay.show(
                context = activity,
                root = root,
                allowBiometric = true,
                onBiometricAuthenticated = {},
                onPinEntered = { _, _, _ -> }
            )

            overlay.findViewWithTag<View>(PinLockOverlay.TAG_BIOMETRIC_BADGE).performClick()
            ShadowLooper.idleMainLooper()

            val biometricPanel = overlay.findViewWithTag<View>("pin_lock_biometric_panel")
            assertNotNull("Fingerprint unlock must open the reference popup", biometricPanel)
            assertNotNull(biometricPanel!!.findViewWithTag<View>("pin_lock_biometric_card"))
            assertNotNull(biometricPanel.findViewWithTag<View>("pin_lock_biometric_app_logo"))
            assertNotNull(biometricPanel.findViewWithTag<View>("pin_lock_biometric_company_logo"))
            assertEquals("UNLOCK WITH BIOMETRIC",
                biometricPanel.findViewWithTag<TextView>("pin_lock_biometric_title")?.text.toString())
            assertEquals("TOUCH THE FINGERPRINT SENSOR",
                biometricPanel.findViewWithTag<TextView>("pin_lock_biometric_fingerprint_action")?.text.toString())
            val pinUnlock = biometricPanel.findViewWithTag<TextView>("pin_lock_biometric_pin_unlock")
            assertEquals("PIN UNLOCK", pinUnlock?.text.toString())
            assertEquals(Color.parseColor("#173CFF"), pinUnlock?.currentTextColor)
            assertEquals(null, biometricPanel.findViewWithTag<View>("pin_lock_biometric_date"))
            pinUnlock?.performClick()
            ShadowLooper.idleMainLooper()
            assertEquals(null, overlay.findViewWithTag<View>("pin_lock_biometric_panel"))
        } finally {
            ShadowLooper.idleMainLooper()
            controller.pause().stop()
            ShadowLooper.idleMainLooper()
            controller.destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun forgotPinRecoveryLocksEmailToTheDeviceRegisteredAccount() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val accountStore = AuthAccountStore(activity)
        accountStore.restoreOrSyncAccount("User@Example.com", "Example User", verified = true)
        accountStore.markAccountVerifiedAndSignIn("user@example.com")

        val recoveryMethod = MainActivity::class.java.getDeclaredMethod("startForgotPinRecovery")
        recoveryMethod.isAccessible = true
        recoveryMethod.invoke(activity)

        val dialog = ShadowDialog.getLatestDialog() as? androidx.appcompat.app.AlertDialog
        assertNotNull("PIN recovery dialog should open for a signed-in device account", dialog)
        val emailField = findEditText(dialog!!.window!!.decorView)
        assertNotNull("Recovery email input should be present", emailField)
        assertEquals("user@example.com", emailField!!.text.toString())
        assertTrue("Recovery email must be disabled to bind OTP to the device account", !emailField.isEnabled)
        dialog!!.dismiss()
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
        debtEditor.findViewWithTag<View>("debt_editor_fullscreen_back_button").performClick()
        debtScreen.findViewWithTag<View>("debt_tracking_fullscreen_back_button").performClick()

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
        recEditor.findViewWithTag<View>("recurring_editor_fullscreen_back_button").performClick()
        recScreen.findViewWithTag<View>("recurring_schedules_fullscreen_back_button").performClick()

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
