package com.riyaz.rssmoneymanager

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateReleaseNotesTest {

    private fun extractNotes(body: String): String {
        val controller = AppUpdateController(RuntimeEnvironment.getApplication())
        val method = AppUpdateController::class.java.getDeclaredMethod(
            "extractReleaseNotes",
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(controller, body) as String
    }

    @Test
    fun releaseScreenUsesTheFeaturesFromThatSpecificRelease() {
        val notes = extractNotes(
            """
            Version: 1.6
            Build: 501

            ## What's New
            - Added recurring transaction reminders.
            - Fixed wallet balance recalculation.
            - Improved CSV export formatting.

            Commit: abc123
            """.trimIndent()
        )

        assertTrue(notes.contains("Added recurring transaction reminders."))
        assertTrue(notes.contains("Fixed wallet balance recalculation."))
        assertTrue(notes.contains("Improved CSV export formatting."))
        assertFalse(notes.contains("Dark-mode switching is more stable."))
    }

    @Test
    fun missingReleaseNotesShowNoticeInsteadOfInventedFeatures() {
        val notes = extractNotes(
            "Automatic APK release from commit abc123. Download this APK directly from the repository."
        )

        assertEquals(
            "Release notes were not published for this build. Please check the release page for details.",
            notes
        )
        assertFalse(notes.contains("Transaction history is grouped by date"))
    }
}
