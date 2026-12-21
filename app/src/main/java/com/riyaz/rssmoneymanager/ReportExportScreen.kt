package com.riyaz.rssmoneymanager

import android.app.Activity
import android.widget.DatePicker
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Full-screen report export form and post-export actions. */
object ReportExportScreen {
    data class Selection(
        val type: String,
        val wallet: String,
        val startDateMillis: Long,
        val endDateMillis: Long,
        val format: String
    )

    fun show(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        walletNames: List<String>,
        onExport: (Selection, onReady: (ReportExportManager.ExportPayload) -> Unit, onError: (String) -> Unit) -> Unit,
        onShare: (ReportExportManager.ExportPayload) -> Unit = { dispatchShare(activity, it) },
        onSave: (ReportExportManager.ExportPayload) -> Unit = { dispatchSave(activity, it) }
    ) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        WindowInsetsControllerCompat(activity.window, root).hide(WindowInsetsCompat.Type.systemBars())
        val page = FrameLayout(activity).apply {
            tag = "report_export_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 40f
            isClickable = true
        }
        fun close() {
            overlays.remove(page)
            root.removeView(page)
            WindowInsetsControllerCompat(activity.window, root).show(WindowInsetsCompat.Type.systemBars())
            WindowCompat.setDecorFitsSystemWindows(activity.window, true)
        }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 24))
        }
        val header = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)) }
        header.addView(TextView(activity).apply {
            text = "‹"; textSize = 34f; gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            setOnClickListener { close() }
        })
        header.addView(TextView(activity).apply {
            text = "Export Reports"; textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        body.addView(header)
        body.addView(TextView(activity).apply {
            text = "Choose the records and date range you want to export."
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 14))
        })

        val types = listOf("Record", "Report", "By Category", "By Wallet")
        val wallets = listOf("All Wallets") + walletNames.distinct()
        val formats = listOf(".rmm", ".csv", ".xls")
        val start = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val end = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 999) }
        val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

        fun fieldCard(title: String, input: View): MaterialCardView {
            val card = MaterialCardView(activity).apply {
                radius = dp(activity, 14).toFloat()
                cardElevation = 0f
                strokeWidth = dp(activity, 1)
                strokeColor = ContextCompat.getColor(activity, R.color.rss_card_border)
                setCardBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 10) }
            }
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 9))
            }
            column.addView(TextView(activity).apply {
                text = title; textSize = 12f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            })
            column.addView(input)
            card.addView(column)
            return card
        }
        fun dropdown(items: List<String>, default: String): AutoCompleteTextView =
            AutoCompleteTextView(activity).apply {
                setText(default, false)
                setAdapter(ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, items))
                keyListener = null
                isClickable = true
                setOnClickListener { requestFocus(); showDropDown() }
                setOnFocusChangeListener { _, focused -> if (focused) showDropDown() }
                isSingleLine = true
                textSize = 15f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setPadding(0, dp(activity, 8), 0, dp(activity, 5))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
        val typeField = dropdown(types, types.first())
        val walletField = dropdown(wallets, wallets.first())
        val formatField = dropdown(formats, ".rmm")
        body.addView(fieldCard("TYPE", typeField))
        body.addView(fieldCard("WALLET", walletField))

        fun dateButton(initial: Calendar, onPicked: (Calendar) -> Unit): TextView {
            val value = initial
            return TextView(activity).apply {
                text = dateFormat.format(Date(value.timeInMillis))
                textSize = 15f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setPadding(0, dp(activity, 10), 0, dp(activity, 7))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setOnClickListener {
                    showDatePickerScreen(
                        activity = activity,
                        root = root,
                        overlays = overlays,
                        title = if (tag == "end_date") "End Date" else "Start Date",
                        initial = value,
                        endOfDay = tag == "end_date"
                    ) { selected ->
                        value.timeInMillis = selected.timeInMillis
                        text = dateFormat.format(Date(value.timeInMillis))
                        onPicked(value)
                    }
                }
            }
        }
        val startDate = dateButton(start) {}
        startDate.tag = "start_date"
        val endDate = dateButton(end) {}
        endDate.tag = "end_date"
        body.addView(fieldCard("START DATE", startDate))
        body.addView(fieldCard("END DATE", endDate))
        body.addView(fieldCard("FORMAT", formatField))

        lateinit var exportButton: MaterialButton
        exportButton = MaterialButton(activity).apply {
            text = "EXPORT REPORTS"
            isAllCaps = true
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            cornerRadius = dp(activity, 15)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_gold))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_navy))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply { topMargin = dp(activity, 10) }
            setOnClickListener {
                val from = start.timeInMillis
                val until = end.timeInMillis
                if (from > until) {
                    android.widget.Toast.makeText(activity, "Start date must be on or before end date.", android.widget.Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val selection = Selection(
                    typeField.text.toString(),
                    walletField.text.toString(),
                    from,
                    until,
                    formatField.text.toString()
                )
                isEnabled = false
                text = "PREPARING..."
                onExport(selection, { payload ->
                    close()
                    showResult(activity, root, overlays, payload,
                        onShare = onShare,
                        onSave = onSave,
                        onAgain = { show(activity, root, overlays, walletNames, onExport) }
                    )
                }, { message ->
                    exportButton.isEnabled = true
                    exportButton.text = "EXPORT REPORTS"
                    android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show()
                })
            }
        }
        body.addView(exportButton)
        val scroll = android.widget.ScrollView(activity).apply { isFillViewport = true; addView(body) }
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    private fun showDatePickerScreen(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        title: String,
        initial: Calendar,
        endOfDay: Boolean,
        onSelected: (Calendar) -> Unit
    ) {
        val page = FrameLayout(activity).apply {
            tag = "export_date_picker_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 60f
            isClickable = true
        }
        fun close() { overlays.remove(page); root.removeView(page) }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 24))
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54))
        }
        header.addView(TextView(activity).apply {
            text = "‹"; textSize = 34f; gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            setOnClickListener { close() }
        })
        header.addView(TextView(activity).apply {
            text = title; textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        column.addView(header)
        column.addView(TextView(activity).apply {
            text = "Select a date"
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 16))
        })
        val picker = DatePicker(activity).apply {
            init(
                initial.get(Calendar.YEAR),
                initial.get(Calendar.MONTH),
                initial.get(Calendar.DAY_OF_MONTH),
                null
            )
            calendarViewShown = true
            spinnersShown = false
        }
        val pickerCard = MaterialCardView(activity).apply {
            radius = dp(activity, 16).toFloat()
            cardElevation = 0f
            strokeWidth = dp(activity, 1)
            strokeColor = ContextCompat.getColor(activity, R.color.rss_card_border)
            setCardBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            addView(picker, ViewGroup.LayoutParams(-1, -2))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        column.addView(pickerCard)
        val save = MaterialButton(activity).apply {
            text = "USE THIS DATE"
            isAllCaps = true
            cornerRadius = dp(activity, 15)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_gold))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_navy))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply { topMargin = dp(activity, 18) }
            setOnClickListener {
                val selected = Calendar.getInstance().apply {
                    set(picker.year, picker.month, picker.dayOfMonth)
                    set(Calendar.HOUR_OF_DAY, if (endOfDay) 23 else 0)
                    set(Calendar.MINUTE, if (endOfDay) 59 else 0)
                    set(Calendar.SECOND, if (endOfDay) 59 else 0)
                    set(Calendar.MILLISECOND, if (endOfDay) 999 else 0)
                }
                onSelected(selected)
                close()
            }
        }
        column.addView(save)
        page.addView(android.widget.ScrollView(activity).apply { isFillViewport = true; addView(column) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    fun showResult(
        activity: Activity,
        root: ViewGroup,
        overlays: MutableList<View>,
        payload: ReportExportManager.ExportPayload,
        onShare: (ReportExportManager.ExportPayload) -> Unit,
        onSave: (ReportExportManager.ExportPayload) -> Unit,
        onAgain: () -> Unit
    ) {
        val page = FrameLayout(activity).apply {
            tag = "report_export_actions_fullscreen"
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface_soft))
            elevation = 48f
            isClickable = true
        }
        fun close() { overlays.remove(page); root.removeView(page) }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 22), dp(activity, 24), dp(activity, 22), dp(activity, 24))
        }
        column.addView(TextView(activity).apply {
            text = "✓"; textSize = 54f; gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_income))
        })
        column.addView(TextView(activity).apply {
            text = "Export Ready"; textSize = 23f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            gravity = Gravity.CENTER
        })
        column.addView(TextView(activity).apply {
            text = payload.fileName + "\n" + payload.description
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(0, dp(activity, 8), 0, dp(activity, 28))
        })
        val share = MaterialButton(activity).apply {
            text = "SHARE"
            isAllCaps = true
            cornerRadius = dp(activity, 15)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_blue))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply { bottomMargin = dp(activity, 12) }
            setOnClickListener { onShare(payload) }
        }
        val save = MaterialButton(activity).apply {
            text = "SAVE TO DEVICE"
            isAllCaps = true
            cornerRadius = dp(activity, 15)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_income))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_surface))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply { bottomMargin = dp(activity, 12) }
            setOnClickListener { onSave(payload) }
        }
        val again = MaterialButton(activity).apply {
            text = "EXPORT ANOTHER"
            isAllCaps = true
            cornerRadius = dp(activity, 15)
            backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.rss_gold))
            setTextColor(ContextCompat.getColor(activity, R.color.rss_navy))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54))
            setOnClickListener { close(); onAgain() }
        }
        column.addView(share)
        column.addView(save)
        column.addView(again)
        page.addView(column, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    fun dispatchShare(activity: Activity, payload: ReportExportManager.ExportPayload) {
        // The Activity supplies the FileProvider-backed URI so Android can expose every installed share target.
        (activity as? MainActivity)?.shareReportPayload(payload)
    }

    fun dispatchSave(activity: Activity, payload: ReportExportManager.ExportPayload) {
        (activity as? MainActivity)?.saveReportPayload(payload)
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
