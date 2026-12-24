package com.riyaz.rssmoneymanager

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Retrieves daily market reference rates from the free open.er-api.com endpoint.
 * Rates are cached locally and converted into LKR per one source-currency unit.
 * Transactions copy the rate into their own immutable historical snapshot.
 */
object OnlineExchangeRateManager {
    private const val PREFS = "money_manager"
    private const val CACHE_TTL_MILLIS = 24L * 60L * 60L * 1000L
    private const val RATE_PREFIX = "fx_online_lkr_rate_"
    private const val UPDATED_PREFIX = "fx_online_lkr_updated_"

    fun cachedRateToLkr(context: Context, currencyCode: String, allowStale: Boolean = true): Long {
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        if (code == "LKR") return HistoricalCurrencyConversion.RATE_SCALE
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rate = prefs.getLong(RATE_PREFIX + code, 0L)
        val updated = prefs.getLong(UPDATED_PREFIX + code, 0L)
        if (rate <= 0L) return 0L
        return if (allowStale || System.currentTimeMillis() - updated <= CACHE_TTL_MILLIS) rate else 0L
    }

    suspend fun rateToLkr(context: Context, currencyCode: String): Long? {
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        if (code == "LKR") return HistoricalCurrencyConversion.RATE_SCALE
        val cached = cachedRateToLkr(context, code, allowStale = false)
        if (cached > 0L) return cached

        val refreshed = refreshRates(context, setOf(code))
        if (refreshed) return cachedRateToLkr(context, code)
        return cachedRateToLkr(context, code, allowStale = true).takeIf { it > 0L }
    }

    suspend fun refreshRates(context: Context, currencyCodes: Set<String>): Boolean = withContext(Dispatchers.IO) {
        val codes = currencyCodes.map { it.trim().uppercase(Locale.ROOT) }
            .filter { it.isNotBlank() && it != "LKR" }
            .toSet()
        if (codes.isEmpty()) return@withContext true

        var connection: HttpURLConnection? = null
        try {
            connection = (URL("https://open.er-api.com/v6/latest/USD").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return@withContext false
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(body)
            if (!root.optString("result").equals("success", true)) return@withContext false
            val rates = root.optJSONObject("rates") ?: return@withContext false
            val lkrPerUsd = rates.optDouble("LKR", 0.0)
            if (!lkrPerUsd.isFinite() || lkrPerUsd <= 0.0) return@withContext false

            val now = System.currentTimeMillis()
            val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            for (code in codes) {
                val unitsPerUsd = rates.optDouble(code, 0.0)
                if (!unitsPerUsd.isFinite() || unitsPerUsd <= 0.0) continue
                val lkrPerUnit = BigDecimal.valueOf(lkrPerUsd)
                    .divide(BigDecimal.valueOf(unitsPerUsd), 12, RoundingMode.HALF_UP)
                val scaled = lkrPerUnit
                    .multiply(BigDecimal.valueOf(HistoricalCurrencyConversion.RATE_SCALE))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact()
                if (scaled > 0L) {
                    editor.putLong(RATE_PREFIX + code, scaled)
                    editor.putLong(UPDATED_PREFIX + code, now)
                }
            }
            editor.apply()
            codes.all { cachedRateToLkr(context, it) > 0L }
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }
}
