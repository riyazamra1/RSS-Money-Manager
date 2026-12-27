package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Loads bank logos off the UI thread with safe downsampling (prevents OOM crashes
 * when expanding all bank icons), caches decoded images in memory and on disk,
 * and coalesces concurrent requests for the same bank.
 */
object BankLogoImageLoader {
    private const val MAX_LOGO_DIM_PX = 256
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val memoryCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pendingViews = ConcurrentHashMap<String, CopyOnWriteArrayList<WeakReference<ImageView>>>()

    private fun decodeSampledBitmap(file: File, maxDimPx: Int = MAX_LOGO_DIM_PX): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            while (largest / sampleSize > maxDimPx) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    fun load(context: Context, imageView: ImageView, bankId: String, imageUrl: String?) {
        imageView.tag = bankId
        imageView.setImageDrawable(null)
        if (imageUrl.isNullOrBlank()) return

        val appContext = context.applicationContext
        memoryCache.get(bankId)?.let { bitmap ->
            if (!bitmap.isRecycled) {
                imageView.setImageDrawable(BitmapDrawable(appContext.resources, bitmap))
                return
            } else {
                memoryCache.remove(bankId)
            }
        }

        synchronized(pendingViews) {
            val existing = pendingViews[bankId]
            if (existing != null) {
                existing.add(WeakReference(imageView))
                return
            }
            pendingViews[bankId] = CopyOnWriteArrayList<WeakReference<ImageView>>().apply {
                add(WeakReference(imageView))
            }
        }

        executor.execute {
            var bitmap: Bitmap? = null
            try {
                val cacheDir = File(appContext.filesDir, "bank-logos").apply { mkdirs() }
                val cacheFile = File(cacheDir, "$bankId.img")
                if (cacheFile.isFile && cacheFile.length() > 0L) {
                    bitmap = decodeSampledBitmap(cacheFile)
                    if (bitmap == null) {
                        runCatching { cacheFile.delete() }
                    }
                }
                if (bitmap == null) {
                    val connection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 10000
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "RSS-Money-Manager/1.0")
                        instanceFollowRedirects = true
                    }
                    try {
                        connection.connect()
                        if (connection.responseCode in 200..299) {
                            val bytes = connection.inputStream.use { it.readBytes() }
                            if (bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) {
                                val temp = File(cacheDir, "$bankId.tmp")
                                temp.writeBytes(bytes)
                                if (!temp.renameTo(cacheFile)) {
                                    cacheFile.writeBytes(bytes)
                                    temp.delete()
                                }
                                bitmap = decodeSampledBitmap(cacheFile)
                            }
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                bitmap?.takeIf { !it.isRecycled }?.let { memoryCache.put(bankId, it) }
            } catch (_: Throwable) {
                // Keep the bank selector usable even if a logo fails or runs low on memory.
                bitmap = null
            } finally {
                val waiting = synchronized(pendingViews) { pendingViews.remove(bankId)?.toList().orEmpty() }
                val loaded = bitmap?.takeIf { !it.isRecycled }
                if (loaded != null) {
                    mainHandler.post {
                        if (loaded.isRecycled) return@post
                        waiting.forEach { reference ->
                            val target = reference.get()
                            if (target != null && target.tag == bankId) {
                                runCatching {
                                    target.setImageDrawable(BitmapDrawable(appContext.resources, loaded))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

data class SavedWalletMeta(
    val name: String,
    val type: String,
    val icon: String,
    val color: Int,
    val bankLogoId: String,
    val payLaterEnabled: Boolean = false,
    val currencyCode: String = "",
    val excluded: Boolean = false
)

/**
 * Shared resolver and renderer for real wallet icons (both custom emoji/color icons and
 * Sri Lankan bank logos) so every picker, dropdown, transaction row, report, and detail screen
 * matches the Wallets tab.
 */
object WalletIconHelper {
    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    fun loadSavedWalletMap(context: Context): Map<String, SavedWalletMeta> {
        val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val raw = listOf(prefs.getString("wallets_json", null), prefs.getString("wallets", null))
            .firstOrNull { candidate ->
                !candidate.isNullOrBlank() && runCatching { JSONArray(candidate).length() > 0 }.getOrDefault(false)
            } ?: return emptyMap()
        val result = HashMap<String, SavedWalletMeta>()
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val fallback = CategoryIconHelper.badgeForWallet(name)
                val savedIcon = obj.optString("icon").trim().ifBlank { fallback.emoji }
                val savedColor = obj.optInt("color", 0).takeIf { it != Color.TRANSPARENT } ?: fallback.accentColor
                result[name.lowercase(Locale.ROOT)] = SavedWalletMeta(
                    name = name,
                    type = obj.optString("type").ifBlank { "Other" },
                    icon = savedIcon,
                    color = savedColor,
                    bankLogoId = obj.optString("bankLogoId", "").trim(),
                    payLaterEnabled = obj.optBoolean("payLaterEnabled", false),
                    currencyCode = obj.optString("currencyCode", "").trim(),
                    excluded = obj.optBoolean("excluded", false)
                )
            }
        }
        return result
    }

    fun resolveBadge(
        context: Context,
        walletName: String,
        metaMap: Map<String, SavedWalletMeta>? = null,
        explicitIcon: String = "",
        explicitColor: Int = 0
    ): CategoryBadge {
        val meta = (metaMap ?: loadSavedWalletMap(context))[walletName.trim().lowercase(Locale.ROOT)]
        val icon = explicitIcon.ifBlank { meta?.icon.orEmpty() }
        val color = explicitColor.takeIf { it != Color.TRANSPARENT } ?: (meta?.color ?: 0)
        return CategoryIconHelper.badgeForWallet(walletName, icon, color)
    }

    fun resolveBankLogo(
        context: Context,
        walletName: String,
        walletType: String = "",
        bankLogoId: String = "",
        metaMap: Map<String, SavedWalletMeta>? = null
    ): BankLogoEntry? {
        val meta = (metaMap ?: loadSavedWalletMap(context))[walletName.trim().lowercase(Locale.ROOT)]
        val effectiveType = walletType.ifBlank { meta?.type.orEmpty() }
        val effectiveBankId = bankLogoId.ifBlank { meta?.bankLogoId.orEmpty() }
        if (effectiveBankId.isBlank()) return null
        if (effectiveType.isNotBlank() && !WalletPolicy.supportsBankLogo(effectiveType)) return null
        return SriLankanBankCatalog.find(effectiveBankId)
    }

    fun createWalletIconView(
        context: Context,
        walletName: String,
        walletType: String = "",
        icon: String = "",
        color: Int = 0,
        bankLogoId: String = "",
        sizeDp: Int = 40,
        forceWhiteCircle: Boolean = false,
        metaMap: Map<String, SavedWalletMeta>? = null
    ): View {
        val map = metaMap ?: loadSavedWalletMap(context)
        val badge = resolveBadge(context, walletName, map, icon, color)
        val bank = resolveBankLogo(context, walletName, walletType, bankLogoId, map)
        if (bank != null) {
            val frame = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
                clipChildren = true
                clipToPadding = true
                clipToOutline = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    if (!forceWhiteCircle) {
                        setStroke(
                            dp(context, 1),
                            Color.argb(45, Color.red(badge.accentColor), Color.green(badge.accentColor), Color.blue(badge.accentColor))
                        )
                    }
                }
            }
            if (bank.imageUrl.isNullOrBlank()) {
                frame.addView(TextView(context).apply {
                    text = "SLSB"
                    textSize = if (sizeDp <= 28) 7f else 10f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(Color.DKGRAY)
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                    contentDescription = "${bank.name}; official logo image unavailable"
                })
            } else {
                val logoPad = (sizeDp / 6).coerceIn(2, 8)
                val logo = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    adjustViewBounds = true
                    setPadding(dp(context, logoPad), dp(context, logoPad), dp(context, logoPad), dp(context, logoPad))
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                    contentDescription = bank.name
                }
                frame.addView(logo)
                BankLogoImageLoader.load(context, logo, bank.id, bank.imageUrl)
            }
            return frame
        }
        return TextView(context).apply {
            text = badge.emoji
            textSize = when {
                sizeDp >= 60 -> 28f
                sizeDp >= 52 -> 24f
                sizeDp >= 40 -> 20f
                sizeDp >= 34 -> 18f
                sizeDp >= 26 -> 15f
                else -> 12f
            }
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
            background = if (forceWhiteCircle) {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            } else {
                CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
            }
        }
    }

    fun bindSmallWalletBadge(
        context: Context,
        logoView: ImageView?,
        emojiView: TextView?,
        walletName: String,
        metaMap: Map<String, SavedWalletMeta>? = null
    ) {
        val map = metaMap ?: loadSavedWalletMap(context)
        val badge = resolveBadge(context, walletName, map)
        val bank = resolveBankLogo(context, walletName, metaMap = map)
        if (bank != null && !bank.imageUrl.isNullOrBlank() && logoView != null) {
            logoView.visibility = View.VISIBLE
            logoView.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(context, 1), Color.argb(40, Color.red(badge.accentColor), Color.green(badge.accentColor), Color.blue(badge.accentColor)))
            }
            val p = dp(context, 2)
            logoView.setPadding(p, p, p, p)
            logoView.clipToOutline = true
            BankLogoImageLoader.load(context, logoView, bank.id, bank.imageUrl)
            emojiView?.visibility = View.GONE
        } else {
            logoView?.setImageDrawable(null)
            logoView?.visibility = View.GONE
            if (emojiView != null) {
                emojiView.visibility = View.VISIBLE
                emojiView.text = badge.emoji
                emojiView.background = CategoryIconHelper.colorfulBadgeDrawable(badge, solidVibrant = true)
            }
        }
    }
}
