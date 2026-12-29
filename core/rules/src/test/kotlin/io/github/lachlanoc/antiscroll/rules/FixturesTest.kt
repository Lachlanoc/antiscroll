package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.UiNodeRedactor
import org.junit.Test

class FixturesTest {
    @Test
    fun `every fixture parses, belongs to a target app and is fully redacted`() {
        val names = Fixtures.names()
        assertThat(names).isNotEmpty()

        for (name in names) {
            val snapshot = Fixtures.load(name)
            assertWithMessage(name).that(TargetApp.fromPackage(snapshot.packageName)).isNotNull()

            // Redacting again may only change the length recorded in existing placeholders.
            val alreadyRedacted = snapshot.toString().replace(PLACEHOLDER, "")
            val redactedAgain = UiNodeRedactor.redact(snapshot).toString().replace(PLACEHOLDER, "")
            assertWithMessage("$name contains unredacted text").that(alreadyRedacted == redactedAgain).isTrue()
        }
    }

    private companion object {
        val PLACEHOLDER = Regex("""\[REDACTED len=\d+]""")
    }
}
