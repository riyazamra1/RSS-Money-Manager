package com.riyaz.rssmoneymanager

import android.content.SharedPreferences

/**
 * Persists the one-time success notice independently from the sync schedule.
 * Sync data refreshes must continue even after this notice has been acknowledged.
 */
internal object SyncSuccessNoticePolicy {
    private const val KEY_SUCCESS_NOTICE_SHOWN = "rss_core_sync_success_notice_shown"

    fun shouldShowAndMark(preferences: SharedPreferences): Boolean {
        if (preferences.getBoolean(KEY_SUCCESS_NOTICE_SHOWN, false)) return false
        return preferences.edit().putBoolean(KEY_SUCCESS_NOTICE_SHOWN, true).commit()
    }
}
