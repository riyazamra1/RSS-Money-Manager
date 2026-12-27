package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.ProgressDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LifecycleCoroutineScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen Backup/Restore UI screens matching reference screenshots:
 * - Google Drive Backup/Restore (`LOGIN`, `BACKUP`, `RESTORE`, signed-in status)
 * - SD Card / Local Backup/Restore (`CREATE BACKUP`, top-right paperclip `📎` file import for `.db`, `.rmm`, `.csv`/`.cvs`, backup file list)
 * - Universal Backup URI inspector & Merge/Replace restore confirmation
 */
object BackupScreensHelper {

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private class GoogleDriveBadgeView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            // Right yellow ribbon
            paint.color = Color.parseColor("#FBBC04")
            path.reset()
            path.moveTo(w * 0.34f, h * 0.10f)
            path.lineTo(w * 0.66f, h * 0.10f)
            path.lineTo(w * 0.94f, h * 0.62f)
            path.lineTo(w * 0.64f, h * 0.62f)
            path.close()
            canvas.drawPath(path, paint)

            // Bottom blue ribbon
            paint.color = Color.parseColor("#4285F4")
            path.reset()
            path.moveTo(w * 0.22f, h * 0.62f)
            path.lineTo(w * 0.94f, h * 0.62f)
            path.lineTo(w * 0.78f, h * 0.90f)
            path.lineTo(w * 0.08f, h * 0.90f)
            path.close()
            canvas.drawPath(path, paint)

