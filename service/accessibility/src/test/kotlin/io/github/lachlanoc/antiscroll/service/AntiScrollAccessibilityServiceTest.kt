package io.github.lachlanoc.antiscroll.service

import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
import android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent.AppExited
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent.ViewScrolled
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent.WindowContentChanged
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent.WindowStateChanged
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import java.time.Duration
import java.time.LocalDateTime
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers

private const val INSTAGRAM = "com.instagram.android"
private const val YOUTUBE = "com.google.android.youtube"
private const val LAUNCHER = "com.android.launcher"

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [29, 35],
    qualifiers = "w1080dp-h2400dp-mdpi",
    application = TestApplication::class,
    shadows = [ConnectedAccessibilityServiceShadow::class, WindowWithRootShadow::class],
)
class AntiScrollAccessibilityServiceTest {
    private val app = ApplicationProvider.getApplicationContext<TestApplication>()
    private val controller = Robolectric.buildService(AntiScrollAccessibilityService::class.java)
    private val service = controller.create().get()
    private val shadow = Shadow.extract<ConnectedAccessibilityServiceShadow>(service)
    private val engine = app.engine
    private val stats = app.stats

    private val back = RuleDecision.BlockAndGoBack(TargetApp.INSTAGRAM, SurfaceType.REELS, "Reels blocked")
    private val cover = RuleDecision.CoverRegion(
        TargetApp.INSTAGRAM, SurfaceType.EXPLORE, NodeBounds(0, 200, 1080, 1800), "Explore is blocked",
    )
    private val blockCard = RuleDecision.ShowFullBlockOverlay(TargetApp.INSTAGRAM, SurfaceType.FULL_APP, "Blocked")
    private val pauseCard = RuleDecision.ShowAntiScrollOverlay(TargetApp.INSTAGRAM, 3, "Take a breath", "On purpose?")

    @Before
    fun connect() {
        UiSnapshotCapture.clear()
        app.settings.settings.value = settingsWith(TargetApp.INSTAGRAM, TargetApp.YOUTUBE)
        ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
        idle()
        show(INSTAGRAM)
    }

    @After
    fun disconnect() {
        // UiSnapshotCapture is shared, so a leftover service would answer the next test's request.
        controller.destroy()
        UiSnapshotCapture.clear()
    }

    private fun assertOneSession(app: TargetApp, millis: Long) {
        val (recordedApp, duration) = stats.sessions.single()
        assertThat(recordedApp).isEqualTo(app)
        assertThat(duration).isIn(Range.closed(millis, millis + 20)) // Drawing advances Robolectric's clock a little.
    }

    /** Otherwise each frame of the countdown ring moves the clock on, even while nothing waits. */
    private fun keepAnimationsInRealTime() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    /** Makes a window of [packageName] both active and focused. */
    private fun show(packageName: String, root: AccessibilityNodeInfo = node(packageName)) {
        shadow.activeRoot = root
        shadow.setWindows(listOf(focusedAppWindow(root)))
    }

    @Suppress("DEPRECATION")
    private fun send(type: Int, packageName: String = INSTAGRAM, configure: AccessibilityEvent.() -> Unit = {}) {
        val event = AccessibilityEvent.obtain(type)
        event.packageName = packageName
        event.configure()
        service.onAccessibilityEvent(event)
    }

    private fun openScreen(packageName: String = INSTAGRAM) =
        send(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, packageName)

    private fun changeContent(packageName: String = INSTAGRAM) =
        send(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, packageName)

    private fun overlays(): List<View> {
        val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return Shadow.extract<ShadowWindowManagerImpl>(manager).views.toList()
    }

    private fun button(label: String) = overlays().flatMap { it.allTexts() }.single { it.text.toString() == label }

    // Scope

    @Test
    fun `packageNames follow the settings and are never empty`() {
        assertThat(shadow.info.packageNames).asList().containsExactly(INSTAGRAM, YOUTUBE)

        app.settings.settings.value = settingsWith(TargetApp.YOUTUBE)
        idle()
        assertThat(shadow.info.packageNames).asList().containsExactly(YOUTUBE)

        app.settings.settings.value = settingsWith()
        idle()
        assertThat(shadow.info.packageNames).asList().containsExactly(service.packageName)
    }

