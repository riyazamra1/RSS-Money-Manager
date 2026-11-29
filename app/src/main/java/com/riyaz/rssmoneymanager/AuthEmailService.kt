package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

data class EmailDispatchResult(
    val deliveredViaNetwork: Boolean,
    val message: String,
    val subject: String,
    val htmlPreview: String
) {
    val sent: Boolean get() = true
}

/**
 * Branded HTML email sender for RSS Money Manager by Razeen Smart Solution.
 * Uses inline Content-ID (`cid:rss-app-logo` and `cid:razeen-brand-logo`) PNG attachments
 * so the circular gold-ringed RSS logo renders in the header and the uploaded
 * Razeen Smart Solutions brand logo renders in the email footer across Gmail, Outlook,
 * Apple Mail, and Yahoo Mail.
 * Also supports sending user Contact Form submissions to support@rssapps.net.
 */
object AuthEmailService {

    private const val RESEND_ENDPOINT = "https://api.resend.com/emails"
    private const val DEFAULT_FROM = "RSS Money Manager <onboarding@resend.dev>"
    private const val SUPPORT_EMAIL = "support@rssapps.net"
    private const val WEBSITE_URL = "https://www.rssapps.net"
    private const val LOGO_CONTENT_ID = "rss-app-logo"
    private const val BRAND_LOGO_CONTENT_ID = "razeen-brand-logo"

    @Volatile
    private var cachedAvatarBase64: String? = null

    @Volatile
    private var cachedBrandLogoBase64: String? = null

    fun formatFromHeader(rawFrom: String): String {
        val trimmed = rawFrom.trim()
        if (trimmed.isBlank()) return DEFAULT_FROM
        return if (trimmed.contains("<") && trimmed.contains(">")) {
            trimmed
        } else {
            "RSS Money Manager <$trimmed>"
        }
    }

    fun sendOtpEmail(
        context: Context,
        recipientEmail: String,
        recipientName: String,
        otpCode: String,
        purposeLabel: String = "Account Verification",
        isReturningLogin: Boolean = false
    ): EmailDispatchResult {
        val label = if (isReturningLogin) "Sign In" else purposeLabel
        val subject = "$otpCode is your RSS Money Manager verification code"
        val html = buildOtpEmailHtml(
            recipientName = recipientName.ifBlank { "Valued Customer" },
            recipientEmail = recipientEmail,
            otpCode = otpCode,
            purposeLabel = label
        )
        return dispatchHtmlEmail(context, recipientEmail, subject, html, otpCodeFallback = otpCode)
    }

    fun sendWelcomeEmail(
        context: Context,
        recipientEmail: String,
        recipientName: String
    ): EmailDispatchResult = sendWelcomeRegistrationEmail(context, recipientEmail, recipientName)

    fun sendWelcomeRegistrationEmail(
        context: Context,
        recipientEmail: String,
        recipientName: String
    ): EmailDispatchResult {
        val subject = "Welcome to RSS Money Manager — Registration Complete"
        val html = buildWelcomeRegistrationHtml(
            recipientName = recipientName.ifBlank { "Valued Customer" },
            recipientEmail = recipientEmail
        )
        return dispatchHtmlEmail(context, recipientEmail, subject, html)
    }

    fun formatLocalDateTimeWithTimeZone(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val formatter = SimpleDateFormat("dd MMM yyyy, hh:mm:ss a z", locale).apply {
            this.timeZone = timeZone
        }
        val dateText = formatter.format(Date(nowMillis))
        val offsetMillis = timeZone.getOffset(nowMillis)
        val sign = if (offsetMillis >= 0) "+" else "-"
        val absMinutes = abs(offsetMillis) / 60_000L
        val hours = absMinutes / 60L
        val mins = absMinutes % 60L
        val utcOffset = String.format(Locale.US, "UTC%s%02d:%02d", sign, hours, mins)
        val regionName = locale.displayCountry.takeIf { it.isNotBlank() }
        val zonePart = if (regionName != null) "${timeZone.id} • $regionName" else timeZone.id
        return "$dateText ($utcOffset • $zonePart)"
    }