            // Left green ribbon
            paint.color = Color.parseColor("#0F9D58")
            path.reset()
            path.moveTo(w * 0.34f, h * 0.10f)
            path.lineTo(w * 0.50f, h * 0.38f)
            path.lineTo(w * 0.22f, h * 0.90f)
            path.lineTo(w * 0.06f, h * 0.62f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private class SdCardGlyphView(context: Context) : View(context) {
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9AA3B2")
            style = Paint.Style.FILL
        }
        private val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFFF")
            style = Paint.Style.FILL
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            bodyPaint.color = ContextCompat.getColor(context, R.color.rss_muted)
            slotPaint.color = ContextCompat.getColor(context, R.color.rss_surface)

            path.reset()
            path.moveTo(w * 0.30f, h * 0.08f)
            path.lineTo(w * 0.84f, h * 0.08f)
            path.lineTo(w * 0.84f, h * 0.92f)
            path.lineTo(w * 0.16f, h * 0.92f)
            path.lineTo(w * 0.16f, h * 0.24f)
            path.close()
            canvas.drawPath(path, bodyPaint)

            val pinW = w * 0.09f
            val pinH = h * 0.20f
            for (i in 0 until 4) {
                val left = w * (0.32f + i * 0.12f)
                canvas.drawRect(left, h * 0.15f, left + pinW, h * 0.15f + pinH, slotPaint)
            }
        }
    }

    fun showGoogleDriveBackupScreen(
        activity: Activity,
        root: ViewGroup,
        activeOverlays: MutableList<View>?,
        lifecycleScope: LifecycleCoroutineScope,
        onSignInRequested: () -> Unit,
        onRestored: () -> Unit
    ) {
        val page = FrameLayout(activity).apply {
            tag = "google_drive_backup_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            elevation = 32f
            isClickable = true
            isFocusable = true
        }
        val dismiss: () -> Unit = {
            activeOverlays?.remove(page)
            root.removeView(page)
        }

        val outer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // Toolbar matching 025600
        val toolbar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            setPadding(dp(activity, 8), dp(activity, 10), dp(activity, 16), dp(activity, 10))
            elevation = dp(activity, 2).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 56))
        }
        toolbar.addView(TextView(activity).apply {
            text = "←"
            textSize = 24f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
            contentDescription = "Back"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48))
            setOnClickListener { dismiss() }
        })
        toolbar.addView(TextView(activity).apply {
            text = "Backup/Restore"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(dp(activity, 12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        outer.addView(toolbar)

        // Drive Card Panel
        val cardPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            setPadding(dp(activity, 20), dp(activity, 22), dp(activity, 20), dp(activity, 22))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        val statusRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 22) }
        }
        statusRow.addView(GoogleDriveBadgeView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 30)).apply {
                marginEnd = dp(activity, 16)
            }
        })
        val accountStatusText = TextView(activity).apply {
            textSize = 16.5f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        statusRow.addView(accountStatusText)
        cardPanel.addView(statusRow)

        val blueAccent = Color.parseColor("#0D8BFF")
        val mutedFill = ContextCompat.getColor(activity, R.color.rss_pill_bg)
        val mutedColor = ContextCompat.getColor(activity, R.color.rss_muted)
        val textColor = ContextCompat.getColor(activity, R.color.rss_text)

        val loginBtn = TextView(activity).apply {
            text = "LOGIN"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 50)).apply {
                bottomMargin = dp(activity, 16)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 25).toFloat()
                setColor(blueAccent)
            }
        }
        cardPanel.addView(loginBtn)

        val signOutBtn = TextView(activity).apply {
            text = "SIGN OUT OF GOOGLE DRIVE"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(mutedColor)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 44)).apply {
                bottomMargin = dp(activity, 14)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 22).toFloat()
                setColor(mutedFill)
            }
            visibility = View.GONE
        }
        cardPanel.addView(signOutBtn)

        val dualRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val backupBtn = TextView(activity).apply {
            text = "BACKUP"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(activity, 48), 1f).apply {
                marginEnd = dp(activity, 8)
            }
        }
        val restoreBtn = TextView(activity).apply {
            text = "RESTORE"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(activity, 48), 1f).apply {
                marginStart = dp(activity, 8)
            }
        }
        dualRow.addView(backupBtn)
        dualRow.addView(restoreBtn)
        cardPanel.addView(dualRow)

        outer.addView(cardPanel)

        val footerNote = TextView(activity).apply {
            text = "If an error has occurred, please send us the error code."
            textSize = 13.5f
            setTextColor(mutedColor)
            setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 8))
        }
        outer.addView(footerNote)

        val lastSyncText = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(mutedColor)
            setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 12))
        }
        outer.addView(lastSyncText)

        fun refreshDriveState() {
            val connectedEmail = GoogleDriveSyncManager.getConnectedAccountEmail(activity)
            val appEmail = BackupRestoreManager.resolveCurrentUserEmail(activity)
            val isSigned = connectedEmail.isNotBlank()
            accountStatusText.text = if (isSigned) connectedEmail else "Not sign in"
            loginBtn.text = if (isSigned) "SWITCH GOOGLE ACCOUNT" else "LOGIN"
            signOutBtn.visibility = if (isSigned) View.VISIBLE else View.GONE

            val actionBgColor = if (isSigned || appEmail.isNotBlank()) mutedFill else mutedFill
            val actionTextColor = if (isSigned) textColor else mutedColor
            listOf(backupBtn, restoreBtn).forEach { btn ->
                btn.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(activity, 24).toFloat()
                    setColor(actionBgColor)
                }
                btn.setTextColor(actionTextColor)
            }
            lastSyncText.text = GoogleDriveSyncManager.getLastSyncSummary(activity)
        }

        loginBtn.setOnClickListener {
            onSignInRequested()
            page.postDelayed({ refreshDriveState() }, 1200L)
        }

        signOutBtn.setOnClickListener {
            MaterialAlertDialogBuilder(activity)
                .setTitle("Sign out of Google Drive?")
                .setMessage("This disconnects the Google account from this app. Your Google Drive files and local backups will not be deleted. You can sign in with another Google account afterward.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("SIGN OUT") { _, _ ->
                    signOutBtn.isEnabled = false
                    GoogleDriveSyncManager.signOut(activity) { success ->
                        signOutBtn.post {
                            signOutBtn.isEnabled = true
                            refreshDriveState()
                            val message = if (success) {
                                "Google Drive signed out. Tap LOGIN to choose another account."
                            } else {
                                "Google Drive sign out failed. Please try again."
                            }
                            Snackbar.make(root, message, Snackbar.LENGTH_LONG).show()
                        }
                    }
                }
                .show()
        }

        backupBtn.setOnClickListener {
            footerNote.text = "Uploading encrypted .rmm backup to Google Drive..."
            lifecycleScope.launch {
                val res = GoogleDriveSyncManager.uploadEncryptedBackupToDrive(activity)
                refreshDriveState()
                val msg = res.getOrElse { "Error: ${it.localizedMessage ?: "Google Drive backup failed."}" }
                footerNote.text = msg
                Snackbar.make(root, msg, Snackbar.LENGTH_LONG).show()
            }
        }

        restoreBtn.setOnClickListener {
            footerNote.text = "Checking Google Drive for your encrypted .rmm backup..."
            lifecycleScope.launch {
                val res = GoogleDriveSyncManager.downloadAndRestoreFromDrive(activity)
                refreshDriveState()
                res.fold(
                    onSuccess = { v ->
                        val msg = "Restored ${v.transactionCount} transactions (${v.walletCount} wallets)."
                        footerNote.text = msg
                        onRestored()
                        Snackbar.make(root, msg, Snackbar.LENGTH_LONG).show()
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Google Drive restore failed."
                        footerNote.text = "If an error has occurred, please send us the error code.\n$msg"
                        MaterialAlertDialogBuilder(activity)
                            .setTitle("Backup Cannot Be Restored")
                            .setMessage(msg)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                )
            }
        }

        refreshDriveState()
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays?.add(page)
    }

    fun showSdCardBackupScreen(
        activity: Activity,
        root: ViewGroup,
        activeOverlays: MutableList<View>?,
        lifecycleScope: LifecycleCoroutineScope,
        onPickExternalBackupFile: () -> Unit,
        onExportRmmExternal: () -> Unit,
        onRestored: () -> Unit,
        onPickBackupFolder: (() -> Unit)? = null
    ) {
        val page = FrameLayout(activity).apply {
            tag = "sd_card_backup_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            elevation = 32f
            isClickable = true
            isFocusable = true
        }
        val dismiss: () -> Unit = {
            activeOverlays?.remove(page)
            root.removeView(page)
        }

        val outer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // Toolbar matching 025758 with top-right paperclip attachment button
        val toolbar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            setPadding(dp(activity, 8), dp(activity, 10), dp(activity, 12), dp(activity, 10))
            elevation = dp(activity, 2).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 56))
        }
        toolbar.addView(TextView(activity).apply {
            text = "←"
            textSize = 24f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
            contentDescription = "Back"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48))
            setOnClickListener { dismiss() }
        })
        toolbar.addView(TextView(activity).apply {
            text = "Backup/Restore"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(dp(activity, 12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        // Paperclip file import button for .db, .rmm, .csv/.cvs
        toolbar.addView(TextView(activity).apply {
            text = "📎"
            textSize = 22f
            gravity = Gravity.CENTER
            tag = "sd_backup_import_file_btn"
            contentDescription = "Import .db, .rmm, or .csv backup file"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48))
            setOnClickListener { onPickExternalBackupFile() }
        })
        outer.addView(toolbar)

        // Hero SD Card summary section (matching 025758 top card)
        val heroPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            setPadding(dp(activity, 24), dp(activity, 24), dp(activity, 24), dp(activity, 22))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        heroPanel.addView(SdCardGlyphView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 68)).apply {
                bottomMargin = dp(activity, 12)
            }
        })
        val foundCountText = TextView(activity).apply {
            textSize = 15.5f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(activity, 18) }
        }
        heroPanel.addView(foundCountText)

        val blueAccent = Color.parseColor("#0D8BFF")
        val createBtn = TextView(activity).apply {
            text = "CREATE BACKUP"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            tag = "sd_create_backup_btn"
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 50))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 25).toFloat()
                setColor(blueAccent)
            }
        }
        heroPanel.addView(createBtn)

        val formatHint = TextView(activity).apply {
            text = "Tap 📎 above to select 1 file or multiple CSV/backup files at once (no file count limit). Transactions, categories, wallets, .db, and .rmm backups are all supported."
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            gravity = Gravity.CENTER
            setPadding(dp(activity, 8), dp(activity, 12), dp(activity, 8), 0)
        }
        heroPanel.addView(formatHint)
        outer.addView(heroPanel)

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            isFillViewport = true
        }
        val listContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 24))
        }
        scroll.addView(listContainer)
        outer.addView(scroll)

        fun collectLocalBackups(): List<File> {
            val backupDir = File(activity.filesDir, "backups").apply { mkdirs() }
            val files = mutableListOf<File>()
            backupDir.listFiles()?.filter { f ->
                f.isFile && (f.name.endsWith(".rmm", true) || f.name.endsWith(".db", true) || f.name.endsWith(".csv", true))
            }?.let { files.addAll(it) }
            activity.filesDir.listFiles()?.filter { f ->
                f.isFile && f.name.endsWith(".rmm", true)
            }?.let { files.addAll(it) }
            return files.distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
        }

        lateinit var refreshList: () -> Unit
        refreshList = {
            listContainer.removeAllViews()
            val files = collectLocalBackups()
            foundCountText.text = "We found ${files.size} backup file${if (files.size == 1) "" else "s"}."

            val exportRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.surface_card)
                setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 12) }
                setOnClickListener { onExportRmmExternal() }
            }
            exportRow.addView(TextView(activity).apply {
                text = "💾  Save Encrypted .rmm to SD Card / Downloads / USB"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(blueAccent)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            exportRow.addView(TextView(activity).apply {
                text = "›"
                textSize = 20f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            })
            listContainer.addView(exportRow)

            if (onPickBackupFolder != null) {
                val folderRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.surface_card)
                    setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 12) }
                    setOnClickListener { onPickBackupFolder() }
                }
                folderRow.addView(TextView(activity).apply {
                    text = "📂  Select Backup Files from Folder (Checkboxes)"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#10B981"))
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                folderRow.addView(TextView(activity).apply {
                    text = "›"
                    textSize = 20f
                    setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                })
                listContainer.addView(folderRow)
            }

            if (files.isEmpty()) {
                listContainer.addView(TextView(activity).apply {
                    text = "No local backups created yet. Tap CREATE BACKUP or tap 📎 to restore a .db / .rmm / .csv file."
                    textSize = 13f
                    setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                    gravity = Gravity.CENTER
                    setPadding(dp(activity, 16), dp(activity, 24), dp(activity, 16), dp(activity, 24))
                })
            } else {
                val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
                files.forEach { file ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.surface_card)
                        setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12))
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 8) }
                        setOnClickListener {
                            if (file.name.endsWith(".db", true)) {
                                confirmRestoreDbFile(activity, file, lifecycleScope) {
                                    refreshList()
                                    onRestored()
                                }
                            } else {
                                handleImportedBackupUri(activity, Uri.fromFile(file), lifecycleScope) {
                                    refreshList()
                                    onRestored()
                                }
                            }
                        }
                    }
                    val badgeText = when {
                        file.name.endsWith(".db", true) -> "DB"
                        file.name.endsWith(".csv", true) || file.name.endsWith(".cvs", true) -> "CSV"
                        else -> "RMM"
                    }
                    row.addView(TextView(activity).apply {
                        text = badgeText
                        textSize = 11f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40)).apply {
                            marginEnd = dp(activity, 12)
                        }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(if (badgeText == "DB") Color.parseColor("#10B981") else blueAccent)
                        }
                    })
                    val meta = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    meta.addView(TextView(activity).apply {
                        text = file.name
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                    })
                    val kb = (file.length() / 1024.0).coerceAtLeast(0.1)
                    meta.addView(TextView(activity).apply {
                        text = String.format(Locale.US, "%.1f KB • %s", kb, dateFmt.format(Date(file.lastModified())))
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                    })
                    row.addView(meta)
                    row.addView(TextView(activity).apply {
                        text = "Restore"
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(blueAccent)
                        setPadding(dp(activity, 8), 0, 0, 0)
                    })
                    listContainer.addView(row)
                }
            }
        }

        createBtn.setOnClickListener {
            lifecycleScope.launch {
                val created = withContext(Dispatchers.IO) {
                    runCatching {
                        val backupDir = File(activity.filesDir, "backups").apply { mkdirs() }
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val outFile = File(backupDir, "RSS_Backup_$stamp.rmm")
                        outFile.writeBytes(BackupRestoreManager.createEncryptedRmmBytes(activity))
                        outFile
                    }
                }
                created.fold(
                    onSuccess = { f ->
                        refreshList()
                        Snackbar.make(root, "Created backup: ${f.name}", Snackbar.LENGTH_LONG).show()
                    },
                    onFailure = { err ->
                        Snackbar.make(root, "Backup failed: ${err.localizedMessage}", Snackbar.LENGTH_LONG).show()
                    }
                )
            }
        }

        refreshList()
        page.addView(outer, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        activeOverlays?.add(page)
    }

    private fun confirmRestoreDbFile(
        activity: Activity,
        file: File,
        lifecycleScope: LifecycleCoroutineScope,
        onRestored: () -> Unit
    ) {
        lifecycleScope.launch {
            val preview = withContext(Dispatchers.IO) { ExternalDbImporter.inspectDatabaseFile(file) }
            showDbImportPreviewDialog(activity, preview, lifecycleScope, onRestored)
        }
    }

    /**
     * Auto-detects `.db` SQLite databases, `.csv`/`.cvs` spreadsheets, or encrypted `.rmm` files
     * from any SAF Uri, displays a preview, creates an emergency backup, and restores safely.
     */
    /**
     * Handles multi-select restore. When several files are selected, they must be the
     * transaction, category and wallet CSV exports from the same legacy backup set.
     */

    /**
     * Folder-based recovery picker. This avoids Android providers' inconsistent
     * multi-select gestures: users tap ordinary checkboxes inside the app instead.
     */
    fun showFolderBackupPicker(
        activity: Activity,
        treeUri: Uri,
        lifecycleScope: LifecycleCoroutineScope,
        onRestored: () -> Unit
    ) {
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) {
                val folder = DocumentFile.fromTreeUri(activity, treeUri)
                folder?.listFiles()
                    ?.filter { file ->
                        val extension = file.name
                            ?.substringAfterLast('.', "")
                            ?.lowercase(Locale.US)
                        file.isFile && extension != null &&
                            extension in setOf("csv", "cvs", "rmm", "db")
                    }
                    ?.sortedBy { it.name?.lowercase(Locale.US).orEmpty() }
                    .orEmpty()
            }
            if (files.isEmpty()) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle("No Backup Files Found")
                    .setMessage("Choose a folder containing your .csv, .cvs, .rmm, or .db backup files.")
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }
            val selected = BooleanArray(files.size)
            val labels = files.map { it.name ?: "Backup file" }.toTypedArray()
            MaterialAlertDialogBuilder(activity)
                .setTitle("Select Backup Files")
                .setMessage("Tap the checkbox beside one or more files to restore (no file count limit). No long-press is required.")
                .setMultiChoiceItems(labels, selected) { _, which, checked ->
                    selected[which] = checked
                }
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue") { _, _ ->
                    val chosen = files.indices.filter { selected[it] }.map { files[it].uri }
                    if (chosen.isEmpty()) {
                        Snackbar.make(activity.findViewById(android.R.id.content), "Select at least one backup file.", Snackbar.LENGTH_LONG).show()
                    } else {
                        handleImportedBackupUris(activity, chosen, lifecycleScope, onRestored)
                    }
                }
                .show()
        }
    }

    fun handleImportedBackupOneByOne(
        activity: Activity,
        uri: Uri,
        collectedUris: MutableList<Uri>,
        lifecycleScope: LifecycleCoroutineScope,
        onPickNext: () -> Unit,
        onRestored: () -> Unit
    ) {
        lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) { BackupRestoreManager.readBytesFromUri(activity, uri).getOrNull() }
            if (bytes == null) {
                MaterialAlertDialogBuilder(activity).setTitle("Cannot Read Selected File")
                    .setMessage("The selected file could not be opened. Please select it again.")
                    .setPositiveButton("OK", null).show()
                return@launch
            }
            val kind = ExternalCsvImporter.classifyCsvKind(String(bytes, Charsets.UTF_8))
            if (kind == "unknown") {
                if (collectedUris.isEmpty()) {
                    handleImportedBackupUri(activity, uri, lifecycleScope, onRestored)
                } else {
                    val fileName = resolveFileName(activity, uri)
                    MaterialAlertDialogBuilder(activity).setTitle("Unsupported File Skipped")
                        .setMessage("\"$fileName\" was not recognized as a Transactions, Categories, or Wallets CSV. Your ${collectedUris.size} selected file(s) are still staged.")
                        .setPositiveButton("Restore Selected") { _, _ ->
                            val batch = collectedUris.toList()
                            collectedUris.clear()
                            handleImportedBackupUris(activity, batch, lifecycleScope, onRestored)
                        }
                        .setNeutralButton("Add More") { _, _ -> onPickNext() }
                        .setNegativeButton("Cancel") { _, _ -> collectedUris.clear() }
                        .show()
                }
                return@launch
            }

            if (uri !in collectedUris) {
                collectedUris.add(uri)
            }

            val kindCounts = linkedMapOf<String, Int>()
            for (selectedUri in collectedUris) {
                val selectedBytes = withContext(Dispatchers.IO) {
                    BackupRestoreManager.readBytesFromUri(activity, selectedUri).getOrNull()
                }
                if (selectedBytes != null) {
                    val k = ExternalCsvImporter.classifyCsvKind(String(selectedBytes, Charsets.UTF_8))
                    if (k != "unknown") kindCounts[k] = (kindCounts[k] ?: 0) + 1
                }
            }
            val summaryText = kindCounts.entries.joinToString(", ") { (k, count) ->
                if (count > 1) "$count $k" else k
            }.ifBlank { "${collectedUris.size} file(s)" }

            MaterialAlertDialogBuilder(activity)
                .setTitle("${collectedUris.size} File${if (collectedUris.size == 1) "" else "s"} Selected")
                .setMessage("Ready: $summaryText CSV.\n\nTap Restore Now to preview and import, or Add More Files to include additional CSV exports (no file limit).\n\nYour existing data has not been changed.")
                .setNegativeButton("Cancel") { _, _ -> collectedUris.clear() }
                .setNeutralButton("Add More Files") { _, _ -> onPickNext() }
                .setPositiveButton("Restore Now") { _, _ ->
                    val batch = collectedUris.toList()
                    collectedUris.clear()
                    if (batch.size == 1) {
                        handleImportedBackupUri(activity, batch.first(), lifecycleScope, onRestored)
                    } else {
                        handleImportedBackupUris(activity, batch, lifecycleScope, onRestored)
                    }
                }
                .show()
        }
    }

    fun handleImportedBackupUris(
        activity: Activity,
        uris: List<Uri>,
        lifecycleScope: LifecycleCoroutineScope,
        onRestored: () -> Unit,
        collectedUris: MutableList<Uri>? = null,
        onPickNext: (() -> Unit)? = null
    ) {
        if (uris.isEmpty()) return
        val combinedUris = if (collectedUris != null && collectedUris.isNotEmpty()) {
            val merged = collectedUris.toMutableList()
            uris.forEach { if (it !in merged) merged.add(it) }
            merged
        } else {
            uris.distinct()
        }

        if (combinedUris.size == 1) {
            if (collectedUris != null && onPickNext != null) {
                handleImportedBackupOneByOne(activity, combinedUris.first(), collectedUris, lifecycleScope, onPickNext, onRestored)
            } else {
                handleImportedBackupUri(activity, combinedUris.first(), lifecycleScope, onRestored)
            }
            return
        }

        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                combinedUris.mapNotNull { uri ->
                    val bytes = BackupRestoreManager.readBytesFromUri(activity, uri).getOrNull()
                        ?: return@mapNotNull null
                    val name = resolveFileName(activity, uri)
                    Triple(uri, name, String(bytes, Charsets.UTF_8))
                }
            }
            if (loaded.isEmpty()) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Cannot Read Selected Files")
                    .setMessage("None of the selected files could be read. Please select them again.")
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }

            val classified = loaded.map { (uri, name, text) ->
                Triple(name, ExternalCsvImporter.classifyCsvKind(text), Pair(uri, text))
            }
            val transactionFiles = classified.filter { it.second == "transactions" }
            val categoryFiles = classified.filter { it.second == "categories" }
            val walletFiles = classified.filter { it.second == "wallets" }
            val unknownFiles = classified.filter { it.second == "unknown" }

            if (transactionFiles.isEmpty() && categoryFiles.isEmpty() && walletFiles.isEmpty()) {
                if (unknownFiles.size == 1) {
                    collectedUris?.clear()
                    handleImportedBackupUri(activity, unknownFiles.first().third.first, lifecycleScope, onRestored)
                    return@launch
                }
                val details = classified.joinToString("\n") { "• ${it.first}" }
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Unsupported Backup Files")
                    .setMessage("Could not detect valid CSV backup columns in the selected files. Select .csv/.cvs, .rmm, or .db files.\n\n$details")
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }

            val validUris = (transactionFiles + categoryFiles + walletFiles).map { it.third.first }
            val preview = withContext(Dispatchers.IO) {
                ExternalCsvImporter.combineCsvFiles(
                    transactionCsvs = transactionFiles.map { it.third.second },
                    categoryCsvs = categoryFiles.map { it.third.second },
                    walletCsvs = walletFiles.map { it.third.second }
                )
            }
            if (!preview.isValid) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle("CSV Restore Validation Failed")
                    .setMessage(preview.message)
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }

            val totalValidCount = validUris.size
            val summaryLines = mutableListOf<String>()
            if (preview.transactions.isNotEmpty()) {
                summaryLines.add(
                    "${preview.transactions.size} transactions " +
                        "(${preview.transactions.count { it.type == "Expense" }} expense, " +
                        "${preview.transactions.count { it.type == "Income" }} income, " +
                        "${preview.transactions.count { it.type == "Transfer" }} transfer)"
                )
            }
            if (preview.categoryDefinitions.isNotEmpty()) {
                summaryLines.add("${preview.categoryDefinitions.size} category entries")
            } else if (preview.detectedCategories.isNotEmpty()) {
                summaryLines.add("${preview.detectedCategories.size} detected categories")
            }
            if (preview.walletDefinitions.isNotEmpty()) {
                summaryLines.add("${preview.walletDefinitions.size} wallets")
            } else if (preview.detectedWallets.isNotEmpty()) {
                summaryLines.add("${preview.detectedWallets.size} detected wallets")
            }

            val breakdown = mutableListOf<String>()
            if (transactionFiles.isNotEmpty()) breakdown.add("${transactionFiles.size} transactions")
            if (categoryFiles.isNotEmpty()) breakdown.add("${categoryFiles.size} categories")
            if (walletFiles.isNotEmpty()) breakdown.add("${walletFiles.size} wallets")

            val skippedNotice = buildString {
                val unreadableCount = combinedUris.size - loaded.size
                if (unreadableCount > 0) append("\nNote: $unreadableCount unreadable file(s) skipped.")
                if (unknownFiles.isNotEmpty()) {
                    append("\nSkipped unrecognized: ${unknownFiles.joinToString(", ") { it.first }}")
                }
            }

            val replaceHint = if (preview.transactions.isEmpty()) {
                "Replace All only replaces the types included in these files."
            } else {
                "An encrypted emergency backup will be saved before Replace All."
            }

            val container = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), 0)
            }
            container.addView(TextView(activity).apply {
                text = "Files: $totalValidCount (${breakdown.joinToString(", ")})\n\n" +
                    summaryLines.joinToString("\n") +
                    skippedNotice +
                    "\n\n$replaceHint"
                textSize = 14f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            })

            var dialogRef: androidx.appcompat.app.AlertDialog? = null
            if (collectedUris != null && onPickNext != null) {
                val addMoreLink = TextView(activity).apply {
                    text = "＋ Add more files"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#0D8BFF"))
                    setPadding(0, dp(activity, 14), 0, dp(activity, 4))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        collectedUris.clear()
                        collectedUris.addAll(validUris)
                        dialogRef?.dismiss()
                        onPickNext()
                    }
                }
                container.addView(addMoreLink)
            }

            dialogRef = MaterialAlertDialogBuilder(activity)
                .setTitle("Restore $totalValidCount CSV File${if (totalValidCount == 1) "" else "s"}")
                .setView(container)
                .setNegativeButton("Cancel") { _, _ -> collectedUris?.clear() }
                .setNeutralButton("Merge") { _, _ ->
                    collectedUris?.clear()
                    launchCsvRestore(activity, preview, replaceExisting = false, lifecycleScope, onRestored)
                }
                .setPositiveButton("Replace All") { _, _ ->
                    collectedUris?.clear()
                    launchCsvRestore(activity, preview, replaceExisting = true, lifecycleScope, onRestored)
                }
                .create()
            dialogRef.show()
        }
    }

    fun handleImportedBackupUri(
        activity: Activity,
        uri: Uri,
        lifecycleScope: LifecycleCoroutineScope,
        onRestored: () -> Unit
    ) {
        lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                BackupRestoreManager.readBytesFromUri(activity, uri).getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                Snackbar.make(activity.findViewById(android.R.id.content), "Could not read selected backup file.", Snackbar.LENGTH_LONG).show()
                return@launch
            }

            // 1. Check SQLite .db magic bytes ("SQLite format 3")
            if (ExternalDbImporter.isSqliteDatabaseBytes(bytes)) {
                val preview = withContext(Dispatchers.IO) { ExternalDbImporter.inspectDatabaseUri(activity, uri) }
                showDbImportPreviewDialog(activity, preview, lifecycleScope, onRestored)
                return@launch
            }

            // 2. Check encrypted RSS .rmm container
            val header = String(bytes, 0, minOf(16, bytes.size), Charsets.UTF_8)
            if (header.startsWith("RMMENC1:")) {
                val validation = withContext(Dispatchers.IO) {
                    BackupRestoreManager.validateRmmOrJson(bytes, activity)
                }
                if (!validation.isValid || validation.parsedJson == null) {
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("Backup Cannot Be Restored")
                        .setMessage(validation.message)
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    val userLine = if (validation.ownerEmail.isNotBlank()) "\nUser: ${validation.ownerEmail}" else ""
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("Restore Encrypted .rmm Backup")
                        .setMessage(
                            "Verified encrypted RSS Money Manager (.rmm) backup with " +
                                "${validation.transactionCount} transactions and ${validation.walletCount} wallets.$userLine\n\n" +
                                "An emergency backup will be saved before restoring. Restore now?"
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Restore") { _, _ ->
                            lifecycleScope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    runCatching { BackupRestoreManager.restoreBackup(activity, validation.parsedJson) }
                                }
                                res.fold(
                                    onSuccess = {
                                        onRestored()
                                        Snackbar.make(activity.findViewById(android.R.id.content), "Encrypted .rmm backup restored!", Snackbar.LENGTH_LONG).show()
                                    },
                                    onFailure = { err ->
                                        MaterialAlertDialogBuilder(activity)
                                            .setTitle("Backup Cannot Be Restored")
                                            .setMessage(err.localizedMessage ?: "Restore failed.")
                                            .setPositiveButton("OK", null)
                                            .show()
                                    }
                                )
                            }
                        }
                        .show()
                }
                return@launch
            }

            // 3. Fallback: check .csv / .cvs text import
            val fileName = resolveFileName(activity, uri)
            val text = String(bytes, Charsets.UTF_8)
            if (ExternalCsvImporter.isSupportedCsvExtension(fileName) || text.contains(",") || text.contains(";")) {
                val detectedKind = ExternalCsvImporter.classifyCsvKind(text)
                val preview = withContext(Dispatchers.IO) {
                    when (detectedKind) {
                        "categories" -> ExternalCsvImporter.combineCsvFiles(emptyList(), listOf(text), emptyList())
                        "wallets" -> ExternalCsvImporter.combineCsvFiles(emptyList(), emptyList(), listOf(text))
                        else -> ExternalCsvImporter.parseCsvContent(text)
                    }
                }
                if (!preview.isValid) {
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("Unsupported Backup File")
                        .setMessage("Could not restore \"$fileName\". Supported formats: .db (SQLite), .rmm, and .csv/.cvs.\n\nDetails: ${preview.message}")
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    val title = when (detectedKind) {
                        "categories" -> "Restore Categories CSV"
                        "wallets" -> "Restore Wallets CSV"
                        else -> "Restore CSV/CVS Backup"
                    }
                    val detailLine = when (detectedKind) {
                        "categories" -> "Detected ${preview.categoryDefinitions.size} categories.\nChoose Merge (keep existing) or Replace All (only replaces categories)."
                        "wallets" -> "Detected ${preview.walletDefinitions.size} wallets.\nChoose Merge (keep existing) or Replace All (only replaces wallets)."
                        else -> "Detected ${preview.detectedWallets.size} wallets and ${preview.detectedCategories.size} categories.\nChoose Merge (keep existing data) or Replace All (emergency backup is saved automatically)."
                    }
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(title)
                        .setMessage("${preview.message}\n\n$detailLine")
                        .setNegativeButton("Cancel", null)
                        .setNeutralButton("Merge") { _, _ ->
                            launchCsvRestore(activity, preview, replaceExisting = false, lifecycleScope, onRestored)
                        }
                        .setPositiveButton("Replace All") { _, _ ->
                            launchCsvRestore(activity, preview, replaceExisting = true, lifecycleScope, onRestored)
                        }
                        .show()
                }
                return@launch
            }

            MaterialAlertDialogBuilder(activity)
                .setTitle("Backup Cannot Be Restored")
                .setMessage("Unrecognized file format. Please choose a valid .db (SQLite), .rmm, or .csv/.cvs backup file.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun launchCsvRestore(
        activity: Activity,
        preview: ExternalCsvImporter.CsvPreviewResult,
        replaceExisting: Boolean,
        lifecycleScope: LifecycleCoroutineScope,
        onRestored: () -> Unit
    ) {
        val progressMessage = if (preview.transactions.isEmpty()) {
            "Importing categories and wallets. Please keep the app open..."
        } else {
            "Importing ${preview.transactions.size} transactions. Please keep the app open..."
        }
        val progress = ProgressDialog.show(
            activity,
            if (replaceExisting) "Restoring backup" else "Merging backup",
            progressMessage,
            true,
            false
        )
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ExternalCsvImporter.applyCsvImport(activity, preview, replaceExisting) }
            }
            progress.dismiss()
            result.fold(
                onSuccess = { summary ->
                    onRestored()
                    val message = if (replaceExisting) {
                        if (summary.importedTransactions == 0) {
                            "Restored ${summary.addedWallets} wallets and ${summary.addedCategories} categories."
                        } else {
                            "Restored ${summary.importedTransactions} transactions, ${summary.addedWallets} wallets and ${summary.addedCategories} categories."
                        }
                    } else {
                        if (summary.importedTransactions == 0) {
                            "Merged +${summary.addedWallets} wallets and +${summary.addedCategories} categories."
                        } else {
                            "Merged ${summary.importedTransactions} transactions (+${summary.addedWallets} wallets, +${summary.addedCategories} categories)."
                        }
                    }
                    Snackbar.make(activity.findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show()
                },
                onFailure = { failure ->
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("CSV Restore Failed")
                        .setMessage(failure.localizedMessage ?: "The CSV restore could not be completed.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            )
        }
    }

    private fun showDbImportPreviewDialog(
        activity: Activity,
        preview: ExternalDbImporter.DbPreviewResult,
        lifecycleScope: LifecycleCoroutineScope,
        onRestored: () -> Unit
    ) {
        if (!preview.isValid) {
            MaterialAlertDialogBuilder(activity)
                .setTitle("SQLite .db Cannot Be Restored")
                .setMessage(preview.message)
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val tablesLine = if (preview.discoveredTables.isNotEmpty()) {
            "\nTables found: ${preview.discoveredTables.joinToString(", ")}"
        } else ""
        MaterialAlertDialogBuilder(activity)
            .setTitle("Restore SQLite .db Backup")
            .setMessage(
                "${preview.message}$tablesLine\n\n" +
                    "Choose Merge to add into your existing records, or Replace All (an automatic emergency .rmm backup is saved first)."
            )
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Merge") { _, _ ->
                lifecycleScope.launch {
                    val summary = withContext(Dispatchers.IO) {
                        ExternalDbImporter.applyDbImport(activity, preview, replaceExisting = false)
                    }
                    onRestored()
                    Snackbar.make(
                        activity.findViewById(android.R.id.content),
                        "Merged .db backup: ${summary.importedTransactions} transactions, ${summary.addedWallets} wallets, ${summary.addedCategories} categories.",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
            .setPositiveButton("Replace All") { _, _ ->
                lifecycleScope.launch {
                    val summary = withContext(Dispatchers.IO) {
                        ExternalDbImporter.applyDbImport(activity, preview, replaceExisting = true)
                    }
                    onRestored()
                    Snackbar.make(
                        activity.findViewById(android.R.id.content),
                        "Restored .db backup: ${summary.importedTransactions} transactions, ${summary.addedWallets} wallets.",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
            .show()
    }

    fun showCsvExportDialog(activity: Activity) {
        val csv = BackupRestoreManager.exportTransactionsToCsv(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0)
        }
        container.addView(EditText(activity).apply {
            setText(csv)
            textSize = 11f
            isFocusable = false
            maxLines = 10
        })
        MaterialAlertDialogBuilder(activity)
            .setTitle("Exports (CSV)")
            .setView(container)
            .setNeutralButton("Share") { _, _ ->
                activity.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            putExtra(Intent.EXTRA_TEXT, csv)
                            type = "text/plain"
                        },
                        "Share CSV Export"
                    )
                )
            }
            .setPositiveButton("Copy") { _, _ ->
                (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("RSS Money Manager CSV", csv))
                Snackbar.make(activity.findViewById(android.R.id.content), "CSV copied to clipboard!", Snackbar.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path.orEmpty()).name
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0).orEmpty()
            }
        }
        return uri.lastPathSegment.orEmpty()
    }
}
