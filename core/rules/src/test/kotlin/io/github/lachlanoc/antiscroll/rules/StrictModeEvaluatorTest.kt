package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.PauseConfig
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import org.junit.Test

class StrictModeEvaluatorTest {
    private val weekdays = (1..5).toSet()
    private val work = ScheduleProfile("work", "Work", windows = listOf(TimeWindow(weekdays, 9 * 60, 17 * 60)))
    private val bedtime = ScheduleProfile("bed", "Bedtime", windows = listOf(TimeWindow(weekdays, 22 * 60, 7 * 60)))
    private val strict = AntiScrollSettings(
        appConfigs = mapOf(
            TargetApp.INSTAGRAM to AppRuleConfig(
                TargetApp.INSTAGRAM,
                enabled = true,
                blockedSurfaces = setOf(SurfaceType.REELS, SurfaceType.EXPLORE),
                scheduleId = "work",
                antiScrollEnabled = true,
            ),
            TargetApp.LINKEDIN to AppRuleConfig(TargetApp.LINKEDIN, blockedSurfaces = setOf(SurfaceType.VIDEO)),
        ),
        schedules = listOf(ScheduleProfile.ALWAYS_ON, work, bedtime),
        strictMode = StrictModeConfig(enabled = true, frictionMode = FrictionMode.COUNTDOWN_AND_PHRASE, customPhrase = "I choose this"),
    )

    private fun edit(app: TargetApp, change: AppRuleConfig.() -> AppRuleConfig) =
        strict.copy(appConfigs = strict.appConfigs + (app to strict.appConfigs.getValue(app).change()))

    private fun instagram(change: AppRuleConfig.() -> AppRuleConfig) = edit(TargetApp.INSTAGRAM, change)
    private fun gate(change: StrictModeConfig.() -> StrictModeConfig) = strict.copy(strictMode = strict.strictMode.change())
    private fun antiScroll(change: AntiScrollConfig.() -> AntiScrollConfig) =
        strict.copy(antiScroll = strict.antiScroll.change())

    private fun workWindows(vararg windows: TimeWindow) =
        strict.copy(schedules = listOf(ScheduleProfile.ALWAYS_ON, work.copy(windows = windows.toList()), bedtime))

    private val weaker = mapOf(
        "strict mode off" to gate { copy(enabled = false) },
        "shorter countdown" to gate { copy(countdownSeconds = 59) },
        "countdown dropped" to gate { copy(frictionMode = FrictionMode.PHRASE_ONLY) },
        "phrase dropped" to gate { copy(frictionMode = FrictionMode.COUNTDOWN_ONLY) },
        "shorter phrase" to gate { copy(customPhrase = "a") },
        "same length but trivial phrase" to gate { copy(customPhrase = "a".repeat("I choose this".length)) },
        "longer but trivial phrase" to gate { copy(customPhrase = "a".repeat(100)) },
        "custom phrase removed" to gate { copy(customPhrase = null) },
        "app off" to instagram { copy(enabled = false) },
        "app removed" to strict.copy(appConfigs = strict.appConfigs - TargetApp.INSTAGRAM),
        "surface off" to instagram { copy(blockedSurfaces = setOf(SurfaceType.REELS)) },
        "surface swapped" to instagram { copy(blockedSurfaces = setOf(SurfaceType.REELS, SurfaceType.HOME_FEED)) },
        "one-video exception on" to instagram { copy(allowSingleItemFromDmOrLink = true) },
        "anti-scroll off" to instagram { copy(antiScrollEnabled = false) },
        "other schedule" to instagram { copy(scheduleId = "bed") },
        "schedule ends earlier" to workWindows(TimeWindow(weekdays, 9 * 60, 17 * 60 - 1)),
        "schedule loses a day" to workWindows(TimeWindow(setOf(1, 2, 3, 4), 9 * 60, 17 * 60)),
        "schedule shifted" to workWindows(TimeWindow(weekdays, 10 * 60, 18 * 60)),
        "schedule emptied" to workWindows(),
        "more bursts" to antiScroll { copy(scrollBurstThreshold = 21) },
        "shorter window" to antiScroll { copy(rollingWindowSeconds = 89) },
        "longer streak" to antiScroll { copy(continuousScrollSeconds = 181) },
        "faster streak reset" to antiScroll { copy(inactivityResetSeconds = 14) },
        "shorter pause" to antiScroll { copy(pauseCountdownSeconds = 9) },
        "longer snooze" to antiScroll { copy(snoozeDurationSeconds = 121) },
        "tighter and weaker at once" to antiScroll { copy(scrollBurstThreshold = 5, pauseCountdownSeconds = 5) },
    )

