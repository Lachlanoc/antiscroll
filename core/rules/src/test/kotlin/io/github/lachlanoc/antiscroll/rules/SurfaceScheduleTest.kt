package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.RuleDecision.ShowAntiScrollOverlay
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import org.junit.Test

/** Surfaces of one app that are blocked at different times (SPEC section 6). */
class SurfaceScheduleTest {
    private val reels = Fixtures.load("instagram/reels")
    private val home = Fixtures.load("instagram/home")
    private val everyDay = (1..7).toSet()
    private val mornings = ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow(everyDay, at(7), at(9))))
    private val sundayNight = ScheduleProfile("night", "Night", windows = listOf(TimeWindow(setOf(7), at(22), at(7))))
    private val never = ScheduleProfile("never", "Never")
    private val eagerAntiScroll = AntiScrollConfig(scrollBurstThreshold = 1)

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    private fun driver(
        app: TargetApp,
        vararg surfaces: SurfaceType,
        antiScroll: Boolean = false,
        change: AppRuleConfig.() -> AppRuleConfig,
    ): EngineDriver {
        val base = settingsFor(app, *surfaces, antiScroll = antiScroll, antiScrollConfig = eagerAntiScroll)
        return EngineDriver(
            app,
            base.copy(
                appConfigs = mapOf(app to base.appConfigs.getValue(app).change()),
                schedules = listOf(ScheduleProfile.ALWAYS_ON, mornings, sundayNight, never),
            ),
        )
    }

    /** Reels always, the home feed from 7:00 to 9:00. */
    private fun homeFeedInTheMorning() = driver(TargetApp.INSTAGRAM, SurfaceType.REELS, SurfaceType.HOME_FEED) {
        copy(surfaceScheduleIds = mapOf(SurfaceType.HOME_FEED to "mornings"))
    }

    private fun blockedSurface(decision: RuleDecision): SurfaceType? = when (decision) {
        is RuleDecision.BlockAndGoBack -> decision.surface
        is RuleDecision.CoverRegion -> decision.surface
        is RuleDecision.ShowFullBlockOverlay -> decision.surface
        else -> null
    }

    @Test
    fun `reels are always blocked and the home feed only from 7 to 9`() {
        val isHomeBlocked = mapOf(at(6, 59) to false, at(7) to true, at(8, 59) to true, at(9) to false)
        for ((minute, isBlocked) in isHomeBlocked) {
            val onHome = homeFeedInTheMorning().apply { minuteOfDay = minute }.content(0, home)
            val onReels = homeFeedInTheMorning().apply { minuteOfDay = minute }.content(0, reels)

            assertWithMessage("home at $minute").that(blockedSurface(onHome))
                .isEqualTo(SurfaceType.HOME_FEED.takeIf { isBlocked })
            assertWithMessage("home at $minute").that(onHome == RuleDecision.Allow).isEqualTo(!isBlocked)
            assertWithMessage("reels at $minute").that(blockedSurface(onReels)).isEqualTo(SurfaceType.REELS)
        }
    }

    @Test
    fun `a cover goes away with the first event after its schedule ends, also without a snapshot`() {
        val driver = homeFeedInTheMorning().apply { minuteOfDay = at(8, 59) }
        assertThat(driver.content(0, home)).isInstanceOf(RuleDecision.CoverRegion::class.java)

        driver.minuteOfDay = at(9)

        assertThat(driver.content(1_000, null)).isEqualTo(RuleDecision.Allow)
    }

    @Test
    fun `a surface without its own schedule follows the app, including overnight`() {
        fun blocked(day: Int, minute: Int): SurfaceType? {
            val driver = driver(TargetApp.INSTAGRAM, SurfaceType.REELS, SurfaceType.HOME_FEED) {
                copy(scheduleId = "night", surfaceScheduleIds = mapOf(SurfaceType.HOME_FEED to "mornings"))
            }
            driver.dayOfWeek = day
            driver.minuteOfDay = minute
            return blockedSurface(driver.content(0, reels))
        }

        assertThat(blocked(day = 7, at(21, 59))).isNull()
        assertThat(blocked(day = 7, at(22))).isEqualTo(SurfaceType.REELS)
        assertThat(blocked(day = 1, at(6, 59))).isEqualTo(SurfaceType.REELS)
        assertThat(blocked(day = 1, at(7))).isNull() // Only the home feed is blocked now.
        assertThat(blocked(day = 1, at(22))).isNull()
    }

    @Test
    fun `a surface whose schedule was deleted is always blocked`() {
        val driver = driver(TargetApp.INSTAGRAM, SurfaceType.REELS) {
            copy(scheduleId = "never", surfaceScheduleIds = mapOf(SurfaceType.REELS to "deleted"))
        }

        assertThat(blockedSurface(driver.content(0, reels))).isEqualTo(SurfaceType.REELS)
    }

    @Test
    fun `a schedule does not block a surface that is switched off`() {
        val driver = driver(TargetApp.INSTAGRAM, SurfaceType.REELS) {
            copy(surfaceScheduleIds = mapOf(SurfaceType.HOME_FEED to ScheduleProfile.ALWAYS_ON_ID))
        }

        assertThat(driver.content(0, home)).isEqualTo(RuleDecision.Allow)
    }

    @Test
    fun `anti-scroll works while no surface is on schedule`() {
        val driver = driver(TargetApp.INSTAGRAM, SurfaceType.REELS, antiScroll = true) {
            copy(surfaceScheduleIds = mapOf(SurfaceType.REELS to "never"))
        }

        assertThat(driver.content(0, reels)).isEqualTo(RuleDecision.Allow)
        assertThat(driver.scroll(1_000, deltaY = 100)).isInstanceOf(ShowAntiScrollOverlay::class.java)
    }

    @Test
    fun `anti-scroll follows the app's schedule, not that of a surface`() {
        val driver = driver(TargetApp.INSTAGRAM, SurfaceType.REELS, antiScroll = true) {
            copy(scheduleId = "mornings", surfaceScheduleIds = mapOf(SurfaceType.REELS to ScheduleProfile.ALWAYS_ON_ID))
        }

        driver.minuteOfDay = at(9)
        assertThat(driver.scroll(0, deltaY = 100)).isEqualTo(RuleDecision.Allow)
        assertThat(blockedSurface(driver.content(100, reels))).isEqualTo(SurfaceType.REELS)

        driver.minuteOfDay = at(8)
        driver.content(9_000, home) // Blocking goes before Anti-Scroll, so leave Reels first.
        assertThat(driver.scroll(10_000, deltaY = 100)).isInstanceOf(ShowAntiScrollOverlay::class.java)
    }

    @Test
    fun `TikTok can have anti-scroll while the app itself is off schedule`() {
        val driver = driver(TargetApp.TIKTOK, SurfaceType.FULL_APP, antiScroll = true) {
            copy(surfaceScheduleIds = mapOf(SurfaceType.FULL_APP to "mornings"))
        }

        driver.minuteOfDay = at(9)
        assertThat(driver.content(0, null)).isEqualTo(RuleDecision.Allow)
        assertThat(driver.scroll(1_000, deltaY = 100)).isInstanceOf(ShowAntiScrollOverlay::class.java)

        driver.minuteOfDay = at(8)
        assertThat(blockedSurface(driver.content(2_000, null))).isEqualTo(SurfaceType.FULL_APP)
    }

    @Test
    fun `a pause covers every surface, whatever its schedule`() {
        val driver = homeFeedInTheMorning().apply { minuteOfDay = at(8) }
        driver.settings = driver.settings.copy(
            pauseState = PauseState(appPausedUntilMillis = mapOf(TargetApp.INSTAGRAM to Long.MAX_VALUE)),
        )

        assertThat(driver.content(0, home)).isEqualTo(RuleDecision.Allow)
        assertThat(driver.content(1_000, reels)).isEqualTo(RuleDecision.Allow)
    }

    @Test
    fun `the visit is forgotten only when nothing at all is on schedule`() {
        fun thirdAttempt(reelsOnly: Boolean): RuleDecision {
            val surfaces = if (reelsOnly) arrayOf(SurfaceType.REELS) else arrayOf(SurfaceType.REELS, SurfaceType.EXPLORE)
            val driver = driver(TargetApp.INSTAGRAM, *surfaces) {
                copy(surfaceScheduleIds = mapOf(SurfaceType.REELS to "mornings"))
            }
            driver.minuteOfDay = at(8)
            driver.content(0, reels)
            driver.content(500, reels)
            driver.minuteOfDay = at(9)
            assertThat(driver.content(600, reels)).isEqualTo(RuleDecision.Allow)
            driver.minuteOfDay = at(8)
            return driver.content(1_000, reels)
        }

        assertThat((thirdAttempt(reelsOnly = true) as RuleDecision.BlockAndGoBack).escalateToHome).isFalse()
        assertThat((thirdAttempt(reelsOnly = false) as RuleDecision.BlockAndGoBack).escalateToHome).isTrue()
    }
}
