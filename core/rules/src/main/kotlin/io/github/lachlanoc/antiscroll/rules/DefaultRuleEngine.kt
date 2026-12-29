package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.RuleEngine
import io.github.lachlanoc.antiscroll.model.TargetApp

/** Stub: allows everything until the detectors land in `feat/rules-engine`. */
class DefaultRuleEngine : RuleEngine {
    override fun evaluate(
        event: AccessibilityInputEvent,
        settings: AntiScrollSettings,
        localDayOfWeek: Int,
        localMinuteOfDay: Int,
    ): RuleDecision = RuleDecision.Allow

    override fun recordAntiScrollSnooze(app: TargetApp, nowMillis: Long, durationSeconds: Int) = Unit

    override fun resetAppSession(app: TargetApp) = Unit
}
