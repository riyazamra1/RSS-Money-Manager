package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.runBlocking
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Handles versioned backup & restore, CSV export, and encrypted `.rmm` binary backups
 * that only RSS Money Manager can decrypt and open, with strict user-ownership verification
 * so local/cloud backups can only be restored by the matching authenticated user.
 */
object BackupRestoreManager {
    private const val BACKUP_VERSION = 2
    private const val APP_IDENTIFIER = "com.riyaz.rssmoneymanager"
    private const val RMM_MAGIC_HEADER = "RMMENC1:"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 32_000
    private const val KEY_LENGTH_BITS = 256
    private const val APP_SECRET_PEPPER = "RssMoneyManager::RazeenSmartSolution::EncryptedRmm::v2::2015"
    private const val RMM_SALT = "rss_rmm_exclusive_container_salt_2026"
    const val RMM_MIME_TYPE = "application/octet-stream"

    data class ValidationResult(
        val isValid: Boolean,
        val message: String,
        val transactionCount: Int = 0,
        val walletCount: Int = 0,
        val categoryCount: Int = 0,
        val ownerEmail: String = "",
        val ownerDisplayName: String = "",
        val parsedJson: JSONObject? = null
    )

    /**
     * Resolves the currently signed-in user email across AuthAccountStore, RssKitAccountClient,
     * or Google Drive sync account preferences.
     */
    fun resolveCurrentUserEmail(context: Context): String {
        val authStore = AuthAccountStore(context)
        if (authStore.isSignedIn()) {
            val authEmail = authStore.currentEmail().trim().lowercase(Locale.US)
            if (authEmail.isNotBlank()) return authEmail
        }

        val rssKitEmail = RssKitAccountClient(context).email().trim().lowercase(Locale.US)
        if (rssKitEmail.isNotBlank()) return rssKitEmail

        val driveEmail = GoogleDriveSyncManager.getConnectedAccountEmail(context).trim().lowercase(Locale.US)
        if (driveEmail.isNotBlank()) return driveEmail

        return ""
    }

    fun resolveCurrentUserDisplayName(context: Context): String {
        val authStore = AuthAccountStore(context)
        val name = authStore.currentDisplayName().trim()
        if (name.isNotBlank()) return name
        val kitPrefs = context.getSharedPreferences("money_manager_account", Context.MODE_PRIVATE)
        return kitPrefs.getString("display_name", "").orEmpty().trim()
    }

    fun computeUserFingerprint(email: String): String {
        val normalized = email.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return ""
        return computeSha256("rss_user_owner::$normalized")
    }

    /**
     * Builds the complete JSON snapshot including live Room AppDatabase transactions,
     * wallets, categories, budgets, savings goals, debts, recurring rules, Smart Memory,
     * and the authenticated user's identity so restore strictly matches the user.
     */
    fun createBackupJson(context: Context): String {
        val root = JSONObject()
        val data = JSONObject()

        val ownerEmail = resolveCurrentUserEmail(context)
        val ownerName = resolveCurrentUserDisplayName(context)
        val ownerFingerprint = computeUserFingerprint(ownerEmail)

        val mainPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val dbTransactionsArray = exportRoomTransactionsJson(context)
        val prefTransactionsArray = JSONArray(mainPrefs.getString("transactions", "[]"))
        val transactionsArray = if (dbTransactionsArray.length() >= prefTransactionsArray.length()) dbTransactionsArray else prefTransactionsArray

        data.put("ownerEmail", ownerEmail)
        data.put("ownerDisplayName", ownerName)
        data.put("ownerFingerprint", ownerFingerprint)
        data.put("currencyCode", CurrencyManager.getSelectedCurrency(context).code)
        data.put("transactions", transactionsArray)
        data.put("wallets", JSONArray(mainPrefs.getString("wallets", mainPrefs.getString("wallets_json", "[]"))))
        data.put("categories", JSONArray(mainPrefs.getString("categories", mainPrefs.getString("categories_json", "[]"))))
        data.put("budgets", JSONArray(mainPrefs.getString("budgets", "[]")))
        data.put("savingsGoals", JSONArray(mainPrefs.getString("savingsGoals", "[]")))
        data.put("balanceMinor", mainPrefs.getLong("balanceMinor", 0L))
        data.put("incomeMinor", mainPrefs.getLong("incomeMinor", 0L))
        data.put("expenseMinor", mainPrefs.getLong("expenseMinor", 0L))

        val debtPrefs = context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
        data.put("debts", JSONArray(debtPrefs.getString("debts_list", "[]")))

        val payableManager = PayableManager.getInstance(context.applicationContext).also { it.reloadFromPrefs() }
        data.put("payablePayments", payableManager.exportJsonArray())

        val recPrefs = context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
        data.put("recurring", JSONArray(recPrefs.getString("recurring_schedules", "[]")))

        val smPrefs = context.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE)
        data.put("smartMemory", JSONArray(smPrefs.getString("learned_mappings", "[]")))

