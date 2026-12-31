package com.riyaz.rssmoneymanager

import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import android.app.Activity
import android.app.Dialog
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class PeriodMode(val title: String, val badgeText: String) {
    DAILY("Daily", "1"),
    WEEKLY("Weekly", "7"),
    MONTHLY("Monthly", "31"),
    QUARTERLY("Quarterly", "90"),
    YEARLY("Yearly", "12"),
    ALL("All", "∞"),
    CUSTOM("Custom", "✎")
}

data class PeriodFilterState(
    val mode: PeriodMode = PeriodMode.ALL,
    val offset: Int = 0, // 0 = current period, -1 = previous, etc.
    val customStartMillis: Long = System.currentTimeMillis() - 30L * 24L * 3600L * 1000L,
    val customEndMillis: Long = System.currentTimeMillis()
) {
    fun dateRangeMillis(): Pair<Long, Long>? {
        if (mode == PeriodMode.ALL) return null
        if (mode == PeriodMode.CUSTOM) {
            val s = startOfDay(minOf(customStartMillis, customEndMillis))
            val e = endOfDay(maxOf(customStartMillis, customEndMillis))
            return s to e
        }
        val cal = Calendar.getInstance()
        when (mode) {
            PeriodMode.DAILY -> {
                cal.add(Calendar.DAY_OF_YEAR, offset)
                return startOfDay(cal.timeInMillis) to endOfDay(cal.timeInMillis)
            }
            PeriodMode.WEEKLY -> {
                cal.firstDayOfWeek = Calendar.MONDAY
                cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                cal.add(Calendar.WEEK_OF_YEAR, offset)
                val start = startOfDay(cal.timeInMillis)
                cal.add(Calendar.DAY_OF_YEAR, 6)
                val end = endOfDay(cal.timeInMillis)
                return start to end
            }
            PeriodMode.MONTHLY -> {
                cal.add(Calendar.MONTH, offset)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                val start = startOfDay(cal.timeInMillis)
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                val end = endOfDay(cal.timeInMillis)
                return start to end
            }
            PeriodMode.QUARTERLY -> {
                val curQuarter = cal.get(Calendar.MONTH) / 3
                val totalQuarter = cal.get(Calendar.YEAR) * 4 + curQuarter + offset
                val year = Math.floorDiv(totalQuarter, 4)
                val q = Math.floorMod(totalQuarter, 4)
                cal.set(year, q * 3, 1)
                val start = startOfDay(cal.timeInMillis)
                cal.set(year, q * 3 + 2, 1)
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                val end = endOfDay(cal.timeInMillis)
                return start to end
            }
            PeriodMode.YEARLY -> {
                cal.add(Calendar.YEAR, offset)
                cal.set(Calendar.MONTH, Calendar.JANUARY)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                val start = startOfDay(cal.timeInMillis)
                cal.set(Calendar.MONTH, Calendar.DECEMBER)
                cal.set(Calendar.DAY_OF_MONTH, 31)
                val end = endOfDay(cal.timeInMillis)
                return start to end
            }
            else -> return null
        }
    }

    fun matches(timestampMillis: Long): Boolean {
        val range = dateRangeMillis() ?: return true
        return timestampMillis in range.first..range.second
    }

    fun displayTitle(): String {
        val range = dateRangeMillis() ?: return "All transaction"
        return when (mode) {
            PeriodMode.DAILY -> SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(Date(range.first))
            PeriodMode.WEEKLY -> {
                val fmt = SimpleDateFormat("dd MMM", Locale.getDefault())
                "${fmt.format(Date(range.first))} - ${fmt.format(Date(range.second))}"
            }
            PeriodMode.MONTHLY -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(range.first))
            PeriodMode.QUARTERLY -> {
                val cal = Calendar.getInstance().apply { timeInMillis = range.first }
                val q = (cal.get(Calendar.MONTH) / 3) + 1
                "Q$q ${cal.get(Calendar.YEAR)}"
            }
            PeriodMode.YEARLY -> {
                val cal = Calendar.getInstance().apply { timeInMillis = range.first }
                cal.get(Calendar.YEAR).toString()
            }
            PeriodMode.CUSTOM -> {
                val fmt = SimpleDateFormat("dd MMM yy", Locale.getDefault())
                "${fmt.format(Date(range.first))} - ${fmt.format(Date(range.second))}"
            }
            PeriodMode.ALL -> "All transaction"
        }
    }

    private fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun endOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis
}

