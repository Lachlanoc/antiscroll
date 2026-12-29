package io.github.lachlanoc.antiscroll.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PhraseCheckTest {
    @Test
    fun `typing, swiped words, corrections and deleting are not pastes`() {
        assertThat(looksLikePaste("I a", "I am")).isFalse()
        assertThat(looksLikePaste("I am ", "I am choosing ")).isFalse()
        assertThat(looksLikePaste("I am chosing", "I am choosing")).isFalse()
        assertThat(looksLikePaste("I am choosing this", "")).isFalse()
        assertThat(looksLikePaste("aaa", "aaaa")).isFalse()
    }

    @Test
    fun `inserting several words or a very long run at once is a paste`() {
        assertThat(looksLikePaste("", "The feed will still be there tomorrow.")).isTrue()
        assertThat(looksLikePaste("The ", "The feed will")).isTrue()
        assertThat(looksLikePaste("x", "The feed")).isTrue()
        assertThat(looksLikePaste("", "a".repeat(25))).isTrue()
    }

    @Test
    fun `matching is exact apart from curly quotes and spacing`() {
        assertThat(phraseMatches("I don't need this", "I don\u2019t  need this ")).isTrue()
        assertThat(phraseMatches("I need this", "i need this")).isFalse()
        assertThat(phraseMatches("I need this.", "I need this")).isFalse()
    }
}
