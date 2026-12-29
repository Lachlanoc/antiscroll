package io.github.lachlanoc.antiscroll.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.rules.isActiveAt
import org.junit.Test

class WeekSpansTest {
    private fun schedule(vararg windows: TimeWindow) = ScheduleProfile("s", "S", windows = windows.toList())

    @Test
    fun `the chart agrees with the engine at every minute of the week`() {
        val schedules = listOf(
            ScheduleProfile.ALWAYS_ON,
            schedule(),
            schedule(TimeWindow(setOf(1, 2, 3, 4, 5), 540, 1020)),
            schedule(TimeWindow(setOf(7), 1320, 420)), // Sunday night into Monday
            schedule(TimeWindow(setOf(6), 0, 0)), // all day
            schedule(TimeWindow(setOf(3), 600, 600)), // 24 hours from 10:00
            schedule(TimeWindow(setOf(2), 1200, 0)), // until midnight exactly
            schedule(TimeWindow(setOf(1, 2), 540, 720), TimeWindow(setOf(1), 660, 900), TimeWindow(setOf(7), 1380, 600)),
        )
        for (schedule in schedules) {
            val week = weekSpans(schedule)
            for (day in 1..7) for (minute in 0 until 1440) {
                assertWithMessage("$schedule on day $day at minute $minute")
                    .that(week[day - 1].any { minute >= it.start && minute < it.end })
                    .isEqualTo(schedule.isActiveAt(day, minute))
            }
        }
    }

    @Test
    fun `overlapping and touching windows are joined`() {
        val week = weekSpans(schedule(TimeWindow(setOf(1), 540, 720), TimeWindow(setOf(1), 600, 900), TimeWindow(setOf(1), 900, 960)))
        assertThat(week[0]).containsExactly(DaySpan(540, 960))
        assertThat(week[1]).isEmpty()
    }
}
