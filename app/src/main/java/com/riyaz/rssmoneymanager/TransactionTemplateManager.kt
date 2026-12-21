package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class TransactionTemplate(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val type: String = "Expense",
    val amountMinor: Long = 0L,
    val count: Long = 1L,
    val isDivideMode: Boolean = false,
    val category: String = "Dining",
    val wallet: String = "Cash",
    val toWallet: String = "",
    val description: String = "",
    val memo: String = "",
    val itemsJson: String = "[]",
    val icon: String = "",
    val color: Int = 0
)

/**
 * Local persistent manager for reusable Transaction Templates.
 * Supports Create, Read, Update, Delete, and saving any existing Transaction as a Template.
 * Uses exact integer minor units (Long) for monetary values.
 */
object TransactionTemplateManager {
    private const val PREFS_NAME = "money_manager"
    private const val KEY_TEMPLATES_JSON = "transaction_templates_json"

    fun getAll(context: Context): List<TransactionTemplate> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TEMPLATES_JSON, null) ?: return emptyList()
        val list = mutableListOf<TransactionTemplate>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title").trim()
                if (title.isEmpty()) continue
                list.add(
                    TransactionTemplate(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                        title = title,
                        type = obj.optString("type", "Expense").ifBlank { "Expense" },
                        amountMinor = obj.optLong("amountMinor", 0L).coerceAtLeast(0L),
                        count = obj.optLong("count", 1L).coerceAtLeast(1L),
                        isDivideMode = obj.optBoolean("isDivideMode", false),
                        category = obj.optString("category", "Dining"),
                        wallet = obj.optString("wallet", "Cash"),
                        toWallet = obj.optString("toWallet", ""),
                        description = obj.optString("description", ""),
                        memo = obj.optString("memo", ""),
                        itemsJson = obj.optString("itemsJson", "[]").ifBlank { "[]" },
                        icon = obj.optString("icon", ""),
                        color = obj.optInt("color", 0)
                    )
                )
            }
        }
        return list
    }

    fun add(context: Context, template: TransactionTemplate): TransactionTemplate {
        val current = getAll(context).toMutableList()
        val clean = template.copy(
            id = template.id.ifBlank { UUID.randomUUID().toString() },
            title = template.title.trim().ifBlank { template.description.ifBlank { template.category.ifBlank { "Template" } } },
            count = template.count.coerceAtLeast(1L),
            amountMinor = template.amountMinor.coerceAtLeast(0L)
        )
        current.add(0, clean)
        persist(context, current)
        return clean
    }

    fun update(context: Context, updated: TransactionTemplate): Boolean {
        val current = getAll(context).toMutableList()
        val idx = current.indexOfFirst { it.id == updated.id }
        if (idx < 0) return false
        current[idx] = updated.copy(
            title = updated.title.trim().ifBlank { updated.description.ifBlank { updated.category.ifBlank { "Template" } } },
            count = updated.count.coerceAtLeast(1L),
            amountMinor = updated.amountMinor.coerceAtLeast(0L)
        )
        persist(context, current)
        return true
    }

    fun delete(context: Context, templateId: String): Boolean {
        val current = getAll(context).toMutableList()
        val removed = current.removeAll { it.id == templateId }
        if (removed) persist(context, current)
        return removed
    }

    fun saveFromTransaction(
        context: Context,
        transaction: Transaction,
        customTitle: String = ""
    ): TransactionTemplate {
        val resolvedTitle = customTitle.trim()
            .ifBlank { transaction.description.trim() }
            .ifBlank { transaction.category.trim() }
            .ifBlank { "${transaction.type} Template" }
        val isTransfer = transaction.type == "Transfer" && transaction.wallet.contains("→")
        val fromWallet = if (isTransfer) transaction.wallet.substringBefore("→").trim() else transaction.wallet
        val toWallet = if (isTransfer) transaction.wallet.substringAfter("→").trim() else ""
        val unitValue = if (transaction.unitMinor > 0L) transaction.unitMinor else transaction.amount
        val isDivide = transaction.type != "Transfer" && transaction.count > 1L && transaction.unitMinor > transaction.amount
        return add(
            context,
            TransactionTemplate(
                title = resolvedTitle,
                type = transaction.type,
                amountMinor = unitValue.coerceAtLeast(0L),
                count = transaction.count.coerceAtLeast(1L),
                isDivideMode = isDivide,
                category = transaction.category,
                wallet = fromWallet.ifBlank { "Cash" },
                toWallet = toWallet,
                description = transaction.description,
                memo = transaction.memo,
                itemsJson = transaction.itemsJson.ifBlank { "[]" }
            )
        )
    }

    private fun persist(context: Context, list: List<TransactionTemplate>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("type", t.type)
                put("amountMinor", t.amountMinor)
                put("count", t.count)
                put("isDivideMode", t.isDivideMode)
                put("category", t.category)
                put("wallet", t.wallet)
                put("toWallet", t.toWallet)
                put("description", t.description)
                put("memo", t.memo)
                put("itemsJson", t.itemsJson)
                if (t.icon.isNotBlank()) put("icon", t.icon)
                if (t.color != 0) put("color", t.color)
            })
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TEMPLATES_JSON, arr.toString())
            .apply()
        RssCoreSyncManager.markLocalDataChanged(context, triggerPush = true)
    }
}