        val templatesRaw = mainPrefs.getString("transaction_templates_json", "[]") ?: "[]"
        data.put("transactionTemplates", runCatching { JSONArray(templatesRaw) }.getOrDefault(JSONArray()))

        val catStylePrefs = context.getSharedPreferences("rss_category_styles", Context.MODE_PRIVATE)
        data.put("categoryStyles", runCatching { JSONObject(catStylePrefs.getString("custom_styles_json", "{}") ?: "{}") }.getOrDefault(JSONObject()))
        data.put("categoryParents", runCatching { JSONObject(catStylePrefs.getString("category_parents_json", "{}") ?: "{}") }.getOrDefault(JSONObject()))
        data.put("categoryTypes", runCatching { JSONObject(catStylePrefs.getString("category_types_json", "{}") ?: "{}") }.getOrDefault(JSONObject()))

        val allAccountsBundle = AccountBookManager.exportAllAccountsBundleJson(context)
        val activeAccountId = allAccountsBundle.optString("activeAccountId", AccountBookManager.DEFAULT_ACCOUNT_ID)
        val snapshotsObj = allAccountsBundle.optJSONObject("accountSnapshots") ?: JSONObject()
        // Active account data is already stored at root `data`; store a lightweight marker
        // instead of duplicating thousands of transactions twice inside the same .rmm payload.
        if (activeAccountId.isNotBlank() && snapshotsObj.has(activeAccountId)) {
            snapshotsObj.put(
                activeAccountId,
                JSONObject().put(AccountBookManager.INHERITS_ROOT_WORKSPACE_KEY, true)
            )
        }
        data.put("activeAccountId", activeAccountId)
        data.put("accountBooks", allAccountsBundle.optJSONArray("accountBooks") ?: JSONArray())
        data.put("accountSnapshots", snapshotsObj)

        val dataString = data.toString()
        val checksum = computeSha256(dataString)

        root.put("version", BACKUP_VERSION)
        root.put("app", APP_IDENTIFIER)
        root.put("format", "rmm")
        root.put("ownerEmail", ownerEmail)
        root.put("ownerDisplayName", ownerName)
        root.put("ownerFingerprint", ownerFingerprint)
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", checksum)
        root.put("data", data)

