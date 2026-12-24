package com.riyaz.rssmoneymanager

import android.app.Activity
import android.content.Intent

/**
 * Helper to launch the full-screen FirstTimeSetupActivity workspace configuration screen.
 */
object FirstTimeSetupHelper {

    fun showSetupDialog(
        activity: Activity,
        isInitialLaunch: Boolean = false,
        onCompleted: (() -> Unit)? = null
    ) {
        val intent = Intent(activity, FirstTimeSetupActivity::class.java).apply {
            putExtra(FirstTimeSetupActivity.EXTRA_INITIAL_LAUNCH, isInitialLaunch)
        }
        activity.startActivity(intent)
        // Completion is handled by FirstTimeSetupActivity itself; invoking this callback
        // immediately here used to navigate away before the user could save setup.
    }
}
