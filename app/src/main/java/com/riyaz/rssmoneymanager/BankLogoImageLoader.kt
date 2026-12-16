package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Downloads a bank logo once, caches it in app-private storage, and reuses it offline. */
object BankLogoImageLoader {
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun load(context: Context, imageView: ImageView, bankId: String, imageUrl: String?) {
        imageView.tag = bankId
        imageView.setImageDrawable(null)
        if (imageUrl.isNullOrBlank()) return

        val appContext = context.applicationContext
        val cacheDir = File(appContext.filesDir, "bank-logos").apply { mkdirs() }
        val cacheFile = File(cacheDir, "$bankId.img")

        fun decodeAndDisplay(file: File) {
            executor.execute {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return@execute
                mainHandler.post {
                    if (imageView.tag == bankId) {
                        imageView.setImageDrawable(BitmapDrawable(appContext.resources, bitmap))
                    }
                }
            }
        }

        if (cacheFile.isFile && cacheFile.length() > 0L) {
            decodeAndDisplay(cacheFile)
            return
        }

        executor.execute {
            try {
                val connection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "RSS-Money-Manager/1.0")
                    instanceFollowRedirects = true
                }
                try {
                    connection.connect()
                    if (connection.responseCode !in 200..299) return@execute
                    val bytes = connection.inputStream.use { it.readBytes() }
                    if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) return@execute
                    val temp = File(cacheDir, "$bankId.tmp")
                    temp.writeBytes(bytes)
                    if (!temp.renameTo(cacheFile)) {
                        cacheFile.writeBytes(bytes)
                        temp.delete()
                    }
                    val bitmap = BitmapFactory.decodeFile(cacheFile.absolutePath) ?: return@execute
                    mainHandler.post {
                        if (imageView.tag == bankId) {
                            imageView.setImageDrawable(BitmapDrawable(appContext.resources, bitmap))
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                // Keep the wallet usable if a logo host is unavailable; a later screen render retries.
            }
        }
    }
}
