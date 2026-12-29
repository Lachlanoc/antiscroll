package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.storage.RoomStatsRepository
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Against the real database, because the days are worked out from the totals it returns. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WeekStatsTest {
    private val sydney = ZoneId.of("Australia/Sydney")

    /** A Wednesday. Clocks went forward on Sunday the 4th. */
    private val now = ZonedDateTime.of(2026, 10, 7, 15, 30, 0, 0, sydney)

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 10, day, hour, minute, 0, 0, sydney).toInstant().toEpochMilli()

    @Test
    fun `everything is counted on the day it happened`() = runBlocking {
        val repository = RoomStatsRepository(ApplicationProvider.getApplicationContext<Application>())
        with(repository) {
            recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, at(1, 0)) // The first moment of the week.
            recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, at(4, 23, 59))
            recordBlock(TargetApp.INSTAGRAM, SurfaceType.REELS, at(5, 0))
            recordAntiScroll(TargetApp.INSTAGRAM, AntiScrollOutcome.LEFT_APP, at(5, 12))
            recordAntiScroll(TargetApp.INSTAGRAM, AntiScrollOutcome.CONTINUED, at(7, 9))
            // From 23:40 on Monday to 00:30 on Tuesday.
            recordSessionDuration(TargetApp.INSTAGRAM, 50 * 60_000L, at(6, 0, 30))
        }

        val week = repository.observeWeek(now).first()

        assertThat(week.map { it.date }).containsExactlyElementsIn((1..7).map { LocalDate.of(2026, 10, it) }).inOrder()
        assertThat(week.map { it.blocks }).containsExactly(1, 0, 0, 1, 1, 0, 0).inOrder()
        assertThat(week[4].apps).containsExactly(DailyAppStats(TargetApp.INSTAGRAM, 1, 1, 1, 20 * 60_000L))
        assertThat(week[5].apps).containsExactly(DailyAppStats(TargetApp.INSTAGRAM, 0, 0, 0, 30 * 60_000L))
        assertThat(week[6].apps).containsExactly(DailyAppStats(TargetApp.INSTAGRAM, 0, 1, 0, 0L))
        assertThat(week.combined()).containsExactly(
            DailyAppStats(TargetApp.INSTAGRAM, 1, 2, 1, 50 * 60_000L),
            DailyAppStats(TargetApp.YOUTUBE, 2, 0, 0, 0L),
        ).inOrder()
        assertThat(week.combined()).isEqualTo(repository.observeStatsSince(at(1, 0)).first())
    }

    @Test
    fun `an event that arrives between two reads never gives a negative day`() {
        val before = DailyAppStats(TargetApp.TIKTOK, 2, 0, 0, 0L)
        val days = splitByDay(listOf(listOf(before), listOf(before.copy(blocksCount = 3))))
        assertThat(days.first()).isEmpty()
        assertThat(days.last().single().blocksCount).isEqualTo(3)
    }
}
