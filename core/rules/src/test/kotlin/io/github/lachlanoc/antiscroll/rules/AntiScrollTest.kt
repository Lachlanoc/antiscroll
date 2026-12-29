package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.RuleDecision.ShowAntiScrollOverlay
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import org.junit.Test

class AntiScrollTest {
    private val app = TargetApp.YOUTUBE
    private val defaults = AntiScrollConfig()

    private fun driver(config: AntiScrollConfig = defaults) =
        EngineDriver(app, settingsFor(app, antiScroll = true, antiScrollConfig = config))

    /** Scrolls once per [interval] and returns the time of the first interruption, if any. */
    private fun EngineDriver.scrollEvery(interval: Long, from: Long, until: Long): Long? =
        (from until until step interval).firstOrNull { scroll(it, deltaY = 100) is ShowAntiScrollOverlay }

    @Test
    fun `the 20th burst within the window interrupts`() {
        assertThat(driver().scrollEvery(interval = 1_000, from = 0, until = 60_000)).isEqualTo(19_000)
    }

    @Test
    fun `the interruption carries the configured texts`() {
        val driver = driver(AntiScrollConfig(scrollBurstThreshold = 1, pauseCountdownSeconds = 7, customMessage = "Stop"))

        assertThat(driver.scroll(0, deltaY = 100))
            .isEqualTo(ShowAntiScrollOverlay(app, 7, "Stop", RecallPrompts.ALL.first()))
    }

    @Test
    fun `one long swipe counts once`() {
        val driver = driver(defaults.copy(scrollBurstThreshold = 2))
        for (at in 0L..5_000L step 16) assertThat(driver.scroll(at, deltaY = 30)).isEqualTo(RuleDecision.Allow)

        // 299ms after the last event is still the same swipe; 300ms is a new one.
        val last = 5_000L / 16 * 16
        assertThat(driver.scroll(last + 299, deltaY = 30)).isEqualTo(RuleDecision.Allow)
        assertThat(driver.scroll(last + 599, deltaY = 30)).isInstanceOf(ShowAntiScrollOverlay::class.java)
    }

    @Test
    fun `bursts leave the rolling window`() {
        // One every 5s is 18 or 19 per 90s, so only the 3-minute streak can interrupt.
        assertThat(driver().scrollEvery(interval = 5_000, from = 0, until = 300_000)).isEqualTo(180_000)
    }

    @Test
    fun `a pause of the inactivity limit resets the streak`() {
        assertThat(driver().scrollEvery(interval = 15_000, from = 0, until = 3_600_000)).isNull()
        assertThat(driver().scrollEvery(interval = 14_999, from = 0, until = 3_600_000)).isNotNull()
    }

    @Test
    fun `watching a video passively never interrupts`() {
        val driver = driver()
        val watch = Fixtures.load("youtube/watch")
        repeat(10) { driver.scroll(it * 1_000L, deltaY = 100) }

        for (at in 10_000L..3_600_000L step 1_000) {
            assertThat(driver.content(at, watch)).isEqualTo(RuleDecision.Allow)
            // A carousel that advances on its own.
            assertThat(driver.scroll(at + 500, deltaY = 0)).isEqualTo(RuleDecision.Allow)
        }
        assertThat(driver.scroll(3_700_000, deltaY = 100)).isEqualTo(RuleDecision.Allow)
    }

    private fun instagram() =
        EngineDriver(TargetApp.INSTAGRAM, settingsFor(TargetApp.INSTAGRAM, antiScroll = true, antiScrollConfig = defaults))

    private val inbox = Fixtures.load("instagram/home")
        .without("list", "news_tab", "title_logo", "action_bar_left_button", "action_bar_title_view")
        .selectingOnly { it.shortId() == "direct_tab" }

    @Test
    fun `scrolling in Instagram DMs never interrupts`() {
        for (screen in listOf(Fixtures.load("instagram/dm"), inbox)) {
            val driver = instagram()
            driver.window(0, screen)
            assertThat(driver.scrollEvery(1_000, from = 1_000, until = 600_000)).isNull()
        }
    }

