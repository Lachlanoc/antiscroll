package io.github.lachlanoc.antiscroll.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.rules.rulesOnSchedule
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

internal const val CONTENT_THROTTLE_MILLIS = 150L
internal const val FOREGROUND_POLL_MILLIS = 500L

/** Slightly longer than the engine's 500ms settle time, so the re-check is not ignored by it. */
internal const val SETTLE_RECHECK_MILLIS = 550L

/** Going Home takes a moment, and the engine's cooldown after escalating is 1000ms. */
internal const val LEAVING_MILLIS = 1_050L

/** How long an announced window may take to come to the front before it counts as never opened. */
internal const val ENTRY_TIMEOUT_MILLIS = 3_000L

/**
 * Feeds events from the watched apps to the rule engine and carries out its decisions
 * (ARCHITECTURE section 4). Everything runs on the main thread, so the engine is never re-entered.
 *
 * Privacy: every screen read goes through [watchedRoot], which checks the package first. The only
 * thing read about any other app is the package name in [focusedPackage].
 */
class AntiScrollAccessibilityService : AccessibilityService() {
    /** One uninterrupted visit to a watched app. */
    private class Session(val app: TargetApp, val packageName: String, val startedAt: Long, val pollJob: Job)

    private val errorHandler = CoroutineExceptionHandler { _, error ->
        // Only the type: a message could contain anything.
        Log.w(TAG, "Background work failed: ${error.javaClass.simpleName}")
    }

    /** Replaced on every connection and cancelled when it ends. */
    private var scope = newScope()

    /** Never cancelled, so the last session is still written while the service is being destroyed. */
    private val statsScope = newScope()

    private lateinit var dependencies: ServiceDependencies
    private lateinit var overlays: OverlayController

    /** The time that schedules follow. Replaced in tests. */
    internal var localTime: () -> LocalDateTime = LocalDateTime::now

    private var isConnected = false
    private var settings = AntiScrollSettings()
    private var activePackages = emptySet<String>()

    private var session: Session? = null
    private val contentJobs = mutableMapOf<String, Job>()
    private val entryJobs = mutableMapOf<String, Job>()
    private var recheckJob: Job? = null
    private var pauseExpiryJob: Job? = null
    private var lastTreeReadAt = 0L
    private var lastScrollAt = 0L

