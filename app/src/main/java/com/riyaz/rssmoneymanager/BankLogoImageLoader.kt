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
 * Loads bank logos off the UI thread, caches decoded images in memory and on disk,
 * and coalesces concurrent requests for the same bank.
 */
object BankLogoImageLoader {
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val memoryCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pendingViews = ConcurrentHashMap<String, CopyOnWriteArrayList<WeakReference<ImageView>>>()

    fun load(context: Context, imageView: ImageView, bankId: String, imageUrl: String?) {
        imageView.tag = bankId
        imageView.setImageDrawable(null)
        if (imageUrl.isNullOrBlank()) return

        val appContext = context.applicationContext
        memoryCache.get(bankId)?.let { bitmap ->
            imageView.setImageDrawable(BitmapDrawable(appContext.resources, bitmap))
            return
        }

        val targets: CopyOnWriteArrayList<WeakReference<ImageView>>
        synchronized(pendingViews) {
            val existing = pendingViews[bankId]
            if (existing != null) {
                existing.add(WeakReference(imageView))
                return
            }
            targets = CopyOnWriteArrayList<WeakReference<ImageView>>().apply {
                add(WeakReference(imageView))
            }
            pendingViews[bankId] = targets
        }

        executor.execute {
            var bitmap: Bitmap? = null
            try {
                val cacheDir = File(appContext.filesDir, "bank-logos").apply { mkdirs() }
                val cacheFile = File(cacheDir, "$bankId.img")
                if (cacheFile.isFile && cacheFile.length() > 0L) {
                    bitmap = BitmapFactory.decodeFile(cacheFile.absolutePath)
                } else {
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
                                bitmap = BitmapFactory.decodeFile(cacheFile.absolutePath)
                            }
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                bitmap?.let { memoryCache.put(bankId, it) }
            } catch (_: Exception) {
                // The bank selector remains usable if the logo host is unavailable.
            } finally {
                val waiting = synchronized(pendingViews) { pendingViews.remove(bankId)?.toList().orEmpty() }
                val loaded = bitmap
                if (loaded != null) {
                    mainHandler.post {
                        waiting.forEach { reference ->
                            val target = reference.get()
                            if (target != null && target.tag == bankId) {
                                target.setImageDrawable(BitmapDrawable(appContext.resources, loaded))
                            }
                        }
                    }
                }
            }
        }
    }
}
