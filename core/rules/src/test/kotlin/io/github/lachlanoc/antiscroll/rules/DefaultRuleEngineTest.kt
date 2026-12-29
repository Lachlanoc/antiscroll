package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import org.junit.Test

class DefaultRuleEngineTest {
    private val reels = Fixtures.load("instagram/reels")
    private val explore = Fixtures.load("instagram/explore")
    private val home = Fixtures.load("instagram/home")
    private val back = RuleDecision.BlockAndGoBack(TargetApp.INSTAGRAM, SurfaceType.REELS, "Reels blocked by AntiScroll")
    private val toHome = back.copy(escalateToHome = true)

    private fun instagram() = EngineDriver(
        TargetApp.INSTAGRAM, settingsFor(TargetApp.INSTAGRAM, SurfaceType.REELS, SurfaceType.EXPLORE),
    )

    private fun assertAllowed(decision: RuleDecision) = assertThat(decision).isEqualTo(RuleDecision.Allow)

    @Test
    fun `default settings allow a blockable surface`() {
        assertAllowed(EngineDriver(TargetApp.INSTAGRAM, AntiScrollSettings()).content(0, reels))
    }

    @Test
    fun `apps that are not supported are allowed`() {
        val event = AccessibilityInputEvent.WindowContentChanged("com.android.settings", 0, reels)

        assertAllowed(instagram().send(event))
    }

    @Test
    fun `blocking follows the app's schedule across midnight`() {
        val bedtime = ScheduleProfile("bed", "Bedtime", windows = listOf(TimeWindow(setOf(7), 22 * 60, 7 * 60)))
        val base = settingsFor(TargetApp.INSTAGRAM, SurfaceType.REELS)
        val config = base.appConfigs.getValue(TargetApp.INSTAGRAM).copy(scheduleId = "bed")
        val settings = base.copy(appConfigs = mapOf(TargetApp.INSTAGRAM to config), schedules = listOf(bedtime))
        val event = AccessibilityInputEvent.WindowContentChanged("com.instagram.android", 0, reels)

        assertThat(DefaultRuleEngine().evaluate(event, settings, 1, 6 * 60)).isEqualTo(back)
        assertAllowed(DefaultRuleEngine().evaluate(event, settings, 1, 7 * 60))

        // A deleted schedule must not silently stop blocking.
        val orphaned = settings.copy(schedules = emptyList())
        assertThat(DefaultRuleEngine().evaluate(event, orphaned, 1, 7 * 60)).isEqualTo(back)
    }

    // --- Region covers ---

    @Test
    fun `a cover is repeated while its surface shows, also without a snapshot`() {
        val driver = instagram()
        val cover = driver.content(0, explore)
        assertThat(cover).isInstanceOf(RuleDecision.CoverRegion::class.java)

        for (at in 1L..20L) {
            assertThat(driver.content(at * 100, explore)).isEqualTo(cover)
            assertThat(driver.content(at * 100 + 10, null)).isEqualTo(cover)
            assertThat(driver.scroll(at * 100 + 20)).isEqualTo(cover)
        }
        assertAllowed(driver.window(5_000, Fixtures.load("instagram/search")))
        assertAllowed(driver.content(5_100, null))
    }

    // --- Loop protection ---

    @Test
    fun `the third attempt goes home and is followed by a cooldown`() {
        val driver = instagram()
        assertThat(driver.content(0, reels)).isEqualTo(back)
        assertThat(driver.content(500, reels)).isEqualTo(back)
        assertThat(driver.content(1_000, reels)).isEqualTo(toHome)

        assertAllowed(driver.content(1_001, reels))
        assertAllowed(driver.content(1_999, reels))
        assertThat(driver.content(2_000, reels)).isEqualTo(back)
    }

    @Test
    fun `events while an attempt settles are allowed and not counted`() {
        val driver = instagram()
        assertThat(driver.content(0, reels)).isEqualTo(back)
        for (at in 10L..490L step 10) assertAllowed(driver.content(at, reels))

        // Only the second attempt, so not yet Home.
        assertThat(driver.content(500, reels)).isEqualTo(back)
        for (at in 510L..990L step 10) assertAllowed(driver.scroll(at, deltaY = 50, root = reels))
        assertThat(driver.content(1_000, reels)).isEqualTo(toHome)
    }