    private val notWeaker = mapOf(
        "unchanged" to strict,
        "longer countdown" to gate { copy(countdownSeconds = 180) },
        "phrase with outer spaces" to gate { copy(customPhrase = " I choose this ") },
        "surface on" to instagram { copy(blockedSurfaces = blockedSurfaces + SurfaceType.HOME_FEED) },
        "app on" to edit(TargetApp.LINKEDIN) { copy(enabled = true, antiScrollEnabled = true) },
        "rules of a disabled app" to edit(TargetApp.LINKEDIN) { copy(blockedSurfaces = emptySet()) },
        "always on" to instagram { copy(scheduleId = ScheduleProfile.ALWAYS_ON_ID) },
        // The app falls back to Always On.
        "schedule deleted" to strict.copy(schedules = listOf(ScheduleProfile.ALWAYS_ON)),
        "schedule longer" to workWindows(TimeWindow(weekdays, 8 * 60, 18 * 60)),
        "same hours in two windows" to
            workWindows(TimeWindow(weekdays, 12 * 60, 17 * 60), TimeWindow(weekdays, 9 * 60, 12 * 60)),
        "unused schedule emptied" to strict.copy(schedules = listOf(work, bedtime.copy(windows = emptyList()))),
        "stricter anti-scroll" to antiScroll {
            AntiScrollConfig(10, 120, 60, 30, 30, 60)
        },
        "texts and debug" to antiScroll { copy(customMessage = "Hi", showRecallPrompts = false) }
            .copy(fullAppBlockMessage = "No", debugDumpEnabled = true),
    )

    @Test
    fun `weakening changes need friction`() {
        for ((name, new) in weaker) {
            assertWithMessage(name).that(StrictModeEvaluator.requiresFriction(strict, new)).isTrue()
        }
    }

    @Test
    fun `tightening and neutral changes are instant`() {
        for ((name, new) in notWeaker) {
            assertWithMessage(name).that(StrictModeEvaluator.requiresFriction(strict, new)).isFalse()
        }
    }

    @Test
    fun `nothing needs friction while strict mode is off`() {
        val relaxed = gate { copy(enabled = false) }
        for ((name, new) in weaker + notWeaker) {
            assertWithMessage(name).that(StrictModeEvaluator.requiresFriction(relaxed, new)).isFalse()
        }
    }

    @Test
    fun `parts of the gate that are not in use can change freely`() {
        val countdownOnly = gate { copy(frictionMode = FrictionMode.COUNTDOWN_ONLY) }
        val changed = countdownOnly.copy(strictMode = countdownOnly.strictMode.copy(customPhrase = "a"))

        assertWithMessage("phrase").that(StrictModeEvaluator.requiresFriction(countdownOnly, changed)).isFalse()
    }

    @Test
    fun `replacing the built-in phrase needs friction in phrase-only mode`() {
        val builtIn = gate { copy(frictionMode = FrictionMode.PHRASE_ONLY, customPhrase = null) }
        val custom = builtIn.copy(strictMode = builtIn.strictMode.copy(customPhrase = "a".repeat(100)))

        assertWithMessage("built-in to custom").that(StrictModeEvaluator.requiresFriction(builtIn, custom)).isTrue()
    }

    @Test
    fun `leaving always on needs friction`() {
        val alwaysOn = instagram { copy(scheduleId = ScheduleProfile.ALWAYS_ON_ID) }

        assertWithMessage("always on to work").that(StrictModeEvaluator.requiresFriction(alwaysOn, strict)).isTrue()
    }

    // --- Schedules of single surfaces ---

    private fun surfaceSchedules(vararg ids: Pair<SurfaceType, String>, antiScroll: Boolean = false) =
        instagram { copy(surfaceScheduleIds = mapOf(*ids), antiScrollEnabled = antiScroll) }

    private fun assertFriction(name: String, old: AntiScrollSettings, new: AntiScrollSettings, isNeeded: Boolean) =
        assertWithMessage(name).that(StrictModeEvaluator.requiresFriction(old, new)).isEqualTo(isNeeded)

