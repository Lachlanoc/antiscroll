package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.RuleDecision
import org.junit.Test

class DefaultRuleEngineTest {
    @Test
    fun `default settings allow a blockable surface`() {
        val event = AccessibilityInputEvent.WindowContentChanged(
            packageName = "com.instagram.android",
            timestampMillis = 0,
            rootNode = Fixtures.load("instagram/reels"),
        )

        val decision = DefaultRuleEngine().evaluate(event, AntiScrollSettings(), localDayOfWeek = 1, localMinuteOfDay = 0)

        assertThat(decision).isEqualTo(RuleDecision.Allow)
    }
}
