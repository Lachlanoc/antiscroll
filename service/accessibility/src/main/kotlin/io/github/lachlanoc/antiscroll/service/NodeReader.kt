package io.github.lachlanoc.antiscroll.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot

/** Levels read from a tree, counting the root as level 1. */
internal const val MAX_TREE_DEPTH = 30

/** Nodes read from a tree. Also caps failed child lookups, since each can be a call into the app. */
internal const val MAX_TREE_NODES = 400

private class WalkedNode(val node: AccessibilityNodeInfo, val parentIndex: Int, val depth: Int)

/**
 * Copies the tree under this node into memory. Only call it on a root whose package has already
 * been checked. The result holds screen text, so it must never be logged or stored.
 */
internal fun AccessibilityNodeInfo.toSnapshot(
    maxDepth: Int = MAX_TREE_DEPTH,
    maxNodes: Int = MAX_TREE_NODES,
): UiNodeSnapshot {
    val rootPackage = packageName?.toString().orEmpty()
    val walked = walk(maxDepth, maxNodes)
    val children = Array(walked.size) { ArrayDeque<UiNodeSnapshot>() }
    // Children always come after their parent, so going backwards completes them first.
    for (index in walked.indices.reversed()) {
        val snapshot = walked[index].node.toSnapshotWithoutChildren(rootPackage).copy(children = children[index].toList())
        if (index == 0) return snapshot
        children[walked[index].parentIndex].addFirst(snapshot)
    }
    error("walk() always returns the root")
}

/**
 * The live node to click for a `SwitchTab` decision, or null if it is gone or no longer carries
 * [expectedLabel]. Re-checking the label guards against clicking a different control if the screen
 * shifted between detection and action.
 */
internal fun AccessibilityNodeInfo.findClickable(bounds: NodeBounds, expectedLabel: String): AccessibilityNodeInfo? {
    val walked = walk(MAX_TREE_DEPTH, MAX_TREE_NODES)
    for (index in walked.indices) {
        val candidate = walked[index].node
        if (candidate.isClickable && candidate.isVisibleToUser && candidate.screenBounds() == bounds &&
            walked.isLabelled(index, expectedLabel)
        ) {
            return candidate
        }
    }
    return null
}

/** Matches `UiNode.isLabelled`: self or visible walked descendants up to [levels] below. */
private fun List<WalkedNode>.isLabelled(nodeIndex: Int, label: String, levels: Int = 2): Boolean {
    val node = this[nodeIndex].node
    if (matchesLabel(node.text, label) || matchesLabel(node.contentDescription, label)) return true
    if (levels <= 0) return false
    for (childIndex in (nodeIndex + 1) until size) {
        val entry = this[childIndex]
        if (entry.parentIndex == nodeIndex && entry.node.isVisibleToUser && isLabelled(childIndex, label, levels - 1)) {
            return true
        }
    }
    return false
}

private fun matchesLabel(value: CharSequence?, label: String): Boolean =
    value != null && value.toString().substringBefore(',').trim().equals(label, ignoreCase = true)

/**
 * Breadth-first, so a long feed cannot use up the node limit before the tab bars are reached.
 * Hidden nodes are included but not descended into, like the `uiautomator` dumps in `fixtures/`.
 * Nodes embedded from another package are skipped.
 */
private fun AccessibilityNodeInfo.walk(maxDepth: Int, maxNodes: Int): List<WalkedNode> {
    val rootPackage = packageName?.toString()
    val walked = mutableListOf(WalkedNode(this, parentIndex = -1, depth = 1))
    var lookups = 1
    var index = 0
    while (index < walked.size) {
        val parent = walked[index]
        if (parent.depth < maxDepth && parent.node.isVisibleToUser) {
            for (childIndex in 0 until parent.node.childCount) {
                if (lookups >= maxNodes) return walked
                lookups++
                val child = parent.node.getChild(childIndex) ?: continue
                val childPackage = child.packageName?.toString()
                if (childPackage != null && childPackage != rootPackage) continue
                walked += WalkedNode(child, index, parent.depth + 1)
            }
        }
        index++
    }
    return walked
}

private fun AccessibilityNodeInfo.toSnapshotWithoutChildren(rootPackage: String) = UiNodeSnapshot(
    packageName = rootPackage,
    className = className?.toString(),
    viewIdResourceName = viewIdResourceName,
    text = text?.toString(),
    contentDescription = contentDescription?.toString(),
    isSelected = isSelected,
    isScrollable = isScrollable,
    isClickable = isClickable,
    isVisibleToUser = isVisibleToUser,
    bounds = screenBounds(),
)

private fun AccessibilityNodeInfo.screenBounds(): NodeBounds {
    val rect = Rect().also(::getBoundsInScreen)
    return NodeBounds(rect.left, rect.top, rect.right, rect.bottom)
}
