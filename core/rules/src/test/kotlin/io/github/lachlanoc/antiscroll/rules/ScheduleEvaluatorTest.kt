package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TimeWindow
import org.junit.Test

class ScheduleEvaluatorTest {
    private val monday = 1
    private val tuesday = 2
    private val sunday = 7

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute
    private fun profile(vararg windows: TimeWindow) = ScheduleProfile("custom", "Custom", windows = windows.toList())
    private fun overnight(vararg days: Int) = TimeWindow(days.toSet(), at(22), at(7))

    @Test
    fun `always on is always active and an empty custom schedule never is`() {
        assertThat(ScheduleEvaluator.isActive(ScheduleProfile.ALWAYS_ON, sunday, at(3))).isTrue()
        assertThat(ScheduleEvaluator.isActive(profile(), sunday, at(3))).isFalse()
    }

    @Test
    fun `a daytime window includes its start and excludes its end`() {
        val work = profile(TimeWindow(setOf(monday), at(9), at(17)))

        assertThat(ScheduleEvaluator.isActive(work, monday, at(8, 59))).isFalse()
        assertThat(ScheduleEvaluator.isActive(work, monday, at(9))).isTrue()
        assertThat(ScheduleEvaluator.isActive(work, monday, at(16, 59))).isTrue()
        assertThat(ScheduleEvaluator.isActive(work, monday, at(17))).isFalse()
        assertThat(ScheduleEvaluator.isActive(work, tuesday, at(12))).isFalse()
    }

    @Test
    fun `an overnight window runs from Sunday into Monday`() {
        val bedtime = profile(overnight(sunday))

        assertThat(ScheduleEvaluator.isActive(bedtime, sunday, at(21, 59))).isFalse()
        assertThat(ScheduleEvaluator.isActive(bedtime, sunday, at(22))).isTrue()
        assertThat(ScheduleEvaluator.isActive(bedtime, monday, at(0))).isTrue()
        assertThat(ScheduleEvaluator.isActive(bedtime, monday, at(6))).isTrue()
        assertThat(ScheduleEvaluator.isActive(bedtime, monday, at(7))).isFalse()
        assertThat(ScheduleEvaluator.isActive(bedtime, monday, at(22))).isFalse()
    }

    @Test
    fun `an overnight window does not cover the morning of its own start day`() {
        val bedtime = profile(overnight(monday))

        assertThat(ScheduleEvaluator.isActive(bedtime, monday, at(6))).isFalse()
        assertThat(ScheduleEvaluator.isActive(bedtime, monday, at(23))).isTrue()
        assertThat(ScheduleEvaluator.isActive(bedtime, tuesday, at(6))).isTrue()
    }

    @Test
    fun `equal start and end times mean 24 hours`() {
        val day = profile(TimeWindow(setOf(monday), at(9), at(9)))

        assertThat(ScheduleEvaluator.isActive(day, monday, at(8, 59))).isFalse()
        assertThat(ScheduleEvaluator.isActive(day, monday, at(9))).isTrue()
        assertThat(ScheduleEvaluator.isActive(day, tuesday, at(8, 59))).isTrue()
        assertThat(ScheduleEvaluator.isActive(day, tuesday, at(9))).isFalse()
    }

    @Test
    fun `any window of a profile is enough`() {
        val both = profile(TimeWindow(setOf(monday), at(9), at(10)), TimeWindow(setOf(monday), at(14), at(15)))

        assertThat(ScheduleEvaluator.isActive(both, monday, at(14, 30))).isTrue()
        assertThat(ScheduleEvaluator.isActive(both, monday, at(12))).isFalse()
    }
}
