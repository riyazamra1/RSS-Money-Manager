package com.riyaz.rssmoneymanager

import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
            val amountColorRes = when (transaction.type) {
                "Income" -> R.color.rss_income
                "Expense" -> R.color.rss_expense
                else -> R.color.rss_blue
            }
            binding.transactionAmount.setTextColor(ContextCompat.getColor(context, amountColorRes))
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
