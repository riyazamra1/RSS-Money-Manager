package com.riyaz.rssmoneymanager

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
    private fun parseRelease(json: String): Any? {
        val controller = AppUpdateController(RuntimeEnvironment.getApplication())
        val method = AppUpdateController::class.java.getDeclaredMethod(
            "parseLatestApkRelease",
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(controller, json)
    }

    @Test
    fun latestPublishedReleaseIsParsedEvenWhenOlderReleasesAreDrafts() {
        val release = parseRelease(
            """
            {
              "tag_name": "debug-1037",
              "name": "RSS Money Manager Build 1037",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/riyazamra1/RSS-Money-Manager/releases/tag/debug-1037",
              "body": "Version: 1.34\nBuild: 1037\n\n## What's New\n- Fixes in-app update discovery.\n",
              "assets": [{
                "name": "app-debug.apk",
                "browser_download_url": "https://github.com/riyazamra1/RSS-Money-Manager/releases/download/debug-1037/app-debug.apk",
                "digest": "sha256:abcdef"
              }]
            }
            """.trimIndent()
        ) ?: throw AssertionError("Expected latest APK release to be parsed")

        val build = release.javaClass.getDeclaredMethod("getBuildNumber").invoke(release) as Int
        val version = release.javaClass.getDeclaredMethod("getVersionName").invoke(release) as String
        val url = release.javaClass.getDeclaredMethod("getDownloadUrl").invoke(release) as String
        assertEquals(1037, build)
        assertEquals("1.34", version)
        assertTrue(url.endsWith("/debug-1037/app-debug.apk"))
    }

    @Test
    fun latestReleaseWithoutEligibleApkIsIgnored() {
        val draft = """
            {"tag_name":"debug-1038","draft":true,"prerelease":false,"assets":[]}
        """.trimIndent()
        val prerelease = """
            {"tag_name":"debug-1038","draft":false,"prerelease":true,"assets":[]}
        """.trimIndent()
        assertEquals(null, parseRelease(draft))
        assertEquals(null, parseRelease(prerelease))
    }

}
