package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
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
