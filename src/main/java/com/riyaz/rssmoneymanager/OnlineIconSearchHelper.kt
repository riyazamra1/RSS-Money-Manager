package com.riyaz.rssmoneymanager

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Searches online public emoji/icon directories for any category or item name when
 * "Auto Detect Icon (Online)" is enabled, with in-memory caching and graceful offline fallback.
 */
object OnlineIconSearchHelper {

    data class OnlineIconResult(
        val emoji: String,
        val label: String,
        val fromOnline: Boolean
    )

    private val cache = ConcurrentHashMap<String, List<OnlineIconResult>>()

    suspend fun searchIconsOnline(query: String, limit: Int = 12): List<OnlineIconResult> {
        val clean = query.trim().lowercase()
        if (clean.length < 2) return emptyList()

        cache[clean]?.let { return it }

        val online = withContext(Dispatchers.IO) {
            fetchFromEmojisWorld(clean, limit)
                .ifEmpty { fetchFromEmojiFamily(clean, limit) }
        }

        if (online.isNotEmpty()) {
            cache[clean] = online
        }
        return online
    }

    private fun fetchFromEmojisWorld(query: String, limit: Int): List<OnlineIconResult> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://api.emojisworld.fr/v1/search?q=$encoded&limit=$limit")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "RSSMoneyManager-Android")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    parseEmojisWorldJson(body, limit)
                } else {
                    emptyList()
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchFromEmojiFamily(query: String, limit: Int): List<OnlineIconResult> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://www.emoji.family/api/emojis?search=$encoded")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "RSSMoneyManager-Android")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    parseEmojiFamilyJson(body, limit)
                } else {
                    emptyList()
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseEmojisWorldJson(rawJson: String, limit: Int = 12): List<OnlineIconResult> {
        val results = mutableListOf<OnlineIconResult>()
        val seen = mutableSetOf<String>()
        runCatching {
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("results") ?: return emptyList()
            for (i in 0 until arr.length()) {
                if (results.size >= limit) break
                val item = arr.optJSONObject(i) ?: continue
                val emoji = item.optString("emoji").trim()
                val name = item.optString("name").trim()
                if (emoji.isNotEmpty() && seen.add(emoji)) {
                    results.add(OnlineIconResult(emoji = emoji, label = name, fromOnline = true))
                }
            }
        }
        return results
    }

    internal fun parseEmojiFamilyJson(rawJson: String, limit: Int = 12): List<OnlineIconResult> {
        val results = mutableListOf<OnlineIconResult>()
        val seen = mutableSetOf<String>()
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                if (results.size >= limit) break
                val item = arr.optJSONObject(i) ?: continue
                val emoji = item.optString("emoji").trim()
                val label = item.optString("annotation", item.optString("name")).trim()
                if (emoji.isNotEmpty() && seen.add(emoji)) {
                    results.add(OnlineIconResult(emoji = emoji, label = label, fromOnline = true))
                }
            }
        }
        return results
    }
}