/**
 * Period Selector Bottom Sheet matching the reference screenshot:
 * Daily [1], Weekly [7], Monthly [31], Quarterly [90], Yearly [12], All [∞], Custom [✎].
 */
object PeriodPickerBottomSheet {

    fun show(
        context: Context,
        currentState: PeriodFilterState,
        onSelected: (PeriodFilterState) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val bgColor = ContextCompat.getColor(context, R.color.rss_surface_soft)
        val borderColor = ContextCompat.getColor(context, R.color.rss_card_border)
        val accentBlue = ThemeManager.getColorTheme(context).accent

        val activityRoot = (context as? Activity)?.findViewById<ViewGroup>(android.R.id.content)
        val fallbackDialog = if (activityRoot == null) {
            Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        } else null
        lateinit var dismissPicker: () -> Unit

        val overlayRoot = LinearLayout(context).apply {
            tag = "period_picker_fullscreen"
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            elevation = dp(44).toFloat()
            isClickable = true
            isFocusable = true
        }
        dismissPicker = {
            if (activityRoot != null) activityRoot.removeView(overlayRoot)
            else fallbackDialog?.dismiss()
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(8), dp(10), dp(16), dp(10))
            elevation = dp(2).toFloat()
        }
        header.addView(TextView(context).apply {
            text = "‹"
            textSize = 30f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Back"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { dismissPicker() }
        })
        header.addView(TextView(context).apply {
            text = "Select Period"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) }
        })
        overlayRoot.addView(header)
        overlayRoot.addView(android.view.View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
            setBackgroundColor(borderColor)
        })

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }
        scroll.addView(root)
        overlayRoot.addView(scroll)

        PeriodMode.entries.forEach { mode ->
            val isSelected = currentState.mode == mode
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(dp(4), dp(12), dp(4), dp(12))
                setOnClickListener {
                    if (mode == PeriodMode.CUSTOM) {
                        dismissPicker()
                        val calStart = Calendar.getInstance().apply { timeInMillis = currentState.customStartMillis }
                        DatePickerDialog(
                            context,
                            { _, y1, m1, d1 ->
                                calStart.set(y1, m1, d1)
                                val calEnd = Calendar.getInstance().apply { timeInMillis = currentState.customEndMillis }
                                DatePickerDialog(
                                    context,
                                    { _, y2, m2, d2 ->
                                        calEnd.set(y2, m2, d2)
                                        onSelected(
                                            PeriodFilterState(
                                                mode = PeriodMode.CUSTOM,
                                                offset = 0,
                                                customStartMillis = calStart.timeInMillis,
                                                customEndMillis = calEnd.timeInMillis
                                            )
                                        )
                                    },
                                    calEnd.get(Calendar.YEAR),
                                    calEnd.get(Calendar.MONTH),
                                    calEnd.get(Calendar.DAY_OF_MONTH)
                                ).apply { setTitle("Select End Date") }.show()
                            },
                            calStart.get(Calendar.YEAR),
                            calStart.get(Calendar.MONTH),
                            calStart.get(Calendar.DAY_OF_MONTH)
                        ).apply { setTitle("Select Start Date") }.show()
                    } else {
                        onSelected(currentState.copy(mode = mode, offset = 0))
                        dismissPicker()
                    }
                }
            }

            // Left calendar badge icon ([1], [7], [31], [90], [12], [∞], [✎])
            row.addView(TextView(context).apply {
                text = mode.badgeText
                textSize = if (mode == PeriodMode.ALL) 14f else 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textColor)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(26)).apply { marginEnd = dp(18) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(5).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1.5f.toInt().coerceAtLeast(1)), textColor)
                }
            })

            row.addView(TextView(context).apply {
                text = mode.title
                textSize = 16.5f
                setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })

            row.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                gravity = Gravity.CENTER
                if (isSelected) {
                    text = "✓"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(accentBlue)
                    }
                } else {
                    text = ""
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(1.5f.toInt().coerceAtLeast(1)), Color.parseColor("#B0B7C3"))
                    }
                }
            })

            root.addView(row)
        }

        if (activityRoot != null) {
            activityRoot.addView(overlayRoot, FrameLayout.LayoutParams(-1, -1))
        } else {
            fallbackDialog?.setContentView(overlayRoot)
            fallbackDialog?.show()
            fallbackDialog?.window?.apply {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setGravity(Gravity.FILL)
                FullScreenHelper.applyToWindow(this, overlayRoot)
            }
        }
    }
}
