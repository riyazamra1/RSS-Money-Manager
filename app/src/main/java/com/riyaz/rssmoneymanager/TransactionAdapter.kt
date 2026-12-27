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

    private var cachedWalletLogos: Map<String, BankLogoEntry> = emptyMap()
    private var lastWalletsRaw: String? = null
    private var lastColorSchemeKey: String? = null
    private var cachedIncomeColor: Int = Color.parseColor("#16A34A")
    private var cachedExpenseColor: Int = Color.parseColor("#DC2626")
    private var cachedTransferColor: Int = 0
    private var cachedSurfaceColor: Int = 0
    private var cachedLkrCurrency: CurrencyInfo? = null
    private var cachesLoaded = false
    private val sharedTimeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())
    private val reusableBindDate = Date()

    private fun ensureAdapterCaches(context: android.content.Context, force: Boolean = false) {
        if (cachesLoaded && !force) return
        cachesLoaded = true
        cachedLkrCurrency = CurrencyManager.findByCode("LKR")
        cachedTransferColor = ContextCompat.getColor(context, R.color.rss_blue)
        cachedSurfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val prefs = context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
        val walletsRaw = prefs.getString("wallets", prefs.getString("wallets_json", "[]")) ?: "[]"
        if (walletsRaw != lastWalletsRaw) {
            lastWalletsRaw = walletsRaw
            val built = HashMap<String, BankLogoEntry>()
            runCatching {
                val wallets = JSONArray(walletsRaw)
                for (index in 0 until wallets.length()) {
                    val wallet = wallets.optJSONObject(index) ?: continue
                    val name = wallet.optString("name").trim()
                    if (name.isEmpty()) continue
                    val walletType = wallet.optString("type", "")
                    if (!WalletPolicy.supportsBankLogo(walletType)) continue
                    val bankId = wallet.optString("bankLogoId", "")
                    val bank = SriLankanBankCatalog.find(bankId)
                    if (bank != null && !bank.imageUrl.isNullOrBlank()) {
                        built[name.lowercase(Locale.ROOT)] = bank
                    }
                }
            }
            cachedWalletLogos = built
        }
        val colorSchemeKey = prefs.getString("cfg_income_expense_colors", "Green/Red") ?: "Green/Red"
        if (colorSchemeKey != lastColorSchemeKey) {
            lastColorSchemeKey = colorSchemeKey
            val (incHex, expHex) = when (colorSchemeKey) {
                "Blue/Orange" -> "#2563EB" to "#EA580C"
                "Emerald/Crimson" -> "#059669" to "#E11D48"
                else -> "#16A34A" to "#DC2626"
            }
            cachedIncomeColor = Color.parseColor(incHex)
            cachedExpenseColor = Color.parseColor(expHex)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TransactionViewHolder {
        ensureAdapterCaches(parent.context)
        val binding = ItemTransactionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TransactionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TransactionViewHolder, position: Int) {
        holder.bind(getItem(position), position == itemCount - 1)
    }

    override fun onCurrentListChanged(
        previousList: MutableList<Transaction>,
        currentList: MutableList<Transaction>
    ) {
        super.onCurrentListChanged(previousList, currentList)
        val oldLast = previousList.size - 1
        val newLast = currentList.size - 1
        if (oldLast in 0 until currentList.size && oldLast != newLast) {
            notifyItemChanged(oldLast)
        }
        if (newLast >= 0) {
            notifyItemChanged(newLast)
        }
    }

    fun refreshFormatting() {
        cachesLoaded = false
        lastWalletsRaw = null
        lastColorSchemeKey = null
        notifyDataSetChanged()
    }

    fun getTransactionAt(position: Int): Transaction? = currentList.getOrNull(position)

    inner class TransactionViewHolder(
        private val binding: ItemTransactionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            applyLayoutMode()
        }

        fun bind(transaction: Transaction, isLastItem: Boolean = false) {
            val context = binding.root.context
            ensureAdapterCaches(context)
            binding.root.setBackgroundColor(Color.TRANSPARENT)
            val badgeKey = if (transaction.type == "Transfer") "Transfer" else transaction.category
            val badge = CategoryIconHelper.badgeForCategory(badgeKey, context)

            binding.transactionIconBadge.text = badge.emoji
            binding.transactionIconBadge.background =
                CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)

            binding.transactionDescription.text = transaction.description.ifBlank { transaction.category }
            val transferCurrency = if (transaction.type == "Transfer")
                WalletSplitHelper.parseTransferCurrencyDetails(transaction.walletSplitsJson) else null
            val showDestinationRate = transferCurrency != null && !transferCurrency.targetCurrencyCode.equals("LKR", true)
            val displayedRateCode = if (showDestinationRate) transferCurrency!!.targetCurrencyCode else transaction.currencyCode
            val displayedRate = if (showDestinationRate) transferCurrency!!.targetExchangeRateToLkrScaled else transaction.exchangeRateToLkrScaled
            if (!displayedRateCode.equals("LKR", true) && displayedRate > 0L) {
                val rateText = java.math.BigDecimal.valueOf(displayedRate, 8)
                    .stripTrailingZeros().toPlainString()
                binding.transactionExchangeRate.text = "1 ${displayedRateCode.uppercase(Locale.ROOT)} = Rs. $rateText"
                binding.transactionExchangeRate.visibility = View.VISIBLE
            } else {
                binding.transactionExchangeRate.text = ""
                binding.transactionExchangeRate.visibility = View.GONE
            }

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
                    if (transferCurrency != null) {
                        val targetCurrency = CurrencyManager.findByCode(transferCurrency.targetCurrencyCode)
                        if (targetCurrency != null) {
                            append(" • → ${CurrencyManager.formatMinor(transferCurrency.targetAmountMinor, targetCurrency)}")
                        }
                    }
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
                if (transaction.id < 0L) append(" • Upcoming")
            }
            binding.transactionSubtitle.text = subtitle

            // Show the saved local bank logo beside the wallet/category subtitle.
            // Split transactions omit a single logo because they can span wallets.
            binding.transactionWalletLogo.visibility = View.GONE
            binding.transactionWalletLogo.setImageDrawable(null)
            val logoWalletName = if (transaction.type == "Transfer") {
                transaction.wallet.substringBefore("→").trim()
            } else if (explicitSplits.size == 1) {
                explicitSplits.first().wallet
            } else if (explicitSplits.isEmpty()) {
                transaction.wallet.trim()
            } else {
                ""
            }
            val bank = if (logoWalletName.isNotBlank()) {
                cachedWalletLogos[logoWalletName.lowercase(Locale.ROOT)]
            } else {
                null
            }
            if (bank != null && !bank.imageUrl.isNullOrBlank()) {
                binding.transactionWalletLogo.visibility = View.VISIBLE
                BankLogoImageLoader.load(context, binding.transactionWalletLogo, bank.id, bank.imageUrl)
            }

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
            val amountColor = when (transaction.type) {
                "Income" -> cachedIncomeColor
                "Expense" -> cachedExpenseColor
                else -> cachedTransferColor
            }
            binding.transactionAmount.setTextColor(amountColor)
            // Keep individual transaction amounts visible even when balance visibility is hidden
            val localCurrency = cachedLkrCurrency ?: CurrencyManager.findByCode("LKR")!!
            val displayAmount = if (transaction.currencyCode.equals("LKR", true))
                transaction.amount else transaction.lkrAmountMinor
            binding.transactionAmount.text = "$sign${CurrencyManager.formatMinor(displayAmount, localCurrency)}"

            reusableBindDate.time = transaction.date
            binding.transactionDate.text = sharedTimeFormat.format(reusableBindDate)

            binding.root.contentDescription =
                "${binding.transactionDescription.text}, $subtitle, ${binding.transactionAmount.text}, ${binding.transactionDate.text}"
            // Every history row, including read-only upcoming recurring previews, opens in view mode.
            // Long-press opens the action surface; preview rows remain protected from mutations there.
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

            root.orientation = LinearLayout.HORIZONTAL
            root.gravity = Gravity.CENTER_VERTICAL
            root.minimumHeight = dp(72)
            root.layoutParams?.let { params ->
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                root.layoutParams = params
            }
            root.setPadding(dp(12), dp(8), dp(12), dp(8))

            (binding.transactionIconBadge.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.width = dp(40)
                params.height = dp(40)
                params.gravity = Gravity.CENTER_VERTICAL
                params.marginEnd = dp(12)
                params.bottomMargin = 0
                binding.transactionIconBadge.layoutParams = params
            }

            val details = binding.transactionDescription.parent as? View ?: return
            (details.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.width = 0
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.weight = 1f
                params.gravity = Gravity.CENTER_VERTICAL
                binding.transactionDescription.layoutParams = binding.transactionDescription.layoutParams.apply {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                }
                details.layoutParams = params
            }
            (details as? LinearLayout)?.gravity = Gravity.CENTER_VERTICAL
            binding.transactionDescription.gravity = Gravity.START
            binding.transactionSubtitle.gravity = Gravity.START
            binding.transactionItemsSummary.gravity = Gravity.START
            binding.transactionDescription.maxLines = 1
            binding.transactionSubtitle.maxLines = 1

            val amountContainer = binding.transactionAmount.parent as? View
            (amountContainer?.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.width = ViewGroup.LayoutParams.WRAP_CONTENT
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.marginStart = dp(8)
                params.topMargin = 0
                params.gravity = Gravity.CENTER_VERTICAL
                amountContainer.layoutParams = params
            }
            (amountContainer as? LinearLayout)?.gravity = Gravity.END
            binding.transactionAmount.gravity = Gravity.END
            binding.transactionDate.gravity = Gravity.END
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

            val itemsSummary = if (transaction.itemsJson.isBlank() || transaction.itemsJson == "[]") {
                null
            } else runCatching {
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

            val notePart = itemsSummary ?: WalletSplitHelper.displayableMemo(transaction.memo).takeIf { it.isNotEmpty() }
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
