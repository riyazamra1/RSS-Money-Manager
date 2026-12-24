package com.riyaz.rssmoneymanager

import java.util.Calendar

/**
 * Builds read-only transaction rows for upcoming recurring occurrences.
 * Preview rows are never persisted and must never be included in financial totals.
 */
object RecurringSchedulePreview {
    fun build(
        schedule: RecurringSchedule,
        nowMillis: Long,
        maxOccurrences: Int = 12
    ): List<Transaction> {
        if (!schedule.isActive || !schedule.showFutureTransactions || maxOccurrences <= 0) return emptyList()

        val anchor = schedule.nextDueDateMillis
        var due = anchor
        var skipped = 0
        while (due <= nowMillis && skipped < 500) {
            due = nextOccurrence(schedule, due, anchor)
            skipped++
        }
        if (skipped >= 500) return emptyList()

        val limit = when (schedule.endType) {
            RecurringSpec.END_FOR_TIMES -> minOf(maxOccurrences, schedule.timesCount.coerceAtLeast(1))
            else -> maxOccurrences
        }
        val result = ArrayList<Transaction>(limit)
        while (result.size < limit && due > nowMillis) {
            if (schedule.endType == RecurringSpec.END_UNTIL && schedule.untilMillis > 0L && due > schedule.untilMillis) break
            val stableHash = (schedule.id + ":" + due).hashCode().toLong()
            val previewId = if (stableHash == Long.MIN_VALUE) Long.MIN_VALUE + 1 else -kotlin.math.abs(stableHash).coerceAtLeast(1L)
            result += Transaction(
                id = previewId,
                amount = schedule.totalMinor,
                description = "Upcoming: ${schedule.description}",
                category = schedule.category,
                date = due,
                type = schedule.type,
                count = schedule.count,
                unitMinor = schedule.unitMinor,
                wallet = schedule.wallet,
                memo = schedule.memo,
                recurring = true
            )
            due = nextOccurrence(schedule, due, anchor)
        }
        return result
    }

    fun nextDate(schedule: RecurringSchedule, fromMillis: Long): Long =
        nextOccurrence(schedule, fromMillis, schedule.nextDueDateMillis)

    private fun nextOccurrence(schedule: RecurringSchedule, fromMillis: Long, anchorMillis: Long): Long {
        val step = schedule.interval.coerceAtLeast(1)
        val from = Calendar.getInstance().apply { timeInMillis = fromMillis }
        val anchor = Calendar.getInstance().apply { timeInMillis = anchorMillis }
        return when (schedule.frequency) {
            "Daily" -> from.apply { add(Calendar.DAY_OF_YEAR, step) }.timeInMillis
            "Weekly" -> {
                val selectedDays = schedule.weeklyDaysSet()
                if (selectedDays.isEmpty()) {
                    from.apply { add(Calendar.WEEK_OF_YEAR, step) }.timeInMillis
                } else {
                    val anchorWeek = Calendar.getInstance().apply {
                        timeInMillis = anchorMillis
                        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
                        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }
                    val candidate = Calendar.getInstance().apply {
                        timeInMillis = fromMillis
                        add(Calendar.DAY_OF_YEAR, 1)
                        set(Calendar.HOUR_OF_DAY, anchor.get(Calendar.HOUR_OF_DAY))
                        set(Calendar.MINUTE, anchor.get(Calendar.MINUTE))
                        set(Calendar.SECOND, anchor.get(Calendar.SECOND))
                        set(Calendar.MILLISECOND, anchor.get(Calendar.MILLISECOND))
                    }
                    repeat(step * 7 + 7) {
                        val week = Calendar.getInstance().apply {
                            timeInMillis = candidate.timeInMillis
                            set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }
                        val weekIndex = ((week.timeInMillis - anchorWeek.timeInMillis) / (7L * 24L * 60L * 60L * 1000L)).toInt()
                        if (weekIndex >= 0 && weekIndex % step == 0 && candidate.get(Calendar.DAY_OF_WEEK) in selectedDays) {
                            return candidate.timeInMillis
                        }
                        candidate.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    from.apply { add(Calendar.WEEK_OF_YEAR, step) }.timeInMillis
                }
            }
            "Monthly" -> {
                val target = Calendar.getInstance().apply {
                    timeInMillis = fromMillis
                    set(Calendar.DAY_OF_MONTH, 1)
                    add(Calendar.MONTH, step)
                }
                val lastDay = target.getActualMaximum(Calendar.DAY_OF_MONTH)
                val day = if (schedule.monthlyMode == RecurringSpec.MONTHLY_END_OF_MONTH) {
                    lastDay
                } else {
                    minOf(anchor.get(Calendar.DAY_OF_MONTH), lastDay)
                }
                target.set(Calendar.DAY_OF_MONTH, day)
                target.set(Calendar.HOUR_OF_DAY, anchor.get(Calendar.HOUR_OF_DAY))
                target.set(Calendar.MINUTE, anchor.get(Calendar.MINUTE))
                target.set(Calendar.SECOND, anchor.get(Calendar.SECOND))
                target.set(Calendar.MILLISECOND, anchor.get(Calendar.MILLISECOND))
                target.timeInMillis
            }
            "Yearly" -> {
                val target = Calendar.getInstance().apply {
                    timeInMillis = fromMillis
                    add(Calendar.YEAR, step)
                    set(Calendar.MONTH, anchor.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                val day = minOf(anchor.get(Calendar.DAY_OF_MONTH), target.getActualMaximum(Calendar.DAY_OF_MONTH))
                target.set(Calendar.DAY_OF_MONTH, day)
                target.set(Calendar.HOUR_OF_DAY, anchor.get(Calendar.HOUR_OF_DAY))
                target.set(Calendar.MINUTE, anchor.get(Calendar.MINUTE))
                target.set(Calendar.SECOND, anchor.get(Calendar.SECOND))
                target.set(Calendar.MILLISECOND, anchor.get(Calendar.MILLISECOND))
                target.timeInMillis
            }
            else -> from.apply { add(Calendar.MONTH, step) }.timeInMillis
        }
    }
}
