package io.github.lachlanoc.antiscroll.service

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class NodeReaderTest {
    private val app = "com.instagram.android"

    private fun UiNodeSnapshot.count(): Int = 1 + children.sumOf { it.count() }
    private fun UiNodeSnapshot.depth(): Int = 1 + (children.maxOfOrNull { it.depth() } ?: 0)

    @Test
    fun `copies fields and keeps the order of children`() {
        val root = node(
            app,
            node(app, node(app, text = "a1"), text = "a", bounds = NodeBounds(1, 2, 3, 4), clickable = true),
            node(app, text = "b"),
        )

        val snapshot = root.toSnapshot()

        assertThat(snapshot.children.map { it.text }).containsExactly("a", "b").inOrder()
        val first = snapshot.children.first()
        assertThat(first.packageName).isEqualTo(app)
        assertThat(first.bounds).isEqualTo(NodeBounds(1, 2, 3, 4))
        assertThat(first.isClickable).isTrue()
        assertThat(first.children.single().text).isEqualTo("a1")
    }

    @Test
    fun `stops at 30 levels`() {
        val deep = (1..50).fold(node(app)) { child, _ -> node(app, child) }

        assertThat(deep.toSnapshot().depth()).isEqualTo(30)
    }

    @Test
    fun `stops at 400 nodes but still reaches the tab bar after a long feed`() {
        val feed = node(app, *Array(20) { node(app, *Array(50) { node(app) }) })
        val tabBar = node(app, text = "tabs")

        val snapshot = node(app, feed, tabBar).toSnapshot()

        assertThat(snapshot.count()).isEqualTo(400)
        assertThat(snapshot.children.last().text).isEqualTo("tabs")
    }

    @Test
    fun `skips embedded nodes from another package and children of hidden nodes`() {
        val root = node(
            app,
            node("com.bank", text = "balance"),
            node(app, node(app, text = "off-screen"), visible = false, text = "page"),
        )

        val snapshot = root.toSnapshot()

        assertThat(snapshot.children.map { it.text }).containsExactly("page")
        assertThat(snapshot.children.single().children).isEmpty()
    }

    @Test
    fun `finds only a clickable node with the exact bounds and expected label`() {
        val bounds = NodeBounds(10, 0, 20, 10)
        val tab = node(app, node(app, text = "Following, tab 2 of 2"), bounds = bounds, clickable = true)
        val root = node(app, node(app, tab, bounds = bounds))

        assertThat(root.findClickable(bounds, "Following")).isEqualTo(tab)
        assertThat(root.findClickable(bounds, "following")).isEqualTo(tab)
        assertThat(root.findClickable(bounds, "Delete")).isNull()
        assertThat(root.findClickable(NodeBounds(10, 0, 20, 11), "Following")).isNull()
    }

    @Test
    fun `findClickable skips invisible child labels and foreign packages`() {
        val bounds = NodeBounds(10, 0, 20, 10)
        val tab = node(
            app,
            node(app, text = "Following", visible = false),
            node("com.other.app", text = "Following"),
            bounds = bounds,
            clickable = true,
        )
        val root = node(app, tab)

        assertThat(root.findClickable(bounds, "Following")).isNull()
    }

    @Test
    fun `exported JSON has no screen text`() {
        val json = redactedJson(node(app, node(app, text = "secret message"), node(app, text = "Reels")).toSnapshot())

        assertThat(json).doesNotContain("secret")
        assertThat(json).contains("[REDACTED len=14]")
        assertThat(json).contains("Reels")
        assertThat(json).contains("\"isSelected\": false")
    }
}
