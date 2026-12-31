package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Full recurring configuration model supporting None, Daily, Weekly (multi-day circles),
 * Monthly (Same day every month / End of month), Yearly, intervals, and End rules (Forever / Until / For N times).
 */
data class RecurringSpec(
    val frequency: String = "None", // "None", "Daily", "Weekly", "Monthly", "Yearly"
    val interval: Int = 1,
    val weeklyDays: Set<Int> = emptySet(), // Calendar.SUNDAY(1)..Calendar.SATURDAY(7)
    val monthlyMode: String = MONTHLY_SAME_DAY, // MONTHLY_SAME_DAY or MONTHLY_END_OF_MONTH
    val endType: String = END_FOREVER, // END_FOREVER, END_UNTIL, END_FOR_TIMES
    val untilMillis: Long = System.currentTimeMillis() + 30L * 24L * 3600L * 1000L,
    val timesCount: Int = 12,
    val futureRecurring: Boolean = false
) {
    fun isEnabled(): Boolean = !frequency.equals("None", ignoreCase = true)

    fun summaryLabel(): String {
        if (!isEnabled()) return "None"
        val unitWord = when (frequency) {
            "Daily" -> if (interval == 1) "Daily" else "Every $interval days"
            "Weekly" -> {
                val base = if (interval == 1) "Weekly" else "Every $interval weeks"
                if (weeklyDays.isEmpty()) base else {
                    val names = listOf(
                        Calendar.SUNDAY to "Sun",
                        Calendar.MONDAY to "Mon",
                        Calendar.TUESDAY to "Tue",
                        Calendar.WEDNESDAY to "Wed",
                        Calendar.THURSDAY to "Thu",
                        Calendar.FRIDAY to "Fri",
                        Calendar.SATURDAY to "Sat"
                    ).filter { weeklyDays.contains(it.first) }.joinToString(",") { it.second }
                    "$base ($names)"
                }
            }
            "Monthly" -> {
                val base = if (interval == 1) "Monthly" else "Every $interval months"
                if (monthlyMode == MONTHLY_END_OF_MONTH) "$base (End of month)" else "$base (Same day)"
            }
            "Yearly" -> if (interval == 1) "Yearly" else "Every $interval years"
            else -> frequency
        }
        val endSuffix = when (endType) {
            END_UNTIL -> " • Until ${SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(untilMillis))}"
            END_FOR_TIMES -> " • $timesCount times"
            else -> ""
        }
        return "$unitWord$endSuffix"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("frequency", frequency)
        put("interval", interval.coerceAtLeast(1))
        put("weeklyDays", JSONArray(weeklyDays.toList()))
        put("monthlyMode", monthlyMode)
        put("endType", endType)
        put("untilMillis", untilMillis)
        put("timesCount", timesCount.coerceAtLeast(1))
        put("futureRecurring", futureRecurring)
    }

    companion object {
        const val MONTHLY_SAME_DAY = "SAME_DAY"
        const val MONTHLY_END_OF_MONTH = "END_OF_MONTH"
        const val END_FOREVER = "FOREVER"
        const val END_UNTIL = "UNTIL"
        const val END_FOR_TIMES = "FOR_TIMES"

        fun fromJson(obj: JSONObject?): RecurringSpec {
            if (obj == null) return RecurringSpec()
            val arr = obj.optJSONArray("weeklyDays")
            val days = mutableSetOf<Int>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val d = arr.optInt(i, -1)
                    if (d in Calendar.SUNDAY..Calendar.SATURDAY) days.add(d)
                }
            }
            return RecurringSpec(
                frequency = obj.optString("frequency", "None"),
                interval = obj.optInt("interval", 1).coerceAtLeast(1),
                weeklyDays = days,
                monthlyMode = obj.optString("monthlyMode", MONTHLY_SAME_DAY),
                endType = obj.optString("endType", END_FOREVER),
                untilMillis = obj.optLong("untilMillis", System.currentTimeMillis() + 30L * 24L * 3600L * 1000L),
                timesCount = obj.optInt("timesCount", 12).coerceAtLeast(1),
                futureRecurring = obj.optBoolean("futureRecurring", false)
            )
        }
    }
}

