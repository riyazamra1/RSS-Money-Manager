package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BackupRestoreManager {
    private const val BACKUP_VERSION = 1
    private const val APP_IDENTIFIER = "com.riyaz.rssmoneymanager"

    data class ValidationResult(
        val isValid: Boolean,
        val message: String,
        val transactionCount: Int = 0,
        val walletCount: Int = 0,
        val categoryCount: Int = 0,
        val parsedJson: JSONObject? = null
    )

    fun createBackupJson(context: Context): String {
        val root = JSONObject()
        val data = JSONObject()

        val mainPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        data.put("transactions", JSONArray(mainPrefs.getString("transactions", "[]")))
        data.put("wallets", JSONArray(mainPrefs.getString("wallets", "[]")))
        data.put("categories", JSONArray(mainPrefs.getString("categories", "[]")))
        data.put("budgets", JSONArray(mainPrefs.getString("budgets", "[]")))
        data.put("savingsGoals", JSONArray(mainPrefs.getString("savingsGoals", "[]")))
        data.put("balanceMinor", mainPrefs.getLong("balanceMinor", 0L))
        data.put("incomeMinor", mainPrefs.getLong("incomeMinor", 0L))
        data.put("expenseMinor", mainPrefs.getLong("expenseMinor", 0L))

        // Debts
        val debtPrefs = context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
        data.put("debts", JSONArray(debtPrefs.getString("debts_list", "[]")))

        // Recurring
        val recPrefs = context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
        data.put("recurring", JSONArray(recPrefs.getString("recurring_schedules", "[]")))

        // Smart Memory
        val smPrefs = context.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE)
        data.put("smartMemory", JSONArray(smPrefs.getString("learned_mappings", "[]")))

        val dataString = data.toString()
        val checksum = computeSha256(dataString)

        root.put("version", BACKUP_VERSION)
        root.put("app", APP_IDENTIFIER)
        root.put("timestamp", System.currentTimeMillis())
        root.put("checksum", checksum)
        root.put("data", data)

        return root.toString(2)
    }

    fun validateBackupJson(jsonString: String): ValidationResult {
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

            val txCount = data.optJSONArray("transactions")?.length() ?: 0
            val walletCount = data.optJSONArray("wallets")?.length() ?: 0
            val catCount = data.optJSONArray("categories")?.length() ?: 0

            ValidationResult(
                isValid = true,
                message = "Valid backup with $txCount transaction(s), $walletCount wallet(s), and $catCount category(ies).",
                transactionCount = txCount,
                walletCount = walletCount,
                categoryCount = catCount,
                parsedJson = data
            )
        } catch (e: Exception) {
            ValidationResult(false, "Failed to parse backup JSON: ${e.localizedMessage}")
        }
    }

    fun restoreBackup(context: Context, data: JSONObject) {
        val mainPrefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit()
        data.optJSONArray("transactions")?.let { mainPrefs.putString("transactions", it.toString()) }
        data.optJSONArray("wallets")?.let { mainPrefs.putString("wallets", it.toString()) }
        data.optJSONArray("categories")?.let { mainPrefs.putString("categories", it.toString()) }
        data.optJSONArray("budgets")?.let { mainPrefs.putString("budgets", it.toString()) }
        data.optJSONArray("savingsGoals")?.let { mainPrefs.putString("savingsGoals", it.toString()) }
        mainPrefs.putLong("balanceMinor", data.optLong("balanceMinor", 0L))
        mainPrefs.putLong("incomeMinor", data.optLong("incomeMinor", 0L))
        mainPrefs.putLong("expenseMinor", data.optLong("expenseMinor", 0L))
        mainPrefs.apply()

        data.optJSONArray("debts")?.let {
            context.getSharedPreferences("money_manager_debts", Context.MODE_PRIVATE)
                .edit().putString("debts_list", it.toString()).apply()
        }

        data.optJSONArray("recurring")?.let {
            context.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE)
                .edit().putString("recurring_schedules", it.toString()).apply()
        }

        data.optJSONArray("smartMemory")?.let {
            context.getSharedPreferences("money_manager_smart_memory", Context.MODE_PRIVATE)
                .edit().putString("learned_mappings", it.toString()).apply()
        }
    }

    fun exportTransactionsToCsv(context: Context): String {
        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val raw = prefs.getString("transactions", "[]") ?: "[]"
        val sb = StringBuilder()
        sb.append("Date,Type,Description,Category,Wallet,Count,Unit Amount,Total Amount,Recurring,Memo,Items\n")

        val currency = CurrencyManager.getSelectedCurrency(context)
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        try {
            val transactions = JSONArray(raw)
            for (i in 0 until transactions.length()) {
                val t = transactions.getJSONObject(i)
                val date = dateFormat.format(Date(t.optLong("timestampMillis", System.currentTimeMillis())))
                val type = escapeCsv(t.optString("type"))
                val desc = escapeCsv(t.optString("description"))
                val cat = escapeCsv(t.optString("category"))
                val wallet = escapeCsv(t.optString("wallet"))
                val count = t.optLong("count", 1L)
                val unit = formatAmount(t.optLong("unitMinor", 0L), currency.symbol)
                val total = formatAmount(t.optLong("totalMinor", 0L), currency.symbol)
                val recurring = if (t.optBoolean("recurring", false)) "Yes" else "No"
                val memo = escapeCsv(t.optString("memo"))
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