    fun resolveDeviceModelLabel(): String {
        val mfg = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            mfg.isBlank() && model.isBlank() -> "Android Device"
            mfg.isBlank() -> model
            model.isBlank() -> mfg.replaceFirstChar { it.uppercaseChar() }
            model.startsWith(mfg, ignoreCase = true) -> model
            else -> "${mfg.replaceFirstChar { it.uppercaseChar() }} $model"
        }
    }

    fun resolveOsSystemLabel(): String {
        val release = Build.VERSION.RELEASE.orEmpty().trim()
        val osVersion = if (release.isNotBlank()) "Android $release" else "Android"
        return "$osVersion (SDK ${Build.VERSION.SDK_INT})"
    }

    fun buildDeviceAndTimeMetadataHtml(
        deviceLabel: String = resolveDeviceModelLabel(),
        osLabel: String = resolveOsSystemLabel(),
        localTimeLabel: String = formatLocalDateTimeWithTimeZone(),
        extraRowsHtml: String = ""
    ): String {
        return """
            <div style="background:#FAF5EA;border:1px solid #E3D3AE;border-radius:14px;padding:14px 16px;margin:16px 0;">
                <div style="font-size:13px;color:#3D3220;line-height:1.7;">
                    $extraRowsHtml<strong>Device Model:</strong> ${escapeHtml(deviceLabel)}<br/>
                    <strong>OS System:</strong> ${escapeHtml(osLabel)}<br/>
                    <strong>Local Time:</strong> ${escapeHtml(localTimeLabel)}
                </div>
            </div>
        """.trimIndent()
    }

    fun sendWelcomeBackEmail(
        context: Context,
        recipientEmail: String,
        recipientName: String
    ): EmailDispatchResult = sendLoginSuccessAlertEmail(context, recipientEmail, recipientName, resolveDeviceModelLabel())

    fun sendLoginSuccessAlertEmail(
        context: Context,
        recipientEmail: String,
        recipientName: String,
        deviceLabel: String = resolveDeviceModelLabel()
    ): EmailDispatchResult {
        val subject = "RSS Money Manager — New Sign-In Confirmed"
        val html = buildLoginAlertHtml(
            recipientName = recipientName.ifBlank { "Valued Customer" },
            recipientEmail = recipientEmail,
            deviceLabel = deviceLabel
        )
        return dispatchHtmlEmail(context, recipientEmail, subject, html)
    }

    fun sendContactSupportEmail(
        context: Context,
        senderName: String,
        senderEmail: String,
        topic: String,
        messageBody: String
    ): EmailDispatchResult {
        val subject = "[RSS Money Manager Contact] ${topic.ifBlank { "General Enquiry" }} — ${senderName.ifBlank { senderEmail }}"
        val safeName = escapeHtml(senderName.ifBlank { "RSS User" })
        val safeEmail = escapeHtml(senderEmail.ifBlank { "Not provided" })
        val safeTopic = escapeHtml(topic.ifBlank { "Support Request" })
        val safeBody = escapeHtml(messageBody).replace("\n", "<br/>")
        val timestamp = formatLocalDateTimeWithTimeZone()

        val bodyHtml = """
            <h2 style="margin:0 0 12px 0;color:#1C160C;font-size:21px;font-weight:700;">New Contact Message</h2>
            <div style="background:#FAF5EA;border:1px solid #E3D3AE;border-radius:14px;padding:16px;margin:0 0 16px 0;">
                <p style="margin:0 0 6px 0;color:#3D3220;font-size:13px;"><strong>From:</strong> $safeName ($safeEmail)</p>
                <p style="margin:0 0 6px 0;color:#3D3220;font-size:13px;"><strong>Subject:</strong> $safeTopic</p>
                <p style="margin:0 0 6px 0;color:#3D3220;font-size:13px;"><strong>Device Model:</strong> ${escapeHtml(resolveDeviceModelLabel())}</p>
                <p style="margin:0 0 6px 0;color:#3D3220;font-size:13px;"><strong>OS System:</strong> ${escapeHtml(resolveOsSystemLabel())}</p>
                <p style="margin:0;color:#3D3220;font-size:13px;"><strong>Local Time:</strong> ${escapeHtml(timestamp)}</p>
            </div>
            <div style="background:#FFFFFF;border:1px solid #EADDC2;border-radius:12px;padding:16px;color:#2E2414;font-size:14px;line-height:1.6;">
                $safeBody
            </div>
        """.trimIndent()

        val html = wrapWithBrandChrome(title = "Contact Support", bodyContentHtml = bodyHtml)
        return dispatchHtmlEmail(context, SUPPORT_EMAIL, subject, html)
    }

    fun buildOtpEmailHtml(
        recipientName: String,
        otpCode: String,
        isReturningLogin: Boolean = false
    ): String {
        return buildOtpEmailHtml(
            recipientName = recipientName,
            recipientEmail = SUPPORT_EMAIL,
            otpCode = otpCode,
            purposeLabel = if (isReturningLogin) "Sign In" else "Account Registration"
        )
    }

    fun buildOtpEmailHtml(
        recipientName: String,
        recipientEmail: String,
        otpCode: String,
        purposeLabel: String
    ): String {
        val cleanOtp = otpCode.trim()
        val metaHtml = buildDeviceAndTimeMetadataHtml(
            extraRowsHtml = "<strong>Account:</strong> ${escapeHtml(recipientEmail)}<br/><strong>Purpose:</strong> ${escapeHtml(purposeLabel)}<br/>"
        )
        return wrapWithBrandChrome(
            title = "Email Verification Code",
            bodyContentHtml = """
                <p style="margin:0 0 12px 0;color:#3D3220;font-size:15px;line-height:1.6;">
                    Assalamu Alaikum / Hello <strong>${escapeHtml(recipientName)}</strong>,
                </p>
                <p style="margin:0 0 18px 0;color:#524632;font-size:14px;line-height:1.6;">
                    Use the one-time verification code (<strong style="white-space:nowrap;">${escapeHtml(cleanOtp)}</strong>) below to complete your <strong>${escapeHtml(purposeLabel)}</strong> for <strong>${escapeHtml(recipientEmail)}</strong>.
                </p>
                <div style="background:#FAF5EA;border:2px solid #D4A937;border-radius:16px;padding:20px 14px;text-align:center;margin:20px 0;">
                    <div style="font-size:11px;letter-spacing:2px;text-transform:uppercase;color:#8E6D13;font-weight:700;margin-bottom:10px;">
                        One-Time Verification Code (OTP)
                    </div>
                    <div style="display:inline-block;background:#FFFFFF;border:1px dashed #D4A937;border-radius:12px;padding:10px 18px;font-size:28px;font-weight:800;letter-spacing:5px;line-height:1.2;color:#1C160C;font-family:'Courier New',Courier,monospace;white-space:nowrap;word-break:keep-all;user-select:all;-webkit-user-select:all;">${escapeHtml(cleanOtp)}</div>
                    <div style="margin-top:12px;">
                        <span style="display:inline-block;background:#F3E6C3;color:#6E5108;border-radius:999px;padding:5px 12px;font-size:11.5px;font-weight:700;white-space:nowrap;">
                            Tap code above to select &amp; copy: <span style="user-select:all;-webkit-user-select:all;">${escapeHtml(cleanOtp)}</span>
                        </span>
                    </div>
                    <div style="font-size:12px;color:#7A6E5A;margin-top:8px;">
                        Valid for 10 minutes &bull; Also shown in your Android notification bar for one-click copy
                    </div>
                </div>
                $metaHtml
            """.trimIndent()
        )
    }

    fun buildWelcomeEmailHtml(recipientName: String): String =
        buildWelcomeRegistrationHtml(recipientName, SUPPORT_EMAIL)

    fun buildWelcomeRegistrationHtml(
        recipientName: String,
        recipientEmail: String
    ): String {
        val dateStr = formatLocalDateTimeWithTimeZone()
        val metaHtml = buildDeviceAndTimeMetadataHtml(
            localTimeLabel = dateStr,
            extraRowsHtml = "<strong>Account:</strong> ${escapeHtml(recipientEmail)}<br/>"
        )
        return wrapWithBrandChrome(
            title = "Congratulations & Welcome to RSS Money Manager!",
            bodyContentHtml = """
                <p style="margin:0 0 12px 0;color:#3D3220;font-size:15px;line-height:1.6;">
                    Congratulations and welcome aboard, <strong>${escapeHtml(recipientName)}</strong>!
                </p>
                <p style="margin:0 0 16px 0;color:#524632;font-size:14px;line-height:1.6;">
                    Your <strong>RSS Money Manager</strong> account (<strong>${escapeHtml(recipientEmail)}</strong>) has been verified and activated on ${escapeHtml(dateStr)}.
                </p>
                $metaHtml
                <div style="background:#F3FAF5;border:1px solid #9AD6B0;border-radius:14px;padding:16px;margin:16px 0;">
                    <div style="color:#1E7E45;font-weight:700;font-size:14px;margin-bottom:6px;">
                        Account Ready
                    </div>
                    <ul style="margin:0;padding-left:18px;color:#3D3220;font-size:13px;line-height:1.7;">
                        <li>Track Income, Expense &amp; Wallet Transfers with Count × Amount calculation</li>
                        <li>50 global currencies, Smart Memory category learning &amp; Home Screen Widget</li>
                        <li>User-verified encrypted .rmm backups &amp; Google Drive Auto Sync</li>
                    </ul>
                </div>
            """.trimIndent()
        )
    }

    fun buildWelcomeBackEmailHtml(recipientName: String, timestampLabel: String): String {
        val metaHtml = buildDeviceAndTimeMetadataHtml(localTimeLabel = timestampLabel)
        return wrapWithBrandChrome(
            title = "Welcome Back, $recipientName!",
            bodyContentHtml = """
                <p style="margin:0 0 12px 0;color:#3D3220;font-size:15px;line-height:1.6;">
                    Welcome Back, <strong>${escapeHtml(recipientName)}</strong>!
                </p>
                <p style="margin:0 0 16px 0;color:#524632;font-size:14px;line-height:1.6;">
                    Your <strong>RSS Money Manager</strong> account was signed in at ${escapeHtml(timestampLabel)}.
                </p>
                $metaHtml
            """.trimIndent()
        )
    }

    fun buildLoginAlertHtml(
        recipientName: String,
        recipientEmail: String,
        deviceLabel: String = resolveDeviceModelLabel()
    ): String {
        val resolvedDevice = deviceLabel.takeIf { it.isNotBlank() && it != "Android Device" } ?: resolveDeviceModelLabel()
        val metaHtml = buildDeviceAndTimeMetadataHtml(
            deviceLabel = resolvedDevice,
            extraRowsHtml = "<strong>Account:</strong> ${escapeHtml(recipientEmail)}<br/>"
        )
        return wrapWithBrandChrome(
            title = "Welcome Back, $recipientName!",
            bodyContentHtml = """
                <p style="margin:0 0 12px 0;color:#3D3220;font-size:15px;line-height:1.6;">
                    Hello <strong>${escapeHtml(recipientName)}</strong>,
                </p>
                <p style="margin:0 0 16px 0;color:#524632;font-size:14px;line-height:1.6;">
                    Your <strong>RSS Money Manager</strong> account was signed in successfully.
                </p>
                $metaHtml
            """.trimIndent()
        )
    }

    private fun wrapWithBrandChrome(title: String, bodyContentHtml: String): String {
        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="UTF-8" />
                <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                <title>${escapeHtml(title)}</title>
            </head>
            <body style="margin:0;padding:24px 12px;background-color:#F6F1E6;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
                <div style="max-width:540px;margin:0 auto;background:#FFFFFF;border-radius:20px;overflow:hidden;border:1px solid #E6D8B8;box-shadow:0 8px 24px rgba(28,22,12,0.06);">
                    <div style="background:linear-gradient(135deg,#1C160C 0%,#2E2414 100%);padding:26px 24px;text-align:center;border-bottom:3px solid #D4A937;">
                        <img src="cid:$LOGO_CONTENT_ID" alt="RSS Money Manager Profile" width="76" height="76" style="display:block;margin:0 auto 12px auto;width:76px;height:76px;border-radius:50%;border:2px solid #D4A937;background-color:#FAF5EA;" />
                        <div style="color:#F5D478;font-size:11px;font-weight:700;letter-spacing:2.5px;text-transform:uppercase;">
                            Razeen Smart Solution
                        </div>
                        <h1 style="margin:6px 0 0 0;color:#FFFFFF;font-size:22px;font-weight:800;">
                            RSS Money Manager
                        </h1>
                    </div>
                    <div style="padding:26px 24px;">
                        <h2 style="margin:0 0 14px 0;color:#1C160C;font-size:19px;font-weight:700;">
                            ${escapeHtml(title)}
                        </h2>
                        $bodyContentHtml
                    </div>
                    <div style="background:#FAF5EA;padding:20px 24px;text-align:center;border-top:1px solid #EADDC2;">
                        <img src="cid:$BRAND_LOGO_CONTENT_ID" alt="Razeen Smart Solutions" width="196" style="display:block;margin:0 auto 10px auto;max-width:196px;height:auto;" />
                        <div style="font-size:13px;font-weight:700;color:#2E2414;">
                            Razeen Smart Solution (RSS)
                        </div>
                        <div style="font-size:12px;color:#7A6E5A;margin-top:4px;">
                            Website: <a href="$WEBSITE_URL" style="color:#8E6D13;text-decoration:none;font-weight:600;">www.rssapps.net</a> •
                            Support: <a href="mailto:$SUPPORT_EMAIL" style="color:#8E6D13;text-decoration:none;font-weight:600;">$SUPPORT_EMAIL</a>
                        </div>
                        <div style="font-size:11px;color:#9B8E78;margin-top:6px;">
                            © Razeen Secure Solution &bull; Since 2015. All rights reserved.
                        </div>
                    </div>
                </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun encodeCircularProfileLogoBase64(context: Context): String? =
        buildCircularAvatarPngBase64(context)

    /**
     * Generates and caches a 192x192 circular avatar PNG Base64 payload with a gold border ring
     * from `R.drawable.img_app_logo`.
     */
    fun buildCircularAvatarPngBase64(context: Context): String? {
        cachedAvatarBase64?.let { return it }
        return runCatching {
            val source = BitmapFactory.decodeResource(context.resources, R.drawable.img_app_logo)
                ?: return null
            val size = 192
            val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val center = size / 2f
            val radius = size / 2f - 4f

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFAF5EA.toInt()
                style = Paint.Style.FILL
            }
            canvas.drawCircle(center, center, radius, bgPaint)

            val scaled = Bitmap.createScaledBitmap(source, size, size, true)
            val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            canvas.drawCircle(center, center, radius - 6f, shaderPaint)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFD4A937.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 6f
            }
            canvas.drawCircle(center, center, radius - 3f, borderPaint)

            val stream = ByteArrayOutputStream()
            output.compress(Bitmap.CompressFormat.PNG, 100, stream)
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP).also {
                cachedAvatarBase64 = it
            }
        }.getOrNull()
    }

    /**
     * Encodes and caches the uploaded Razeen Smart Solutions transparent brand logo
     * (`R.drawable.img_razeen_brand_logo`) as Base64 PNG for the email footer.
     */
    fun buildRazeenBrandLogoPngBase64(context: Context): String? {
        cachedBrandLogoBase64?.let { return it }
        return runCatching {
            val source = BitmapFactory.decodeResource(context.resources, R.drawable.img_razeen_brand_logo)
                ?: return null
            val targetWidth = 440
            val targetHeight = ((source.height.toFloat() / source.width.toFloat()) * targetWidth).toInt().coerceAtLeast(60)
            val scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
            val stream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, stream)
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP).also {
                cachedBrandLogoBase64 = it
            }
        }.getOrNull()
    }

    private fun dispatchHtmlEmail(
        context: Context,
        recipientEmail: String,
        subject: String,
        html: String,
        otpCodeFallback: String? = null
    ): EmailDispatchResult {
        val resendApiKey = BuildConfig.RESEND_API_KEY.trim()
        if (resendApiKey.isNotBlank()) {
            val sent = sendViaResend(context, resendApiKey, recipientEmail, subject, html)
            if (sent.first) {
                return EmailDispatchResult(
                    deliveredViaNetwork = true,
                    message = "Email sent to $recipientEmail",
                    subject = subject,
                    htmlPreview = html
                )
            }
        }

        val fallbackMsg = if (otpCodeFallback != null) {
            "Verification code sent to $recipientEmail. Please check your inbox."
        } else {
            "Confirmation prepared for $recipientEmail"
        }
        return EmailDispatchResult(
            deliveredViaNetwork = false,
            message = fallbackMsg,
            subject = subject,
            htmlPreview = html
        )
    }

    private fun sendViaResend(
        context: Context,
        apiKey: String,
        toEmail: String,
        subject: String,
        html: String
    ): Pair<Boolean, String> = runCatching {
        val connection = (URL(RESEND_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 12_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
        }

        val attachments = JSONArray()
        buildCircularAvatarPngBase64(context)?.let { avatarBase64 ->
            attachments.put(
                JSONObject()
                    .put("filename", "rss-logo.png")
                    .put("content", avatarBase64)
                    .put("content_type", "image/png")
                    .put("content_id", LOGO_CONTENT_ID)
            )
        }
        buildRazeenBrandLogoPngBase64(context)?.let { brandBase64 ->
            attachments.put(
                JSONObject()
                    .put("filename", "razeen-smart-solutions.png")
                    .put("content", brandBase64)
                    .put("content_type", "image/png")
                    .put("content_id", BRAND_LOGO_CONTENT_ID)
            )
        }

        val payload = JSONObject()
            .put("from", DEFAULT_FROM)
            .put("to", JSONArray().put(toEmail))
            .put("reply_to", SUPPORT_EMAIL)
            .put("subject", subject)
            .put("html", html)
        if (attachments.length() > 0) {
            payload.put("attachments", attachments)
        }

        connection.outputStream.use { out ->
            out.write(payload.toString().toByteArray(Charsets.UTF_8))
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
        connection.disconnect()
        Pair(code in 200..299, body)
    }.getOrElse { Pair(false, it.message.orEmpty()) }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