    @Test
    fun `ignores events from apps that are not watched, including our own`() {
        app.settings.settings.value = settingsWith()
        idle()
        listOf(service.packageName, INSTAGRAM, "com.android.settings").forEach {
            show(it)
            openScreen(it)
            changeContent(it)
            send(AccessibilityEvent.TYPE_VIEW_SCROLLED, it)
        }
        idle(1_000)

        assertThat(engine.events).isEmpty()
    }

    @Test
    fun `disabling the open app ends its session`() {
        engine.decision = cover
        openScreen()

        app.settings.settings.value = settingsWith(TargetApp.YOUTUBE)
        idle()

        assertThat(overlays()).isEmpty()
        assertThat(engine.events.last()).isInstanceOf(AppExited::class.java)
    }

    // Events

    @Test
    fun `window changes are evaluated immediately`() {
        openScreen()

        assertThat((engine.events.single() as WindowStateChanged).rootNode?.packageName).isEqualTo(INSTAGRAM)
    }

    @Test
    fun `constant content changes are checked every 150ms, not postponed`() {
        repeat(30) { // 300ms
            changeContent()
            idle(10)
        }

        assertThat(engine.events.filterIsInstance<WindowContentChanged>()).hasSize(2)
    }

    @Test
    fun `drops the root if another app is in front after the delay`() {
        engine.decision = back
        changeContent()
        show("com.bank", node("com.bank", text = "balance"))
        idle(1_000)

        assertThat(engine.events).isEmpty()
        assertThat(shadow.globalActionsPerformed).isEmpty()
    }

    @Test
    fun `retries when a window change arrives before its window is active`() {
        engine.decision = blockCard
        show(LAUNCHER)
        send(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) { className = "app.DeepLinkActivity" }

        val early = engine.events.single() as WindowStateChanged
        assertThat(early.className).isEqualTo("app.DeepLinkActivity")
        assertThat(early.rootNode).isNull()
        assertThat(overlays()).isEmpty()
        assertThat(stats.blocks).isEmpty()

        show(INSTAGRAM)
        idle(CONTENT_THROTTLE_MILLIS)
        assertThat(engine.events.last()).isInstanceOf(WindowContentChanged::class.java)
        assertThat(overlays()).hasSize(1)

        idle(ENTRY_TIMEOUT_MILLIS) // It did open, so it is not reported as left.
        assertThat(engine.events.filterIsInstance<AppExited>()).isEmpty()
    }

    @Test
    fun `an announced window that never opens is reported as left`() {
        show(LAUNCHER)
        openScreen()
        idle(ENTRY_TIMEOUT_MILLIS)

        assertThat(engine.events).hasSize(2)
        assertThat(engine.events.last()).isInstanceOf(AppExited::class.java)
        assertThat(stats.sessions).isEmpty()
    }

    @Test
    fun `an early window event does not disturb the watched app in front`() {
        engine.decision = cover
        openScreen()
        val view = overlays().single()

        for (decision in listOf(RuleDecision.Allow, blockCard)) {
            engine.decision = decision
            openScreen(YOUTUBE)
            assertThat(overlays()).containsExactly(view)
            assertThat(stats.sessions).isEmpty()
        }
    }

