package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.UnavailableDebugSnapshotSource
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A plain [Application] keeps the real repositories, and their files, out of these tests. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppUiTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(HostActivityRule())
        .around(compose)

    private lateinit var repository: FakeSettingsRepository
    private lateinit var viewModel: MainViewModel

    private fun launch(
        settings: AntiScrollSettings = AntiScrollSettings(),
        stats: List<DailyAppStats> = emptyList(),
        debugSnapshots: DebugSnapshotSource = UnavailableDebugSnapshotSource,
    ) {
        repository = FakeSettingsRepository(settings)
        viewModel = MainViewModel(repository, FakeStatsRepository(stats))
        compose.setContent {
            AntiScrollTheme { AntiScrollApp(viewModel, debugSnapshots, welcomeNewUsers = false) }
        }
    }

    private fun strict(mode: FrictionMode) = AntiScrollSettings(
        strictMode = StrictModeConfig(true, mode, countdownSeconds = 15, customPhrase = "On purpose"),
    ).withApp(TargetApp.TIKTOK) { it.copy(enabled = true) }

    private fun openTab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()

    private fun openSection(title: String) {
        openTab("Settings")
        compose.onNode(hasText(title) and hasClickAction()).performScrollTo().performClick()
    }

    private fun switchFor(app: TargetApp) = compose.onNode(
        hasContentDescription(app.displayName) and isToggleable() and hasAnyAncestor(hasTestTag("app_${app.name}")),
    )

    private fun openApp(app: TargetApp) = compose.onNode(
        hasText(app.displayName) and hasAnyAncestor(hasTestTag("app_${app.name}")),
    ).performScrollTo().performClick()

    private fun goBack() = compose.onNodeWithContentDescription("Back").performClick()

    private fun onAppPage(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("app_page")))

    private fun passSeconds(seconds: Int) {
        compose.mainClock.advanceTimeBy(seconds * 1_000L + 100) // the extra lets the last tick be drawn
        compose.waitForIdle()
    }

    private fun anyViewKeepsScreenOn(): Boolean {
        fun View.check(): Boolean =
            keepScreenOn || (this is ViewGroup && (0 until childCount).any { getChildAt(it).check() })
        return compose.activity.window.decorView.check()
    }

    @Test
    fun `an app's page opens without switching the app on, and saves changes`() {
        launch()
        switchFor(TargetApp.INSTAGRAM).performScrollTo().performClick()
        switchFor(TargetApp.INSTAGRAM).assertIsOn()
        compose.onNodeWithTag("app_page").assertDoesNotExist()

        openApp(TargetApp.INSTAGRAM)
        onAppPage("Home feed").performScrollTo().assertIsOff().performClick()
        onAppPage("Explore").assertIsOn().performClick()
        onAppPage("Allow one video from a DM or link").performScrollTo().performClick()

        val config = repository.current.configFor(TargetApp.INSTAGRAM)
        assertThat(config.enabled).isTrue()
        assertThat(config.blockedSurfaces).containsExactly(SurfaceType.REELS, SurfaceType.HOME_FEED)
        assertThat(config.allowSingleItemFromDmOrLink).isFalse()
        goBack()

        // Opening the page of an app that is off leaves it off.
        openApp(TargetApp.YOUTUBE)
        onAppPage("YouTube is off, so nothing is blocked. These settings apply once you turn it on.").assertIsDisplayed()
        onAppPage("Shorts").assertIsOn()
        compose.onNodeWithTag("app_switch").assertIsOff().performClick()
        assertThat(repository.current.configFor(TargetApp.YOUTUBE).enabled).isTrue()
        goBack()
        switchFor(TargetApp.YOUTUBE).assertIsOn()
    }

    @Test
    fun `one surface can have its own schedule`() {
        val now = LocalDate.now().dayOfWeek.value
        val later = ScheduleProfile("later", "Later", windows = listOf(TimeWindow(setOf((now + 2) % 7 + 1), 420, 540)))
        launch(
            AntiScrollSettings().withSchedule(later).withApp(TargetApp.INSTAGRAM) {
                it.copy(enabled = true, blockedSurfaces = setOf(SurfaceType.REELS, SurfaceType.HOME_FEED))
            },
        )
        openApp(TargetApp.INSTAGRAM)
        compose.onAllNodesWithText("When: Always On").assertCountEquals(2) // Not for Explore, which is off.
        compose.onAllNodesWithText("When: Always On")[1].performScrollTo().performClick()
        compose.onNodeWithText("When to block Home feed").assertIsDisplayed()
        compose.onNode(hasText("Same as Instagram") and hasAnyAncestor(isDialog())).assertIsSelected()
        compose.onNode(hasText("Later") and hasAnyAncestor(isDialog())).performClick()

        fun config() = repository.current.configFor(TargetApp.INSTAGRAM)
        assertThat(config().surfaceScheduleIds).containsExactly(SurfaceType.HOME_FEED, "later")
        assertThat(config().scheduleId).isEqualTo(ScheduleProfile.ALWAYS_ON_ID)
        onAppPage("When: Later (not now)").performScrollTo().assertIsDisplayed()
        goBack()
        compose.onNodeWithText("Reels · Home feed: Later").assertExists()

        // Back to the app's schedule.
        openApp(TargetApp.INSTAGRAM)
        onAppPage("When: Later (not now)").performScrollTo().performClick()
        compose.onNode(hasText("Same as Instagram") and hasAnyAncestor(isDialog())).performClick()
        assertThat(config().surfaceScheduleIds).isEmpty()
        goBack()

        // With one surface, there is only the app's schedule.
        openApp(TargetApp.YOUTUBE)
        compose.onNodeWithText("When: Always On").assertDoesNotExist()
    }

    @Test
    fun `an app's page says when nothing is blocked right now`() {
        val notToday = ScheduleProfile(
            "later",
            "Later",
            windows = listOf(TimeWindow(setOf(LocalDate.now().plusDays(3).dayOfWeek.value), 540, 1020)),
        )
        launch(
            AntiScrollSettings()
                .withApp(TargetApp.TIKTOK) { it.copy(enabled = true) }
                .withSchedule(notToday)
                .withApp(TargetApp.YOUTUBE) { it.copy(enabled = true, scheduleId = "later") },
        )
        openApp(TargetApp.TIKTOK)
        onAppPage("Whole app").assertIsOn()
        onAppPage("3 min").performScrollTo().performClick()
        onAppPage("TikTok is paused").assertExists()
        onAppPage("Whole app").assertIsOn() // Still set, for when the pause is over.
        goBack()

        openApp(TargetApp.YOUTUBE)
        onAppPage("Outside its schedule right now, so nothing is blocked.").assertExists()
    }

    @Test
    fun `an app's schedule is picked on its page`() {
        launch(
            AntiScrollSettings()
                .withSchedule(ScheduleProfile("night", "Night", windows = listOf(TimeWindow(setOf(7), 1320, 420)))),
        )
        openApp(TargetApp.INSTAGRAM)
        onAppPage("Schedule").performScrollTo().performClick()
        compose.onNode(hasText("Night") and hasAnyAncestor(isDialog())).performClick()
        assertThat(repository.current.configFor(TargetApp.INSTAGRAM).scheduleId).isEqualTo("night")

        onAppPage("Night. For Anti-Scroll, and anything above without its own.").performScrollTo().performClick()
        compose.onNodeWithText("Manage schedules…").performClick()
        compose.onNodeWithText("New schedule").assertIsDisplayed()
    }

    @Test
    fun `the gate opens, counts down, and only then saves`() {
        launch(strict(FrictionMode.COUNTDOWN_ONLY))
        switchFor(TargetApp.TIKTOK).performScrollTo().performClick()

        compose.onNodeWithText("Make the change").assertIsNotEnabled()
        assertThat(anyViewKeepsScreenOn()).isTrue()
        passSeconds(14)
        compose.onNodeWithText("Make the change").assertIsNotEnabled()
        passSeconds(1)
        assertThat(anyViewKeepsScreenOn()).isFalse()
        assertThat(repository.current.configFor(TargetApp.TIKTOK).enabled).isTrue()

        compose.onNodeWithText("Make the change").assertIsEnabled().performClick()
        assertThat(repository.current.configFor(TargetApp.TIKTOK).enabled).isFalse()
        compose.onNodeWithText("Take a moment").assertDoesNotExist()
    }

    @Test
    fun `moving one surface to shorter hours passes the gate, and back does not`() {
        val mornings = ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow((1..7).toSet(), 420, 540)))
        launch(
            strict(FrictionMode.COUNTDOWN_ONLY).withSchedule(mornings).withApp(TargetApp.INSTAGRAM) {
                it.copy(enabled = true, blockedSurfaces = setOf(SurfaceType.REELS, SurfaceType.HOME_FEED))
            },
        )
        fun surfaceSchedules() = repository.current.configFor(TargetApp.INSTAGRAM).surfaceScheduleIds
        openApp(TargetApp.INSTAGRAM)
        compose.onAllNodesWithText("When: Always On")[0].performScrollTo().performClick()
        compose.onNode(hasText("Mornings") and hasAnyAncestor(isDialog())).performClick()

        compose.onNodeWithText("Make the change").assertIsNotEnabled()
        assertThat(surfaceSchedules()).isEmpty()
        passSeconds(15)
        compose.onNodeWithText("Make the change").performClick()
        assertThat(surfaceSchedules()).containsExactly(SurfaceType.REELS, "mornings")

        compose.onNode(hasText("When: Mornings", substring = true)).performScrollTo().performClick()
        compose.onNode(hasText("Same as Instagram") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Make the change").assertDoesNotExist()
        assertThat(surfaceSchedules()).isEmpty()
    }

    @Test
    fun `leaving the app restarts the countdown and does not count time away`() {
        launch(strict(FrictionMode.COUNTDOWN_ONLY))
        switchFor(TargetApp.TIKTOK).performScrollTo().performClick()
        passSeconds(10)
        compose.onNodeWithContentDescription("5 seconds left").assertIsDisplayed()

        for (state in listOf(Lifecycle.State.STARTED, Lifecycle.State.CREATED)) {
            compose.activityRule.scenario.moveToState(state)
            passSeconds(20)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            compose.onNodeWithContentDescription("15 seconds left").assertIsDisplayed()
            compose.onNodeWithText("Make the change").assertIsNotEnabled()
        }

        // Also once the timer has finished.
        passSeconds(15)
        compose.onNodeWithText("Make the change").assertIsEnabled()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Make the change").assertIsNotEnabled()
    }

    @Test
    fun `the phrase must be typed, not pasted`() {
        launch(strict(FrictionMode.PHRASE_ONLY))
        compose.activity.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("phrase", "On purpose"))
        switchFor(TargetApp.TIKTOK).performScrollTo().performClick()

        val input = compose.onNode(hasSetTextAction())
        input.performClick()
        input.performSemanticsAction(SemanticsActions.PasteText) // the system clipboard
        compose.onNodeWithText("Make the change").assertIsNotEnabled()
        input.performTextInput("On purpose") // a keyboard's own clipboard inserts it like this
        compose.onNodeWithText("Pasting is off. Type it out.").assertIsDisplayed()
        compose.onNodeWithText("Make the change").assertIsNotEnabled()

        "On purpose".forEach { input.performTextInput(it.toString()) }
        compose.onNodeWithText("Make the change").assertIsEnabled()
    }

    @Test
    fun `both asks for the phrase after the countdown`() {
        launch(strict(FrictionMode.COUNTDOWN_AND_PHRASE))
        switchFor(TargetApp.TIKTOK).performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        passSeconds(15)
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("Make the change").assertIsNotEnabled()
    }

    @Test
    fun `cancelling the gate returns a slider to its saved value`() {
        launch(strict(FrictionMode.COUNTDOWN_ONLY))
        openSection("Anti-Scroll")
        compose.onNodeWithContentDescription("Fast scrolling")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
        compose.onNodeWithText("Keep my protection").performClick()

        compose.onNodeWithText("20 swipes in 90 seconds").assertIsDisplayed()
        assertThat(repository.current.antiScroll.scrollBurstThreshold).isEqualTo(20)
    }

    @Test
    fun `a slider saves its new value`() {
        launch()
        openSection("Anti-Scroll")
        compose.onNodeWithContentDescription("Non-stop scrolling")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        assertThat(repository.current.antiScroll.continuousScrollSeconds).isEqualTo(300)
    }

    @Test
    fun `emptying the messages restores their defaults`() {
        val defaults = AntiScrollSettings()
        launch(
            defaults.copy(
                antiScroll = defaults.antiScroll.copy(customMessage = "Stop"),
                fullAppBlockMessage = "No",
            ),
        )
        openSection("Anti-Scroll")
        for (label in listOf("Break message", "Message when a whole app is blocked")) {
            compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement("")
            compose.onNodeWithText("Save").performScrollTo().performClick()
        }
        assertThat(repository.current).isEqualTo(defaults)
    }

    @Test
    fun `creating a schedule validates it, saves it and returns to the list`() {
        launch()
        openSection("Schedules")
        compose.onNodeWithText("New schedule").performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Enter a name.").assertExists()

        compose.onNode(hasSetTextAction()).performTextInput("Work")
        compose.onNodeWithContentDescription("Friday").performScrollTo().assertIsOn().performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()

        compose.onNodeWithText("New schedule").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Work").assertIsDisplayed()
        assertThat(repository.current.schedules.last().windows)
            .containsExactly(TimeWindow(setOf(1, 2, 3, 4), 540, 1020))
    }

    @Test
    fun `deleting a schedule closes the editor once the gate is passed`() {
        val night = ScheduleProfile("night", "Night", windows = listOf(TimeWindow(setOf(7), 1320, 420)))
        launch(
            strict(FrictionMode.COUNTDOWN_ONLY).withSchedule(night)
                .withApp(TargetApp.TIKTOK) { it.copy(scheduleId = "night") },
        )
        openSection("Schedules")
        compose.onNodeWithText("Night").performClick()
        compose.onNodeWithText("Runs overnight. The days are the ones it starts on.").assertExists()
        compose.onNodeWithText("Delete schedule").performScrollTo().performClick()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()

        // Deleting may count as weakening or not, depending on the evaluator.
        if (viewModel.pendingChange.value != null) {
            passSeconds(15)
            compose.onNodeWithText("Make the change").performClick()
        }
        compose.onNodeWithText("New schedule").performScrollTo().assertIsDisplayed()
        assertThat(repository.current.schedules).containsExactly(ScheduleProfile.ALWAYS_ON)
        assertThat(repository.current.configFor(TargetApp.TIKTOK).scheduleId).isEqualTo(ScheduleProfile.ALWAYS_ON_ID)
    }

    @Test
    fun `stats add up and can be cleared`() {
        launch(
            stats = listOf(
                DailyAppStats(TargetApp.INSTAGRAM, 5, 4, 3, 50 * 60_000L),
                DailyAppStats(TargetApp.TIKTOK, 2, 0, 0, 15 * 60_000L),
            ),
        )
        openTab("Stats")
        compose.onNodeWithText("7 feeds blocked today").assertIsDisplayed()
        compose.onNodeWithText("You left 3 of 4 times").assertExists()
        compose.onNodeWithText("About 1 h 5 min in watched apps").assertExists()

        // Another day, by its bar. Nothing happened then.
        val yesterday = LocalDate.now().minusDays(1).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        compose.onNodeWithContentDescription("$yesterday, 0 blocked").performClick()
        compose.onNodeWithText("No feeds blocked on $yesterday").assertIsDisplayed()
        compose.onNodeWithText("No Anti-Scroll pauses").assertExists()

        compose.onNodeWithText("All 7 days").performClick()
        compose.onNodeWithText("7 feeds blocked in 7 days").assertIsDisplayed()
        compose.onNodeWithText("You left 3 of 4 times").assertExists()

        compose.onNodeWithText("Clear all stats").performScrollTo().performClick()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("No feeds blocked in 7 days").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Nothing recorded yet for this period.").assertExists()
    }

    @Test
    fun `debug tools stay hidden until the version is tapped seven times`() {
        launch(debugSnapshots = FakeDebugSnapshotSource())
        openSection("Privacy and about")
        compose.onNodeWithText("Debug tools").assertDoesNotExist()
        repeat(7) { compose.onNodeWithText("Version").performScrollTo().performClick() }
        compose.onNodeWithText("Screen structure export").performScrollTo().performClick()
        assertThat(repository.current.debugDumpEnabled).isTrue()
    }

    @Test
    fun `debug tools are absent when snapshot capture is unavailable`() {
        launch(AntiScrollSettings(debugDumpEnabled = true), debugSnapshots = UnavailableDebugSnapshotSource)
        openSection("Privacy and about")
        compose.onNodeWithText("Debug tools").assertDoesNotExist()
        repeat(7) { compose.onNodeWithText("Version").performScrollTo().performClick() }
        compose.onNodeWithText("Debug tools").assertDoesNotExist()
        compose.onNodeWithText("Screen structure export").assertDoesNotExist()
    }

    @Test
    fun `a pending capture shows that it is waiting and can be cancelled`() {
        val snapshots = FakeDebugSnapshotSource()
        launch(AntiScrollSettings(debugDumpEnabled = true), debugSnapshots = snapshots)
        openSection("Privacy and about")

        compose.onNodeWithText("Start a capture").performScrollTo().performClick()
        compose.onNodeWithText("Waiting for a screen…").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start a capture").assertDoesNotExist()

        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        assertThat(snapshots.isCapturing.value).isFalse()
        compose.onNodeWithText("Waiting for a screen…").assertDoesNotExist()

        compose.onNodeWithText("Start a capture").performScrollTo().performClick()
        snapshots.deliver("{}")
        compose.onNodeWithText("Save to a file…").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Waiting for a screen…").assertDoesNotExist()
    }

    @Test
    fun `cancelling the gate returns a text setting to its saved value`() {
        launch(strict(FrictionMode.PHRASE_ONLY))
        openSection("Strict Mode")
        compose.onNode(hasText("Your own phrase") and hasSetTextAction()).performScrollTo().performTextReplacement("x")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Keep my protection").performClick()

        compose.onNode(hasText("On purpose") and hasSetTextAction()).assertExists()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `a start time is picked on the clock`() {
        val night = ScheduleProfile("night", "Night", windows = listOf(TimeWindow(setOf(7), 1320, 420)))
        launch(AntiScrollSettings().withSchedule(night))
        openSection("Schedules")
        compose.onNodeWithText("Night").performClick()
        compose.onNode(hasText("Starts") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Start time").assertIsDisplayed()
        compose.onNode(hasText("AM") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        assertThat(repository.current.schedules.last().windows).containsExactly(TimeWindow(setOf(7), 600, 420))
    }

    @Test
    fun `days are needed, and the error is shown with them`() {
        val monday = ScheduleProfile("mon", "Mondays", windows = listOf(TimeWindow(setOf(1), 540, 600)))
        launch(AntiScrollSettings().withSchedule(monday))
        openSection("Schedules")
        compose.onNodeWithText("Mondays").performClick()
        compose.onNodeWithContentDescription("Monday").performScrollTo().performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Pick at least one day.").assertExists()
        assertThat(repository.current.schedules.last()).isEqualTo(monday)
    }

    @Test
    fun `equal start and end times are shown as all day`() {
        val saturday = ScheduleProfile("sat", "Saturdays", windows = listOf(TimeWindow(setOf(6), 0, 0)))
        launch(AntiScrollSettings().withSchedule(saturday))
        openSection("Schedules")
        compose.onNodeWithText("Sat, all day").assertIsDisplayed()

        compose.onNodeWithText("Saturdays").performClick()
        val allDay = compose.onNode(hasText("All day") and isToggleable())
        allDay.performScrollTo().assertIsOn()
        compose.onNodeWithText("Starts").assertDoesNotExist()

        // Switching it off offers times again, and on once more removes them.
        allDay.performClick()
        compose.onNodeWithText("Starts").assertExists()
        allDay.performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Sat, all day").assertIsDisplayed()
    }

    @Test
    fun `setup opens the accessibility settings and explains restricted settings`() {
        launch()
        compose.onNodeWithText("Set up").performClick()
        compose.onNodeWithText("If Android says \"Restricted setting\"").assertExists()
        compose.onNodeWithText("Open Accessibility settings").performScrollTo().performClick()
        assertThat(shadowOf(compose.activity).nextStartedActivity.action)
            .isEqualTo(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }

    @Test
    fun `the banner notices when the service starts running`() {
        launch()
        compose.onNodeWithText("AntiScroll isn't running").assertExists()

        setServiceRunning(compose.activity)
        passSeconds(1)
        compose.onNodeWithText("AntiScroll isn't running").assertDoesNotExist()
        // The battery reminder takes over until Battery is set to Unrestricted.
        compose.onNodeWithText("Android may stop AntiScroll").assertExists()
    }

    @Test
    fun `global and per-app pause work with editable presets and 3rd consecutive pause gate`() {
        val now = System.currentTimeMillis()
        launch(
            AntiScrollSettings()
                .withApp(TargetApp.INSTAGRAM) { it.copy(enabled = true) }
                .withApp(TargetApp.TIKTOK) { it.copy(enabled = true) },
        )

        setServiceRunning(compose.activity)
        passSeconds(1)

        // Default 1, 3, 5 min presets are shown at the top.
        compose.onNodeWithText("Blocking feeds in 2 apps").assertIsDisplayed()
        compose.onNodeWithText("1 min").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("3 min").assertIsDisplayed()
        compose.onNodeWithText("5 min").assertIsDisplayed()

        // Edit presets to 2, 4, 8.
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        listOf(2, 4, 8).forEachIndexed { index, minutes ->
            compose.onNodeWithContentDescription("Button ${index + 1}")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(minutes.toFloat()) }
        }
        compose.onNodeWithText("Save").performClick()
        assertThat(repository.current.pauseConfig.presetMinutes).containsExactly(2, 4, 8).inOrder()
        compose.onNodeWithText("2 min").performScrollTo().assertIsDisplayed()

        // Pause #1: only Instagram, for 2 minutes, then resume.
        openApp(TargetApp.INSTAGRAM)
        onAppPage("2 min").performScrollTo().performClick()
        assertThat(repository.current.pauseState.isAppPausedDirectly(TargetApp.INSTAGRAM, now)).isTrue()
        onAppPage("Instagram is paused").assertIsDisplayed()
        onAppPage("Resume").performScrollTo().performClick()
        assertThat(repository.current.pauseState.isAppPausedDirectly(TargetApp.INSTAGRAM, now)).isFalse()
        goBack()

        // Pause #2: everything for 4 minutes, then resume.
        compose.onNodeWithText("1 quick pause left before an extra check.").assertExists()
        compose.onNodeWithText("4 min").performScrollTo().performClick()
        assertThat(repository.current.pauseState.isGloballyPaused(now)).isTrue()
        compose.onNodeWithText("Everything is paused").assertIsDisplayed()
        compose.onNodeWithText("Resume now").performScrollTo().performClick()
        assertThat(repository.current.pauseState.isGloballyPaused(now)).isFalse()

        // Pause #3 in a row opens the extra friction gate even with Strict Mode off.
        compose.onNodeWithText("Next pause needs an extra check (3 in a row).").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2 min").performScrollTo().performClick()
        compose.onNodeWithText("You've paused 3 times in a row. Wait out the timer and type the phrase before pausing again.")
            .assertIsDisplayed()
        compose.onNodeWithText("Keep my protection").performClick()
        assertThat(repository.current.pauseState.isGloballyPaused(now)).isFalse()
    }
}
