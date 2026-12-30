package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecurityManagerLockIntervalTest {
    private fun manager(): SecurityManager {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager_security", Context.MODE_PRIVATE)
            .edit().clear().commit()
        return SecurityManager(context)
    }

    @Test
    fun pinLengthSupportsFourFiveAndSixDigitsAndPersistsWithPin() {
        val security = manager()

        assertTrue(security.getPinLength() == 4)
        assertTrue(security.setPin("12345", 5))
        assertTrue(security.getPinLength() == 5)
        assertTrue(security.verifyPin("12345"))
        assertFalse(security.verifyPin("1234"))

        assertTrue(security.setPin("123456", 6))
        assertTrue(security.getPinLength() == 6)
        assertTrue(security.verifyPin("123456"))
        assertFalse(security.setPin("123", 3))
        assertFalse(security.setPinLength(7))
    }

    @Test
    fun configuredIntervalIsRespectedInsteadOfAlwaysLockingOnMinimize() {
        val security = manager()
        assertTrue(security.setPin("1234"))
        security.setLockIntervalMillis(60_000L)
        val backgroundAt = System.currentTimeMillis()
        security.markMinimized()

        assertFalse(security.shouldRequireUnlockOnResume(true, backgroundAt + 30_000L))
        assertTrue(security.shouldRequireUnlockOnResume(true, backgroundAt + 61_000L))
    }

    @Test
    fun immediateIntervalRequiresUnlockAfterMinimize() {
        val security = manager()
        assertTrue(security.setPin("1234"))
        security.setLockIntervalMillis(SecurityManager.LOCK_INTERVAL_IMMEDIATELY)
        security.markMinimized()

        assertTrue(security.shouldRequireUnlockOnResume(true, System.currentTimeMillis()))
    }

    @Test
    fun appLockSwitchCanBeEnabledBeforePinIsCreatedWithoutLockingTheApp() {
        val security = manager()
        security.setPinLockEnabled(true)

        assertTrue(security.isPinLockSwitchOn())
        assertFalse(security.hasPin())
        assertFalse(security.isPinEnabled())
    }

    @Test
    fun turningAppLockOffKeepsTheConfiguredPinForLaterReEnable() {
        val security = manager()
        assertTrue(security.setPin("1234"))
        security.setPinLockEnabled(false)

        assertFalse(security.isPinEnabled())
        assertTrue(security.hasPin())
        assertTrue(security.verifyPin("1234"))

        security.setPinLockEnabled(true)
        assertTrue(security.isPinEnabled())
    }

    @Test
    fun disablingPinClearsPendingBackgroundLockState() {
        val security = manager()
        assertTrue(security.setPin("1234"))
        security.markMinimized()
        security.disablePin()

        assertFalse(security.shouldRequireUnlockOnResume(false))
    }

    @Test
    fun standaloneQuickAddBypassesGlobalAppLockWithoutUnlockingSession() {
        val context = RuntimeEnvironment.getApplication()
        val security = SecurityManager.getInstance(context)
        try {
            assertTrue(security.setPin("1234"))
            security.setLockIntervalMillis(SecurityManager.LOCK_INTERVAL_IMMEDIATELY)
            SecurityManager.processSessionUnlocked = false
            security.markMinimized()

            val intent = Intent(context, AddTransactionActivity::class.java).apply {
                putExtra(AddTransactionActivity.EXTRA_STANDALONE_ENTRY, true)
                putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Expense")
            }
            val activity = Robolectric.buildActivity(AddTransactionActivity::class.java, intent).setup().get()
            assertTrue(GlobalAppLockHelper.isStandaloneQuickAdd(activity))
            GlobalAppLockHelper.enforceIfNeeded(activity)

            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            assertNull(root.findViewWithTag<View>("pin_lock_overlay_root"))
            assertFalse(security.hasUnlockedSession())
        } finally {
            SecurityManager.processSessionUnlocked = false
            security.disablePin()
        }
    }

    @Test
    fun normalAndEditAddTransactionStillRequireGlobalAppLock() {
        val context = RuntimeEnvironment.getApplication()
        val security = SecurityManager.getInstance(context)
        try {
            assertTrue(security.setPin("1234"))
            security.setLockIntervalMillis(SecurityManager.LOCK_INTERVAL_IMMEDIATELY)
            SecurityManager.processSessionUnlocked = false
            security.markMinimized()

            val editIntent = Intent(context, AddTransactionActivity::class.java).apply {
                putExtra(AddTransactionActivity.EXTRA_STANDALONE_ENTRY, true)
                putExtra(AddTransactionActivity.EXTRA_TRANSACTION_ID, 42L)
            }
            val editActivity = Robolectric.buildActivity(AddTransactionActivity::class.java, editIntent).setup().get()
            assertFalse(GlobalAppLockHelper.isStandaloneQuickAdd(editActivity))
            GlobalAppLockHelper.enforceIfNeeded(editActivity)
            val editRoot = editActivity.findViewById<ViewGroup>(android.R.id.content)
            assertNotNull(editRoot.findViewWithTag<View>("pin_lock_overlay_root"))

            val normalActivity = Robolectric.buildActivity(AddTransactionActivity::class.java).setup().get()
            assertFalse(GlobalAppLockHelper.isStandaloneQuickAdd(normalActivity))
            GlobalAppLockHelper.enforceIfNeeded(normalActivity)
            val normalRoot = normalActivity.findViewById<ViewGroup>(android.R.id.content)
            assertNotNull(normalRoot.findViewWithTag<View>("pin_lock_overlay_root"))
        } finally {
            SecurityManager.processSessionUnlocked = false
            security.disablePin()
        }
    }
}
