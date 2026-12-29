package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.UnavailableDebugSnapshotSource
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Opens every screen at a range of window and text sizes, and checks that text is not cut off,
 * nothing sticks out sideways, and everything tappable is big enough. Pictures of each screen are
 * written to `app/build/reports/ui-screens` for looking over by eye.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenSizesTest(private val name: String, qualifiers: String, fontScale: Float) {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(HostActivityRule(qualifiers, fontScale)).around(compose)

    private val problems = mutableListOf<String>()

    @Test
    fun `every screen fits`() {
        val settings = AntiScrollSettings(strictMode = StrictModeConfig(true, FrictionMode.COUNTDOWN_AND_PHRASE))
            .withSchedule(ScheduleProfile("work", "Work hours", windows = listOf(TimeWindow(setOf(1, 2, 3, 4, 5), 540, 1020))))
            .withSchedule(ScheduleProfile("am", "Early mornings", windows = listOf(TimeWindow((1..7).toSet(), 420, 540))))
            .withApp(TargetApp.INSTAGRAM) {
                it.copy(
                    enabled = true,
                    blockedSurfaces = it.blockedSurfaces + SurfaceType.HOME_FEED,
                    antiScrollEnabled = true,
                    scheduleId = "work",
                ).withSurfaceSchedule(SurfaceType.HOME_FEED, "am")
            }
            .withApp(TargetApp.TIKTOK) { it.copy(enabled = true) }
        val stats = listOf(
            DailyAppStats(TargetApp.INSTAGRAM, 5, 4, 3, 50 * 60_000L),
            DailyAppStats(TargetApp.TIKTOK, 2, 0, 0, 15 * 60_000L),
        )
        val earlier = listOf(3 to 1L, 128 to 2L, 9 to 3L, 4 to 5L, 6 to 6L).map { (blocks, daysAgo) ->
            TUESDAY_NOON.minusDays(daysAgo).toInstant().toEpochMilli() to
                DailyAppStats(TargetApp.YOUTUBE, blocks, 1, 1, blocks * 60_000L)
        }
        val viewModel = MainViewModel(FakeSettingsRepository(settings), FakeStatsRepository(stats, earlier), now = { TUESDAY_NOON })
        compose.setContent {
            AntiScrollTheme { AntiScrollApp(viewModel, UnavailableDebugSnapshotSource) }
        }

        check("home-not-running")
        setServiceRunning(compose.activity)
        compose.mainClock.advanceTimeBy(2_000)
        check("home")
        compose.onNode(hasText("Edit") and hasClickAction()).performScrollTo().performClick()
        check("home-pause-presets")
        compose.onNodeWithText("Cancel").performClick()
        openApp("YouTube")
        check("app-off")
        closePage()
        openApp("Instagram")
        check("app")
        compose.onNode(hasText("When: Early mornings (not now)") and hasClickAction()).performScrollTo().performClick()
        check("app-surface-schedule")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNode(hasText("Schedule") and hasClickAction()).performScrollTo().performClick()
        check("app-schedule")
        compose.onNodeWithText("Cancel").performClick()
        closePage()
        viewModel.pauseApp(TargetApp.INSTAGRAM, 3)
        openApp("Instagram")
        check("app-paused")
        closePage()
        viewModel.pauseGlobal(5)
        check("home-paused")
        openTab("Stats")
        check("stats")
        compose.onNodeWithText("All 7 days").performScrollTo().performClick()
        check("stats-week")
        openTab("Settings")
        check("settings")
        for (section in listOf("Schedules", "Anti-Scroll", "Strict Mode", "Setup guide", "Privacy and about")) {
            openSection(section)
            check("settings-" + section.lowercase().replace(' ', '-'))
            if (section == "Schedules") {
                compose.onNode(hasText("Work hours") and hasClickAction()).performScrollTo().performClick()
                check("settings-schedule-editor")
                compose.onNode(hasText("Starts") and hasClickAction()).performScrollTo().performClick()
                check("settings-schedule-time")
                compose.onNodeWithText("Cancel").performClick()
                compose.onNode(hasContentDescription("Back")).performClick()
            }
            closePage()
        }
        openTab("Home")
        compose.onNode(hasContentDescription("Instagram") and hasAnyAncestor(hasTestTag("app_INSTAGRAM")))
            .performScrollTo().performClick()
        compose.onNodeWithTag("friction_gate").assertExists()
        check("gate")
        compose.mainClock.advanceTimeBy(61_000)
        compose.onNode(hasSetTextAction()).assertExists()
        check("gate-phrase")

        assertWithMessage("problems on $name").that(problems).isEmpty()
    }

    @Test
    fun `the welcome fits`() {
        val viewModel = MainViewModel(FakeSettingsRepository(), FakeStatsRepository())
        compose.setContent {
            AntiScrollTheme { AntiScrollApp(viewModel, UnavailableDebugSnapshotSource) }
        }
        check("welcome-1")
        compose.onNodeWithText("Get started").performClick()
        check("welcome-2")
        compose.onNodeWithText("Continue").performClick()
        check("welcome-3")
        compose.onNodeWithText("Later").performClick()
        check("welcome-4")
        assertWithMessage("problems on $name").that(problems).isEmpty()
    }

    private fun openTab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()

    private fun openSection(title: String) =
        compose.onNode(hasText(title) and hasClickAction()).performScrollTo().performClick()

    private fun openApp(name: String) = compose.onNode(
        hasText(name) and hasClickAction() and hasAnyAncestor(hasTestTag("app_${name.uppercase()}")),
    ).performScrollTo().performClick()

    /** Only a page that covers its list has a Back button. */
    private fun closePage() {
        val back = compose.onAllNodes(hasContentDescription("Back") and hasClickAction())
        if (back.fetchSemanticsNodes().isNotEmpty()) back[0].performClick()
    }

    private fun check(screen: String) {
        compose.waitForIdle()
        savePicture(screen)
        for (root in compose.onAllNodes(isRoot()).fetchSemanticsNodes()) {
            root.all().forEach { node -> problemWith(node, root)?.let { problems += "$screen: $it" } }
        }
        for (root in compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
            root.all().forEach { node -> textProblem(node)?.let { problems += "$screen: $it" } }
        }
    }

    private fun problemWith(node: SemanticsNode, root: SemanticsNode): String? {
        val label = node.config.getOrNull(SemanticsProperties.Text)?.joinToString()
            ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        val left = node.positionInRoot.x
        if (label != null && (left < -1 || left + node.size.width > root.size.width + 1)) return "\"$label\" sticks out"

        val isTappable = SemanticsActions.OnClick in node.config && SemanticsProperties.Disabled !in node.config
        if (isTappable && label.isNullOrBlank()) return "something tappable at ${node.boundsInRoot} has no name"
        val isWhollyVisible = node.boundsInRoot.height >= node.size.height - 1 && node.boundsInRoot.width >= node.size.width - 1
        if (isTappable && isWhollyVisible) {
            val density = node.layoutInfo.density.density
            val touch = node.touchBoundsInRoot
            if (touch.width / density < 47.5f || touch.height / density < 47.5f) {
                return "\"$label\" is only ${touch.width / density} x ${touch.height / density} dp"
            }
        }
        return null
    }

    private fun textProblem(node: SemanticsNode): String? {
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        val layout = mutableListOf<TextLayoutResult>().also { compose.runOnUiThread { action(it) } }.firstOrNull() ?: return null
        val text = layout.layoutInput.text.text
        // Not hasVisualOverflow: it compares the space offered, so it is also true for text that fits.
        val lines = 0 until layout.lineCount
        val isCutOff = layout.multiParagraph.didExceedMaxLines ||
            lines.any { layout.isLineEllipsized(it) || layout.getLineRight(it) - layout.getLineLeft(it) > layout.size.width + 1 } ||
            layout.getLineBottom(lines.last) > layout.size.height + 1
        if (isCutOff) return "\"$text\" is cut off"
        val splitWord = (0 until layout.lineCount - 1).map(layout::getLineEnd).any { end ->
            end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
        }
        return if (splitWord) "\"$text\" breaks inside a word" else null
    }

    private fun SemanticsNode.all(): Sequence<SemanticsNode> = sequenceOf(this) + children.asSequence().flatMap { it.all() }

    private fun savePicture(screen: String) = compose.runOnIdle {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView?.let { dialog ->
            canvas.translate((view.width - dialog.width) / 2f, (view.height - dialog.height) / 2f)
            dialog.draw(canvas)
        }
        val file = File("build/reports/ui-screens/$name/$screen.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        /** During the "Work hours" schedule. */
        private val TUESDAY_NOON = LocalDateTime.of(2026, 1, 6, 12, 0).atZone(ZoneId.systemDefault())

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun sizes() = listOf(
            arrayOf<Any>("small-phone", "w320dp-h568dp-xhdpi", 1f),
            arrayOf<Any>("small-phone-text-200", "w320dp-h568dp-xhdpi", 2f),
            arrayOf<Any>("small-phone-landscape", "w568dp-h320dp-land-xhdpi", 1f),
            arrayOf<Any>("medium-phone-text-130", "w360dp-h640dp-xhdpi", 1.3f),
            arrayOf<Any>("phone", "w384dp-h832dp-xhdpi", 1f),
            arrayOf<Any>("phone-text-200", "w384dp-h832dp-xhdpi", 2f),
            arrayOf<Any>("phone-landscape", "w832dp-h384dp-land-xhdpi", 1f),
            arrayOf<Any>("unfolded", "w673dp-h841dp-xhdpi", 1f),
            arrayOf<Any>("tablet", "w800dp-h1280dp-xhdpi", 1f),
            arrayOf<Any>("tablet-landscape", "w1280dp-h800dp-land-xhdpi", 1f),
            arrayOf<Any>("tablet-landscape-text-200", "w1280dp-h800dp-land-xhdpi", 2f),
        )
    }
}
