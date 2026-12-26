package com.riyaz.rssmoneymanager

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class BackupIntegrityTest {

    @Test
    fun restoreTransactionsRestoresCompleteDateRangeAndVerifiesCount() {
        val context = RuntimeEnvironment.getApplication()
        val application = context as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "Application database initialization did not finish before backup restore test"
        }
        val rows = JSONArray()
        val firstDate = 1_700_000_000_000L
        repeat(40) { index ->
            rows.put(JSONObject().apply {
                put("type", if (index % 2 == 0) "Expense" else "Income")
                put("totalMinor", 1000L + index)
                put("unitMinor", 1000L + index)
                put("description", "History row " + index)
                put("category", if (index % 2 == 0) "Food" else "Salary")
                put("wallet", "Cash")
                put("timestampMillis", firstDate + index * 86_400_000L)
            })
        }

        BackupRestoreManager.restoreTransactionsToRoom(context, rows)

        val restored = kotlinx.coroutines.runBlocking {
            AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot()
        }
        assertEquals(40, restored.size)
        assertEquals(firstDate, restored.minOf { it.date })
        assertEquals(firstDate + 39L * 86_400_000L, restored.maxOf { it.date })
    }

    @Test
    fun testValidBackupStructurePassesValidation() {
        val root = JSONObject()
        val data = JSONObject().apply {
            put("transactions", JSONArray())
            put("wallets", JSONArray())
            put("categories", JSONArray())
        }
        val dataStr = data.toString()
        val digest = MessageDigest.getInstance("SHA-256").digest(dataStr.toByteArray(Charsets.UTF_8))
        val checksum = digest.joinToString("") { "%02x".format(it) }

        root.put("version", 1)
        root.put("app", "com.riyaz.rssmoneymanager")
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", checksum)
        root.put("data", data)

        val result = BackupRestoreManager.validateBackupJson(root.toString())
        assertTrue(result.isValid)
    }

    @Test
    fun testTamperedBackupFailsValidation() {
        val root = JSONObject()
        val data = JSONObject().apply {
            put("transactions", JSONArray())
        }
        root.put("version", 1)
        root.put("app", "com.riyaz.rssmoneymanager")
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", "invalid_checksum_hash_12345")
        root.put("data", data)

        val result = BackupRestoreManager.validateBackupJson(root.toString())
        assertFalse(result.isValid)
    }

    @Test
    fun testForeignAppBackupFailsValidation() {
        val root = JSONObject()
        val data = JSONObject()
        root.put("version", 1)
        root.put("app", "com.other.app")
        root.put("data", data)

        val result = BackupRestoreManager.validateBackupJson(root.toString())
        assertFalse(result.isValid)
    }

    @Test
    fun testEncryptedRmmFileRoundTripAndTamperRejection() {
        val context = RuntimeEnvironment.getApplication()
        val rmmBytes = BackupRestoreManager.createEncryptedRmmBytes(context)
        val rmmText = String(rmmBytes, Charsets.UTF_8)

        // Must carry RMMENC1: encrypted header and never expose raw JSON
        assertTrue(rmmText.startsWith("RMMENC1:"))
        assertFalse(rmmText.contains("\"transactions\""))

        // Only RSS Money Manager can decrypt & validate the .rmm payload
        val decrypted = BackupRestoreManager.decryptRmmBytes(rmmBytes)
        assertTrue(decrypted.isSuccess)
        assertNotNull(decrypted.getOrNull())
        val validation = BackupRestoreManager.validateRmmOrJson(rmmBytes)
        assertTrue(validation.isValid)

        // Tampered .rmm file must fail AES-GCM authentication tag verification
        val tampered = (rmmText.dropLast(4) + "AAAA").toByteArray(Charsets.UTF_8)
        assertTrue(BackupRestoreManager.decryptRmmBytes(tampered).isFailure)
        assertFalse(BackupRestoreManager.validateRmmOrJson(tampered).isValid)
    }

    @Test
    fun testLocalBackupRestoreMustMatchSignedInUser() {
        val context = RuntimeEnvironment.getApplication()
        val authStore = AuthAccountStore(context)

        // Sign in as User A and create a backup
        authStore.registerPendingAccount("Riyaz User A", "usera@rssapps.net", "secret123")
        authStore.markAccountVerifiedAndSignIn("usera@rssapps.net")
        assertEquals("usera@rssapps.net", BackupRestoreManager.resolveCurrentUserEmail(context))

        val userABackupBytes = BackupRestoreManager.createEncryptedRmmBytes(context)

        // User A restoring User A's backup succeeds
        val validForUserA = BackupRestoreManager.validateRmmOrJson(userABackupBytes, context)
        assertTrue(validForUserA.isValid)
        assertEquals("usera@rssapps.net", validForUserA.ownerEmail)

        // Sign in as User B -> restoring User A's backup must fail with user mismatch
        authStore.registerPendingAccount("Other User B", "userb@rssapps.net", "secret123")
        authStore.markAccountVerifiedAndSignIn("userb@rssapps.net")
        assertEquals("userb@rssapps.net", BackupRestoreManager.resolveCurrentUserEmail(context))

        val invalidForUserB = BackupRestoreManager.validateRmmOrJson(userABackupBytes, context)
        assertFalse(invalidForUserB.isValid)
        assertTrue(invalidForUserB.message.contains("User mismatch"))

        // Signed out -> restoring User A's backup must require signing in as User A
        authStore.signOut()
        val invalidWhenSignedOut = BackupRestoreManager.validateRmmOrJson(userABackupBytes, context)
        assertFalse(invalidWhenSignedOut.isValid)
        assertTrue(invalidWhenSignedOut.message.contains("usera@rssapps.net"))

        // Direct restoreBackup() call by User B using User A's decrypted payload must also throw User mismatch
        val decryptedUserA = BackupRestoreManager.decryptRmmBytes(userABackupBytes).getOrThrow()
        val userAData = JSONObject(decryptedUserA).getJSONObject("data")
        authStore.markAccountVerifiedAndSignIn("userb@rssapps.net")
        var directRestoreBlocked = false
        try {
            BackupRestoreManager.restoreBackup(context, userAData)
        } catch (e: IllegalArgumentException) {
            directRestoreBlocked = e.message.orEmpty().contains("User mismatch")
        }
        assertTrue("Direct restoreBackup must reject User A data when signed in as User B", directRestoreBlocked)

        // Unowned/guest backup must NOT restore into signed-in User B
        authStore.signOut()
        val guestBackupBytes = BackupRestoreManager.createEncryptedRmmBytes(context)
        authStore.markAccountVerifiedAndSignIn("userb@rssapps.net")
        val unownedForUserB = BackupRestoreManager.validateRmmOrJson(guestBackupBytes, context)
        assertFalse(unownedForUserB.isValid)
        assertTrue(unownedForUserB.message.contains("User mismatch"))

        // Google Drive local mirror must be strictly scoped per user (User A mirror cannot be restored by User B)
        authStore.markAccountVerifiedAndSignIn("usera@rssapps.net")
        kotlinx.coroutines.runBlocking {
            GoogleDriveSyncManager.uploadEncryptedBackupToDrive(context)
        }
        authStore.signOut()
        authStore.markAccountVerifiedAndSignIn("userb@rssapps.net")
        val driveRestoreForUserB = kotlinx.coroutines.runBlocking {
            GoogleDriveSyncManager.downloadAndRestoreFromDrive(context)
        }
        assertTrue("User B must not be able to restore User A's local mirror", driveRestoreForUserB.isFailure)
        authStore.signOut()
    }

    @Test
    fun testExpandedCurrenciesAndFirstTimeWorkspaceSetup() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(CurrencyManager.SUPPORTED_CURRENCIES.size >= 45)

        CurrencyManager.applyFirstTimeWorkspaceSetup(
            context = context,
            currencyCode = "AED",
            accountName = "Dubai Main Bank",
            accountType = "Bank",
            startMoneyMinor = 250000L, // AED 2,500.00
            firstDayOfWeek = "Sunday",
            firstDayOfMonth = 5,
            startupScreen = "Home (Dashboard)",
            carryOverEnabled = true,
            autoSyncEnabled = true
        )

        assertTrue(CurrencyManager.isFirstTimeWorkspaceSetupCompleted(context))
        assertEquals("AED", CurrencyManager.getSelectedCurrency(context).code)

        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        assertEquals(250000L, prefs.getLong("balanceMinor", 0L))
        val walletsJson = JSONArray(prefs.getString("wallets", "[]"))
        assertTrue(walletsJson.length() >= 1)
        assertEquals("Dubai Main Bank", walletsJson.getJSONObject(0).getString("name"))
        assertEquals(250000L, walletsJson.getJSONObject(0).getLong("openingMinor"))

        GoogleDriveSyncManager.setAutoSyncEnabled(context, false)
    }

    @Test
    fun testSecurityManagerPinBiometricAndImmediateLockInterval() {
        val context = RuntimeEnvironment.getApplication()
        val security = SecurityManager.getInstance(context)
        security.disablePin()

        assertEquals(SecurityManager.LOCK_INTERVAL_IMMEDIATELY, security.getLockIntervalMillis())
        assertEquals("Immediately", security.getLockIntervalLabel())
        assertEquals("Immediately", SecurityManager.LOCK_INTERVAL_OPTIONS.first().label)

        security.setPin("2580")
        security.setBiometricEnabled(true)
        assertTrue(security.isPinEnabled())
        assertTrue(security.isBiometricEnabled())
        assertTrue(security.verifyPin("2580"))

        // With Immediately (0ms), backgrounding immediately requires unlock on resume
        security.setLockIntervalMillis(SecurityManager.LOCK_INTERVAL_IMMEDIATELY)
        security.recordBackgroundTimestamp(1000L)
        assertTrue(security.shouldRequireUnlockOnResume(isSessionCurrentlyUnlocked = true, nowMillis = 1000L))

        // With 30 seconds interval, resuming after 5s stays unlocked, resuming after 35s locks
        security.setLockIntervalMillis(SecurityManager.LOCK_INTERVAL_30_SECONDS)
        security.recordBackgroundTimestamp(1000L)
        assertFalse(security.shouldRequireUnlockOnResume(isSessionCurrentlyUnlocked = true, nowMillis = 6000L))
        assertTrue(security.shouldRequireUnlockOnResume(isSessionCurrentlyUnlocked = true, nowMillis = 36000L))

        security.disablePin()
    }

    @Test
    fun testAutoSyncAndAutoUpdateSettingsPersistence() {
        val context = RuntimeEnvironment.getApplication()

        GoogleDriveSyncManager.setAutoSyncEnabled(context, true)
        GoogleDriveSyncManager.setSyncIntervalMinutes(context, 30L)
        assertTrue(GoogleDriveSyncManager.isAutoSyncEnabled(context))
        assertEquals(30L, GoogleDriveSyncManager.getSyncIntervalMinutes(context))
        assertEquals("Every 30 minutes", GoogleDriveSyncManager.getSyncIntervalLabel(context))

        GoogleDriveSyncManager.setAutoSyncEnabled(context, false)
        assertFalse(GoogleDriveSyncManager.isAutoSyncEnabled(context))

        val updateController = AppUpdateController(context)
        updateController.setAutoUpdateEnabled(false)
        assertFalse(updateController.isAutoUpdateEnabled())
        updateController.setAutoUpdateEnabled(true)
        assertTrue(updateController.isAutoUpdateEnabled())
    }

    @Test
    fun testSlideDrawerFooterAndMonthlyCalendarViewInMainActivity() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val footerLogo = activity.findViewById<ImageView>(R.id.slide_footer_brand_logo)
        val footerBrand = activity.findViewById<TextView>(R.id.slide_footer_brand)
        val footerVersion = activity.findViewById<TextView>(R.id.slide_footer_version)
        assertNotNull(footerLogo)
        assertNotNull(footerBrand)
        assertNotNull(footerVersion)
        assertEquals("Razeen Smart Solution", footerBrand.text.toString())
        assertTrue(footerVersion.text.toString().contains("Version"))

        // Switch to Monthly Calendar view
        val calendarPill = activity.findViewById<TextView>(R.id.home_view_calendar_pill)
        calendarPill.performClick()
        val calendarCard = activity.findViewById<View>(R.id.home_calendar_card)
        assertEquals(View.VISIBLE, calendarCard.visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun testSettingsContainsAboutPrivacyPolicyAndContactForm() {
        val controller = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val activity = controller.get()

        val aboutRow = activity.findViewById<View>(R.id.cfg_about_row)
        val privacyRow = activity.findViewById<View>(R.id.cfg_privacy_row)
        val contactRow = activity.findViewById<View>(R.id.cfg_contact_row)
        val initialSetupRow = activity.findViewById<View>(R.id.cfg_initial_setup_row)

        assertNotNull(aboutRow)
        assertNotNull(privacyRow)
        assertNotNull(contactRow)
        assertNotNull(initialSetupRow)

        aboutRow.performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.about_page).visibility)

        activity.findViewById<View>(R.id.page_back_about).performClick()
        privacyRow.performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.privacy_page).visibility)

        activity.findViewById<View>(R.id.page_back_privacy).performClick()
        contactRow.performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.contact_page).visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun googleDriveBackupNamesAreIsolatedPerRssAccount() {
        val userA = GoogleDriveSyncManager.backupFileNameForUser("usera@example.com")
        val userB = GoogleDriveSyncManager.backupFileNameForUser("userb@example.com")
        val normalizedUserA = GoogleDriveSyncManager.backupFileNameForUser("  USERA@example.com ")

        assertTrue(userA.endsWith(".rmm"))
        assertTrue(userB.endsWith(".rmm"))
        assertFalse(userA == userB)
        assertEquals(userA, normalizedUserA)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            GoogleDriveSyncManager.backupFileNameForUser(" ")
        }
    }

    @Test
    fun encryptedRmmBackupUsesCompressionAndDeduplicationWithoutBreakingRestore() {
        val context = RuntimeEnvironment.getApplication()
        val authStore = AuthAccountStore(context)
        authStore.registerPendingAccount("Riyaz Compact", "compact@rssapps.net", "secret123")
        authStore.markAccountVerifiedAndSignIn("compact@rssapps.net")

        val rows = JSONArray()
        val baseDate = 1_720_000_000_000L
        repeat(400) { index ->
            rows.put(JSONObject().apply {
                put("type", if (index % 3 == 0) "Income" else "Expense")
                put("totalMinor", 25_000L + index * 100L)
                put("unitMinor", 25_000L + index * 100L)
                put("description", "Groceries and household item batch $index")
                put("category", if (index % 3 == 0) "Salary" else "Groceries")
                put("wallet", "Cash")
                put("timestampMillis", baseDate + index * 3_600_000L)
            })
        }
        BackupRestoreManager.restoreTransactionsToRoom(context, rows)

        val plainJson = BackupRestoreManager.createBackupJson(context)
        val rmmBytes = BackupRestoreManager.createEncryptedRmmBytes(context)

        // Active account transactions must not be duplicated inside accountSnapshots[activeAccountId]
        val parsedRoot = JSONObject(plainJson)
        val parsedData = parsedRoot.getJSONObject("data")
        val activeId = parsedData.optString("activeAccountId", AccountBookManager.DEFAULT_ACCOUNT_ID)
        val activeSnapshotMarker = parsedData.getJSONObject("accountSnapshots").optJSONObject(activeId)
        assertNotNull(activeSnapshotMarker)
        assertTrue(activeSnapshotMarker!!.optBoolean(AccountBookManager.INHERITS_ROOT_WORKSPACE_KEY, false))
        assertFalse(activeSnapshotMarker.has("transactions"))

        // GZIP + Base64 AES-GCM .rmm output must be much smaller than raw UTF-8 JSON
        val rawUtf8Size = plainJson.toByteArray(Charsets.UTF_8).size
        assertTrue(
            "Expected compressed .rmm (${rmmBytes.size} B) to be less than half of raw JSON ($rawUtf8Size B)",
            rmmBytes.size * 2 < rawUtf8Size
        )

        // Verify decrypt, validate, and full wipe-and-restore recover all 400 transactions
        val validation = BackupRestoreManager.validateRmmOrJson(rmmBytes, context, "compact@rssapps.net")
        assertTrue("Validation failed: ${validation.message}", validation.isValid)
        assertEquals(400, validation.transactionCount)

        kotlinx.coroutines.runBlocking {
            AppDatabase.getInstance(context).transactionDao().deleteAllTransactions()
        }
        BackupRestoreManager.restoreBackup(context, validation.parsedJson!!)
        val restored = kotlinx.coroutines.runBlocking {
            AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot()
        }
        assertEquals(400, restored.size)
        authStore.signOut()
    }

}
