package io.github.lachlanoc.antiscroll.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UiNodeRedactorTest {
    private fun node(
        text: String? = null,
        description: String? = null,
        id: String? = null,
        children: List<UiNodeSnapshot> = emptyList(),
    ) = UiNodeSnapshot(
        packageName = "com.instagram.android",
        viewIdResourceName = id,
        text = text,
        contentDescription = description,
        children = children,
    )

    @Test
    fun `redacts text and descriptions at every depth`() {
        val tree = node(
            text = "secret one",
            children = listOf(node(description = "secret two", children = listOf(node(text = "secret three")))),
        )

        val redacted = UiNodeRedactor.redact(tree)

        assertThat(redacted.toString()).doesNotContain("secret")
        assertThat(redacted.text).isEqualTo("[REDACTED len=10]")
        assertThat(redacted.children.single().children.single().text).isEqualTo("[REDACTED len=12]")
    }

    @Test
    fun `keeps exact safe labels but not text containing them`() {
        assertThat(UiNodeRedactor.redact(node(description = " Reels ")).contentDescription).isEqualTo("Reels")
        assertThat(UiNodeRedactor.redact(node(text = "Home address")).text).isEqualTo("[REDACTED len=12]")
        assertThat(UiNodeRedactor.redact(node(text = "  ")).text).isNull()
    }

    @Test
    fun `zeroes runtime UUIDs in resource ids and keeps ordinary ids`() {
        assertThat(UiNodeRedactor.redact(node(id = "12345678-abcd-4bcd-8bcd-1234567890ab-composer")).viewIdResourceName)
            .isEqualTo("00000000-0000-0000-0000-000000000000-composer")
        assertThat(UiNodeRedactor.redact(node(id = "com.instagram.android:id/clips_tab")).viewIdResourceName)
            .isEqualTo("com.instagram.android:id/clips_tab")
    }
}
