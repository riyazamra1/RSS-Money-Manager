package com.riyaz.rssmoneymanager

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SyncSuccessNoticePolicyTest {
    @Test
    fun successNoticeIsShownOnlyOnceAndRemainsAcknowledgedAfterRecreation() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()

        assertTrue(SyncSuccessNoticePolicy.shouldShowAndMark(preferences))
        assertFalse(SyncSuccessNoticePolicy.shouldShowAndMark(preferences))

        // A new Activity/policy call uses the same installation preference.
        val recreatedPreferences = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        assertFalse(SyncSuccessNoticePolicy.shouldShowAndMark(recreatedPreferences))
    }

    @Test
    fun clearingAppPreferencesAllowsTheNextInstallationToShowItsFirstNotice() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()

        assertTrue(SyncSuccessNoticePolicy.shouldShowAndMark(preferences))
        preferences.edit().clear().commit()
        assertTrue(SyncSuccessNoticePolicy.shouldShowAndMark(preferences))
    }
}
