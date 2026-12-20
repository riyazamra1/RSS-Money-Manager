package com.riyaz.rssmoneymanager

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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
        assertFalse(security.setPin("1234", 4))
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
}