        return root.toString()
    }

    /**
     * Creates a restore-compatible encrypted .rmm file containing the selected transaction rows.
     * Wallets, categories, account metadata and owner verification remain part of the backup.
     */
    fun createFilteredEncryptedRmmBytes(context: Context, transactions: List<Transaction>): ByteArray {
        val root = JSONObject(createBackupJson(context))
        val data = root.getJSONObject("data")
        val originalRows = data.optJSONArray("transactions") ?: JSONArray()
        val originalById = HashMap<Long, JSONObject>()
        for (index in 0 until originalRows.length()) {
            val row = originalRows.optJSONObject(index) ?: continue
            val id = row.optLong("id", Long.MIN_VALUE)
            if (id != Long.MIN_VALUE) originalById[id] = row
        }
        val selectedRows = JSONArray()
        transactions.forEach { tx ->
            val original = originalById[tx.id]
            if (original != null) {
                // Reuse the original backup row so receipt-photo data and future
                // versioned transaction fields remain intact in the filtered export.
                selectedRows.put(JSONObject(original.toString()))
            } else {
                selectedRows.put(JSONObject().apply {
                    put("id", tx.id)
                    put("type", tx.type)
                    put("count", tx.count)
                    put("unitMinor", tx.unitMinor)
                    put("totalMinor", tx.amount)
                    put("description", tx.description)
                    put("category", tx.category)
                    put("wallet", tx.wallet)
                    put("memo", tx.memo)
                    put("recurring", tx.recurring)
                    put("timestampMillis", tx.date)
                    put("items", runCatching { JSONArray(tx.itemsJson) }.getOrDefault(JSONArray()))
                    put("walletSplitsJson", tx.walletSplitsJson)
                    put("currencyCode", tx.currencyCode)
                    put("lkrAmountMinor", tx.lkrAmountMinor)
                    put("exchangeRateToLkrScaled", tx.exchangeRateToLkrScaled)
                })
            }
        }
        data.put("transactions", selectedRows)
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", computeSha256(data.toString()))
        return encryptToRmmBytes(root.toString())
    }

    /**
     * Creates an encrypted `.rmm` payload (GZIP-compressed UTF-8 JSON inside AES-256-GCM authenticated encryption
     * with `RMMENC1:` header). External text editors or apps cannot inspect or tamper with `.rmm` files;
     * only RSS Money Manager can decrypt them.
     */
    fun createEncryptedRmmBytes(context: Context): ByteArray {
        val plainJson = createBackupJson(context)
        return encryptToRmmBytes(plainJson)
    }

    fun createEncryptedRmmString(context: Context): String {
        return String(createEncryptedRmmBytes(context), StandardCharsets.UTF_8)
    }

    fun encryptToRmmBytes(plainJson: String): ByteArray {
        val rawUtf8 = plainJson.toByteArray(StandardCharsets.UTF_8)
        val compressed = gzipBestCompression(rawUtf8)
        val payloadBytes = if (compressed.size < rawUtf8.size) compressed else rawUtf8

        val iv = ByteArray(GCM_IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveRmmSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(APP_IDENTIFIER.toByteArray(StandardCharsets.UTF_8))
        val cipherBytes = cipher.doFinal(payloadBytes)

        val combined = ByteBuffer.allocate(iv.size + cipherBytes.size)
            .put(iv)
            .put(cipherBytes)
            .array()
        val base64Payload = Base64.encodeToString(combined, Base64.NO_WRAP)
        return (RMM_MAGIC_HEADER + base64Payload).toByteArray(StandardCharsets.UTF_8)
    }

    fun decryptRmmBytes(rawBytes: ByteArray): Result<String> = runCatching {
        val text = String(rawBytes, StandardCharsets.UTF_8).trim()
        require(text.startsWith(RMM_MAGIC_HEADER)) {
            "Invalid .rmm file header. Only encrypted RSS Money Manager (.rmm) files can be opened."
        }
        val encoded = text.removePrefix(RMM_MAGIC_HEADER).trim()
        val combined = Base64.decode(encoded, Base64.DEFAULT)
        require(combined.size > GCM_IV_BYTES + 16) {
            "Corrupted .rmm backup payload."
        }
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val cipherBytes = combined.copyOfRange(GCM_IV_BYTES, combined.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveRmmSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(APP_IDENTIFIER.toByteArray(StandardCharsets.UTF_8))
        val plainBytes = cipher.doFinal(cipherBytes)
        val uncompressedBytes = if (isGzipStream(plainBytes)) {
            GZIPInputStream(ByteArrayInputStream(plainBytes)).use { it.readBytes() }
        } else {
            plainBytes
        }
        String(uncompressedBytes, StandardCharsets.UTF_8)
    }

    private fun gzipBestCompression(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(minOf(input.size, 64 * 1024))
        object : GZIPOutputStream(out) {
            init {
                def.setLevel(Deflater.BEST_COMPRESSION)
            }
        }.use { gzip ->
            gzip.write(input)
        }
        return out.toByteArray()
    }

    private fun isGzipStream(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()

    /**
     * Validates an encrypted `.rmm` file and verifies that the backup owner matches the current user.
     */
    fun validateRmmOrJson(rawBytes: ByteArray, context: Context? = null, expectedUserEmail: String? = null): ValidationResult {
        val asText = String(rawBytes, StandardCharsets.UTF_8).trim()
        if (asText.startsWith(RMM_MAGIC_HEADER)) {
            val decrypted = decryptRmmBytes(rawBytes)
            return decrypted.fold(
                onSuccess = { json -> validateBackupJson(json, context, expectedUserEmail) },
                onFailure = { err ->
                    ValidationResult(
                        isValid = false,
                        message = "Encrypted .rmm verification failed: ${err.localizedMessage ?: "Unauthorized or tampered file"}"
                    )
                }
            )
        }
        return ValidationResult(
            isValid = false,
            message = "Unencrypted or unsupported file. Please select an encrypted RSS Money Manager (.rmm) backup file."
        )
    }

    fun validateBackupJson(
        jsonString: String,
        context: Context? = null,
        expectedUserEmail: String? = null
    ): ValidationResult {
        return try {
            val root = JSONObject(jsonString)
            val app = root.optString("app")
            if (app != APP_IDENTIFIER) {
                return ValidationResult(false, "Invalid backup: not created by RSS Money Manager.")
            }
            val data = root.optJSONObject("data")
                ?: return ValidationResult(false, "Invalid backup: missing data block.")
            val checksum = root.optString("checksum")
            val computed = computeSha256(data.toString())
            if (checksum.isNotBlank() && checksum != computed) {
                return ValidationResult(false, "Integrity check failed: checksum mismatch.")
            }

            val rootOwnerEmail = root.optString("ownerEmail", "").trim().lowercase(Locale.US)
            val dataOwnerEmail = data.optString("ownerEmail", "").trim().lowercase(Locale.US)
            if (rootOwnerEmail.isNotBlank() && dataOwnerEmail.isNotBlank() && rootOwnerEmail != dataOwnerEmail) {
                return ValidationResult(
                    isValid = false,
                    message = "Integrity check failed: backup owner metadata does not match."
                )
            }
            val backupOwnerEmail = rootOwnerEmail.ifBlank { dataOwnerEmail }
            val backupOwnerName = root.optString("ownerDisplayName", data.optString("ownerDisplayName", "")).trim()
            val rootFingerprint = root.optString("ownerFingerprint", "").trim()
            val dataFingerprint = data.optString("ownerFingerprint", "").trim()
            val backupFingerprint = rootFingerprint.ifBlank { dataFingerprint }

            val activeUserEmail = (expectedUserEmail ?: context?.let { resolveCurrentUserEmail(it) }.orEmpty())
                .trim().lowercase(Locale.US)
            val activeFingerprint = computeUserFingerprint(activeUserEmail)

            if (backupOwnerEmail.isNotBlank()) {
                if (activeUserEmail.isBlank()) {
                    return ValidationResult(
                        isValid = false,
                        message = "Sign in as $backupOwnerEmail before restoring this backup. One user's backup cannot be restored without signing in to that same account.",
                        ownerEmail = backupOwnerEmail,
                        ownerDisplayName = backupOwnerName
                    )
                }
                val expectedOwnerFingerprint = computeUserFingerprint(backupOwnerEmail)
                val storedFingerprintConsistent = backupFingerprint.isBlank() ||
                    MessageDigest.isEqual(
                        backupFingerprint.toByteArray(StandardCharsets.UTF_8),
                        expectedOwnerFingerprint.toByteArray(StandardCharsets.UTF_8)
                    )
                val emailMatches = backupOwnerEmail == activeUserEmail
                val fingerprintMatches = storedFingerprintConsistent &&
                    (backupFingerprint.isBlank() || MessageDigest.isEqual(
                        backupFingerprint.toByteArray(StandardCharsets.UTF_8),
                        activeFingerprint.toByteArray(StandardCharsets.UTF_8)
                    ))
                if (!emailMatches || !fingerprintMatches) {
                    return ValidationResult(
                        isValid = false,
                        message = "User mismatch: this backup belongs to $backupOwnerEmail, but you are signed in as $activeUserEmail. One user's backup cannot restore another user.",
                        ownerEmail = backupOwnerEmail,
                        ownerDisplayName = backupOwnerName
                    )
                }
            } else if (backupFingerprint.isNotBlank()) {
                if (activeUserEmail.isBlank() || !MessageDigest.isEqual(
                        backupFingerprint.toByteArray(StandardCharsets.UTF_8),
                        activeFingerprint.toByteArray(StandardCharsets.UTF_8)
                    )
                ) {
                    return ValidationResult(
                        isValid = false,
                        message = "User mismatch: this backup belongs to a different user account and cannot be restored here."
                    )
                }
            } else if (activeUserEmail.isNotBlank()) {
                return ValidationResult(
                    isValid = false,
                    message = "User mismatch: this backup is not linked to $activeUserEmail. One user's backup cannot restore another user."
                )
            }

            val txCount = data.optJSONArray("transactions")?.length() ?: 0
            val walletCount = data.optJSONArray("wallets")?.length() ?: 0
            val catCount = data.optJSONArray("categories")?.length() ?: 0
            val ownerTag = if (backupOwnerEmail.isNotBlank()) " • User: $backupOwnerEmail" else ""

            ValidationResult(
                isValid = true,
                message = "Encrypted .rmm verified ($txCount tx, $walletCount wallets, $catCount categories$ownerTag).",
                transactionCount = txCount,
                walletCount = walletCount,
                categoryCount = catCount,
                ownerEmail = backupOwnerEmail,
                ownerDisplayName = backupOwnerName,
                parsedJson = data
            )
        } catch (e: Exception) {
            ValidationResult(false, "Failed to parse backup payload: ${e.localizedMessage}")
        }
    }

    /**
     * Verifies that the backup belongs to the currently signed-in user, saves an automatic
     * emergency `.rmm` backup in internal storage before a destructive restore, and restores
     * both SharedPreferences and Room `AppDatabase`.
     */
    fun restoreBackup(context: Context, data: JSONObject) {
        val backupOwnerEmail = data.optString("ownerEmail", "").trim().lowercase(Locale.US)
        val backupFingerprint = data.optString("ownerFingerprint", "").trim()
        val activeUserEmail = resolveCurrentUserEmail(context)
        val activeFingerprint = computeUserFingerprint(activeUserEmail)

        if (backupOwnerEmail.isNotBlank()) {
            require(activeUserEmail.isNotBlank()) {
                "Sign in as $backupOwnerEmail to restore this user backup."
            }
            val expectedOwnerFingerprint = computeUserFingerprint(backupOwnerEmail)
            val fingerprintValid = backupFingerprint.isBlank() ||
                (MessageDigest.isEqual(
                    backupFingerprint.toByteArray(StandardCharsets.UTF_8),
                    expectedOwnerFingerprint.toByteArray(StandardCharsets.UTF_8)
                ) && MessageDigest.isEqual(
                    backupFingerprint.toByteArray(StandardCharsets.UTF_8),
                    activeFingerprint.toByteArray(StandardCharsets.UTF_8)
                ))
            require(backupOwnerEmail == activeUserEmail && fingerprintValid) {
                "User mismatch: backup belongs to $backupOwnerEmail (current user: $activeUserEmail). One user's backup cannot restore another user."
            }
        } else if (backupFingerprint.isNotBlank()) {
            require(
                activeUserEmail.isNotBlank() && MessageDigest.isEqual(
                    backupFingerprint.toByteArray(StandardCharsets.UTF_8),
                    activeFingerprint.toByteArray(StandardCharsets.UTF_8)
                )
            ) {
                "User mismatch: this backup belongs to another user account."
            }
        } else if (activeUserEmail.isNotBlank()) {
            throw IllegalArgumentException(
                "User mismatch: this backup is not linked to $activeUserEmail. One user's backup cannot restore another user."
            )
        }

        runCatching {
            val userSuffix = activeFingerprint.take(16).ifBlank { "guest" }
            val emergencyFile = java.io.File(context.filesDir, "emergency_pre_restore_$userSuffix.rmm")
            emergencyFile.writeBytes(createEncryptedRmmBytes(context))
        }

        if (data.has("accountBooks") && data.has("accountSnapshots") &&
            (data.optJSONArray("accountBooks")?.length() ?: 0) > 0
        ) {
            AccountBookManager.importAllAccountsBundleJson(context, data)
            RssCoreSyncManager.clearLocalWorkspaceReset(context)
            return
        }

        val currencyCode = data.optString("currencyCode", "").trim()
        if (currencyCode.isNotBlank()) {
            CurrencyManager.setSelectedCurrency(context, currencyCode, notifySync = false)
        }

        val mainPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit()
        data.optJSONArray("transactions")?.let {
            mainPrefs.putString("transactions", it.toString())
            restoreTransactionsToRoom(context, it)
        }
        data.optJSONArray("wallets")?.let {
            mainPrefs.putString("wallets", it.toString())
            mainPrefs.putString("wallets_json", it.toString())
        }
        data.optJSONArray("categories")?.let {
            mainPrefs.putString("categories", it.toString())
            mainPrefs.putString("categories_json", it.toString())
        }
        data.optJSONArray("budgets")?.let { mainPrefs.putString("budgets", it.toString()) }
        data.optJSONArray("savingsGoals")?.let { mainPrefs.putString("savingsGoals", it.toString()) }
        data.optJSONArray("transactionTemplates")?.let { mainPrefs.putString("transaction_templates_json", it.toString()) }
        mainPrefs.putLong("balanceMinor", data.optLong("balanceMinor", 0L))
        mainPrefs.putLong("incomeMinor", data.optLong("incomeMinor", 0L))
        mainPrefs.putLong("expenseMinor", data.optLong("expenseMinor", 0L))
        mainPrefs.apply()

        data.optJSONArray("debts")?.let {
            context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
                .edit().putString("debts_list", it.toString()).apply()
        }

        val payableArr = data.optJSONArray("payablePayments") ?: JSONArray()
        PayableManager.getInstance(context.applicationContext).replaceAllFromJsonArray(payableArr)

        data.optJSONArray("recurring")?.let {
            context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
                .edit().putString("recurring_schedules", it.toString()).apply()
        }

        data.optJSONArray("smartMemory")?.let {
            context.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE)
                .edit().putString("learned_mappings", it.toString()).apply()
        }

        if (data.has("categoryStyles") || data.has("categoryParents") || data.has("categoryTypes")) {
            val styleEdit = context.getSharedPreferences("rss_category_styles", Context.MODE_PRIVATE).edit()
            data.optJSONObject("categoryStyles")?.let { styleEdit.putString("custom_styles_json", it.toString()) }
            data.optJSONObject("categoryParents")?.let { styleEdit.putString("category_parents_json", it.toString()) }
            data.optJSONObject("categoryTypes")?.let { styleEdit.putString("category_types_json", it.toString()) }
            styleEdit.apply()
            CategoryIconHelper.reloadFromPrefs(context)
        }

        AccountBookManager.saveActiveAccountSnapshot(context)
        runCatching { DebtManager.getInstance(context.applicationContext).reloadFromPrefs() }
        runCatching { PayableManager.getInstance(context.applicationContext).reloadFromPrefs() }
        runCatching { RecurringTransactionManager.getInstance(context.applicationContext).reloadFromPrefs() }
        runCatching { SmartMemoryManager.getInstance(context.applicationContext).reloadFromPrefs() }
        runCatching { WidgetDataHelper.refreshAllWidgetsAsync(context) }
        runCatching { RssMoneyWidgetProvider.updateAllWidgets(context) }
        RssCoreSyncManager.clearLocalWorkspaceReset(context)
    }

    fun writeEncryptedRmmToUri(context: Context, targetUri: Uri): Result<Int> = runCatching {
        val bytes = createEncryptedRmmBytes(context)
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Unable to open output stream for selected location.")
        bytes.size
    }

    fun readBytesFromUri(context: Context, sourceUri: Uri): Result<ByteArray> = runCatching {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            var read: Int
            while (input.read(chunk).also { read = it } != -1) {
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        } ?: error("Unable to read selected .rmm file.")
    }

    fun defaultRmmFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "RSS_Money_Manager_Export_${stamp}_backup.rmm"
    }

    fun exportTransactionsToCsv(context: Context): String {
        val txArray = exportRoomTransactionsJson(context).let {
            if (it.length() > 0) it else {
                val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                JSONArray(prefs.getString("transactions", "[]") ?: "[]")
            }
        }
        val sb = StringBuilder()
        sb.append("Date,Type,Description,Category,Wallet,Count,Unit Amount,Total Amount,Recurring,Memo,Items\n")

        val currency = CurrencyManager.getSelectedCurrency(context)
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        try {
            for (i in 0 until txArray.length()) {
                val t = txArray.getJSONObject(i)
                val date = dateFormat.format(Date(t.optLong("timestampMillis", System.currentTimeMillis())))
                val type = escapeCsv(t.optString("type"))
                val desc = escapeCsv(t.optString("description"))
                val cat = escapeCsv(t.optString("category"))
                val wallet = escapeCsv(t.optString("wallet"))
                val count = t.optLong("count", 1L)
                val totalMinor = t.optLong("totalMinor", t.optLong("amount", 0L))
                val unit = formatAmount(t.optLong("unitMinor", totalMinor), currency.symbol)
                val total = formatAmount(totalMinor, currency.symbol)
                val recurring = if (t.optBoolean("recurring", false)) "Yes" else "No"
                val memo = escapeCsv(WalletSplitHelper.displayableMemo(t.optString("memo")))
                val itemsArray = t.optJSONArray("items")
                val itemsSummary = if (itemsArray != null && itemsArray.length() > 0) {
                    val names = (0 until itemsArray.length()).map { itemsArray.getJSONObject(it).optString("name") }
                    escapeCsv(names.joinToString("; "))
                } else {
                    ""
                }

                sb.append("$date,$type,$desc,$cat,$wallet,$count,$unit,$total,$recurring,$memo,$itemsSummary\n")
            }
        } catch (_: Exception) {}

        return sb.toString()
    }

    internal fun exportRoomTransactionsJson(context: Context): JSONArray = runCatching {
        val dao = AppDatabase.getInstance(context.applicationContext).transactionDao()
        val list = runBlocking { dao.getAllTransactionsSnapshot() }
        val arr = JSONArray()
        list.forEach { tx ->
            arr.put(JSONObject().apply {
                put("id", tx.id)
                put("type", tx.type)
                if (tx.count != 1L) put("count", tx.count)
                if (tx.unitMinor != tx.amount || tx.count != 1L) put("unitMinor", tx.unitMinor)
                put("totalMinor", tx.amount)
                put("description", tx.description)
                put("category", tx.category)
                put("wallet", tx.wallet)
                if (tx.memo.isNotBlank()) put("memo", tx.memo)
                if (tx.recurring) put("recurring", true)
                put("timestampMillis", tx.date)
                val itemsArr = runCatching { JSONArray(tx.itemsJson) }.getOrDefault(JSONArray())
                if (itemsArr.length() > 0) {
                    put("items", itemsArr)
                }
                val receiptFile = tx.photoPath.takeIf { it.isNotBlank() }?.let(::File)
                if (receiptFile != null && receiptFile.isFile && receiptFile.length() in 1..(5L * 1024L * 1024L)) {
                    put("photoDataBase64", encodeReceiptPhotoForBackup(receiptFile))
                }
                if (tx.walletSplitsJson.isNotBlank()) {
                    put("walletSplitsJson", tx.walletSplitsJson)
                }
                if (!tx.currencyCode.equals("LKR", true) && tx.currencyCode.isNotBlank()) {
                    put("currencyCode", tx.currencyCode)
                }
                if (tx.lkrAmountMinor != tx.amount) {
                    put("lkrAmountMinor", tx.lkrAmountMinor)
                }
                if (tx.exchangeRateToLkrScaled != HistoricalCurrencyConversion.RATE_SCALE) {
                    put("exchangeRateToLkrScaled", tx.exchangeRateToLkrScaled)
                }
            })
        }
        arr
    }.getOrDefault(JSONArray())

    private fun encodeReceiptPhotoForBackup(receiptFile: File): String {
        val rawBytes = receiptFile.readBytes()
        if (rawBytes.size <= 160 * 1024) {
            return Base64.encodeToString(rawBytes, Base64.NO_WRAP)
        }
        val compressedBytes = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return@runCatching rawBytes
            var sampleSize = 1
            while (maxDim / sampleSize > 1280 * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@runCatching rawBytes
            val scaled = if (maxOf(decoded.width, decoded.height) > 1280) {
                val ratio = 1280f / maxOf(decoded.width, decoded.height).toFloat()
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it != decoded) decoded.recycle()
                }
            } else {
                decoded
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
            scaled.recycle()
            val jpegBytes = out.toByteArray()
            if (jpegBytes.isNotEmpty() && jpegBytes.size < rawBytes.size) jpegBytes else rawBytes
        }.getOrDefault(rawBytes)
        return Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
    }

    /**
     * Replaces Room history atomically. Errors are surfaced to the restore caller rather than
     * leaving balances and transaction history silently out of sync.
     */
    internal fun restoreTransactionsToRoom(context: Context, arr: JSONArray) {
        val entities = ArrayList<Transaction>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i)
                ?: throw IllegalArgumentException("Transaction row " + (i + 1) + " is not a valid object.")
            val itemsArr = obj.optJSONArray("items") ?: JSONArray()
            val totalMinor = obj.optLong("totalMinor", obj.optLong("amount", 0L))
            val unitMinor = obj.optLong("unitMinor", totalMinor)
            val rawSplitsJson = obj.optString("walletSplitsJson", "").ifBlank {
                obj.optJSONArray("walletSplits")?.toString().orEmpty()
            }
            val rawDate = when {
                obj.has("timestampMillis") -> obj.optLong("timestampMillis")
                obj.has("dateMillis") -> obj.optLong("dateMillis")
                obj.has("timestamp") -> obj.optLong("timestamp")
                obj.has("date") -> obj.optLong("date")
                else -> 0L
            }
            val dateMillis = if (rawDate in 1L..99_999_999_999L) rawDate * 1000L else rawDate
            require(dateMillis > 0L) { "Transaction row " + (i + 1) + " has no valid original date." }
            val currencyCode = obj.optString("currencyCode", "LKR").trim().uppercase().ifBlank { "LKR" }
            val rateScaled = obj.optLong(
                "exchangeRateToLkrScaled",
                HistoricalCurrencyConversion.RATE_SCALE
            ).let { if (it > 0L) it else HistoricalCurrencyConversion.RATE_SCALE }
            val lkrAmountMinor = obj.optLong("lkrAmountMinor", totalMinor)
            entities += Transaction(
                id = 0L,
                amount = totalMinor,
                description = obj.optString("description"),
                category = obj.optString("category", "Other"),
                date = dateMillis,
                type = obj.optString("type", "Expense"),
                count = obj.optLong("count", 1L).coerceAtLeast(1L),
                unitMinor = unitMinor,
                wallet = obj.optString("wallet", "Cash"),
                memo = obj.optString("memo", ""),
                recurring = obj.optBoolean("recurring", false),
                itemsJson = itemsArr.toString(),
                walletSplitsJson = rawSplitsJson,
                photoPath = restoreReceiptPhoto(context, obj.optString("photoDataBase64")),
                currencyCode = currencyCode,
                lkrAmountMinor = lkrAmountMinor,
                exchangeRateToLkrScaled = rateScaled
            )
        }
        val database = AppDatabase.getInstance(context.applicationContext)
        val dao = database.transactionDao()
        runBlocking {
            database.withTransaction {
                dao.deleteAllTransactions()
                if (entities.isNotEmpty()) dao.insertTransactions(entities)
                val restoredCount = dao.getTransactionCount()
                check(restoredCount == entities.size) {
                    "Restore verification failed: expected " + entities.size + " transactions, found " + restoredCount + "."
                }
            }
        }
    }

    private fun restoreReceiptPhoto(context: Context, encodedPhoto: String): String {
        if (encodedPhoto.isBlank()) return ""
        return runCatching {
            val bytes = Base64.decode(encodedPhoto, Base64.DEFAULT)
            require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) {
                "Receipt photo backup is empty or exceeds the 5 MB limit."
            }
            val directory = File(context.filesDir, "receipt_photos")
            check(directory.exists() || directory.mkdirs()) {
                "Could not create receipt photo storage during restore."
            }
            val destination = File(directory, "receipt_${UUID.randomUUID()}.img")
            destination.writeBytes(bytes)
            destination.absolutePath
        }.getOrDefault("")
    }

    private fun deriveRmmSecretKey(): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(
            APP_SECRET_PEPPER.toCharArray(),
            RMM_SALT.toByteArray(StandardCharsets.UTF_8),
            PBKDF2_ITERATIONS,
            KEY_LENGTH_BITS
        )
        val raw = factory.generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    private fun formatAmount(minor: Long, symbol: String): String {
        val sign = if (minor < 0) "-" else ""
        val abs = kotlin.math.abs(minor)
        val dollars = abs / 100
        val cents = abs % 100
        return "\"$sign$symbol $dollars.${cents.toString().padStart(2, '0')}\""
    }

    private fun escapeCsv(value: String): String {
        val v = value.replace("\"", "\"\"")
        return if (v.contains(",") || v.contains("\n") || v.contains("\"")) "\"$v\"" else v
    }

    private fun computeSha256(data: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(data.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
