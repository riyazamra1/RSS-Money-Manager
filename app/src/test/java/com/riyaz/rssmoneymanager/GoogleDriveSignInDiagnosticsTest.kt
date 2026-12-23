package com.riyaz.rssmoneymanager

import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveSignInDiagnosticsTest {
    @Test
    fun developerErrorExplainsPackageAndShowsInstalledSigningFingerprint() {
        val message = GoogleDriveSignInDiagnostics.messageForStatusCode(
            10,
            signingSha1 = "AA:BB:CC:DD"
        )
        assertTrue(message.contains("com.riyaz.rssmoneymanager"))
        assertTrue(message.contains("SHA-1"))
        assertTrue(message.contains("AA:BB:CC:DD"))
    }

    @Test
    fun cancelledSignInIsNotReportedAsAnUnknownFailure() {
        val message = GoogleDriveSignInDiagnostics.messageForStatusCode(12501)
        assertTrue(message.contains("cancelled"))
    }

    @Test
    fun unknownGoogleSignInErrorsRetainTheirStatusCode() {
        val message = GoogleDriveSignInDiagnostics.messageForStatusCode(9876)
        assertTrue(message.contains("9876"))
    }
}
