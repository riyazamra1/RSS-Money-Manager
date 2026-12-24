package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RecurringSchedulePreviewTest {
    private fun date(year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 30): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, minute, 0)
        }.timeInMillis

    private fun schedule(
        due: Long,
        frequency: String = "Daily",
        interval: Int = 1,
        endType: String = RecurringSpec.END_FOREVER,
        until: Long = 0L,
        show: Boolean = true
    ) = RecurringSchedule(
        description = "Rent",
        type = "Expense",
        totalMinor = 125000L,
        unitMinor = 125000L,
        category = "House",
        wallet = "Bank",
        frequency = frequency,
        nextDueDateMillis = due,
        interval = interval,
        endType = endType,
        untilMillis = until,
        memo = "Monthly rent",
        showFutureTransactions = show
    )

    @Test
    fun createsOnlyFutureVirtualRowsAndPreservesScheduleDetails() {
        val due = date(2026, Calendar.JANUARY, 1)
        val now = date(2026, Calendar.JANUARY, 1, 10)
        val previews = RecurringSchedulePreview.build(schedule(due), now, 3)

        assertEquals(3, previews.size)
        assertTrue(previews.all { it.id < 0L && it.date > now && it.recurring })
        assertEquals(date(2026, Calendar.JANUARY, 2), previews.first().date)
        assertEquals("Upcoming: Rent", previews.first().description)
        assertEquals("Monthly rent", previews.first().memo)
        assertEquals(125000L, previews.first().amount)
    }

    @Test
    fun respectsIntervalAndUntilDate() {
        val start = date(2026, Calendar.JANUARY, 1)
        val until = date(2026, Calendar.JANUARY, 8)
        val previews = RecurringSchedulePreview.build(
            schedule(start, interval = 2, endType = RecurringSpec.END_UNTIL, until = until),
            date(2026, Calendar.JANUARY, 1, 10),
            10
        )

        assertEquals(listOf(date(2026, Calendar.JANUARY, 3), date(2026, Calendar.JANUARY, 5), date(2026, Calendar.JANUARY, 7)), previews.map { it.date })
    }

    @Test
    fun doesNotCreatePreviewsWhenSwitchIsOffOrSchedulePaused() {
        val due = date(2026, Calendar.JANUARY, 1)
        assertTrue(RecurringSchedulePreview.build(schedule(due, show = false), due - 1, 5).isEmpty())
        val paused = schedule(due).apply { isActive = false }
        assertTrue(RecurringSchedulePreview.build(paused, due - 1, 5).isEmpty())
    }

    @Test
    fun honorsMonthlyEndOfMonthRule() {
        val due = date(2026, Calendar.JANUARY, 31)
        val item = schedule(due, frequency = "Monthly").apply {
            monthlyMode = RecurringSpec.MONTHLY_END_OF_MONTH
        }
        val previews = RecurringSchedulePreview.build(item, date(2026, Calendar.JANUARY, 31, 10), 2)
        val first = Calendar.getInstance().apply { timeInMillis = previews.first().date }
        assertEquals(Calendar.FEBRUARY, first.get(Calendar.MONTH))
        assertEquals(first.getActualMaximum(Calendar.DAY_OF_MONTH), first.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun weeklySelectedDaysAreRespected() {
        val due = date(2026, Calendar.JANUARY, 5) // Monday
        val item = schedule(due, frequency = "Weekly").apply {
            weeklyDaysCsv = "${Calendar.WEDNESDAY},${Calendar.FRIDAY}"
        }
        val previews = RecurringSchedulePreview.build(item, date(2026, Calendar.JANUARY, 5, 10), 2)
        assertEquals(date(2026, Calendar.JANUARY, 7), previews[0].date)
        assertEquals(date(2026, Calendar.JANUARY, 9), previews[1].date)
    }
}