    @Test
    fun `moving a surface to a shorter schedule needs friction, a longer one does not`() {
        val short = ScheduleProfile("short", "Short", windows = listOf(TimeWindow(weekdays, 10 * 60, 11 * 60)))
        fun with(vararg ids: Pair<SurfaceType, String>) =
            surfaceSchedules(*ids).let { it.copy(schedules = it.schedules + short) }

        val followsApp = with()
        val onShort = with(SurfaceType.REELS to "short")
        val onAlwaysOn = with(SurfaceType.REELS to ScheduleProfile.ALWAYS_ON_ID)

        assertFriction("app's to short", followsApp, onShort, isNeeded = true)
        assertFriction("always on to short", onAlwaysOn, onShort, isNeeded = true)
        assertFriction("always on to the app's", onAlwaysOn, followsApp, isNeeded = true)
        assertFriction("other hours", followsApp, with(SurfaceType.REELS to "bed"), isNeeded = true)
        assertFriction("one longer, one shorter", followsApp,
            with(SurfaceType.REELS to ScheduleProfile.ALWAYS_ON_ID, SurfaceType.EXPLORE to "short"), isNeeded = true)

        assertFriction("short to the app's", onShort, followsApp, isNeeded = false)
        assertFriction("short to always on", onShort, onAlwaysOn, isNeeded = false)
        assertFriction("app's to always on", followsApp, onAlwaysOn, isNeeded = false)
        assertFriction("same hours, set explicitly", followsApp, with(SurfaceType.REELS to "work"), isNeeded = false)
    }

    @Test
    fun `editing the schedule of a surface counts like moving it`() {
        val old = surfaceSchedules(SurfaceType.REELS to "bed")
        fun bedtimeWith(vararg windows: TimeWindow) =
            old.copy(schedules = listOf(ScheduleProfile.ALWAYS_ON, work, bedtime.copy(windows = windows.toList())))

        assertFriction("shorter", old, bedtimeWith(TimeWindow(weekdays, 23 * 60, 7 * 60)), isNeeded = true)
        assertFriction("longer", old, bedtimeWith(TimeWindow(weekdays, 21 * 60, 7 * 60)), isNeeded = false)
        // The surface falls back to Always On.
        assertFriction("deleted", old, old.copy(schedules = listOf(ScheduleProfile.ALWAYS_ON, work)), isNeeded = false)
    }

    @Test
    fun `the schedule of a surface that was not blocked can change freely`() {
        val old = surfaceSchedules(SurfaceType.HOME_FEED to ScheduleProfile.ALWAYS_ON_ID)

        assertFriction("home feed", old, surfaceSchedules(SurfaceType.HOME_FEED to "bed"), isNeeded = false)
    }

    @Test
    fun `removing a blocked surface needs friction even if it had its own schedule`() {
        val old = surfaceSchedules(SurfaceType.REELS to "bed")
        val config = old.appConfigs.getValue(TargetApp.INSTAGRAM)
        val new = old.copy(
            appConfigs = old.appConfigs + (TargetApp.INSTAGRAM to config.copy(blockedSurfaces = setOf(SurfaceType.EXPLORE))),
        )

        assertFriction("reels off", old, new, isNeeded = true)
    }

    @Test
    fun `the app's own schedule matters to anti-scroll and to surfaces that follow it`() {
        val own = arrayOf(SurfaceType.REELS to "work", SurfaceType.EXPLORE to "work")
        fun onBedtime(settings: AntiScrollSettings): AntiScrollSettings {
            val config = settings.appConfigs.getValue(TargetApp.INSTAGRAM).copy(scheduleId = "bed")
            return settings.copy(appConfigs = settings.appConfigs + (TargetApp.INSTAGRAM to config))
        }

        val nothingFollows = surfaceSchedules(*own)
        assertFriction("nothing follows it", nothingFollows, onBedtime(nothingFollows), isNeeded = false)
        val antiScrollFollows = surfaceSchedules(*own, antiScroll = true)
        assertFriction("anti-scroll", antiScrollFollows, onBedtime(antiScrollFollows), isNeeded = true)
        val exploreFollows = surfaceSchedules(own.first())
        assertFriction("explore", exploreFollows, onBedtime(exploreFollows), isNeeded = true)
    }

    @Test
    fun `raising pause presets needs friction while lowering, reordering or quick pausing does not`() {
        assertWithMessage("raised preset")
            .that(StrictModeEvaluator.requiresFriction(strict, strict.copy(pauseConfig = PauseConfig(listOf(1, 3, 10)))))
            .isTrue()
        assertWithMessage("raised first preset")
            .that(StrictModeEvaluator.requiresFriction(strict, strict.copy(pauseConfig = PauseConfig(listOf(2, 3, 5)))))
            .isTrue()
        assertWithMessage("lowered preset")
            .that(StrictModeEvaluator.requiresFriction(strict, strict.copy(pauseConfig = PauseConfig(listOf(1, 2, 4)))))
            .isFalse()
        assertWithMessage("reordered presets")
            .that(StrictModeEvaluator.requiresFriction(strict, strict.copy(pauseConfig = PauseConfig(listOf(5, 3, 1)))))
            .isFalse()
        assertWithMessage("quick pause state")
            .that(StrictModeEvaluator.requiresFriction(strict, strict.copy(pauseState = PauseState(globalPausedUntilMillis = 60_000L))))
            .isFalse()
    }
}
