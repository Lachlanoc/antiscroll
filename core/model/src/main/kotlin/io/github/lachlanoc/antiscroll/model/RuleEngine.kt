package io.github.lachlanoc.antiscroll.model

sealed interface AccessibilityInputEvent {
    val packageName: String
    val timestampMillis: Long

    data class WindowStateChanged(
        override val packageName: String,
        val className: String?,
        override val timestampMillis: Long,
        val rootNode: UiNodeSnapshot?,
    ) : AccessibilityInputEvent

    data class WindowContentChanged(
        override val packageName: String,
        override val timestampMillis: Long,
        val rootNode: UiNodeSnapshot?,
    ) : AccessibilityInputEvent

    data class ViewScrolled(
        override val packageName: String,
        val scrollDeltaY: Int?,
        val itemIndex: Int?,
        override val timestampMillis: Long,
        val rootNode: UiNodeSnapshot?,
    ) : AccessibilityInputEvent

    data class AppExited(
        override val packageName: String,
        override val timestampMillis: Long,
    ) : AccessibilityInputEvent
}

sealed interface RuleDecision {
    /** Nothing to do. Removes any region cover that is showing. */
    data object Allow : RuleDecision

    data class BlockAndGoBack(
        val app: TargetApp,
        val surface: SurfaceType,
        val bannerMessage: String,
        val escalateToHome: Boolean = false,
    ) : RuleDecision

    /** Click the tab labelled [targetLabel] at [targetBounds] (screen coordinates) to leave the blocked one, e.g. X's Following tab. */
    data class SwitchTab(
        val app: TargetApp,
        val surface: SurfaceType,
        val targetBounds: NodeBounds,
        val targetLabel: String,
        val bannerMessage: String,
    ) : RuleDecision

    /**
     * Cover only [bounds] (screen coordinates), leaving the rest of the app usable. The cover stays
     * until a different decision, so the engine repeats this one for as long as the surface is
     * showing, including for events that have no `rootNode`.
     */
    data class CoverRegion(
        val app: TargetApp,
        val surface: SurfaceType,
        val bounds: NodeBounds,
        val message: String,
    ) : RuleDecision

    data class ShowFullBlockOverlay(
        val app: TargetApp,
        val surface: SurfaceType,
        val message: String,
    ) : RuleDecision

    data class ShowAntiScrollOverlay(
        val app: TargetApp,
        val countdownSeconds: Int,
        val message: String,
        val recallPrompt: String?,
    ) : RuleDecision
}

interface RuleEngine {
    fun evaluate(
        event: AccessibilityInputEvent,
        settings: AntiScrollSettings,
        localDayOfWeek: Int,      // ISO-8601 1..7
        localMinuteOfDay: Int,    // 0..1439
        nowWallMillis: Long = event.timestampMillis,
    ): RuleDecision

    fun recordAntiScrollSnooze(app: TargetApp, nowMillis: Long, durationSeconds: Int)
    fun resetAppSession(app: TargetApp)
}
