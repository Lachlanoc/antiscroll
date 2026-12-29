package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.lachlanoc.antiscroll.UnavailableDebugSnapshotSource
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PHONE = "w384dp-h832dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-land-xhdpi"

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)

    private fun launch(settings: AntiScrollSettings = AntiScrollSettings()) {
        val viewModel = MainViewModel(FakeSettingsRepository(settings), FakeStatsRepository())
        compose.setContent {
            AntiScrollTheme { AntiScrollApp(viewModel, UnavailableDebugSnapshotSource, welcomeNewUsers = false) }
        }
    }

    /** A main tab, or a section in the list beside the open one. */
    private fun tab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun row(title: String) = compose.onNode(hasText(title) and hasClickAction())

    private fun pressBack() {
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun assertOnHome() = compose.onNodeWithTag("home_status").assertExists()

    @Test
    fun `on a phone each section replaces the list and Back returns to it`() {
        launch()
        tab("Settings").performClick()
        row("Strict Mode").performClick()
        compose.onNodeWithText("Before weakening protection").assertIsDisplayed()
        compose.onNodeWithText("Privacy and about").assertDoesNotExist()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Privacy and about").assertIsDisplayed()
        pressBack()
        assertOnHome()
    }

    @Test
    fun `Back from a section opened on Home returns to Home`() {
        launch()
        compose.onNodeWithText("Set up").performClick()
        compose.onNodeWithText("Turn on the accessibility service").assertIsDisplayed()
        pressBack()
        assertOnHome()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `on a tablet the sections stay beside the open one`() {
        launch()
        tab("Settings").performClick()
        tab("Schedules").assertIsSelected()
        compose.onNodeWithText("New schedule").assertIsDisplayed()

        row("Strict Mode").performClick()
        tab("Strict Mode").assertIsSelected()
        compose.onNodeWithText("Before weakening protection").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()

        row("Setup guide").performClick()
        pressBack() // Not to Strict Mode: choosing a section is not a step further in.
        assertOnHome()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `on a tablet sections can be changed after a link from Home`() {
        launch()
        compose.onNodeWithText("Set up").performClick()
        tab("Setup guide").assertIsSelected()
        row("Anti-Scroll").performClick()
        compose.onNodeWithText("When to pause").assertIsDisplayed()
        pressBack()
        assertOnHome()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `on a tablet the schedule editor goes back to the schedules`() {
        launch(
            AntiScrollSettings()
                .withSchedule(ScheduleProfile("n", "Night", windows = listOf(TimeWindow(setOf(7), 1320, 420)))),
        )
        tab("Settings").performClick()
        row("Night").performClick()
        compose.onNodeWithText("Edit schedule").assertIsDisplayed()
        tab("Schedules").assertIsSelected()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("New schedule").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `a tab reopens where it was left, and tapping it again starts it over`() {
        launch()
        tab("Settings").performClick()
        row("Strict Mode").performClick()
        tab("Stats").performClick()
        tab("Settings").performClick()
        tab("Strict Mode").assertIsSelected()

        tab("Settings").performClick()
        tab("Schedules").assertIsSelected()
    }

    @Test
    fun `on a phone an app's page covers Home`() {
        launch()
        row("Facebook").performScrollTo().performClick()
        compose.onNodeWithTag("app_page").assertExists()
        compose.onNodeWithTag("home_status").assertDoesNotExist()
        pressBack()
        assertOnHome()
        compose.onNodeWithTag("app_page").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `on a tablet the apps stay beside the open one`() {
        launch(AntiScrollSettings().withApp(TargetApp.TIKTOK) { it.copy(enabled = true) })
        tab("TikTok").assertIsSelected() // The first app that is on.
        compose.onNode(hasText("Whole app") and hasAnyAncestor(hasTestTag("app_page"))).assertIsDisplayed()

        row("LinkedIn").performClick()
        tab("LinkedIn").assertIsSelected()
        compose.onNode(hasText("Home feed") and hasAnyAncestor(hasTestTag("app_page"))).assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        assertOnHome()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `tapping Home after a link from Home shows Home again`() {
        launch()
        row("LinkedIn").performClick()
        compose.onNodeWithText("Set up").performClick()
        tab("Setup guide").assertIsSelected()
        tab("Home").performClick()
        assertOnHome()
        tab("LinkedIn").assertIsSelected()

        // Also by way of another tab.
        compose.onNodeWithText("Set up").performClick()
        tab("Stats").performClick()
        tab("Home").performClick()
        assertOnHome()
        tab("LinkedIn").assertIsSelected()

        tab("Settings").performClick()
        tab("Setup guide").assertIsSelected()
    }

    @Test
    fun `apps show whether they are installed`() {
        val packages = shadowOf(ApplicationProvider.getApplicationContext<Application>().packageManager)
        packages.installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = "com.ss.android.ugc.trill" // TikTok's other package name
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.ss.android.ugc.trill" }
            },
        )
        packages.setApplicationIcon("com.ss.android.ugc.trill", ColorDrawable(Color.RED))
        launch()

        fun inCard(app: TargetApp, text: String) = hasText(text) and hasAnyAncestor(hasTestTag("app_${app.name}"))
        compose.waitUntil(5_000) {
            compose.onAllNodes(inCard(TargetApp.YOUTUBE, "Not installed")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(inCard(TargetApp.TIKTOK, "Off")).performScrollTo().assertIsDisplayed()
    }
}
