package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import org.junit.Test

class StrictModeEvaluatorTest {
    private val relaxed = AntiScrollSettings()
    private val strict = AntiScrollSettings(strictMode = StrictModeConfig(enabled = true))

    @Test
    fun `turning strict mode off needs friction but turning it on does not`() {
        assertThat(StrictModeEvaluator.requiresFriction(strict, relaxed)).isTrue()
        assertThat(StrictModeEvaluator.requiresFriction(relaxed, strict)).isFalse()
    }

    @Test
    fun `saving unchanged settings needs no friction`() {
        assertThat(StrictModeEvaluator.requiresFriction(strict, strict)).isFalse()
    }
}
