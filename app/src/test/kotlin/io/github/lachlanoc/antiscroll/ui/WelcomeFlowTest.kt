package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import android.graphics.drawable.AdaptiveIconDrawable
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.UnavailableDebugSnapshotSource
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.TargetApp
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WelcomeFlowTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(HostActivityRule()).around(compose)

    private lateinit var repository: FakeSettingsRepository

    private fun launch(settings: AntiScrollSettings = AntiScrollSettings()) {
        repository = FakeSettingsRepository(settings)
        val viewModel = MainViewModel(repository, FakeStatsRepository())
        compose.setContent { AntiScrollTheme { AntiScrollApp(viewModel, UnavailableDebugSnapshotSource) } }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `leads a new user from choosing apps to a running service`() {
        launch()
        tap("Get started")
        val tikTok = compose.onNode(hasText("TikTok") and isToggleable())
        tikTok.performScrollTo().assertIsOff().performClick()
        assertThat(repository.current.configFor(TargetApp.TIKTOK).enabled).isTrue()
        compose.onNodeWithTag("welcome").assertExists() // Although an app is on now.

        tap("Continue")
        tap("Open Accessibility settings")
        assertThat(shadowOf(compose.activity).nextStartedActivity.action).isEqualTo(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        compose.onNodeWithText("Done").assertDoesNotExist()

        setServiceRunning(compose.activity)
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Done").assertIsDisplayed()
        tap("Continue")

        compose.onNodeWithText("Keep it running in the background").assertIsDisplayed()
        tap("Later")
        compose.onNodeWithTag("welcome").assertDoesNotExist()
        compose.onNodeWithText("Blocking feeds in 1 app").assertIsDisplayed()
    }

    @Test
    fun `can be skipped, and Back goes a step back`() {
        launch()
        tap("Get started")
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        tap("Skip setup")
        compose.onNodeWithText("AntiScroll isn't running").assertIsDisplayed()
        assertThat(repository.current).isEqualTo(AntiScrollSettings())
    }

    @Test
    fun `someone who has already set up an app never sees it`() {
        launch(AntiScrollSettings().withApp(TargetApp.YOUTUBE) { it.copy(enabled = true) })
        compose.onNodeWithTag("welcome").assertDoesNotExist()
        compose.onNodeWithTag("home_status").assertExists()
    }

    @Test
    @Config(sdk = [34])
    fun `the launcher icon has every layer`() {
        val icon = compose.activity.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        assertThat(icon.foreground).isNotNull()
        assertThat(icon.background).isNotNull()
        assertThat(icon.monochrome).isNotNull()
    }
}
