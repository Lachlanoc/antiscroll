package io.github.lachlanoc.antiscroll.ui

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.rules.rulesOnSchedule
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Test

class HomeStatusTest {
    /** A Monday. */
    private val noon = ZonedDateTime.of(2026, 1, 5, 12, 0, 0, 0, ZoneId.of("Australia/Sydney"))
    private val work = ScheduleProfile("work", "Work", windows = listOf(TimeWindow(setOf(1), 540, 1020)))
    private val nowMillis = noon.toInstant().toEpochMilli()

    private val twoApps = AntiScrollSettings()
        .withSchedule(work)
        .withApp(TargetApp.INSTAGRAM) { it.copy(enabled = true, scheduleId = "work") }
        .withApp(TargetApp.TIKTOK) { it.copy(enabled = true) }

    private fun status(settings: AntiScrollSettings, at: ZonedDateTime = noon, running: Boolean = true) =
        homeStatus(settings, running, at)

    @Test
    fun `nothing else matters while the service is not running`() {
        assertThat(status(twoApps, running = false)).isEqualTo(HomeStatus.NotRunning)
    }

    @Test
    fun `apps count only during their schedule`() {
        assertThat(status(twoApps)).isEqualTo(HomeStatus.Blocking(2))
        assertThat(status(twoApps, at = noon.withHour(20))).isEqualTo(HomeStatus.Blocking(1))

        val onlyScheduled = twoApps.withApp(TargetApp.TIKTOK) { it.copy(enabled = false) }
        assertThat(status(onlyScheduled, at = noon.withHour(20))).isEqualTo(HomeStatus.NothingActive)
    }

    @Test
    fun `a surface with its own schedule counts only during that`() {
        val mornings = ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow((1..7).toSet(), 420, 540)))
        val reelsAlways = AntiScrollSettings().withSchedule(mornings).withApp(TargetApp.INSTAGRAM) {
            it.copy(enabled = true, blockedSurfaces = setOf(SurfaceType.REELS, SurfaceType.HOME_FEED))
                .withSurfaceSchedule(SurfaceType.HOME_FEED, "mornings")
        }
        val instagram = reelsAlways.configFor(TargetApp.INSTAGRAM)
        fun blockedAt(hour: Int, minute: Int) =
            reelsAlways.surfacesOnSchedule(instagram, noon.withHour(hour).withMinute(minute))

        assertThat(blockedAt(6, 59)).containsExactly(SurfaceType.REELS)
        assertThat(blockedAt(7, 0)).containsExactly(SurfaceType.REELS, SurfaceType.HOME_FEED)
        assertThat(blockedAt(8, 59)).containsExactly(SurfaceType.REELS, SurfaceType.HOME_FEED)
        assertThat(blockedAt(9, 0)).containsExactly(SurfaceType.REELS)

        val onlyMornings = reelsAlways.withApp(TargetApp.INSTAGRAM) { it.copy(blockedSurfaces = setOf(SurfaceType.HOME_FEED)) }
        assertThat(status(onlyMornings, at = noon.withHour(8))).isEqualTo(HomeStatus.Blocking(1))
        assertThat(status(onlyMornings)).isEqualTo(HomeStatus.NothingActive)
        val withAntiScroll = onlyMornings.withApp(TargetApp.INSTAGRAM) { it.copy(antiScrollEnabled = true) }
        assertThat(status(withAntiScroll)).isEqualTo(HomeStatus.Watching(1))
    }

    @Test
    fun `what the screens call blocked is what the engine applies, at every minute of the week`() {
        val settings = AntiScrollSettings()
            .withSchedule(ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow((1..7).toSet(), 420, 540))))
            .withSchedule(ScheduleProfile("night", "Night", windows = listOf(TimeWindow(setOf(5, 7), 1320, 420))))
            .withApp(TargetApp.INSTAGRAM) {
                it.copy(
                    enabled = true,
                    blockedSurfaces = setOf(SurfaceType.REELS, SurfaceType.EXPLORE, SurfaceType.HOME_FEED),
                    antiScrollEnabled = true,
                    scheduleId = "night",
                    surfaceScheduleIds = mapOf(SurfaceType.EXPLORE to "deleted", SurfaceType.HOME_FEED to "mornings"),
                )
            }
        val config = settings.configFor(TargetApp.INSTAGRAM)
        for (minute in 0L until 7 * 24 * 60) {
            val at = noon.plusMinutes(minute)
            val applied = settings.rulesOnSchedule(TargetApp.INSTAGRAM, at.dayOfWeek.value, at.hour * 60 + at.minute)
            assertThat(settings.surfacesOnSchedule(config, at)).isEqualTo(applied?.blockedSurfaces.orEmpty())
            assertThat(settings.isAntiScrollOnSchedule(config, at)).isEqualTo(applied?.antiScrollEnabled == true)
        }
    }

    @Test
    fun `paused apps do not count`() {
        assertThat(status(twoApps.withPause(TargetApp.TIKTOK, 5, nowMillis))).isEqualTo(HomeStatus.Blocking(1))
        val global = twoApps.withPause(null, 5, nowMillis)
        assertThat(status(global)).isEqualTo(HomeStatus.Paused)
        assertThat(status(global, at = noon.plusMinutes(5))).isEqualTo(HomeStatus.Blocking(2))
    }

    @Test
    fun `an app with nothing chosen does not count`() {
        assertThat(status(AntiScrollSettings())).isEqualTo(HomeStatus.NothingChosen)
        val empty = AntiScrollSettings()
            .withApp(TargetApp.YOUTUBE) { it.copy(enabled = true, blockedSurfaces = emptySet()) }
        assertThat(status(empty)).isEqualTo(HomeStatus.NothingChosen)

        val watching = empty.withApp(TargetApp.YOUTUBE) { it.copy(antiScrollEnabled = true) }
        assertThat(status(watching)).isEqualTo(HomeStatus.Watching(1))
    }

    @Test
    fun `the length of a pause is taken from the preset that fits`() {
        assertThat(likelyPauseMillis(180_000, listOf(1, 3, 5))).isEqualTo(180_000)
        assertThat(likelyPauseMillis(61_000, listOf(5, 1, 3))).isEqualTo(180_000)
        assertThat(likelyPauseMillis(600_000, listOf(1, 3, 5))).isEqualTo(600_000)
    }
}
