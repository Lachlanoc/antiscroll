package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot

/** A visible node together with its position in the tree. */
internal class UiNode(private val snapshot: UiNodeSnapshot, val parent: UiNode?, val depth: Int) {
    val children = mutableListOf<UiNode>()

    /** Resource name without its package: `com.app:id/foo` and the Compose test tag `foo` are both `foo`. */
    val id: String? = snapshot.viewIdResourceName?.substringAfter(":id/")
    val className: String get() = snapshot.className.orEmpty()
    val text: String? get() = snapshot.text
    val bounds: NodeBounds? get() = snapshot.bounds
    val isSelected: Boolean get() = snapshot.isSelected
    val isScrollable: Boolean get() = snapshot.isScrollable
    val isClickable: Boolean get() = snapshot.isClickable

    /**
     * Whether this node, or a node up to two levels below it, is labelled [label]. Ignores case
     * and position suffixes such as "Home, tab 1 of 6". Containers often leave the label to a child.
     */
    fun isLabelled(label: String, levels: Int = 2): Boolean =
        matches(snapshot.text, label) || matches(snapshot.contentDescription, label) ||
            (levels > 0 && children.any { it.isLabelled(label, levels - 1) })

    fun isInside(other: UiNode): Boolean = generateSequence(parent) { it.parent }.any { it === other }

    private fun matches(value: String?, label: String) =
        value != null && value.substringBefore(',').trim().equals(label, ignoreCase = true)
}

/**
 * The visible part of a snapshot. An invisible node hides everything below it, so surfaces kept on
 * off-screen pages are never seen. Walks breadth-first, so that a long feed which reaches
 * [MAX_NODES] cannot push out the tabs and containers near the root.
 */
internal class UiTree(root: UiNodeSnapshot) {
    val nodes: List<UiNode>
    val window: NodeBounds? = root.bounds
    private val nodesById: Map<String?, List<UiNode>>

    init {
        val found = mutableListOf<UiNode>()
        val queue = ArrayDeque<Pair<UiNodeSnapshot, UiNode?>>()
        queue += root to null
        while (queue.isNotEmpty() && found.size < MAX_NODES) {
            val (snapshot, parent) = queue.removeFirst()
            if (!snapshot.isVisibleToUser) continue
            val node = UiNode(snapshot, parent, depth = if (parent == null) 0 else parent.depth + 1)
            parent?.children?.add(node)
            found += node
            if (node.depth < MAX_DEPTH) snapshot.children.forEach { queue += it to node }
        }
        nodes = found
        nodesById = found.groupBy { it.id }
    }

    fun withId(vararg ids: String): List<UiNode> = ids.flatMap { nodesById[it].orEmpty() }

    fun has(vararg ids: String): Boolean = ids.any { it in nodesById }

    /** Whether [node] fills at least these fractions of the window. Unknown bounds are not held against it. */
    fun fills(node: UiNode, width: Double = 0.5, height: Double = 0.5): Boolean {
        val bounds = node.bounds ?: return true
        val window = window ?: return bounds.width > 0 && bounds.height > 0
        val visibleWidth = minOf(bounds.right, window.right) - maxOf(bounds.left, window.left)
        val visibleHeight = minOf(bounds.bottom, window.bottom) - maxOf(bounds.top, window.top)
        return visibleWidth > 0 && visibleHeight > 0 &&
            visibleWidth >= window.width * width && visibleHeight >= window.height * height
    }

    /** The selected bottom navigation tab, if it is labelled [label]. */
    fun selectedBottomTab(label: String): UiNode? = nodes.firstOrNull {
        it.isSelected && isInBottomBar(it) && it.isLabelled(label)
    }

    fun isInBottomBar(node: UiNode): Boolean {
        val bounds = node.bounds ?: return false
        val window = window ?: return false
        return bounds.top >= window.top + window.height * 3 / 4
    }

    /**
     * Whether a separate vertical list, such as a comments sheet, is open beside or over [player].
     * It takes the scrolling, so scroll events do not mean that the player moved on.
     */
    fun hasListOver(player: UiNode): Boolean = nodes.any {
        it.isScrollable && "Horizontal" !in it.className && "ViewPager" !in it.className &&
            it !== player && !it.isInside(player) && !player.isInside(it) &&
            fills(it, width = 0.5, height = 0.2)
    }

    /** The full-width part of the window between [top] and [bottom], or null if nothing is left. */
    fun region(top: Int?, bottom: Int?): NodeBounds? {
        val window = window ?: return null
        val region = window.copy(
            top = maxOf(window.top, top ?: window.top),
            bottom = minOf(window.bottom, bottom ?: window.bottom),
        )
        return region.takeIf { it.width > 0 && it.height > 0 }
    }

    private companion object {
        const val MAX_DEPTH = 30
        const val MAX_NODES = 400
    }
}

internal val NodeBounds.width: Int get() = right - left
internal val NodeBounds.height: Int get() = bottom - top
