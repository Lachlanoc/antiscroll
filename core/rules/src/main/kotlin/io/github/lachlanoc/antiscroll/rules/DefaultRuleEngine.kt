package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.RuleEngine
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

/**
 * Decides what to do about each accessibility event. Keeps a little state per app, in memory only
 * and without any screen text. Not thread-safe: call it from one thread. Timestamps passed to
 * [evaluate] and [recordAntiScrollSnooze] must come from the same clock.
 */
class DefaultRuleEngine : RuleEngine {
    /** What is known about the current visit to an app. Dropped when the user leaves it. */
    private class AppSession {
        var detected: DetectedSurface? = null
        var isInMessages = false
        var singleItem: SingleItemSession? = null
        val tikTokLink = TikTokLinkVisit()
        val loopGuard = LoopGuard()
        val feedOrigin = FeedOrigin()
        val cadence = ScrollCadence()
    }

    private sealed interface BlockResult {
        data object NotBlocked : BlockResult

        /** A blocked surface is on its way out, so nothing else should happen to it either. */
        data object Settling : BlockResult
        data class Act(val decision: RuleDecision) : BlockResult
    }

    private val sessions = mutableMapOf<TargetApp, AppSession>()
    private val snoozedUntil = mutableMapOf<TargetApp, Long>()
    private var nextRecallPrompt = 0

    override fun evaluate(
        event: AccessibilityInputEvent,
        settings: AntiScrollSettings,
        localDayOfWeek: Int,
        localMinuteOfDay: Int,
        nowWallMillis: Long,
    ): RuleDecision {
        val app = TargetApp.fromPackage(event.packageName) ?: return RuleDecision.Allow
        val config = settings.rulesOnSchedule(app, localDayOfWeek, localMinuteOfDay)?.takeIf {
            event !is AccessibilityInputEvent.AppExited && !settings.pauseState.isPaused(app, nowWallMillis)
        }
        if (config == null) {
            resetAppSession(app)
            return RuleDecision.Allow
        }

        val session = sessions.getOrPut(app) { AppSession() }
        val tree = event.root()?.takeIf { it.packageName == event.packageName }?.let(::UiTree)
        val block = if (app == TargetApp.TIKTOK) {
            evaluateTikTok(session, event, tree, config, settings)
        } else {
            evaluateSurface(session, event, tree, config)
        }
        val interrupt = config.antiScrollEnabled && shouldInterrupt(app, session, event, settings)
        return when (block) {
            is BlockResult.Act -> block.decision
            BlockResult.Settling -> RuleDecision.Allow
            BlockResult.NotBlocked -> if (interrupt) interrupt(app, session, settings) else RuleDecision.Allow
        }
    }

    override fun recordAntiScrollSnooze(app: TargetApp, nowMillis: Long, durationSeconds: Int) {
        snoozedUntil[app] = nowMillis + durationSeconds * 1000L
        sessions[app]?.cadence?.clear()
    }

    /** Forgets the current visit to [app]. A snooze lasts its full time even if the user leaves. */
    override fun resetAppSession(app: TargetApp) {
        sessions.remove(app)
    }

    private fun evaluateSurface(
        session: AppSession,
        event: AccessibilityInputEvent,
        tree: UiTree?,
        config: AppRuleConfig,
    ): BlockResult {
        val now = event.timestampMillis
        if (tree != null) {
            val detector = SurfaceDetector.forApp(config.app)
            session.detected = detector?.detect(tree)
            session.isInMessages = detector?.isInMessages(tree) == true
            if (session.detected?.player == null) {
                session.feedOrigin.onScreen(detector?.isHomeScreen(tree) == true, now)
            }
            session.singleItem = continueVisit(session, session.detected?.player, now)
        }
        val visit = session.singleItem
        val wasPastFirstItem = visit?.isPastFirstItem == true
        if (event is AccessibilityInputEvent.ViewScrolled) {
            visit?.onScroll(event.scrollDeltaY, event.itemIndex, now)
        }

        val detected = session.detected?.takeIf { it.surface in config.blockedSurfaces }
            ?: return BlockResult.NotBlocked
        val surface = detected.surface
        if (config.allowsSingleItem && visit?.allowsPlayback == true) return BlockResult.NotBlocked
        if (detected.action is SurfaceAction.Cover) {
            val message = blockedMessage(surface)
            return BlockResult.Act(RuleDecision.CoverRegion(config.app, surface, detected.action.bounds, message))
        }

        // Without a snapshot the surface may be gone already, unless this very event swiped to the next video.
        val hasJustSwiped = visit?.isPastFirstItem == true && !wasPastFirstItem
        if (tree == null && !hasJustSwiped) return BlockResult.Settling
        return when (session.loopGuard.next(surface, now)) {
            LoopGuard.Outcome.WAIT -> BlockResult.Settling
            LoopGuard.Outcome.ESCALATE -> BlockResult.Act(goBack(config.app, surface, escalateToHome = true))
            LoopGuard.Outcome.ATTEMPT -> BlockResult.Act(
                if (detected.action is SurfaceAction.SwitchTab) {
                    RuleDecision.SwitchTab(
                        config.app,
                        surface,
                        detected.action.target,
                        detected.action.label,
                        blockedMessage(surface),
                    )
                } else {
                    goBack(config.app, surface, escalateToHome = false)
                },
            )
        }
    }

