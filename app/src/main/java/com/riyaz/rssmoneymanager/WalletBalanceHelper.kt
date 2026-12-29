package com.riyaz.rssmoneymanager

import android.content.Context
import org.json.JSONArray
import java.util.Locale

/**
 * Canonical single source of truth for reading persisted wallet definitions and computing
 * wallet balances across MainActivity, AddTransactionActivity, PayableManager, and Widgets.
 */
object WalletBalanceHelper {

    data class WalletDefinition(
        val name: String,
        val type: String,
        val openingMinor: Long,
        val icon: String = "",
        val color: Int = 0,
        val excluded: Boolean = false,
        val currencyCode: String = "",
        val bankLogoId: String = "",
        val payLaterEnabled: Boolean = false
    )

    data class WalletBalanceSnapshot(
        val byExactName: Map<String, Long>,
        val byLowerName: Map<String, Long>
    ) {
        fun balanceFor(walletName: String): Long? {
            val key = walletName.trim().lowercase(Locale.ROOT)
            if (key.isEmpty()) return null
            return byLowerName[key] ?: byExactName[walletName]
        }
    }

    fun loadWalletsRawJson(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        return listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
            .firstOrNull { candidate ->
                !candidate.isNullOrBlank() && runCatching { JSONArray(candidate).length() > 0 }.getOrDefault(false)
            }
    }