/**
 * Interactive Bottom Sheet matching the reference Repeat / Recurring picker screenshots:
 * None / Daily / Weekly (S M T W T F S circles) / Monthly (Same day / End of month) / Yearly
 * + Every [N] unit(s) + End (Forever / Until / For N Time(s)) + DONE button.
 */
object RecurringPickerBottomSheet {

    fun show(
        context: Context,
        initialSpec: RecurringSpec,
        anchorDateMillis: Long = System.currentTimeMillis(),
        onSelected: (RecurringSpec) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val textColor = ContextCompat.getColor(context, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(context, R.color.rss_muted)
        val surfaceColor = ContextCompat.getColor(context, R.color.rss_surface)
        val bgColor = ContextCompat.getColor(context, R.color.rss_surface_soft)
        val borderColor = ContextCompat.getColor(context, R.color.rss_card_border)
        val accentBlue = ThemeManager.getColorTheme(context).accent

        val activityRoot = (context as? Activity)?.findViewById<ViewGroup>(android.R.id.content)
        val fallbackDialog = if (activityRoot == null) {
            Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        } else null
        lateinit var dismissPicker: () -> Unit

        val anchorCal = Calendar.getInstance().apply { timeInMillis = anchorDateMillis }
        var chosenFreq = initialSpec.frequency
        var chosenInterval = initialSpec.interval.coerceAtLeast(1)
        val chosenDays = initialSpec.weeklyDays.toMutableSet().apply {
            if (isEmpty()) add(anchorCal.get(Calendar.DAY_OF_WEEK))
        }
        var chosenMonthlyMode = initialSpec.monthlyMode
        var chosenEndType = initialSpec.endType
        var chosenUntil = initialSpec.untilMillis
        var chosenTimes = initialSpec.timesCount.coerceAtLeast(1)

        val root = LinearLayout(context).apply {
            tag = "recurring_rule_fullscreen"
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            elevation = dp(46).toFloat()
            isClickable = true
            isFocusable = true
        }

        dismissPicker = {
            RssNumberKeypad.hide(root)
            if (activityRoot != null) {
                activityRoot.removeView(root)
            } else {
                fallbackDialog?.dismiss()
            }
        }

        // Full-screen Header: Back + Repeat + DONE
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
            text = "Repeat"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) }
        })
        val doneBtn = TextView(context).apply {
            text = "DONE"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentBlue)
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(8), dp(8), dp(8))
        }
        header.addView(doneBtn)
        root.addView(header)

        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
            setBackgroundColor(borderColor)
        })

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(20), dp(14), dp(20), dp(24))
        }
        scroll.addView(body)
        root.addView(scroll)

        fun buildRadioIndicator(selected: Boolean): TextView {
            return TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                gravity = Gravity.CENTER
                if (selected) {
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
                        setStroke(dp(1.8f.toInt().coerceAtLeast(2)), Color.parseColor("#B0B7C3"))
                    }
                }
            }
        }

        val intervalEdit = EditText(context).apply {
            setText(chosenInterval.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(textColor)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(surfaceColor)
                setStroke(dp(1), Color.parseColor("#B0B7C3"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(36)).apply {
                marginStart = dp(10)
                marginEnd = dp(10)
            }
        }

        RssNumberKeypad.attach(intervalEdit)

        val timesEdit = EditText(context).apply {
            setText(chosenTimes.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(textColor)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(surfaceColor)
                setStroke(dp(1), Color.parseColor("#B0B7C3"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(36)).apply {
                marginStart = dp(10)
                marginEnd = dp(10)
            }
        }
        RssNumberKeypad.attach(timesEdit)

        lateinit var renderContent: () -> Unit

        fun addFrequencyRow(label: String, freqKey: String) {
            val isSelected = chosenFreq == freqKey
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    chosenFreq = freqKey
                    renderContent()
                }
            }
            row.addView(buildRadioIndicator(isSelected))
            row.addView(TextView(context).apply {
                text = label
                textSize = 16f
                setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) }
            })
            body.addView(row)
        }

        renderContent = {
            body.removeAllViews()
            val freqs = listOf("None", "Daily", "Weekly", "Monthly", "Yearly")
            freqs.forEach { freq ->
                addFrequencyRow(freq, freq)
                if (chosenFreq == freq && freq != "None") {
                    // Detail sub-panel right below selected frequency matching screenshots
                    val detailBox = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(38), dp(4), 0, dp(10))
                    }

                    // Every [1] day(s)/week(s)/month(s)/year(s)
                    val unitText = when (freq) {
                        "Daily" -> "day(s)"
                        "Weekly" -> "week(s)"
                        "Monthly" -> "month(s)"
                        else -> "year(s)"
                    }
                    val everyRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(4), 0, dp(8))
                    }
                    everyRow.addView(TextView(context).apply {
                        text = "Every"
                        textSize = 15f
                        setTextColor(textColor)
                    })
                    (intervalEdit.parent as? ViewGroup)?.removeView(intervalEdit)
                    everyRow.addView(intervalEdit)
                    everyRow.addView(TextView(context).apply {
                        text = unitText
                        textSize = 15f
                        setTextColor(textColor)
                    })
                    detailBox.addView(everyRow)

                    // Weekly day circles (S M T W T F S)
                    if (freq == "Weekly") {
                        val daysRow = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, dp(6), 0, dp(6))
                        }
                        val dayEntries = listOf(
                            Calendar.SUNDAY to "S",
                            Calendar.MONDAY to "M",
                            Calendar.TUESDAY to "T",
                            Calendar.WEDNESDAY to "W",
                            Calendar.THURSDAY to "T",
                            Calendar.FRIDAY to "F",
                            Calendar.SATURDAY to "S"
                        )
                        dayEntries.forEach { (dayConst, letter) ->
                            val active = chosenDays.contains(dayConst)
                            val circle = TextView(context).apply {
                                text = letter
                                textSize = 13f
                                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                                gravity = Gravity.CENTER
                                setTextColor(if (active) Color.WHITE else textColor)
                                isClickable = true
                                isFocusable = true
                                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                                    marginEnd = dp(8)
                                }
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.OVAL
                                    if (active) {
                                        setColor(accentBlue)
                                    } else {
                                        setColor(Color.TRANSPARENT)
                                        setStroke(dp(1), Color.parseColor("#CBD5E1"))
                                    }
                                }
                                setOnClickListener {
                                    if (chosenDays.contains(dayConst) && chosenDays.size > 1) {
                                        chosenDays.remove(dayConst)
                                    } else {
                                        chosenDays.add(dayConst)
                                    }
                                    renderContent()
                                }
                            }
                            daysRow.addView(circle)
                        }
                        detailBox.addView(daysRow)
                    }

                    // Monthly mode radios (Same day every month / End of month)
                    if (freq == "Monthly") {
                        val sameSelected = chosenMonthlyMode == RecurringSpec.MONTHLY_SAME_DAY
                        val endSelected = chosenMonthlyMode == RecurringSpec.MONTHLY_END_OF_MONTH
                        val modes = listOf(
                            RecurringSpec.MONTHLY_SAME_DAY to "Same day every month" to sameSelected,
                            RecurringSpec.MONTHLY_END_OF_MONTH to "End of month" to endSelected
                        )
                        modes.forEach { (pair, selected) ->
                            val (modeKey, modeTitle) = pair
                            val mRow = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                isClickable = true
                                isFocusable = true
                                setPadding(0, dp(8), 0, dp(8))
                                setOnClickListener {
                                    chosenMonthlyMode = modeKey
                                    renderContent()
                                }
                            }
                            mRow.addView(buildRadioIndicator(selected))
                            mRow.addView(TextView(context).apply {
                                text = modeTitle
                                textSize = 15f
                                setTextColor(textColor)
                                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) }
                            })
                            detailBox.addView(mRow)
                        }
                    }

                    body.addView(detailBox)
                }
            }

            // If frequency != None -> Separator + End options
            if (chosenFreq != "None") {
                body.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                        topMargin = dp(8)
                        bottomMargin = dp(12)
                    }
                    setBackgroundColor(borderColor)
                })

                body.addView(TextView(context).apply {
                    text = "End"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textColor)
                    setPadding(0, 0, 0, dp(8))
                })

                // Forever
                val foreverRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setPadding(0, dp(9), 0, dp(9))
                    setOnClickListener {
                        chosenEndType = RecurringSpec.END_FOREVER
                        renderContent()
                    }
                }
                foreverRow.addView(buildRadioIndicator(chosenEndType == RecurringSpec.END_FOREVER))
                foreverRow.addView(TextView(context).apply {
                    text = "Forever"
                    textSize = 16f
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14) }
                })
                body.addView(foreverRow)

                // Until <date>
                val untilDateStr = SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(Date(chosenUntil))
                val untilRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setPadding(0, dp(9), 0, dp(9))
                    setOnClickListener {
                        chosenEndType = RecurringSpec.END_UNTIL
                        val cal = Calendar.getInstance().apply { timeInMillis = chosenUntil }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(y, m, d)
                                chosenUntil = cal.timeInMillis
                                renderContent()
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                        renderContent()
                    }
                }
                untilRow.addView(buildRadioIndicator(chosenEndType == RecurringSpec.END_UNTIL))
                untilRow.addView(TextView(context).apply {
                    text = "Until  $untilDateStr"
                    textSize = 16f
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14) }
                })
                body.addView(untilRow)

                // For [12] Time(s)
                val forRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setPadding(0, dp(9), 0, dp(9))
                    setOnClickListener {
                        chosenEndType = RecurringSpec.END_FOR_TIMES
                        renderContent()
                    }
                }
                forRow.addView(buildRadioIndicator(chosenEndType == RecurringSpec.END_FOR_TIMES))
                forRow.addView(TextView(context).apply {
                    text = "For"
                    textSize = 16f
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14) }
                })
                (timesEdit.parent as? ViewGroup)?.removeView(timesEdit)
                forRow.addView(timesEdit)
                forRow.addView(TextView(context).apply {
                    text = "Time(s)"
                    textSize = 16f
                    setTextColor(textColor)
                })
                body.addView(forRow)
            }
        }

        doneBtn.setOnClickListener {
            val intervalVal = intervalEdit.text.toString().trim().toIntOrNull()?.coerceAtLeast(1) ?: 1
            val timesVal = timesEdit.text.toString().trim().toIntOrNull()?.coerceAtLeast(1) ?: 12
            val finalSpec = RecurringSpec(
                frequency = chosenFreq,
                interval = intervalVal,
                weeklyDays = if (chosenFreq == "Weekly") chosenDays.toSet() else emptySet(),
                monthlyMode = if (chosenFreq == "Monthly") chosenMonthlyMode else RecurringSpec.MONTHLY_SAME_DAY,
                endType = if (chosenFreq == "None") RecurringSpec.END_FOREVER else chosenEndType,
                untilMillis = chosenUntil,
                timesCount = timesVal,
                futureRecurring = chosenFreq != "None" && initialSpec.futureRecurring
            )
            onSelected(finalSpec)
            dismissPicker()
        }

        renderContent()
        if (activityRoot != null) {
            activityRoot.addView(root, FrameLayout.LayoutParams(-1, -1))
        } else {
            fallbackDialog?.setContentView(root)
            fallbackDialog?.show()
            fallbackDialog?.window?.apply {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setGravity(Gravity.FILL)
                FullScreenHelper.applyToWindow(this, root)
            }
        }
    }
}
