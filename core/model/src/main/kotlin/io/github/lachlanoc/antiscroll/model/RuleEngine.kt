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
    data object Allow : RuleDecision

    data class BlockAndGoBack(
        val app: TargetApp,
        val surface: SurfaceType,
        val bannerMessage: String,
        val escalateToHome: Boolean = false,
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
    ): RuleDecision

    fun recordAntiScrollSnooze(app: TargetApp, nowMillis: Long, durationSeconds: Int)
    fun resetAppSession(app: TargetApp)
}