    fun loadWalletDefinitions(
        context: Context,
        fallbackDefaults: Boolean = false
    ): List<WalletDefinition> {
        val raw = loadWalletsRawJson(context)
        val parsed = if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                val out = ArrayList<WalletDefinition>(arr.length())
                val seen = HashSet<String>(arr.length() * 2)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    val key = name.lowercase(Locale.ROOT)
                    if (!seen.add(key)) continue
                    val payLater = obj.optBoolean("payLaterEnabled", false)
                    out.add(
                        WalletDefinition(
                            name = name,
                            type = obj.optString("type", "Other").ifBlank { "Other" },
                            openingMinor = if (payLater) 0L else obj.optLong("openingMinor", 0L),
                            icon = obj.optString("icon", ""),
                            color = obj.optInt("color", 0),
                            excluded = obj.optBoolean("excluded", false),
                            currencyCode = obj.optString("currencyCode", "").trim().uppercase(Locale.ROOT),
                            bankLogoId = obj.optString("bankLogoId", ""),
                            payLaterEnabled = payLater
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        if (parsed.isNotEmpty() || !fallbackDefaults) return parsed
        return listOf(
            WalletDefinition("Cash", "Cash", 0L),
            WalletDefinition("Bank card", "Bank", 0L),
            WalletDefinition("Savings", "Savings", 0L),
            WalletDefinition("Credit card", "Card", 0L)
        )
    }

    fun walletCurrencyCode(
        context: Context,
        walletName: String,
        definitions: List<WalletDefinition> = loadWalletDefinitions(context)
    ): String {
        val target = walletName.trim()
        val matched = definitions.firstOrNull { it.name.equals(target, ignoreCase = true) }
        val configured = matched?.currencyCode?.trim().orEmpty()
        if (configured.isNotEmpty()) return configured.uppercase(Locale.ROOT)
        return CurrencyManager.getSelectedCurrency(context).code.uppercase(Locale.ROOT)
    }

    fun formatWalletBalance(
        context: Context,
        walletName: String,
        balanceMinor: Long,
        definitions: List<WalletDefinition> = loadWalletDefinitions(context)
    ): String {
        val code = walletCurrencyCode(context, walletName, definitions)
        val currency = CurrencyManager.findByCode(code) ?: CurrencyManager.getSelectedCurrency(context)
        return CurrencyManager.formatMinorWithCurrency(context, balanceMinor, currency)
    }

    fun computeWalletBalancesSnapshot(
        context: Context,
        transactions: List<Transaction>,
        definitions: List<WalletDefinition> = loadWalletDefinitions(context),
        ignoreFuture: Boolean? = null,
        nowMs: Long = System.currentTimeMillis()
    ): WalletBalanceSnapshot {
        val appCtx = context.applicationContext ?: context
        val prefs = appCtx.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val useIgnoreFuture = ignoreFuture ?: prefs.getBoolean(RssKitMenuActivity.KEY_IGNORE_FUTURE, false)

        val payableManager = PayableManager.getInstance(appCtx).also { it.reloadFromPrefs() }
        val paidByNormal = payableManager.paidByNormalWallet()

        val eligible = transactions.filter { tx ->
            tx.id >= 0L && !(useIgnoreFuture && tx.date > nowMs)
        }

        val normalWallets = ArrayList<Pair<String, Long>>(definitions.size)
        val payableWallets = ArrayList<WalletDefinition>()
        for (def in definitions) {
            if (def.payLaterEnabled) payableWallets.add(def)
            else normalWallets.add(def.name to def.openingMinor)
        }

        val entries = eligible.map { tx ->
            WalletBalanceEntry(
                type = tx.type,
                totalMinor = tx.amount,
                wallet = tx.wallet,
                walletSplitsJson = tx.walletSplitsJson
            )
        }

        val exactMap = LinkedHashMap<String, Long>(definitions.size.coerceAtLeast(8))
        exactMap.putAll(
            WalletSplitHelper.computeWalletBalances(
                wallets = normalWallets,
                entries = entries,
                extraDeductionsByLower = paidByNormal
            )
        )
        for (pDef in payableWallets) {
            exactMap[pDef.name] = payableManager.totalOutstandingForWallet(pDef.name, eligible)
        }

        val lowerMap = LinkedHashMap<String, Long>(exactMap.size * 2)
        for ((name, bal) in exactMap) {
            lowerMap[name.trim().lowercase(Locale.ROOT)] = bal
        }
        return WalletBalanceSnapshot(byExactName = exactMap, byLowerName = lowerMap)
    }

    /**
     * Canonical app-wide net balance: included normal wallet assets minus included Pay Later
     * liabilities. Every wallet is converted independently using its own currency and the
     * historical rates stored with its transactions.
     */
    fun computeNetBalanceLkr(
        context: Context,
        snapshot: WalletBalanceSnapshot,
        definitions: List<WalletDefinition>,
        transactions: List<Transaction>
    ): Long {
        var totalLkr = 0L
        for (wallet in definitions) {
            if (wallet.excluded) continue
            val rawBalance = snapshot.balanceFor(wallet.name)
                ?: if (wallet.payLaterEnabled) 0L else wallet.openingMinor
            val signedBalance = if (wallet.payLaterEnabled) -rawBalance else rawBalance
            val converted = convertSignedMinorToLkr(
                context = context,
                signedMinor = signedBalance,
                currencyCode = walletCurrencyCode(context, wallet.name, definitions),
                transactions = transactions
            )
            totalLkr = Math.addExact(totalLkr, converted)
        }
        return totalLkr
    }

    fun resolveRateToLkrScaled(
        context: Context,
        currencyCode: String,
        transactions: List<Transaction> = emptyList()
    ): Long {
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        if (code.isEmpty() || code == "LKR") return HistoricalCurrencyConversion.RATE_SCALE
        val cached = OnlineExchangeRateManager.cachedRateToLkr(context, code, allowStale = true)
        if (cached > 0L) return cached
        val txDirect = transactions.firstOrNull {
            it.currencyCode.equals(code, ignoreCase = true) && it.exchangeRateToLkrScaled > 0L
        }?.exchangeRateToLkrScaled
        if (txDirect != null && txDirect > 0L) return txDirect
        val txTransfer = transactions.asSequence()
            .mapNotNull { WalletSplitHelper.parseTransferCurrencyDetails(it.walletSplitsJson) }
            .firstOrNull { it.targetCurrencyCode.equals(code, ignoreCase = true) && it.targetExchangeRateToLkrScaled > 0L }
            ?.targetExchangeRateToLkrScaled
        return txTransfer ?: 0L
    }

    fun convertSignedMinorToLkr(
        context: Context,
        signedMinor: Long,
        currencyCode: String,
        transactions: List<Transaction> = emptyList()
    ): Long {
        if (signedMinor == 0L) return 0L
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        if (code.isEmpty() || code == "LKR") return signedMinor
        val rate = resolveRateToLkrScaled(context, code, transactions)
        if (rate <= 0L) return signedMinor
        val absMinor = if (signedMinor == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(signedMinor)
        val convertedAbs = runCatching {
            HistoricalCurrencyConversion.convertMinorToLkr(absMinor, code, rate)
        }.getOrDefault(absMinor)
        return if (signedMinor < 0L) -convertedAbs else convertedAbs
    }
}
// Timestamp Mon Dec 28 04:37:51 PM UTC 2026