    @Test
    fun `a slow loop that passes through another tab still ends`() {
        val driver = instagram()
        assertThat(driver.content(0, reels)).isEqualTo(back)
        assertAllowed(driver.content(400, home))
        assertThat(driver.content(900, reels)).isEqualTo(back)
        assertAllowed(driver.content(1_300, home))
        assertThat(driver.content(1_800, reels)).isEqualTo(toHome)
    }

    @Test
    fun `attempts far apart never escalate`() {
        val driver = instagram()
        repeat(5) { assertThat(driver.content(it * 2_000L, reels)).isEqualTo(back) }
    }

    @Test
    fun `events without a snapshot make no attempts`() {
        val driver = instagram()
        assertThat(driver.content(0, reels)).isEqualTo(back)

        assertAllowed(driver.scroll(600, deltaY = 50))
        assertAllowed(driver.content(700, null))
        assertThat(driver.content(800, reels)).isEqualTo(back)
    }

    @Test
    fun `settling applies to one surface only`() {
        val driver = instagram()
        assertThat(driver.content(0, reels)).isEqualTo(back)

        assertThat(driver.content(100, explore)).isInstanceOf(RuleDecision.CoverRegion::class.java)
    }

    @Test
    fun `tab switches count as attempts`() {
        val driver = EngineDriver(TargetApp.X_TWITTER, settingsFor(TargetApp.X_TWITTER, SurfaceType.FOR_YOU))
        val forYou = Fixtures.load("x/for_you")

        assertThat(driver.content(0, forYou)).isInstanceOf(RuleDecision.SwitchTab::class.java)
        assertAllowed(driver.content(300, forYou))
        assertThat(driver.content(600, forYou)).isInstanceOf(RuleDecision.SwitchTab::class.java)
        assertThat(driver.content(1_200, forYou)).isEqualTo(
            RuleDecision.BlockAndGoBack(
                TargetApp.X_TWITTER, SurfaceType.FOR_YOU, "For You blocked by AntiScroll", escalateToHome = true,
            ),
        )
    }

    // --- Pauses ---

    @Test
    fun `global and per-app pauses allow screens until expiry and then block again`() {
        val engine = DefaultRuleEngine()
        val igConfig = settingsFor(TargetApp.INSTAGRAM, SurfaceType.REELS).appConfigs.getValue(TargetApp.INSTAGRAM)
        val ytConfig = settingsFor(TargetApp.YOUTUBE, SurfaceType.SHORTS).appConfigs.getValue(TargetApp.YOUTUBE)
        val base = AntiScrollSettings(appConfigs = mapOf(TargetApp.INSTAGRAM to igConfig, TargetApp.YOUTUBE to ytConfig))
        val igEvent = AccessibilityInputEvent.WindowContentChanged("com.instagram.android", 10L, reels)
        val ytEvent = AccessibilityInputEvent.WindowContentChanged("com.google.android.youtube", 10L, Fixtures.load("youtube/shorts"))

        val appPaused = base.copy(pauseState = PauseState(appPausedUntilMillis = mapOf(TargetApp.INSTAGRAM to 60_000L)))
        assertAllowed(engine.evaluate(igEvent, appPaused, 1, 600, nowWallMillis = 59_999L))
        assertThat(engine.evaluate(ytEvent, appPaused, 1, 600, nowWallMillis = 59_999L))
            .isInstanceOf(RuleDecision.BlockAndGoBack::class.java)
        assertThat(engine.evaluate(igEvent, appPaused, 1, 600, nowWallMillis = 60_000L)).isEqualTo(back)

        val globalPaused = base.copy(pauseState = PauseState(globalPausedUntilMillis = 180_000L))
        assertAllowed(engine.evaluate(igEvent, globalPaused, 1, 600, nowWallMillis = 179_999L))
        assertAllowed(engine.evaluate(ytEvent, globalPaused, 1, 600, nowWallMillis = 179_999L))
        assertThat(engine.evaluate(igEvent, globalPaused, 1, 600, nowWallMillis = 180_000L)).isEqualTo(back)
    }
}