    private fun continueVisit(session: AppSession, player: ShortFormPlayer?, now: Long): SingleItemSession? {
        val visit = session.singleItem
        return when {
            player == null -> null
            visit == null || visit.isReplacedBy(player) -> startVisit(session.feedOrigin, player, now)
            else -> visit.apply { onPlayer(player) }
        }
    }

    private fun startVisit(feedOrigin: FeedOrigin, player: ShortFormPlayer, now: Long): SingleItemSession {
        val isFromFeed = player.entry == PlayerEntry.OTHER && feedOrigin.isOriginAt(now)
        if (!isFromFeed) feedOrigin.clear()
        return SingleItemSession(now, if (isFromFeed) player.copy(entry = PlayerEntry.HOME_FEED) else player)
    }

    private fun evaluateTikTok(
        session: AppSession,
        event: AccessibilityInputEvent,
        tree: UiTree?,
        config: AppRuleConfig,
        settings: AntiScrollSettings,
    ): BlockResult {
        val now = event.timestampMillis
        val link = session.tikTokLink
        if (event is AccessibilityInputEvent.WindowStateChanged) link.onWindow(event.className, now)
        if (tree != null) link.onScreen(tree, now)
        if (event is AccessibilityInputEvent.ViewScrolled) link.onScroll(event.scrollDeltaY, event.itemIndex, now)

        if (SurfaceType.FULL_APP !in config.blockedSurfaces) return BlockResult.NotBlocked
        if (config.allowsSingleItem && link.allowsPlayback) return BlockResult.NotBlocked
        val message = settings.fullAppBlockMessage?.takeIf { it.isNotBlank() } ?: "${config.app.displayName} is blocked"
        return BlockResult.Act(RuleDecision.ShowFullBlockOverlay(config.app, SurfaceType.FULL_APP, message))
    }

    private fun shouldInterrupt(
        app: TargetApp,
        session: AppSession,
        event: AccessibilityInputEvent,
        settings: AntiScrollSettings,
    ): Boolean {
        // Ignore purely sideways scrolls: carousels advance on their own while the user is passive.
        if (event !is AccessibilityInputEvent.ViewScrolled || event.scrollDeltaY == 0) return false
        if (session.isInMessages) return false
        if (event.timestampMillis < (snoozedUntil[app] ?: Long.MIN_VALUE)) return false
        return session.cadence.onScroll(event.timestampMillis, settings.antiScroll)
    }

    private fun interrupt(app: TargetApp, session: AppSession, settings: AntiScrollSettings): RuleDecision {
        session.cadence.clear() // Start over, so the rest of this fling does not trigger again.
        val config = settings.antiScroll
        val prompt = if (config.showRecallPrompts) {
            RecallPrompts.ALL[nextRecallPrompt].also { nextRecallPrompt = (nextRecallPrompt + 1) % RecallPrompts.ALL.size }
        } else {
            null
        }
        return RuleDecision.ShowAntiScrollOverlay(app, config.pauseCountdownSeconds, config.customMessage, prompt)
    }

    private fun goBack(app: TargetApp, surface: SurfaceType, escalateToHome: Boolean) =
        RuleDecision.BlockAndGoBack(app, surface, blockedMessage(surface), escalateToHome)

    private fun blockedMessage(surface: SurfaceType): String {
        val name = when (surface) {
            SurfaceType.REELS -> "Reels"
            SurfaceType.EXPLORE -> "Explore"
            SurfaceType.SHORTS -> "Shorts"
            SurfaceType.FOR_YOU -> "For You"
            SurfaceType.VIDEO -> "Video"
            SurfaceType.HOME_FEED -> "Home feed"
            SurfaceType.FULL_APP -> "App"
        }
        return "$name blocked by AntiScroll"
    }

    private fun AccessibilityInputEvent.root() = when (this) {
        is AccessibilityInputEvent.WindowStateChanged -> rootNode
        is AccessibilityInputEvent.WindowContentChanged -> rootNode
        is AccessibilityInputEvent.ViewScrolled -> rootNode
        is AccessibilityInputEvent.AppExited -> null
    }
}