    @Test
    fun `an overlay shown before the window is active is still removed on leaving`() {
        engine.decision = blockCard
        shadow.activeRoot = null // Focused already, but not active yet.
        openScreen()
        assertThat(overlays()).hasSize(1)

        show(LAUNCHER)
        idle(FOREGROUND_POLL_MILLIS)
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `list scrolls have no tree but possible pager swipes do`() {
        openScreen()
        idle(200)
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 4; toIndex = 9 }
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 1; toIndex = 1 }
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 1; toIndex = 1 }

        val scrolls = engine.events.filterIsInstance<ViewScrolled>()
        assertThat(scrolls.map { it.itemIndex }).containsExactly(4, 1, 1).inOrder()
        assertThat(scrolls.map { it.rootNode != null }).containsExactly(false, true, false).inOrder()
        assertThat(scrolls.first().scrollDeltaY).isNull()
    }

    @Test
    fun `a scroll right after opening comments has a fresh tree`() {
        openScreen()
        changeContent()
        idle(50)
        val withComments = node(INSTAGRAM, node(INSTAGRAM, text = "comments"))
        show(INSTAGRAM, withComments)
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 0; toIndex = 8 }

        val scroll = engine.events.last() as ViewScrolled
        assertThat(scroll.rootNode?.children?.single()?.text).isEqualTo("comments")

        idle(CONTENT_THROTTLE_MILLIS) // The pending check is no longer needed.
        assertThat(engine.events.filterIsInstance<WindowContentChanged>()).isEmpty()
    }

    @Test
    fun `scrolls that keep changing the content stay throttled`() {
        openScreen()
        idle(200)
        repeat(30) { // 300ms
            changeContent()
            send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 0; toIndex = 8 }
            idle(10)
        }

        val treesRead = engine.events.count {
            (it as? ViewScrolled)?.rootNode != null || it is WindowContentChanged
        }
        assertThat(treesRead).isAtMost(3)
    }

    @Test
    fun `without the one-video exception a pending check does not add a tree to scrolls`() {
        val defaults = settingsWith(TargetApp.INSTAGRAM)
        val instagram = defaults.appConfigs.getValue(TargetApp.INSTAGRAM).copy(allowSingleItemFromDmOrLink = false)
        app.settings.settings.value =
            defaults.copy(appConfigs = defaults.appConfigs + (TargetApp.INSTAGRAM to instagram))
        idle()
        openScreen()
        idle(200)
        changeContent()
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 0; toIndex = 8 }

        assertThat((engine.events.last() as ViewScrolled).rootNode).isNull()
    }

    @Test
    fun `a scroll after switching apps removes overlays without waiting for the poll`() {
        engine.decision = cover
        openScreen()
        show(LAUNCHER)
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 4; toIndex = 9 }

        assertThat(overlays()).isEmpty()
        assertThat(stats.sessions).hasSize(1)
    }

    @Test
    fun `does not act on a scroll if the user has already switched apps`() {
        openScreen()
        engine.decision = back
        show(LAUNCHER)
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED) { fromIndex = 4; toIndex = 9 }

        assertThat(shadow.globalActionsPerformed).isEmpty()
        assertThat(overlays()).isEmpty()
    }

    // Decisions

    @Test
    fun `going back shows a banner for 1_8s and checks again after settling`() {
        engine.decision = back
        openScreen()
        engine.decision = RuleDecision.Allow

        assertThat(shadow.globalActionsPerformed).containsExactly(GLOBAL_ACTION_BACK)
        assertThat(stats.blocks).containsExactly(TargetApp.INSTAGRAM to SurfaceType.REELS)
        val params = overlays().single().windowParams
        assertThat(params.type).isEqualTo(TYPE_ACCESSIBILITY_OVERLAY)
        assertThat(params.flags and FLAG_NOT_FOCUSABLE).isNotEqualTo(0)
        assertThat(params.flags and FLAG_NOT_TOUCHABLE).isNotEqualTo(0)

        idle(500)
        assertThat(engine.events).hasSize(1)
        idle(100)
        assertThat(engine.events).hasSize(2)

        idle(1_100) // 1.7s
        assertThat(overlays()).hasSize(1)
        idle(100)
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `escalation goes home`() {
        engine.decision = back.copy(escalateToHome = true)
        openScreen()

        assertThat(shadow.globalActionsPerformed).containsExactly(GLOBAL_ACTION_HOME)
    }

    @Test
    fun `switching tabs clicks the live tab`() {
        val bounds = NodeBounds(500, 0, 1000, 100)
        val tab = node(INSTAGRAM, text = "Following", bounds = bounds, clickable = true)
        show(INSTAGRAM, node(INSTAGRAM, tab))
        engine.decision =
            RuleDecision.SwitchTab(TargetApp.X_TWITTER, SurfaceType.FOR_YOU, bounds, "Following", "For You blocked")
        openScreen()

        assertThat(shadowOf(tab).performedActions).containsExactly(AccessibilityNodeInfo.ACTION_CLICK)
        assertThat(stats.blocks).containsExactly(TargetApp.X_TWITTER to SurfaceType.FOR_YOU)
        assertThat(overlays()).hasSize(1)
    }

    @Test
    fun `switching tabs refuses to click a node whose label changed`() {
        val bounds = NodeBounds(500, 0, 1000, 100)
        val other = node(INSTAGRAM, text = "Subscribe", bounds = bounds, clickable = true)
        show(INSTAGRAM, node(INSTAGRAM, other))
        engine.decision =
            RuleDecision.SwitchTab(TargetApp.X_TWITTER, SurfaceType.FOR_YOU, bounds, "Following", "For You blocked")
        openScreen()

        assertThat(shadowOf(other).performedActions).isEmpty()
        assertThat(stats.blocks).isEmpty()
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `switching to a missing tab does nothing but check again`() {
        engine.decision = RuleDecision.SwitchTab(
            TargetApp.X_TWITTER, SurfaceType.FOR_YOU, NodeBounds(1, 1, 2, 2), "Following", "For You blocked",
        )
        openScreen()

        assertThat(stats.blocks).isEmpty()
        assertThat(overlays()).isEmpty()
        idle(SETTLE_RECHECK_MILLIS)
        assertThat(engine.events).hasSize(2)
    }

    @Test
    fun `a cover is reused, counted once, and removed by the next decision`() {
        engine.decision = cover
        openScreen()
        val view = overlays().single()
        assertThat(view.windowParams.flags and FLAG_NOT_TOUCHABLE).isEqualTo(0)
        assertThat(view.windowParams.flags and FLAG_NOT_FOCUSABLE).isNotEqualTo(0)

        engine.decision = cover.copy(bounds = NodeBounds(0, 300, 1080, 1700))
        openScreen()
        assertThat(overlays().single()).isSameInstanceAs(view)
        with(view.windowParams) {
            assertThat(listOf(x, y, width, height)).containsExactly(0, 300, 1080, 1400).inOrder()
        }
        assertThat(stats.blocks).hasSize(1)

        engine.decision = RuleDecision.Allow
        openScreen()
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `cover bounds are clamped to the display and extreme or off-screen rectangles are safe`() {
        engine.decision = cover.copy(bounds = NodeBounds(Int.MIN_VALUE, -50, Int.MAX_VALUE, 9_999))
        openScreen()
        with(overlays().single().windowParams) {
            assertThat(listOf(x, y, width, height)).containsExactly(0, 0, 1080, 2400).inOrder()
        }

        // Completely off-screen bounds remove the cover rather than creating a zero-sized window.
        engine.decision = cover.copy(bounds = NodeBounds(2_000, 0, 3_000, 500))
        openScreen()
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `rotation hides the cover and puts it back in its new place, counted once`() {
        engine.decision = cover
        openScreen()

        RuntimeEnvironment.setQualifiers("w2400dp-h1080dp-land-mdpi")
        engine.decision = cover.copy(bounds = NodeBounds(0, 100, 2400, 900))
        service.onConfigurationChanged(Configuration())
        assertThat(overlays()).isEmpty()

        idle(CONTENT_THROTTLE_MILLIS)
        with(overlays().single().windowParams) {
            assertThat(listOf(x, y, width, height)).containsExactly(0, 100, 2400, 800).inOrder()
        }
        assertThat(stats.blocks).hasSize(1)

        // The app finished its new layout late, without sending an event.
        engine.decision = cover.copy(bounds = NodeBounds(0, 150, 2400, 900))
        idle(SETTLE_RECHECK_MILLIS)
        assertThat(overlays().single().windowParams.y).isEqualTo(150)
    }

    @Test
    fun `windows the system already removed do not crash the service`() {
        val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        engine.decision = cover
        openScreen()
        manager.removeViewImmediate(overlays().single())
        engine.decision = cover.copy(bounds = NodeBounds(0, 300, 1080, 1700))
        openScreen() // Moving it fails...
        openScreen() // ...so it is made again.
        assertThat(overlays()).hasSize(1)

        manager.removeViewImmediate(overlays().single())
        service.onInterrupt()
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `the block card stays until Leave is tapped, which is not undone by late events`() {
        engine.decision = blockCard
        openScreen()
        engine.decision = RuleDecision.Allow
        openScreen()
        assertThat(overlays()).hasSize(1)
        assertThat(overlays().single().windowParams.flags and FLAG_NOT_FOCUSABLE).isNotEqualTo(0)

        engine.decision = blockCard
        button("Leave Instagram").performClick()
        changeContent()
        idle(200)

        assertThat(shadow.globalActionsPerformed).containsExactly(GLOBAL_ACTION_HOME)
        assertThat(overlays()).isEmpty()
        assertThat(stats.blocks).hasSize(1)

        idle(1_000) // Still in the app, so Home did not work.
        assertThat(overlays()).hasSize(1)
    }

    @Test
    fun `the pause card unlocks Continue after the countdown`() {
        keepAnimationsInRealTime()
        engine.decision = pauseCard
        openScreen()
        engine.decision = RuleDecision.Allow
        assertThat(overlays().single().allTexts().map { it.text.toString() })
            .containsExactly("Take a breath", "On purpose?", "Leave Instagram", "Continue in 3 s").inOrder()
        assertThat(button("Continue in 3 s").isEnabled).isFalse()

        idle(1_000)
        assertThat(button("Continue in 2 s").isEnabled).isFalse()
        idle(2_000)
        assertThat(button("Continue 2 min").isEnabled).isTrue()

        button("Continue 2 min").performClick()
        idle()
        assertThat(overlays()).isEmpty()
        assertThat(engine.snoozes).containsExactly(TargetApp.INSTAGRAM to 120)
        assertThat(stats.outcomes).containsExactly(TargetApp.INSTAGRAM to AntiScrollOutcome.CONTINUED)
    }

    @Test
    fun `leaving from the pause card is recorded once`() {
        engine.decision = pauseCard
        openScreen()
        button("Leave Instagram").performClick()
        show(LAUNCHER)
        idle(2_000)

        assertThat(shadow.globalActionsPerformed).containsExactly(GLOBAL_ACTION_HOME)
        assertThat(stats.outcomes).containsExactly(TargetApp.INSTAGRAM to AntiScrollOutcome.LEFT_APP)
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `leaving the pause card with a gesture also counts as leaving`() {
        engine.decision = pauseCard
        openScreen()
        show(LAUNCHER)
        idle(FOREGROUND_POLL_MILLIS)

        assertThat(overlays()).isEmpty()
        assertThat(stats.outcomes).containsExactly(TargetApp.INSTAGRAM to AntiScrollOutcome.LEFT_APP)
    }

    // Leaving

    @Test
    fun `overlays go away and the session is recorded when the focused app changes`() {
        for (decision in listOf(back, cover, blockCard, pauseCard)) {
            show(INSTAGRAM)
            stats.sessions.clear()
            engine.decision = decision
            openScreen()
            assertThat(overlays()).isNotEmpty()

            show(LAUNCHER)
            idle(FOREGROUND_POLL_MILLIS)

            assertThat(overlays()).isEmpty()
            assertThat(engine.events.last()).isInstanceOf(AppExited::class.java)
            assertOneSession(TargetApp.INSTAGRAM, FOREGROUND_POLL_MILLIS)
        }
    }

    @Test
    fun `nothing changes while no app window is focused`() {
        engine.decision = cover
        openScreen()
        shadow.setWindows(emptyList())
        idle(5_000)

        assertThat(overlays()).hasSize(1)
        assertThat(stats.sessions).isEmpty()
    }

    @Test
    fun `opening another watched app ends the first session`() {
        openScreen()
        idle(100)
        show(YOUTUBE)
        openScreen(YOUTUBE)

        assertOneSession(TargetApp.INSTAGRAM, 100L)
        assertThat(engine.events.map { it.packageName }).containsExactly(INSTAGRAM, INSTAGRAM, YOUTUBE).inOrder()
    }

    @Test
    fun `turning the screen off ends the session`() {
        engine.decision = cover
        openScreen()
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idle()

        assertThat(overlays()).isEmpty()
        assertThat(stats.sessions).hasSize(1)
    }

    // Lifecycle

    @Test
    fun `onInterrupt removes every overlay`() {
        for (decision in listOf(back, cover, blockCard, pauseCard)) {
            engine.decision = decision
            openScreen()
            assertThat(overlays()).isNotEmpty()
            service.onInterrupt()
            assertThat(overlays()).isEmpty()
        }
    }

    @Test
    fun `onDestroy removes overlays, records the session and stops all work`() {
        keepAnimationsInRealTime()
        engine.decision = pauseCard
        openScreen()
        changeContent()
        idle(100)

        controller.destroy()
        assertThat(overlays()).isEmpty()
        assertOneSession(TargetApp.INSTAGRAM, 100L)
        assertThat(stats.outcomes).isEmpty() // The user did not choose.

        val eventCount = engine.events.size
        app.settings.settings.value = settingsWith(TargetApp.TIKTOK)
        openScreen()
        idle(10_000)
        assertThat(engine.events).hasSize(eventCount)
        assertThat(shadow.info.packageNames).asList().doesNotContain("com.zhiliaoapp.musically")
    }

    @Test
    fun `callbacks before the service is connected are harmless`() {
        val unconnected = Robolectric.buildService(AntiScrollAccessibilityService::class.java).create()
        unconnected.get().onInterrupt()
        unconnected.get().onAccessibilityEvent(null)
        unconnected.destroy()
    }

    // Debug capture

    private fun reconnectAs(debuggable: Boolean) {
        if (debuggable) {
            service.applicationInfo.flags = service.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        } else {
            service.applicationInfo.flags = service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        }
        ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
        idle()
    }

    @Test
    fun `captures a redacted snapshot of the watched app on request in debug builds`() {
        reconnectAs(debuggable = true)
        app.settings.settings.value = settingsWith(TargetApp.INSTAGRAM, debugDump = true)
        UiSnapshotCapture.request()
        show(LAUNCHER)
        idle(10_000)
        assertThat(UiSnapshotCapture.state.value).isEqualTo(UiSnapshotCapture.State.Requested)

        show(INSTAGRAM, node(INSTAGRAM, node(INSTAGRAM, text = "private message")))
        openScreen()
        idle(6_000)

        val json = (UiSnapshotCapture.state.value as UiSnapshotCapture.State.Ready).json
        assertThat(json).contains(INSTAGRAM)
        assertThat(json).doesNotContain("private")
    }

    @Test
    fun `never captures in non-debuggable release builds even if requested`() {
        reconnectAs(debuggable = false)
        app.settings.settings.value = settingsWith(TargetApp.INSTAGRAM, debugDump = true)
        idle()
        show(INSTAGRAM, node(INSTAGRAM, node(INSTAGRAM, text = "private message")))
        openScreen()
        UiSnapshotCapture.request()
        idle(10_000)

        assertThat(UiSnapshotCapture.state.value).isNotInstanceOf(UiSnapshotCapture.State.Ready::class.java)
    }

    @Test
    fun `never captures without the debug setting, and requests expire`() {
        reconnectAs(debuggable = true)
        openScreen()
        UiSnapshotCapture.request()
        idle(10_000)
        assertThat(UiSnapshotCapture.state.value).isEqualTo(UiSnapshotCapture.State.Idle)

        app.settings.settings.value = settingsWith(TargetApp.INSTAGRAM, debugDump = true)
        show(LAUNCHER)
        idle(1_000)
        UiSnapshotCapture.request()
        idle(UiSnapshotCapture.REQUEST_EXPIRY_MILLIS + 1_000)
        assertThat(UiSnapshotCapture.state.value).isEqualTo(UiSnapshotCapture.State.Idle)
    }

    @Test
    fun `pausing removes overlays and re-checks automatically when the pause expires`() {
        engine.decision = cover
        openScreen()
        assertThat(overlays()).hasSize(1)

        val nowWall = System.currentTimeMillis()
        app.settings.settings.value = settingsWith(TargetApp.INSTAGRAM, TargetApp.YOUTUBE)
            .copy(pauseState = PauseState(appPausedUntilMillis = mapOf(TargetApp.INSTAGRAM to nowWall + 500L)))
        idle()
        assertThat(overlays()).isEmpty()

        val eventsBeforeExpiry = engine.events.size
        idle(600)
        assertThat(engine.events.size).isGreaterThan(eventsBeforeExpiry)
        assertThat(overlays()).hasSize(1)
    }

    // Schedules that start or end while the app is open

    /** Puts [surface] on a schedule that starts and ends this many minutes from now, which is made 12:00. */
    private fun schedule(surface: SurfaceType, startsIn: Int, endsIn: Int) {
        noonAt = SystemClock.elapsedRealtime()
        service.localTime = { LocalDateTime.of(2026, 1, 5, 12, 0).plus(Duration.ofMillis(sinceNoon())) }
        val window = TimeWindow((1..7).toSet(), 12 * 60 + startsIn, 12 * 60 + endsIn)
        val base = settingsWith(TargetApp.INSTAGRAM, TargetApp.YOUTUBE)
        val config = base.appConfigs.getValue(TargetApp.INSTAGRAM).copy(
            blockedSurfaces = setOf(SurfaceType.REELS, surface),
            surfaceScheduleIds = mapOf(surface to "soon"),
        )
        app.settings.settings.value = base.copy(
            appConfigs = base.appConfigs + (TargetApp.INSTAGRAM to config),
            schedules = base.schedules + ScheduleProfile("soon", "Soon", windows = listOf(window)),
        )
        idle()
    }

    private var noonAt = 0L
    private fun sinceNoon() = SystemClock.elapsedRealtime() - noonAt
    private fun idleUntilMinute(minute: Int, plusMillis: Long) = idle(minute * 60_000L - sinceNoon() + plusMillis)

    @Test
    fun `a cover goes away when its schedule ends, without any event`() {
        schedule(SurfaceType.EXPLORE, startsIn = -5, endsIn = 2)
        engine.decision = cover
        openScreen()
        engine.decision = RuleDecision.Allow

        idleUntilMinute(2, plusMillis = -1_000)
        assertThat(overlays()).hasSize(1)

        idle(1_000 + FOREGROUND_POLL_MILLIS)
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `a cover appears when its schedule starts, without any event`() {
        schedule(SurfaceType.EXPLORE, startsIn = 2, endsIn = 10)
        openScreen()
        engine.decision = cover

        idleUntilMinute(2, plusMillis = -1_000)
        assertThat(overlays()).isEmpty()

        idle(1_000 + FOREGROUND_POLL_MILLIS)
        assertThat(overlays()).hasSize(1)
        assertThat(stats.blocks).hasSize(1)
    }

    @Test
    fun `a schedule that ends under the notification shade takes effect when the app is back`() {
        schedule(SurfaceType.EXPLORE, startsIn = -5, endsIn = 1)
        engine.decision = cover
        openScreen()
        engine.decision = RuleDecision.Allow

        shadow.activeRoot = node("com.android.systemui")
        shadow.setWindows(emptyList())
        idleUntilMinute(1, plusMillis = 5_000)
        assertThat(overlays()).hasSize(1)

        show(INSTAGRAM)
        idle(FOREGROUND_POLL_MILLIS)
        assertThat(overlays()).isEmpty()
    }

    @Test
    fun `the block card goes away when its schedule ends`() {
        schedule(SurfaceType.FULL_APP, startsIn = -5, endsIn = 2)
        engine.decision = blockCard
        openScreen()
        engine.decision = RuleDecision.Allow

        idleUntilMinute(2, plusMillis = -1_000)
        assertThat(overlays()).hasSize(1)

        idle(1_000 + FOREGROUND_POLL_MILLIS)
        assertThat(overlays()).isEmpty()
        assertThat(shadow.globalActionsPerformed).isEmpty()
    }

    @Test
    fun `the block card stays, counted once, when another schedule ends`() {
        schedule(SurfaceType.EXPLORE, startsIn = -5, endsIn = 1)
        val settings = app.settings.settings.value
        val config = settings.appConfigs.getValue(TargetApp.INSTAGRAM)
        app.settings.settings.value = settings.copy(
            appConfigs = settings.appConfigs +
                (TargetApp.INSTAGRAM to config.copy(blockedSurfaces = config.blockedSurfaces + SurfaceType.FULL_APP)),
        )
        idle()
        engine.decision = blockCard
        openScreen()
        val card = overlays().single()

        idleUntilMinute(1, plusMillis = 5_000)

        assertThat(overlays().single()).isSameInstanceAs(card)
        assertThat(stats.blocks).hasSize(1)
    }

    @Test
    fun `an open pause card stays when a schedule ends`() {
        keepAnimationsInRealTime()
        schedule(SurfaceType.EXPLORE, startsIn = -5, endsIn = 1)
        engine.decision = pauseCard
        openScreen()
        engine.decision = RuleDecision.Allow

        idleUntilMinute(1, plusMillis = 5_000)

        assertThat(overlays()).hasSize(1)
        assertThat(stats.outcomes).isEmpty()
    }
}
