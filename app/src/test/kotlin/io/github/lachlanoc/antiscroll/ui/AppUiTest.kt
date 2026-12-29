package io.github.lachlanoc.antiscroll.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.UnavailableDebugSnapshotSource
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.service.AntiScrollAccessibilityService
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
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
        .outerRule(object : ExternalResource() {
            override fun before() {
                val app = ApplicationProvider.getApplicationContext<Application>()
                shadowOf(app.packageManager)
                    .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            }
        })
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
            AntiScrollTheme(darkTheme = true, dynamicColor = false) { AntiScrollApp(viewModel, debugSnapshots) }
        }
    }

    private fun strict(mode: FrictionMode) = AntiScrollSettings(
        strictMode = StrictModeConfig(true, mode, countdownSeconds = 15, customPhrase = "On purpose"),
    ).withApp(TargetApp.TIKTOK) { it.copy(enabled = true) }

    private fun openTab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()

    private fun switchFor(app: TargetApp) = compose.onNode(
        hasContentDescription(app.displayName) and isToggleable() and hasAnyAncestor(hasTestTag("app_${app.name}")),
    )

    private fun expandApp(app: TargetApp) = compose.onNode(
        hasText(app.displayName) and hasAnyAncestor(hasTestTag("app_${app.name}")),
    ).performScrollTo().performClick()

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
    fun `apps expand and collapse independently of their on-off switch and save changes`() {
        launch()
        // Cards start collapsed; toggling on does not expand them.
        switchFor(TargetApp.INSTAGRAM).performScrollTo().performClick()
        switchFor(TargetApp.INSTAGRAM).assertIsOn()
        compose.onNodeWithText("Home feed").assertDoesNotExist()

        // Clicking the app row expands it without changing its on/off state.
        expandApp(TargetApp.INSTAGRAM)
        switchFor(TargetApp.INSTAGRAM).assertIsOn()
        compose.onNodeWithText("Home feed").performScrollTo().performClick()
        compose.onNodeWithText("Explore").performClick()
        compose.onNodeWithText("Allow one video from a DM or link").performScrollTo().performClick()

        val config = repository.current.configFor(TargetApp.INSTAGRAM)
        assertThat(config.enabled).isTrue()
        assertThat(config.blockedSurfaces).containsExactly(SurfaceType.REELS, SurfaceType.HOME_FEED)
        assertThat(config.allowSingleItemFromDmOrLink).isFalse()

        // Clicking the app row again collapses it while leaving it enabled.
        expandApp(TargetApp.INSTAGRAM)
        compose.onNodeWithText("Home feed").assertDoesNotExist()
        switchFor(TargetApp.INSTAGRAM).assertIsOn()

        // Expanding a disabled app works without turning it on.
        expandApp(TargetApp.YOUTUBE)
        switchFor(TargetApp.YOUTUBE).assertIsOff()
        compose.onNodeWithText("Shorts").performScrollTo().assertIsDisplayed()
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
        openTab("Anti-Scroll")
        compose.onNodeWithContentDescription("Fast scrolling")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
        compose.onNodeWithText("Keep my protection").performClick()

        compose.onNodeWithText("20 swipes in 90 seconds").assertIsDisplayed()
        assertThat(repository.current.antiScroll.scrollBurstThreshold).isEqualTo(20)
    }

    @Test
    fun `a slider saves its new value`() {
        launch()
        openTab("Anti-Scroll")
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
        openTab("Anti-Scroll")
        for (label in listOf("Break message", "Message when a whole app is blocked")) {
            compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement("")
            compose.onNodeWithText("Save").performScrollTo().performClick()
        }
        assertThat(repository.current).isEqualTo(defaults)
    }

    @Test
    fun `creating a schedule validates it, saves it and returns to the list`() {
        launch()
        openTab("Schedules")
        compose.onNodeWithText("New schedule").performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Enter a name.").assertExists()

        compose.onNode(hasSetTextAction()).performTextInput("Work")
        compose.onNodeWithText("Fri").performClick()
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
        openTab("Schedules")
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
        compose.onNodeWithText("7").assertIsDisplayed()
        compose.onNodeWithText("Left the app: 3 · Continued: 1").assertIsDisplayed()
        compose.onNodeWithText("1 h 5 min").assertIsDisplayed()

        compose.onNodeWithText("Clear all stats").performScrollTo().performClick()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("Nothing recorded yet for this period.").assertExists()
    }

    @Test
    fun `debug tools stay hidden until the version is tapped seven times`() {
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Debug tools").assertDoesNotExist()
        repeat(7) { compose.onNodeWithText("Version").performScrollTo().performClick() }
        compose.onNodeWithText("Screen structure export").performScrollTo().performClick()
        assertThat(repository.current.debugDumpEnabled).isTrue()
    }

    @Test
    fun `a pending capture shows that it is waiting and can be cancelled`() {
        val snapshots = FakeDebugSnapshotSource()
        launch(AntiScrollSettings(debugDumpEnabled = true), debugSnapshots = snapshots)
        compose.onNodeWithContentDescription("Settings").performClick()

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
        openTab("Strict")
        compose.onNode(hasText("Your own phrase") and hasSetTextAction()).performScrollTo().performTextReplacement("x")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.onNodeWithText("Keep my protection").performClick()

        compose.onNode(hasText("On purpose") and hasSetTextAction()).assertExists()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `equal start and end times are shown as all day`() {
        val saturday = ScheduleProfile("sat", "Saturdays", windows = listOf(TimeWindow(setOf(6), 0, 0)))
        launch(AntiScrollSettings().withSchedule(saturday))
        openTab("Schedules")
        compose.onNodeWithText("Sat, all day").assertIsDisplayed()

        compose.onNodeWithText("Saturdays").performClick()
        compose.onNodeWithText("All day (24 hours), counted from the start time on each chosen day.").assertExists()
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

        val info = AccessibilityServiceInfo()
        val resolved = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = compose.activity.packageName
                name = AntiScrollAccessibilityService::class.java.name
            }
        }
        AccessibilityServiceInfo::class.java.getDeclaredField("mResolveInfo")
            .apply { isAccessible = true }
            .set(info, resolved)
        shadowOf(compose.activity.getSystemService(AccessibilityManager::class.java))
            .setEnabledAccessibilityServiceList(listOf(info))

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

        // Default 1, 3, 5 min presets are shown on the global pause card.
        compose.onNodeWithText("1 min").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("3 min").assertIsDisplayed()
        compose.onNodeWithText("5 min").assertIsDisplayed()

        // Edit presets to 2, 4, 8.
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.onNode(hasText("Min #1") and hasSetTextAction()).performTextReplacement("2")
        compose.onNode(hasText("Min #2") and hasSetTextAction()).performTextReplacement("4")
        compose.onNode(hasText("Min #3") and hasSetTextAction()).performTextReplacement("8")
        compose.onNode(hasText("Save") and hasAnyAncestor(hasTestTag("global_pause_card"))).performClick()
        assertThat(repository.current.pauseConfig.presetMinutes).containsExactly(2, 4, 8).inOrder()
        compose.onNodeWithText("2 min").performScrollTo().assertIsDisplayed()

        // Pause #1: expand Instagram, pause 2m, then resume.
        expandApp(TargetApp.INSTAGRAM)
        compose.onNode(hasText("2m") and hasAnyAncestor(hasTestTag("app_INSTAGRAM"))).performScrollTo().performClick()
        assertThat(repository.current.pauseState.isAppPausedDirectly(TargetApp.INSTAGRAM, now)).isTrue()
        compose.onNode(hasText("Resume") and hasAnyAncestor(hasTestTag("app_INSTAGRAM"))).performScrollTo().performClick()
        assertThat(repository.current.pauseState.isAppPausedDirectly(TargetApp.INSTAGRAM, now)).isFalse()

        // Pause #2: global 4 min, then resume.
        compose.onNodeWithText("4 min").performScrollTo().performClick()
        assertThat(repository.current.pauseState.isGloballyPaused(now)).isTrue()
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