    @Test
    fun `scrolling outside Instagram DMs still interrupts`() {
        val profileFromInbox = inbox.plus(node(id = "com.instagram.android:id/action_bar_button_back"))
        val screens = listOf("home", "explore", "reels", "dm_reel").map { Fixtures.load("instagram/$it") }
        for (screen in screens + profileFromInbox) {
            val driver = instagram()
            driver.window(0, screen)
            assertThat(driver.scrollEvery(1_000, from = 1_000, until = 60_000)).isEqualTo(20_000)
        }
    }

    @Test
    fun `a visit to Instagram DMs adds nothing to the count and does not clear it`() {
        val driver = instagram()
        driver.window(0, Fixtures.load("instagram/home"))
        assertThat(driver.scrollEvery(1_000, from = 1_000, until = 11_000)).isNull() // 10 bursts

        driver.window(11_000, Fixtures.load("instagram/dm"))
        assertThat(driver.scrollEvery(1_000, from = 12_000, until = 42_000)).isNull()

        driver.window(42_000, Fixtures.load("instagram/home"))
        assertThat(driver.scrollEvery(1_000, from = 43_000, until = 90_000)).isEqualTo(52_000)
    }

    @Test
    fun `scrolling starts over after an interruption`() {
        val driver = driver()
        assertThat(driver.scrollEvery(1_000, from = 0, until = 60_000)).isEqualTo(19_000)
        assertThat(driver.scrollEvery(1_000, from = 20_000, until = 60_000)).isEqualTo(39_000)
    }

    @Test
    fun `a snooze lasts its full time, also when the app is left, and then starts fresh`() {
        val driver = driver()
        driver.scrollEvery(1_000, from = 0, until = 20_000)
        driver.engine.recordAntiScrollSnooze(app, nowMillis = 30_000, durationSeconds = 120)
        driver.exit(40_000)

        assertThat(driver.scrollEvery(1_000, from = 41_000, until = 300_000)).isEqualTo(169_000)
    }

    @Test
    fun `a snooze applies to one app`() {
        val driver = driver()
        driver.engine.recordAntiScrollSnooze(TargetApp.TIKTOK, nowMillis = 0, durationSeconds = 120)

        assertThat(driver.scrollEvery(1_000, from = 0, until = 60_000)).isEqualTo(19_000)
    }

    @Test
    fun `leaving the app clears the count`() {
        val driver = driver()
        assertThat(driver.scrollEvery(1_000, from = 0, until = 19_000)).isNull()
        driver.exit(19_000)

        assertThat(driver.scroll(20_000, deltaY = 100)).isEqualTo(RuleDecision.Allow)
    }

    @Test
    fun `recall prompts rotate and can be turned off`() {
        val config = AntiScrollConfig(scrollBurstThreshold = 1)
        val driver = driver(config)
        val prompts = (0..RecallPrompts.ALL.size).map {
            (driver.scroll(it * 1_000L, deltaY = 100) as ShowAntiScrollOverlay).recallPrompt
        }
        assertThat(prompts).containsExactlyElementsIn(RecallPrompts.ALL + RecallPrompts.ALL.first()).inOrder()

        val quiet = driver(config.copy(showRecallPrompts = false))
        assertThat((quiet.scroll(0, deltaY = 100) as ShowAntiScrollOverlay).recallPrompt).isNull()
    }

    @Test
    fun `it needs its own toggle and gives way to blocking`() {
        val config = AntiScrollConfig(scrollBurstThreshold = 1)
        val off = EngineDriver(app, settingsFor(app, SurfaceType.SHORTS, antiScrollConfig = config))
        assertThat(off.scroll(0, deltaY = 100)).isEqualTo(RuleDecision.Allow)

        val both = EngineDriver(app, settingsFor(app, SurfaceType.SHORTS, antiScroll = true, antiScrollConfig = config))
        val shorts = Fixtures.load("youtube/shorts")
        assertThat(both.scroll(0, deltaY = 100, root = shorts)).isInstanceOf(RuleDecision.BlockAndGoBack::class.java)
        assertThat(both.scroll(100, deltaY = 100, root = shorts)).isEqualTo(RuleDecision.Allow)
    }
}
