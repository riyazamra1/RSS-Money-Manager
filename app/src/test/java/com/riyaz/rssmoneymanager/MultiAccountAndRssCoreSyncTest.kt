package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.Intent
import android.widget.TextView
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
class MultiAccountAndRssCoreSyncTest {

    private lateinit var context: Context
    private var mockServer: HttpServer? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        val application = context as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "Application database initialization did not finish before test setup"
        }
        RssCoreSyncManager.baseUrlOverrideForTests = null
        clearAllAppStorage()
    }

    @After
    fun tearDown() {
        RssCoreSyncManager.baseUrlOverrideForTests = null
        RssCoreSyncManager.autoPushDebounceMsForTests = 1_200L
        mockServer?.stop(0)
        mockServer = null
    }

    private fun clearAllAppStorage() {
        runBlocking {
            AppDatabase.getInstance(context).transactionDao().deleteAllTransactions()
        }
        listOf(
            "money_manager",
            "money_manager_debts",
            "money_manager_recurring",
            "money_manager_smart_memory",
            "rss_category_styles",
            "rss_account_books",
            "rss_core_cloud_sync",
            "rss_auth_accounts",
            "money_manager_account"
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        File(context.filesDir, "rss_account_books").deleteRecursively()
        CategoryIconHelper.reloadFromPrefs(context)
    }

    private fun signInUser(email: String, displayName: String) {
        val authStore = AuthAccountStore(context)
        authStore.restoreOrSyncAccount(email = email, displayName = displayName, password = "password123", verified = true)
        authStore.markAccountVerifiedAndSignIn(email)
    }

    private fun insertRoomTx(
        description: String,
        amountMinor: Long,
        dateMillis: Long,
        type: String = "Expense",
        category: String = "Dining",
        wallet: String = "Cash"
    ) = runBlocking {
        AppDatabase.getInstance(context).transactionDao().insertTransaction(
            Transaction(
                id = 0L,
                amount = amountMinor,
                description = description,
                category = category,
                date = dateMillis,
                type = type,
                count = 1L,
                unitMinor = amountMinor,
                wallet = wallet,
                memo = "",
                recurring = false
            )
        )
    }

    private fun startMockRssCoreServer(): Pair<String, ConcurrentHashMap<String, JSONObject>> {
        val store = ConcurrentHashMap<String, JSONObject>()
        val revCounter = AtomicLong(0L)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        server.createContext("/api/v1/sync/push") { ex ->
            val bodyText = ex.requestBody.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val req = JSONObject(bodyText)
            val email = req.optString("email").trim().lowercase()
            val rev = revCounter.incrementAndGet()
            val updatedAt = req.optLong("updated_at", System.currentTimeMillis())
            val stored = JSONObject().apply {
                put("email", email)
                put("encrypted_payload", req.optString("encrypted_payload"))
                put("checksum", req.optString("checksum"))
                put("updated_at", updatedAt)
                put("revision", rev)
                put("has_data", true)
            }
            store[email] = stored
            val resp = JSONObject().apply {
                put("ok", true)
                put("revision", rev)
                put("updated_at", updatedAt)
                put("message", "Stored encrypted snapshot on RSS Core")
            }.toString().toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        server.createContext("/api/v1/sync/pull") { ex ->
            val query = ex.requestURI.rawQuery.orEmpty()
            val emailParam = query.split("&")
                .mapNotNull { kv ->
                    val parts = kv.split("=", limit = 2)
                    if (parts.size == 2 && parts[0] == "email") URLDecoder.decode(parts[1], "UTF-8") else null
                }
                .firstOrNull().orEmpty().trim().lowercase()

            val stored = store[emailParam]
            val respObj = if (stored != null) {
                JSONObject(stored.toString()).apply { put("ok", true) }
            } else {
                JSONObject().apply {
                    put("ok", true)
                    put("has_data", false)
                    put("found", false)
                }
            }
            val bytes = respObj.toString().toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        server.start()
        mockServer = server
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        return baseUrl to store
    }

    @Test
    fun sameUserCanCreateSwitchRenameAndDeleteMultipleIsolatedAccounts() {
        signInUser("riyaz@example.com", "Riyaz")
        CurrencyManager.setSelectedCurrency(context, "LKR")

        val personalDate = 1_730_000_111_000L
        insertRoomTx(description = "Personal Coffee", amountMinor = 450_00L, dateMillis = personalDate, type = "Expense")

        // Create second account: Business (USD) with opening balance
        val businessResult = AccountBookManager.createAccount(
            context = context,
            name = "Business",
            icon = "💼",
            colorHex = "#8B5CF6",
            currencyCode = "USD",
            openingCashMinor = 100_000L,
            switchImmediately = true
        )
        assertTrue(businessResult.isSuccess)
        val business = businessResult.getOrThrow()

        // Active workspace is now Business (isolated & empty transactions, USD currency)
        assertEquals(business.id, AccountBookManager.getActiveAccountId(context))
        assertEquals("USD", CurrencyManager.getSelectedCurrency(context).code)
        val businessTxBefore = runBlocking { AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot() }
        assertEquals(0, businessTxBefore.size)

        val businessDate = 1_730_099_222_000L
        insertRoomTx(description = "Client Invoice", amountMinor = 250_000L, dateMillis = businessDate, type = "Income", category = "Salary")

        // Switch back to Personal -> verify Personal's exact transaction & LKR currency are intact
        assertTrue(AccountBookManager.switchAccount(context, AccountBookManager.DEFAULT_ACCOUNT_ID).isSuccess)
        assertEquals("LKR", CurrencyManager.getSelectedCurrency(context).code)
        val personalTx = runBlocking { AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot() }
        assertEquals(1, personalTx.size)
        assertEquals("Personal Coffee", personalTx.first().description)
        assertEquals(personalDate, personalTx.first().date)

        // Switch back to Business -> verify Business's exact transaction & USD currency are intact
        assertTrue(AccountBookManager.switchAccount(context, business.id).isSuccess)
        assertEquals("USD", CurrencyManager.getSelectedCurrency(context).code)
        val businessTxAfter = runBlocking { AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot() }
        assertEquals(1, businessTxAfter.size)
        assertEquals("Client Invoice", businessTxAfter.first().description)
        assertEquals(businessDate, businessTxAfter.first().date)

        // Rename Business -> Studio LLC
        val renamed = AccountBookManager.updateAccount(context, business.id, "Studio LLC", "🚀", "#10B981")
        assertTrue(renamed.isSuccess)
        assertEquals("Studio LLC", AccountBookManager.getActiveAccount(context).name)

        // Delete Studio LLC -> falls back cleanly to Personal
        assertTrue(AccountBookManager.deleteAccount(context, business.id).isSuccess)
        assertEquals(1, AccountBookManager.getAllAccounts(context).size)
        assertEquals(AccountBookManager.DEFAULT_ACCOUNT_ID, AccountBookManager.getActiveAccountId(context))

        // Cannot delete the last remaining account
        assertTrue(AccountBookManager.deleteAccount(context, AccountBookManager.DEFAULT_ACCOUNT_ID).isFailure)
    }

    @Test
    fun twoDevicesSameUserSyncAllAccountsAndExactDatesViaRssCore() = runBlocking {
        val (baseUrl, cloudStore) = startMockRssCoreServer()
        val email = "riyaz.sync@example.com"
        val datePersonal = 1_731_200_000_000L
        val dateBusiness = 1_731_500_000_000L

        // --- DEVICE 1 ---
        signInUser(email, "Riyaz")
        CurrencyManager.setSelectedCurrency(context, "LKR")
        insertRoomTx(description = "Home Groceries", amountMinor = 12_500L, dateMillis = datePersonal, type = "Expense", category = "Groceries")

        val bizBook = AccountBookManager.createAccount(
            context = context,
            name = "Business",
            icon = "💼",
            colorHex = "#8B5CF6",
            currencyCode = "USD",
            openingCashMinor = 50_000L,
            switchImmediately = true
        ).getOrThrow()
        insertRoomTx(description = "Web Hosting Sale", amountMinor = 85_000L, dateMillis = dateBusiness, type = "Income", category = "Salary")

        val pushResult = RssCoreSyncManager.syncWithRssCore(context, preferRemoteOnEmpty = true, baseUrl = baseUrl)
        assertTrue("Device 1 push should succeed: ${pushResult.message}", pushResult.ok)
        assertEquals(RssCoreSyncManager.SyncAction.PUSHED, pushResult.action)
        assertEquals(2, pushResult.accountCount)

        // Verify RSS Core received AES-256-GCM encrypted RMM payload (no plaintext leak)
        val cloudRecord = cloudStore[email]
        assertNotNull(cloudRecord)
        val encryptedPayload = cloudRecord!!.optString("encrypted_payload")
        assertTrue(encryptedPayload.startsWith("RMMENC1:"))
        assertFalse(encryptedPayload.contains("Home Groceries"))
        assertFalse(encryptedPayload.contains("Web Hosting Sale"))

        // --- SIMULATE DEVICE 2 (FRESH INSTALL, EMPTY ROOM DB & PREFS) ---
        clearAllAppStorage()
        signInUser(email, "Riyaz")
        assertTrue(AccountBookManager.isLocalWorkspaceEmpty(context))

        val pullResult = RssCoreSyncManager.syncWithRssCore(context, preferRemoteOnEmpty = true, baseUrl = baseUrl)
        assertTrue("Device 2 pull should succeed: ${pullResult.message}", pullResult.ok)
        assertEquals(RssCoreSyncManager.SyncAction.PULLED, pullResult.action)
        assertTrue(pullResult.dataChangedLocally)
        assertEquals(2, pullResult.accountCount)
        assertTrue(CurrencyManager.isFirstTimeWorkspaceSetupCompleted(context))

        // Verify Device 2 has exact same active Business account, currency, transaction & date!
        val device2Accounts = AccountBookManager.getAllAccounts(context)
        assertEquals(2, device2Accounts.size)
        assertEquals(bizBook.id, AccountBookManager.getActiveAccountId(context))
        assertEquals("USD", CurrencyManager.getSelectedCurrency(context).code)

        val d2BizTx = AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot()
        assertEquals(1, d2BizTx.size)
        assertEquals("Web Hosting Sale", d2BizTx.first().description)
        assertEquals(85_000L, d2BizTx.first().amount)
        assertEquals(dateBusiness, d2BizTx.first().date)

        // Switch to Personal on Device 2 -> verify exact same Personal transaction & date!
        assertTrue(AccountBookManager.switchAccount(context, AccountBookManager.DEFAULT_ACCOUNT_ID).isSuccess)
        assertEquals("LKR", CurrencyManager.getSelectedCurrency(context).code)
        val d2PersonalTx = AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot()
        assertEquals(1, d2PersonalTx.size)
        assertEquals("Home Groceries", d2PersonalTx.first().description)
        assertEquals(12_500L, d2PersonalTx.first().amount)
        assertEquals(datePersonal, d2PersonalTx.first().date)
    }

    @Test
    fun concurrentOfflineEditsOnTwoDevicesMergeSafelyWithoutLosingEntries() = runBlocking {
        val (baseUrl, cloudStore) = startMockRssCoreServer()
        val email = "merge.user@example.com"
        val dateA = 1_732_000_000_000L
        val dateB = 1_732_100_000_000L
        val dateC = 1_732_200_000_000L

        // Initial seed on Device 1 & push to RSS Core
        signInUser(email, "Riyaz")
        insertRoomTx(description = "Initial Entry", amountMinor = 1_000L, dateMillis = dateA)
        val initialPush = RssCoreSyncManager.syncWithRssCore(context, baseUrl = baseUrl)
        assertTrue(initialPush.ok)

        // Simulate Device 1 adding "Device 1 Entry" and pushing a newer revision directly to cloudStore
        insertRoomTx(description = "Device 1 Entry", amountMinor = 2_000L, dateMillis = dateB)
        val d1Encrypted = BackupRestoreManager.createEncryptedRmmString(context)
        cloudStore[email] = JSONObject().apply {
            put("email", email)
            put("encrypted_payload", d1Encrypted)
            put("checksum", "rev2_checksum")
            put("updated_at", System.currentTimeMillis() + 5_000L)
            put("revision", 99L)
            put("has_data", true)
        }

        // Now reset local DB to simulate Device 2 which still only had Initial Entry, then adds "Device 2 Offline Entry"
        AppDatabase.getInstance(context).transactionDao().deleteAllTransactions()
        insertRoomTx(description = "Initial Entry", amountMinor = 1_000L, dateMillis = dateA)
        insertRoomTx(description = "Device 2 Offline Entry", amountMinor = 3_000L, dateMillis = dateC)
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = false)

        // Device 2 syncs -> both local & remote changed -> MERGED_AND_PUSHED preserving ALL 3 transactions!
        val mergeResult = RssCoreSyncManager.syncWithRssCore(context, baseUrl = baseUrl)
        assertTrue("Merge sync should succeed: ${mergeResult.message}", mergeResult.ok)
        assertEquals(RssCoreSyncManager.SyncAction.MERGED_AND_PUSHED, mergeResult.action)

        val mergedTx = AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot()
        val descriptions = mergedTx.map { it.description }.toSet()
        assertEquals(setOf("Initial Entry", "Device 1 Entry", "Device 2 Offline Entry"), descriptions)
        assertEquals(dateB, mergedTx.first { it.description == "Device 1 Entry" }.date)
        assertEquals(dateC, mergedTx.first { it.description == "Device 2 Offline Entry" }.date)
    }

    @Test
    fun rssCoreSyncRejectsSnapshotOwnedByDifferentUser() = runBlocking {
        val (baseUrl, cloudStore) = startMockRssCoreServer()

        // Create encrypted snapshot owned by User A
        signInUser("alice@example.com", "Alice")
        insertRoomTx(description = "Alice Secret", amountMinor = 99_900L, dateMillis = 1_733_000_000_000L)
        val alicePayload = BackupRestoreManager.createEncryptedRmmString(context)

        // Maliciously/mistakenly serve Alice's encrypted payload under Bob's lookup key
        cloudStore["bob@example.com"] = JSONObject().apply {
            put("email", "bob@example.com")
            put("encrypted_payload", alicePayload)
            put("checksum", "alice_checksum")
            put("updated_at", System.currentTimeMillis() + 5_000L)
            put("revision", 5L)
            put("has_data", true)
        }

        // Sign in as Bob on fresh device and attempt sync -> MUST be rejected!
        clearAllAppStorage()
        signInUser("bob@example.com", "Bob")
        val result = RssCoreSyncManager.syncWithRssCore(context, baseUrl = baseUrl)
        assertFalse(result.ok)
        assertEquals(0, AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot().size)
    }

    @Test
    fun mainActivityAndSettingsAccountRowOpenMultiAccountManagerSheet() {
        signInUser("riyaz@example.com", "Riyaz")
        CurrencyManager.setFirstTimeWorkspaceSetupCompleted(context, true)

        val mainController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val main = mainController.get()
        val headerName = main.findViewById<TextView>(R.id.home_account_header_name)
        assertTrue(headerName.text.toString().contains("Personal"))

        headerName.performClick()
        val latestMainDialog = ShadowDialog.getLatestDialog()
        assertNotNull("Tapping account header should open Accounts & RSS Core Sync sheet", latestMainDialog)
        assertTrue(latestMainDialog.isShowing)
        latestMainDialog.dismiss()

        val settingsController = Robolectric.buildActivity(
            RssKitMenuActivity::class.java,
            Intent(context, RssKitMenuActivity::class.java)
        ).setup()
        val settings = settingsController.get()
        val autoSyncSwitch = settings.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.cfg_auto_sync_switch)
        assertTrue("Auto-Sync switch should default to ON for automatic RSS Core sync", autoSyncSwitch.isChecked)

        settings.findViewById<android.view.View>(R.id.mgmt_account_row).performClick()
        val latestSettingsDialog = ShadowDialog.getLatestDialog()
        assertNotNull("Tapping Management -> Account should open Accounts & RSS Core Sync sheet", latestSettingsDialog)
        assertTrue(latestSettingsDialog.isShowing)
        latestSettingsDialog.dismiss()
    }

    @Test
    fun autoSyncAutomaticallyPushesOnLocalEditWithoutManualTap() {
        val (baseUrl, cloudStore) = startMockRssCoreServer()
        val email = "autosync.user@example.com"
        signInUser(email, "Riyaz")

        assertTrue("RSS Core Auto-Sync must be enabled by default", RssCoreSyncManager.isAutoSyncEnabled(context))
        RssCoreSyncManager.baseUrlOverrideForTests = baseUrl
        RssCoreSyncManager.autoPushDebounceMsForTests = 50L

        // Simulate adding a transaction & marking local data changed (no manual Sync Now!)
        insertRoomTx(description = "Auto Synced Lunch", amountMinor = 1_550L, dateMillis = 1_735_000_000_000L)
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)

        // Wait up to 3 seconds for automatic background debounced push to land on RSS Core
        val deadline = System.currentTimeMillis() + 3_000L
        while (( !cloudStore.containsKey(email) || RssCoreSyncManager.hasPendingLocalChanges(context)) && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L)
        }

        val pushed = cloudStore[email]
        assertNotNull("Data should automatically push to RSS Core without tapping Sync Now", pushed)
        assertTrue(pushed!!.optString("encrypted_payload").startsWith("RMMENC1:"))
        assertFalse("Pending local changes should be cleared once auto-sync completes", RssCoreSyncManager.hasPendingLocalChanges(context))

        // Add a second transaction -> Instant mode must sync every single transaction automatically
        assertEquals(0L, RssCoreSyncManager.getSyncIntervalMinutes(context))
        insertRoomTx(description = "Second Instant Synced Dinner", amountMinor = 2_450L, dateMillis = 1_735_001_000_000L)
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
        val deadline2 = System.currentTimeMillis() + 3_000L
        while (RssCoreSyncManager.hasPendingLocalChanges(context) && System.currentTimeMillis() < deadline2) {
            Thread.sleep(50L)
        }
        val secondPayload = cloudStore[email]!!.optString("encrypted_payload")
        val secondValidation = BackupRestoreManager.validateRmmOrJson(
            secondPayload.toByteArray(StandardCharsets.UTF_8),
            context,
            email
        )
        assertTrue(secondValidation.isValid)
        assertEquals(2, secondValidation.transactionCount)
    }
    @Test
    fun intentionalInAppClearWaitsForNewLocalDataThenReplacesCloudWithoutRestoringOldSnapshot() = runBlocking {
        val (baseUrl, cloudStore) = startMockRssCoreServer()
        val email = "local.reset@example.com"
        signInUser(email, "Local Reset")

        insertRoomTx("Old cloud transaction", 4_000L, 1_735_100_000_000L)
        val initial = RssCoreSyncManager.syncWithRssCore(context, baseUrl = baseUrl)
        assertTrue(initial.ok)
        val originalCloudPayload = cloudStore[email]?.optString("encrypted_payload").orEmpty()
        assertTrue(originalCloudPayload.isNotBlank())

        // Same sequence as Settings > Clean Local Money Manager Data.
        RssCoreSyncManager.withExclusiveLocalRestore {
            RssCoreSyncManager.beginLocalWorkspaceReset(context)
            AccountBookManager.applyWorkspaceJson(context, JSONObject().put("transactions", org.json.JSONArray()))
            AccountBookManager.saveActiveAccountSnapshot(context)
        }
        assertTrue(RssCoreSyncManager.isAwaitingPostResetData(context))
        assertTrue(AccountBookManager.isLocalWorkspaceEmpty(context))

        val waiting = RssCoreSyncManager.syncWithRssCore(context, preferRemoteOnEmpty = true, baseUrl = baseUrl)
        assertTrue(waiting.ok)
        assertEquals(RssCoreSyncManager.SyncAction.UP_TO_DATE, waiting.action)
        assertTrue(RssCoreSyncManager.isAwaitingPostResetData(context))
        assertTrue(AccountBookManager.isLocalWorkspaceEmpty(context))
        assertEquals(originalCloudPayload, cloudStore[email]?.optString("encrypted_payload"))

        insertRoomTx("New local transaction", 9_500L, 1_735_200_000_000L)
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = false)
        val replaced = RssCoreSyncManager.syncWithRssCore(context, preferRemoteOnEmpty = true, baseUrl = baseUrl)

        assertTrue("New local data should replace the old cloud snapshot: ${replaced.message}", replaced.ok)
        assertEquals(RssCoreSyncManager.SyncAction.PUSHED, replaced.action)
        assertFalse(RssCoreSyncManager.isAwaitingPostResetData(context))
        val cloudPayload = cloudStore[email]?.optString("encrypted_payload").orEmpty()
        assertTrue(originalCloudPayload != cloudPayload)
        val validation = BackupRestoreManager.validateRmmOrJson(
            cloudPayload.toByteArray(StandardCharsets.UTF_8),
            context,
            email
        )
        assertTrue(validation.isValid)
        val cloudTransactions = validation.parsedJson?.optJSONArray("transactions")
        assertEquals(1, cloudTransactions?.length())
        assertEquals("New local transaction", cloudTransactions?.optJSONObject(0)?.optString("description"))
    }

    @Test
    fun walletAndCategoryOnlySetupIsNotTreatedAsAnEmptyWorkspace() {
        signInUser("setup.only@example.com", "Setup Only")
        assertTrue(AccountBookManager.isLocalWorkspaceEmpty(context))

        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val wallets = org.json.JSONArray(prefs.getString("wallets", "[]"))
        wallets.put(JSONObject().apply {
            put("name", "Emergency Fund")
            put("type", "Savings")
            put("openingMinor", 125_000L)
        })
        prefs.edit().putString("wallets", wallets.toString()).commit()
        assertFalse(
            "A user-created wallet must prevent the first cloud pull from replacing local setup",
            AccountBookManager.isLocalWorkspaceEmpty(context)
        )

        clearAllAppStorage()
        signInUser("setup.only@example.com", "Setup Only")
        val categories = org.json.JSONArray(
            context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                .getString("categories", "[]")
        )
        categories.put("Custom Category")
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit().putString("categories", categories.toString()).commit()
        assertFalse(
            "A user-created category must prevent the first cloud pull from replacing local setup",
            AccountBookManager.isLocalWorkspaceEmpty(context)
        )
    }

    @Test
    fun rssCoreUnavailableKeepsExistingSessionAndLocalTransactionsUsable() = runBlocking {
        signInUser("offline.user@example.com", "Offline User")
        val date = 1_735_200_000_000L
        insertRoomTx(
            description = "Saved While RSS Core Is Down",
            amountMinor = 4_250L,
            dateMillis = date
        )
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = false)

        val result = RssCoreSyncManager.syncWithRssCore(
            context = context,
            preferRemoteOnEmpty = true,
            baseUrl = "http://127.0.0.1:1"
        )

        assertFalse("Unavailable RSS Core must report a pending sync, not success", result.ok)
        assertEquals(RssCoreSyncManager.SyncAction.OFFLINE_OR_ERROR, result.action)
        assertTrue("The signed-in local session must remain available", AuthAccountStore(context).isSignedIn())
        val saved = AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot()
        assertEquals(1, saved.size)
        assertEquals("Saved While RSS Core Is Down", saved.first().description)
        assertEquals(date, saved.first().date)
        assertTrue("The local edit must remain pending until the server is reachable",
            RssCoreSyncManager.hasPendingLocalChanges(context))
    }

    @Test
    fun deletingAllLocalTransactionsPushesEmptyWorkspaceInsteadOfRestoringCloudSnapshot() = runBlocking {
        val (baseUrl, cloudStore) = startMockRssCoreServer()
        val email = "delete.sync@example.com"
        signInUser(email, "Riyaz")
        insertRoomTx(
            description = "Transaction That Must Stay Deleted",
            amountMinor = 25_000L,
            dateMillis = 1_735_100_000_000L
        )
        val initial = RssCoreSyncManager.syncWithRssCore(context, baseUrl = baseUrl)
        assertTrue("Initial cloud backup should succeed: ${initial.message}", initial.ok)
        assertTrue(cloudStore.containsKey(email))

        AppDatabase.getInstance(context).transactionDao().deleteAllTransactions()
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit().putString("transactions", "[]").commit()
        Thread.sleep(5L) // Ensure the local deletion timestamp is newer than the saved sync watermark.
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = false)

        val deletionSync = RssCoreSyncManager.syncWithRssCore(context, baseUrl = baseUrl)
        assertTrue("Delete-all sync should succeed: ${deletionSync.message}", deletionSync.ok)
        assertEquals(RssCoreSyncManager.SyncAction.PUSHED, deletionSync.action)

        val encrypted = cloudStore[email]!!.optString("encrypted_payload")
        val validation = BackupRestoreManager.validateRmmOrJson(
            encrypted.toByteArray(StandardCharsets.UTF_8),
            context,
            email
        )
        assertTrue("Replacement cloud snapshot must validate: ${validation.message}", validation.isValid)
        assertFalse(
            "Deleted transaction must not remain in the new cloud snapshot",
            validation.parsedJson.toString().contains("Transaction That Must Stay Deleted")
        )
        assertEquals(0, AppDatabase.getInstance(context).transactionDao().getAllTransactionsSnapshot().size)
    }

}