    /** Until then, the app is on its way out after "Leave app", so its last events are ignored. */
    private var leavingUntil = 0L

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = endSession()
    }

    override fun onServiceConnected() {
        disconnect()
        dependencies = (application as ServiceDependenciesProvider).serviceDependencies
        overlays = OverlayController(this)
        scope = newScope()
        isConnected = true
        val screenOff = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenOffReceiver, screenOff, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOffReceiver, screenOff) // Only the system can send this broadcast.
        }

        applySettings(AntiScrollSettings()) // Watches nothing until the real settings are loaded.
        scope.launch {
            dependencies.settingsRepository.settings
                .retryWhen { cause, _ -> (cause is IOException).also { if (it) delay(1_000) } }
                .collect(::applySettings)
        }
        if (isDebuggable) {
            scope.launch {
                UiSnapshotCapture.state.collectLatest { if (it == UiSnapshotCapture.State.Requested) runCapture() }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (!isConnected || packageName !in activePackages || !isScreenOn()) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> onWindowStateChanged(packageName, event.className?.toString())
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> scheduleContentCheck(packageName)
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> onScrolled(packageName, event)
            else -> Unit
        }
    }

    /** After a rotation the cover is in the wrong place, and the app may not send another event. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isConnected) return
        overlays.suspendCover()
        val packageName = session?.packageName ?: return
        if (isPaused(packageName)) return // The full-screen card resizes itself.
        scheduleContentCheck(packageName)
        recheckAfter(SETTLE_RECHECK_MILLIS) // The app may still have its old layout at the first check.
    }

    override fun onInterrupt() {
        if (isConnected) overlays.removeAll()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (!isConnected) return
        isConnected = false
        // Before ending the session, so an open pause card is not recorded as the user leaving.
        overlays.removeAll()
        endSession()
        scope.cancel()
        contentJobs.clear()
        entryJobs.clear()
        pauseExpiryJob?.cancel()
        pauseExpiryJob = null
        activePackages = emptySet()
        unregisterReceiver(screenOffReceiver)
    }

    private fun applySettings(newSettings: AntiScrollSettings) {
        settings = newSettings
        activePackages = newSettings.activePackageNames()
        // Null if the system has just dropped the connection.
        serviceInfo?.let { info ->
            info.packageNames = scopedPackageNames(newSettings, packageName)
            serviceInfo = info
        }
        if (!isDebuggable || !newSettings.debugDumpEnabled) UiSnapshotCapture.clear()
        schedulePauseExpiry(newSettings)
        session?.let { current ->
            when {
                current.packageName !in activePackages -> endSession()
                newSettings.pauseState.isPaused(current.app, System.currentTimeMillis()) -> {
                    overlays.removeAll()
                    dependencies.ruleEngine.resetAppSession(current.app)
                }
            }
        }
    }

    /** Re-checks the foreground app as soon as an active pause expires, even if the user is still. */
    private fun schedulePauseExpiry(currentSettings: AntiScrollSettings) {
        pauseExpiryJob?.cancel()
        val nowWall = System.currentTimeMillis()
        val nextExpiry = currentSettings.pauseState.nextExpiryAfter(nowWall) ?: return
        pauseExpiryJob = scope.launch {
            delay((nextExpiry - nowWall).coerceAtLeast(0L) + 50L)
            session?.let { checkContent(it.packageName) }
            schedulePauseExpiry(settings)
        }
    }

    // region Events

    private fun onWindowStateChanged(packageName: String, className: String?) {
        if (isPaused(packageName)) return
        val root = watchedRoot(packageName)
        if (root == null) {
            // Often sent just before the new window becomes the active one. The engine still needs the
            // class name now: it is the only sign that TikTok was opened through a link.
            if (session?.packageName != packageName) expectEntry(packageName)
            evaluate(
                AccessibilityInputEvent.WindowStateChanged(packageName, className, now(), rootNode = null),
                isInFront = false,
            )
            scheduleContentCheck(packageName)
            return
        }
        startSession(packageName)
        val snapshot = readTree(root)
        evaluate(AccessibilityInputEvent.WindowStateChanged(packageName, className, now(), snapshot), isInFront = true)
    }

    /**
     * If the app never comes to the front, tells the engine that it was left. Without this, a late
     * event could leave a one-video exception behind for the next visit.
     */
    private fun expectEntry(packageName: String) {
        entryJobs.remove(packageName)?.cancel()
        entryJobs[packageName] = scope.launch {
            delay(ENTRY_TIMEOUT_MILLIS)
            entryJobs.remove(packageName)
            evaluateWithLocalTime(AccessibilityInputEvent.AppExited(packageName, now()))
        }
    }

    /**
     * Merges a burst of content changes into one check at its end. The delay does not restart with
     * each change: a playing video changes constantly, and would postpone the check forever.
     */
    private fun scheduleContentCheck(packageName: String) {
        if (packageName in contentJobs) return
        contentJobs[packageName] = scope.launch {
            delay(CONTENT_THROTTLE_MILLIS)
            contentJobs.remove(packageName)
            checkContent(packageName)
        }
    }

    /** Returns whether the screen could be checked. */
    private fun checkContent(packageName: String): Boolean {
        if (isPaused(packageName)) return false
        val root = watchedRoot(packageName) ?: return false
        startSession(packageName)
        val snapshot = readTree(root)
        evaluate(AccessibilityInputEvent.WindowContentChanged(packageName, now(), snapshot), isInFront = true)
        return true
    }

    private fun onScrolled(packageName: String, event: AccessibilityEvent) {
        if (isPaused(packageName)) return
        val isNewSession = session?.packageName != packageName
        val needsTree = needsTreeForScroll(packageName, event)
        lastScrollAt = now()
        val root = if (isNewSession || needsTree) watchedRoot(packageName) ?: return else null
        startSession(packageName)
        if (needsTree) contentJobs.remove(packageName)?.cancel() // This scroll brings the same news.
        evaluate(
            AccessibilityInputEvent.ViewScrolled(
                packageName = packageName,
                scrollDeltaY = event.scrollDeltaY.takeIf { it != UNDEFINED },
                itemIndex = event.fromIndex.takeIf { it >= 0 },
                timestampMillis = now(),
                rootNode = if (needsTree) root?.let(::readTree) else null,
            ),
            isInFront = root != null,
        )
    }

    /**
     * Whether the engine needs the tree to tell a swipe to a second Reel or Short from other scrolls.
     *
     * With a content check pending, the engine's last tree may predate a comments sheet, so the first
     * scroll of a gesture always gets a fresh one. Scrolling itself keeps changing the content, so
     * later scrolls are throttled like content changes.
     */
    private fun needsTreeForScroll(packageName: String, event: AccessibilityEvent): Boolean {
        val config = TargetApp.fromPackage(packageName)?.let(settings.appConfigs::get)
        if (config?.allowSingleItemFromDmOrLink != true) return false
        val hasUnseenChanges = packageName in contentJobs
        val startsGesture = now() - lastScrollAt >= CONTENT_THROTTLE_MILLIS
        if (hasUnseenChanges && startsGesture) return true
        // A short-form pager shows one item, or two during the swipe. Ordinary lists show more.
        val mayBePager = event.fromIndex < 0 || event.toIndex - event.fromIndex <= 1
        return (hasUnseenChanges || mayBePager) && now() - lastTreeReadAt >= CONTENT_THROTTLE_MILLIS
    }

    /** Nothing to decide while a card covers the app, or while the user is on the way out. */
    private fun isPaused(packageName: String): Boolean =
        session?.packageName == packageName && (overlays.isCardShowing || now() < leavingUntil)

    // endregion

    // region Reading the screen

    /** The active window's root, but only if it belongs to [packageName] and that app is watched. */
    private fun watchedRoot(packageName: String): AccessibilityNodeInfo? {
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getRootInActiveWindow(0) // No prefetching: this may be an app we must not read.
        } else {
            rootInActiveWindow
        }
        return root?.takeIf { packageName in activePackages && it.packageName?.toString() == packageName }
    }

    private fun readTree(root: AccessibilityNodeInfo) = root.toSnapshot().also { lastTreeReadAt = now() }

    /** The focused app's package, or null if there is none (notification shade, mid-transition). Never store or log it. */
    private fun focusedPackage(): String? {
        val window = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) window?.getRoot(0) else window?.root
        return root?.packageName?.toString()
    }

    // endregion

    // region Session

    private fun startSession(packageName: String) {
        if (session?.packageName == packageName) return
        endSession()
        entryJobs.remove(packageName)?.cancel()
        val app = TargetApp.fromPackage(packageName) ?: return
        // No event arrives from unwatched apps, so leaving can only be noticed by looking.
        val pollJob = scope.launch {
            var appliedRules = rulesOnSchedule(app)
            while (true) {
                delay(FOREGROUND_POLL_MILLIS)
                val focused = focusedPackage()
                if (focused != null && focused != packageName) {
                    endSession()
                    break
                }
                val rules = rulesOnSchedule(app)
                // If the screen cannot be checked now, the next round tries again.
                if (rules != appliedRules && applyScheduleChange(packageName, rules)) appliedRules = rules
            }
        }
        session = Session(app, packageName, now(), pollJob)
    }

    /**
     * Looks at the screen again after a schedule started or ended, because a user who sits still
     * causes no event. An open pause card stays until the user answers it.
     */
    private fun applyScheduleChange(packageName: String, rules: AppRuleConfig?): Boolean {
        // Events are ignored while the block card shows, so it would never go away by itself.
        if (overlays.isBlockCardShowing && rules?.blockedSurfaces?.contains(SurfaceType.FULL_APP) != true) {
            overlays.hideCard()
        }
        return checkContent(packageName)
    }

    private fun endSession() {
        val ended = session ?: return
        session = null
        ended.pollJob.cancel()
        recheckJob?.cancel()
        contentJobs.remove(ended.packageName)?.cancel()
        leavingUntil = 0L

        val leftDuringPause = overlays.isPauseCardShowing
        overlays.removeAll()
        val endedAt = now()
        evaluateWithLocalTime(AccessibilityInputEvent.AppExited(ended.packageName, endedAt))
        if (leftDuringPause) recordAntiScroll(ended.app, AntiScrollOutcome.LEFT_APP)
        recordStats { recordSessionDuration(ended.app, endedAt - ended.startedAt, System.currentTimeMillis()) }
    }

    // endregion

    // region Decisions

    /** [isInFront] is whether the app was just seen in the active window. */
    private fun evaluate(event: AccessibilityInputEvent, isInFront: Boolean) {
        val decision = evaluateWithLocalTime(event)
        if (!isInFront && !confirmInFront(event.packageName, decision)) return

        if (decision !is RuleDecision.CoverRegion) overlays.hideCover()
        when (decision) {
            RuleDecision.Allow -> Unit
            is RuleDecision.BlockAndGoBack -> goBack(decision)
            is RuleDecision.SwitchTab -> switchTab(decision, event.packageName)
            is RuleDecision.CoverRegion ->
                if (overlays.showCover(decision)) recordBlock(decision.app, decision.surface)
            is RuleDecision.ShowFullBlockOverlay ->
                if (overlays.showBlockCard(decision.app, decision.message, onLeave = ::leaveApp)) {
                    recordBlock(decision.app, decision.surface)
                }
            is RuleDecision.ShowAntiScrollOverlay -> showPauseCard(decision, event.packageName)
        }
    }

    /**
     * Whether to carry out a [decision] made without seeing the app in the active window. Never press
     * Back on, or draw over, an app the user has switched to since the last poll.
     */
    private fun confirmInFront(packageName: String, decision: RuleDecision): Boolean {
        val isCurrent = session?.packageName == packageName
        // Allowing an app in the background must not uncover the one in front.
        if (decision == RuleDecision.Allow) return isCurrent
        val focused = focusedPackage()
        if (focused == packageName) {
            startSession(packageName) // So that whatever is drawn now is also removed.
            return true
        }
        // Only this app was left: the session may belong to another watched app that is in front.
        if (focused != null && isCurrent) endSession()
        return false
    }

    private fun evaluateWithLocalTime(event: AccessibilityInputEvent): RuleDecision {
        val local = localTime()
        return dependencies.ruleEngine.evaluate(
            event = event,
            settings = settings,
            localDayOfWeek = local.dayOfWeek.value,
            localMinuteOfDay = local.hour * 60 + local.minute,
            nowWallMillis = System.currentTimeMillis(),
        )
    }

    private fun rulesOnSchedule(app: TargetApp): AppRuleConfig? {
        val local = localTime()
        return settings.rulesOnSchedule(app, local.dayOfWeek.value, local.hour * 60 + local.minute)
    }

    private fun goBack(decision: RuleDecision.BlockAndGoBack) {
        performGlobalAction(if (decision.escalateToHome) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)
        overlays.showBanner(decision.bannerMessage)
        recordBlock(decision.app, decision.surface)
        recheckAfter(if (decision.escalateToHome) LEAVING_MILLIS else SETTLE_RECHECK_MILLIS)
    }

    private fun switchTab(decision: RuleDecision.SwitchTab, packageName: String) {
        val tab = watchedRoot(packageName)?.findClickable(decision.targetBounds, decision.targetLabel)
        if (tab?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            overlays.showBanner(decision.bannerMessage)
            recordBlock(decision.app, decision.surface)
        }
        // Even if the tab is gone: the engine has counted an attempt and is ignoring the surface.
        recheckAfter(SETTLE_RECHECK_MILLIS)
    }

    private fun showPauseCard(decision: RuleDecision.ShowAntiScrollOverlay, packageName: String) {
        val snoozeSeconds = settings.antiScroll.snoozeDurationSeconds
        overlays.showPauseCard(
            decision = decision,
            snoozeSeconds = snoozeSeconds,
            onLeave = {
                recordAntiScroll(decision.app, AntiScrollOutcome.LEFT_APP)
                leaveApp()
            },
            onContinue = {
                overlays.hideCard()
                dependencies.ruleEngine.recordAntiScrollSnooze(decision.app, now(), snoozeSeconds)
                recordAntiScroll(decision.app, AntiScrollOutcome.CONTINUED)
                scheduleContentCheck(packageName) // Events were ignored while the card was showing.
            },
        )
    }

    private fun leaveApp() {
        overlays.hideCard()
        leavingUntil = now() + LEAVING_MILLIS
        performGlobalAction(GLOBAL_ACTION_HOME)
        recheckAfter(LEAVING_MILLIS)
    }

    /** Looks again after an action, in case it did not work and no further event arrives. */
    private fun recheckAfter(delayMillis: Long) {
        recheckJob?.cancel()
        recheckJob = scope.launch {
            delay(delayMillis)
            session?.let { checkContent(it.packageName) }
        }
    }

    // endregion

    /** Waits for the user to reach a screen in a watched app. Cancelled when the request is. */
    private suspend fun runCapture() {
        val requestedAt = now()
        while (now() - requestedAt < UiSnapshotCapture.REQUEST_EXPIRY_MILLIS) {
            delay(1_000)
            if (!isDebuggable || !settings.debugDumpEnabled) break
            val current = session ?: continue
            if (now() - maxOf(requestedAt, current.startedAt) < UiSnapshotCapture.CAPTURE_DELAY_MILLIS) continue
            val root = watchedRoot(current.packageName) ?: continue
            overlays.showBanner(getString(R.string.overlay_snapshot_captured))
            UiSnapshotCapture.deliver(readTree(root))
            return
        }
        UiSnapshotCapture.clear()
    }

    private fun recordBlock(app: TargetApp, surface: SurfaceType) =
        recordStats { recordBlock(app, surface, System.currentTimeMillis()) }

    private fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome) =
        recordStats { recordAntiScroll(app, outcome, System.currentTimeMillis()) }

    private fun recordStats(write: suspend StatsRepository.() -> Unit) {
        val stats = dependencies.statsRepository
        statsScope.launch { stats.write() }
    }

    private val isDebuggable: Boolean
        get() = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun isScreenOn() = getSystemService(PowerManager::class.java).isInteractive

    /** For the engine and durations. Unlike the wall clock, it never jumps. */
    private fun now(): Long = SystemClock.elapsedRealtime()

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errorHandler)

    private companion object {
        const val TAG = "AntiScroll"

        /** `AccessibilityRecord`'s value for a scroll delta the app did not report. */
        const val UNDEFINED = -1
    }
}
