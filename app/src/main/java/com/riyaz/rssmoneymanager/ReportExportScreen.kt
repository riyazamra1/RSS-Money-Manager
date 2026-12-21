package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.DatePickerDialog
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Full-screen export form and post-export actions. */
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
            // Use the normal app surface; do not paint the entire page gold/yellow.
            setBackgroundColor(android.graphics.Color.rgb(18, 20, 25))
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
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54))
        }
        header.addView(TextView(activity).apply {
            text = "‹"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), -1)
            setOnClickListener { close() }
        })
        header.addView(TextView(activity).apply {
            text = "Export Reports"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
        })
        body.addView(header)
        body.addView(TextView(activity).apply {
            text = "Choose what to export, set filters and select a file format."
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 14))
        })

        val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        val start = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val end = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 999)
        }
        var selectedType = "Record"
        var selectedWallet = "All Wallets"
        var selectedFormat = ".rmm"
        val wallets = (listOf("All Wallets") + walletNames)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        fun fieldCard(title: String, value: TextView, onClick: (() -> Unit)? = null): MaterialCardView {
            val card = MaterialCardView(activity).apply {
                radius = dp(activity, 14).toFloat()
                cardElevation = 0f
                strokeWidth = dp(activity, 1)
                strokeColor = ContextCompat.getColor(activity, R.color.rss_card_border)
                setCardBackgroundColor(android.graphics.Color.rgb(26, 29, 35))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(activity, 10)
                }
                if (onClick != null) {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onClick() }
                }
            }
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 9))
            }
            column.addView(TextView(activity).apply {
                text = title
                textSize = 12f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            })
            value.textSize = 15f
            value.setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            value.setPadding(0, dp(activity, 8), 0, dp(activity, 5))
            column.addView(value)
            card.addView(column)
            return card
        }

        val dropdownColors = listOf(
            android.graphics.Color.rgb(58, 134, 255),
            android.graphics.Color.rgb(156, 105, 255),
            android.graphics.Color.rgb(35, 190, 145),
            android.graphics.Color.rgb(255, 160, 55),
            android.graphics.Color.rgb(235, 85, 115),
            android.graphics.Color.rgb(40, 185, 210)
        )

        fun dropdownField(
            title: String,
            options: List<String>,
            initial: String,
            colors: List<Int>,
            onSelected: (String) -> Unit
        ) {
            val card = MaterialCardView(activity).apply {
                radius = dp(activity, 14).toFloat()
                cardElevation = 0f
                strokeWidth = dp(activity, 1)
                strokeColor = android.graphics.Color.rgb(55, 59, 68)
                setCardBackgroundColor(android.graphics.Color.rgb(26, 29, 35))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(activity, 10) }
            }
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 5))
            }
            column.addView(TextView(activity).apply {
                text = title
                textSize = 12f
                setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            })
            val selectedValue = TextView(activity).apply {
                text = initial
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                setPadding(dp(activity, 2), dp(activity, 8), dp(activity, 8), dp(activity, 8))
            }
            val selector = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(selectedValue, LinearLayout.LayoutParams(0, dp(activity, 42), 1f))
                addView(TextView(activity).apply {
                    text = "⌄"; textSize = 22f; gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
                }, LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 42)))
                isClickable = true
                isFocusable = true
            }
            selector.setOnClickListener {
                val list = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(activity, 6), dp(activity, 6), dp(activity, 6), dp(activity, 6))
                }
                var popup: android.widget.PopupWindow? = null
                options.forEachIndexed { index, option ->
                    val optionRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(activity, 48)
                        setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
                        isClickable = true
                        isFocusable = true
                        val optionIcon = when (option) {
                            "Record" -> "🧾"
                            "Report" -> "📊"
                            "By Category" -> "🏷️"
                            "By Wallet" -> "👛"
                            "All Wallets" -> "🌐"
                            ".rmm" -> "🔐"
                            ".csv" -> "📄"
                            ".xls" -> "📈"
                            else -> "💼"
                        }
                        addView(TextView(activity).apply {
                            text = optionIcon
                            textSize = 17f
                            gravity = Gravity.CENTER
                        }, LinearLayout.LayoutParams(dp(activity, 26), dp(activity, 28)))
                        addView(View(activity).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(colors[index % colors.size])
                            }
                        }, LinearLayout.LayoutParams(dp(activity, 8), dp(activity, 8)))
                        addView(TextView(activity).apply {
                            text = option; textSize = 15f
                            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
                            setPadding(dp(activity, 12), 0, 0, 0)
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        if (option == selectedValue.text.toString()) {
                            addView(TextView(activity).apply {
                                text = "✓"; textSize = 17f
                                setTextColor(colors[index % colors.size])
                            })
                        }
                        setOnClickListener {
                            selectedValue.text = option
                            onSelected(option)
                            popup?.dismiss()
                        }
                    }
                    list.addView(optionRow)
                }
                val scroll = android.widget.ScrollView(activity).apply {
                    isFillViewport = true
                    addView(list)
                }
                val popupBackground = GradientDrawable().apply {
                    setColor(android.graphics.Color.rgb(26, 29, 35))
                    cornerRadius = dp(activity, 12).toFloat()
                    setStroke(dp(activity, 1), android.graphics.Color.rgb(55, 59, 68))
                }
                popup = android.widget.PopupWindow(
                    scroll,
                    selector.width.coerceAtLeast(dp(activity, 220)),
                    minOf(dp(activity, 280), dp(activity, 60) * options.size + dp(activity, 12)),
                    true
                ).apply {
                    setBackgroundDrawable(popupBackground)
                    elevation = dp(activity, 10).toFloat()
                    isOutsideTouchable = true
                }
                popup.showAsDropDown(selector, 0, dp(activity, 4))
            }
            column.addView(selector)
            card.addView(column)
            body.addView(card)
        }

        dropdownField("TYPE", listOf("Record", "Report", "By Category", "By Wallet"), selectedType, dropdownColors) {
            selectedType = it
        }
        dropdownField("WALLET", wallets, selectedWallet, dropdownColors) {
            selectedWallet = it
        }

        fun dateValue(calendar: Calendar, title: String, isEnd: Boolean): TextView =
            TextView(activity).apply {
                text = dateFormat.format(Date(calendar.timeInMillis))
                setCompoundDrawablesWithIntrinsicBounds(0, 0, android.R.drawable.ic_menu_my_calendar, 0)
                setOnClickListener {
                    DatePickerDialog(
                        activity,
                        { _, year, month, day ->
                            calendar.set(Calendar.YEAR, year)
                            calendar.set(Calendar.MONTH, month)
                            calendar.set(Calendar.DAY_OF_MONTH, day)
                            calendar.set(Calendar.HOUR_OF_DAY, if (isEnd) 23 else 0)
                            calendar.set(Calendar.MINUTE, if (isEnd) 59 else 0)
                            calendar.set(Calendar.SECOND, if (isEnd) 59 else 0)
                            calendar.set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
                            text = dateFormat.format(Date(calendar.timeInMillis))
                        },
                        calendar.get(Calendar.YEAR),
                        calendar.get(Calendar.MONTH),
                        calendar.get(Calendar.DAY_OF_MONTH)
                    ).apply { setTitle(title) }.show()
                }
            }
        val startValue = dateValue(start, "Start Date", false)
        val endValue = dateValue(end, "End Date", true)
        body.addView(fieldCard("START DATE", startValue) { startValue.performClick() })
        body.addView(fieldCard("END DATE", endValue) { endValue.performClick() })

        val formatValue = TextView(activity).apply { text = selectedFormat }
        body.addView(fieldCard("FORMAT", formatValue) {
            val formats = arrayOf(".rmm", ".csv", ".xls")
            MaterialAlertDialogBuilder(activity)
                .setTitle("Select File Format")
                .setSingleChoiceItems(formats, formats.indexOf(selectedFormat)) { dialog, which ->
                    selectedFormat = formats[which]
                    formatValue.text = selectedFormat
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        })

        val exportButton = MaterialButton(activity).apply {
            text = "EXPORT NOW"
            isAllCaps = true
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            cornerRadius = dp(activity, 15)
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.rss_gold)
            )
            setTextColor(ContextCompat.getColor(activity, R.color.rss_navy))
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply {
                topMargin = dp(activity, 10)
            }
            setOnClickListener {
                val from = start.timeInMillis
                val until = end.timeInMillis
                if (from > until) {
                    android.widget.Toast.makeText(
                        activity, "Start date must be on or before end date.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                isEnabled = false
                text = "PREPARING..."
                val selection = Selection(selectedType, selectedWallet, from, until, selectedFormat)
                onExport(selection, { payload ->
                    close()
                    showResult(
                        activity, root, overlays, payload,
                        onShare = onShare,
                        onSave = onSave,
                        onAgain = {
                            show(activity, root, overlays, walletNames, onExport, onShare, onSave)
                        }
                    )
                }, { message ->
                    isEnabled = true
                    text = "EXPORT NOW"
                    android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show()
                })
            }
        }
        body.addView(exportButton)

        val scroll = android.widget.ScrollView(activity).apply {
            isFillViewport = true
            addView(body)
        }
        page.addView(scroll, FrameLayout.LayoutParams(-1, -1))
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
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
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
        fun actionButton(label: String, color: Int, textColor: Int, bottom: Int = 12, action: () -> Unit) =
            MaterialButton(activity).apply {
                text = label
                isAllCaps = true
                cornerRadius = dp(activity, 15)
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(activity, color)
                )
                setTextColor(ContextCompat.getColor(activity, textColor))
                layoutParams = LinearLayout.LayoutParams(-1, dp(activity, 54)).apply {
                    bottomMargin = dp(activity, bottom)
                }
                setOnClickListener { action() }
            }
        column.addView(actionButton("SHARE", R.color.rss_blue, R.color.rss_surface) { onShare(payload) })
        column.addView(actionButton("SAVE TO DEVICE", R.color.rss_income, R.color.rss_surface) { onSave(payload) })
        column.addView(actionButton("EXPORT ANOTHER", R.color.rss_gold, R.color.rss_navy, 0) {
            close()
            onAgain()
        })
        page.addView(column, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addView(page, ViewGroup.LayoutParams(-1, -1))
        overlays.add(page)
    }

    fun dispatchShare(activity: Activity, payload: ReportExportManager.ExportPayload) {
        (activity as? MainActivity)?.shareReportPayload(payload)
    }

    fun dispatchSave(activity: Activity, payload: ReportExportManager.ExportPayload) {
        (activity as? MainActivity)?.saveReportPayload(payload)
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
