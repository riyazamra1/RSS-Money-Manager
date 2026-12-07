package com.riyaz.rssmoneymanager

import android.graphics.Color
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.riyaz.rssmoneymanager.databinding.ItemTransactionBinding
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TransactionAdapter(
    private val formatAmount: (Long) -> String,
    private val isAmountHidden: () -> Boolean,
    private val onTransactionClick: (Transaction) -> Unit,
    private val onTransactionLongClick: (Transaction) -> Unit = onTransactionClick
) : ListAdapter<Transaction, TransactionAdapter.TransactionViewHolder>(TransactionDiffCallback) {

    private var gridMode = false

    fun setGridMode(enabled: Boolean) {
        if (gridMode == enabled) return
        gridMode = enabled
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TransactionViewHolder {
        val binding = ItemTransactionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TransactionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TransactionViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    fun refreshFormatting() {
        notifyDataSetChanged()
    }

    fun getTransactionAt(position: Int): Transaction? = currentList.getOrNull(position)

    inner class TransactionViewHolder(
        private val binding: ItemTransactionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val dateFormat = SimpleDateFormat("dd MMM • hh:mm a", Locale.getDefault())

        fun bind(transaction: Transaction) {
            val context = binding.root.context
            applyLayoutMode()
            val badgeKey = if (transaction.type == "Transfer") "Transfer" else transaction.category
            val badge = CategoryIconHelper.badgeForCategory(badgeKey, context)

            binding.transactionIconBadge.text = badge.emoji
            binding.transactionIconBadge.background =
                CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)

            binding.transactionDescription.text = transaction.description.ifBlank { transaction.category }

            val walletBadge = CategoryIconHelper.badgeForWallet(transaction.wallet)
            val categoryDisplay = CategoryIconHelper.formatCategoryWithParent(context, transaction.category)
            val explicitSplits = WalletSplitHelper.parseExplicitSplits(transaction.walletSplitsJson)
            val walletDisplay = if (explicitSplits.size > 1) {
                explicitSplits.joinToString(" + ") { it.wallet }
            } else {
                transaction.wallet
            }
            val subtitle = buildString {
                if (transaction.type == "Transfer") {
                    append("⇄ ${transaction.wallet}")
                } else {
                    append("$categoryDisplay • ${walletBadge.emoji} $walletDisplay")
                }
                if (transaction.count > 1L) {
                    if (transaction.unitMinor > transaction.amount) {
                        append(" • ÷${transaction.count}")
                    } else {
                        append(" • ${transaction.count}×")
                    }
                }
                if (transaction.recurring) append(" • 🔁")
            }
            binding.transactionSubtitle.text = subtitle

            val extraLine = buildExtraDetails(context, transaction, explicitSplits)
            if (extraLine != null) {
                binding.transactionItemsSummary.text = extraLine
                binding.transactionItemsSummary.visibility = View.VISIBLE
            } else {
                binding.transactionItemsSummary.visibility = View.GONE
            }

            val sign = when (transaction.type) {
                "Income" -> "+"
                "Expense" -> "-"
                else -> ""
            }
            val selectedColors = when (
                context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
                    .getString("cfg_income_expense_colors", "Green/Red")
            ) {
                "Blue/Orange" -> "#2563EB" to "#EA580C"
                "Emerald/Crimson" -> "#059669" to "#E11D48"
                else -> "#16A34A" to "#DC2626"
            }
            val amountColor = when (transaction.type) {
                "Income" -> Color.parseColor(selectedColors.first)
                "Expense" -> Color.parseColor(selectedColors.second)
                else -> ContextCompat.getColor(context, R.color.rss_blue)
            }
            binding.transactionAmount.setTextColor(amountColor)
            // Keep individual transaction amounts visible even when balance visibility is hidden
            binding.transactionAmount.text = "$sign${formatAmount(transaction.amount)}"

            binding.transactionDate.text = dateFormat.format(Date(transaction.date))

            binding.root.contentDescription =
                "${binding.transactionDescription.text}, $subtitle, ${binding.transactionAmount.text}, ${binding.transactionDate.text}"
            binding.root.setOnClickListener { onTransactionClick(transaction) }
            binding.root.setOnLongClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onTransactionLongClick(transaction)
                true
            }
        }

        private fun applyLayoutMode() {
            val context = binding.root.context
            val root = binding.root as? LinearLayout ?: return
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).toInt()

            root.orientation = if (gridMode) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            root.gravity = if (gridMode) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            root.minimumHeight = dp(if (gridMode) 168 else 68)
            // Grid cards have a fixed height so short and long descriptions align evenly.
            root.layoutParams?.let { params ->
                params.height = if (gridMode) dp(168) else ViewGroup.LayoutParams.WRAP_CONTENT
                root.layoutParams = params
            }
            root.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            root.setPadding(dp(12), dp(if (gridMode) 14 else 10), dp(12), dp(if (gridMode) 14 else 10))

            (binding.transactionIconBadge.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.width = dp(44)
                params.height = dp(44)
                params.gravity = if (gridMode) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
                params.marginEnd = if (gridMode) 0 else dp(12)
                params.bottomMargin = if (gridMode) dp(8) else 0
                binding.transactionIconBadge.layoutParams = params
            }

            val details = binding.transactionDescription.parent as? View ?: return
            (details.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.width = if (gridMode) ViewGroup.LayoutParams.MATCH_PARENT else 0
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.weight = if (gridMode) 0f else 1f
                params.gravity = if (gridMode) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
                binding.transactionDescription.layoutParams = binding.transactionDescription.layoutParams.apply {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                }
                details.layoutParams = params
            }
            (details as? LinearLayout)?.gravity = if (gridMode) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            binding.transactionDescription.gravity = if (gridMode) Gravity.CENTER else Gravity.START
            binding.transactionSubtitle.gravity = if (gridMode) Gravity.CENTER else Gravity.START
            binding.transactionItemsSummary.gravity = if (gridMode) Gravity.CENTER else Gravity.START
            binding.transactionDescription.maxLines = if (gridMode) 2 else 1
            binding.transactionSubtitle.maxLines = if (gridMode) 2 else 1

            val amountContainer = binding.transactionAmount.parent as? View
            (amountContainer?.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.width = if (gridMode) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.marginStart = if (gridMode) 0 else dp(10)
                params.topMargin = if (gridMode) dp(8) else 0
                params.gravity = if (gridMode) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
                amountContainer.layoutParams = params
            }
            (amountContainer as? LinearLayout)?.gravity = if (gridMode) Gravity.CENTER else Gravity.END
            binding.transactionAmount.gravity = if (gridMode) Gravity.CENTER else Gravity.END
            binding.transactionDate.gravity = if (gridMode) Gravity.CENTER else Gravity.END
        }

        private fun buildExtraDetails(
            context: android.content.Context,
            transaction: Transaction,
            explicitSplits: List<WalletSplit>
        ): String? {
            val splitLine = if (explicitSplits.size > 1) {
                "Split: " + WalletSplitHelper.detailedWalletSummary(
                    context = context,
                    walletSplitsJson = transaction.walletSplitsJson,
                    fallbackWallet = transaction.wallet,
                    maskAmounts = false
                )
            } else null

            val itemsSummary = runCatching {
                val arr = JSONArray(transaction.itemsJson)
                if (arr.length() == 0) return@runCatching null
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val name = obj.optString("name").trim()
                        val qty = obj.optLong("quantity", 1L)
                        if (name.isNotEmpty()) {
                            val itemIcon = CategoryIconHelper.badgeForItem(name).emoji
                            add("$itemIcon $name (${qty}×)")
                        }
                    }
                }.takeIf { it.isNotEmpty() }?.joinToString(", ")
            }.getOrNull()

            val notePart = itemsSummary ?: transaction.memo.trim().takeIf { it.isNotEmpty() }
            return listOfNotNull(splitLine, notePart).takeIf { it.isNotEmpty() }?.joinToString(" • ")
        }
    }

    private object TransactionDiffCallback : DiffUtil.ItemCallback<Transaction>() {
        override fun areItemsTheSame(oldItem: Transaction, newItem: Transaction): Boolean {
            return if (oldItem.id != 0L && newItem.id != 0L) {
                oldItem.id == newItem.id
            } else {
                oldItem.date == newItem.date &&
                    oldItem.description == newItem.description &&
                    oldItem.amount == newItem.amount
            }
        }

        override fun areContentsTheSame(oldItem: Transaction, newItem: Transaction): Boolean {
            return oldItem == newItem
        }
    }
}
