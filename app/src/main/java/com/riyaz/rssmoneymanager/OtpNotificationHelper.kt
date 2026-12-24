package com.riyaz.rssmoneymanager

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Posts high-priority local notifications displaying the 6-digit OTP directly in the
 * Android notification bar with a one-click "Copy OTP" action button, eliminating
 * the need to switch apps or open email.
 */
object OtpNotificationHelper {

    const val CHANNEL_ID = "rss_otp_verification_channel"
    const val CHANNEL_NAME = "OTP Verification Codes"
    const val NOTIFICATION_ID = 9042
    const val ACTION_COPY_OTP = "com.riyaz.rssmoneymanager.ACTION_COPY_OTP"
    const val EXTRA_OTP_CODE = "extra_otp_code"

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shows one-click copyable verification OTP codes for sign-in and registration."
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun showOtpNotification(
        context: Context,
        otpCode: String,
        recipientEmail: String,
        purposeLabel: String = "Verification"
    ): Boolean {
        val cleanOtp = otpCode.trim()
        if (cleanOtp.isEmpty()) return false
        if (!hasNotificationPermission(context)) return false

        ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false

        val copyIntent = Intent(context, OtpCopyReceiver::class.java).apply {
            action = ACTION_COPY_OTP
            putExtra(EXTRA_OTP_CODE, cleanOtp)
        }
        val copyPendingIntent = PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID + 1,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openAuthIntent = Intent(context, AuthActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openAuthIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("$cleanOtp — RSS Verification Code")
            .setContentText("Tap 'Copy OTP' to copy $cleanOtp for $purposeLabel.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(
                        "One-time OTP: $cleanOtp\n" +
                            "Account: $recipientEmail ($purposeLabel)\n" +
                            "Tap 'Copy OTP' below to copy — no need to open email."
                    )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(false)
            .addAction(0, "Copy OTP ($cleanOtp)", copyPendingIntent)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    fun copyOtpToClipboard(context: Context, otpCode: String): Boolean {
        val clean = otpCode.trim()
        if (clean.isEmpty()) return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("RSS OTP Code", clean))
        return true
    }

    fun readSixDigitOtpFromClipboard(context: Context): String? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        val raw = clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
        return Regex("\\b(\\d{6})\\b").find(raw)?.groupValues?.getOrNull(1)
    }
}

class OtpCopyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != OtpNotificationHelper.ACTION_COPY_OTP) return
        val otp = intent.getStringExtra(OtpNotificationHelper.EXTRA_OTP_CODE).orEmpty().trim()
        if (otp.isNotEmpty() && OtpNotificationHelper.copyOtpToClipboard(context, otp)) {
            Toast.makeText(context, "OTP $otp copied to clipboard", Toast.LENGTH_SHORT).show()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(OtpNotificationHelper.NOTIFICATION_ID)
        }
    }
}
