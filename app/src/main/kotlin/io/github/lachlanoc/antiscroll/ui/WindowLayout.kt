package io.github.lachlanoc.antiscroll.ui

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A vertical fold or hinge that splits the window, measured from its left edge. */
data class Hinge(val left: Dp, val right: Dp)

/** How the app arranges itself in a window. See [windowLayout]. */
data class WindowLayout(
    /** Tabs at the side rather than along the bottom. */
    val useRail: Boolean,
    /** The width of a list shown beside its details, or null if they take turns. */
    val listPaneWidth: Dp? = null,
    /** The space between the two panes: the hinge, if there is one. */
    val paneGap: Dp = 0.dp,
    /** So little height that bars should be small, as on a phone in landscape. */
    val isShort: Boolean = false,
) {
    val hasTwoPanes: Boolean get() = listPaneWidth != null
}

val RAIL_WIDTH = 80.dp
private val MIN_LIST_WIDTH = 272.dp
private val MAX_LIST_WIDTH = 360.dp
private val MIN_DETAIL_WIDTH = 320.dp

/** Panes must be this much wider at large text sizes. Beyond 1.5 the text simply wraps more. */
private const val MAX_WIDTH_SCALE = 1.5f

fun windowLayout(width: Dp, height: Dp, fontScale: Float = 1f, hinge: Hinge? = null): WindowLayout {
    val isShort = height < 480.dp && width > height
    val useRail = isShort || width >= 600.dp
    if (!useRail) return WindowLayout(useRail = false)

    val scale = fontScale.coerceIn(1f, MAX_WIDTH_SCALE)
    val minList = MIN_LIST_WIDTH * scale
    val minDetail = MIN_DETAIL_WIDTH * scale
    if (hinge != null) {
        val listWidth = hinge.left - RAIL_WIDTH
        if (listWidth >= minList && width - hinge.right >= minDetail) {
            return WindowLayout(true, listWidth, paneGap = hinge.right - hinge.left, isShort = isShort)
        }
    }
    val available = width - RAIL_WIDTH
    val listWidth = (available * 0.4f).coerceIn(minList, maxOf(minList, MAX_LIST_WIDTH))
    val fits = available - listWidth >= minDetail
    return WindowLayout(true, listWidth.takeIf { fits }, isShort = isShort)
}

@Composable
fun rememberWindowLayout(): WindowLayout {
    val size = LocalWindowInfo.current.containerSize
    val hinge = currentWindowAdaptiveInfo().windowPosture.hingeList.firstOrNull { it.isVertical && it.isSeparating }
    return with(LocalDensity.current) {
        windowLayout(
            width = size.width.toDp(),
            height = size.height.toDp(),
            fontScale = fontScale,
            hinge = hinge?.let { Hinge(it.bounds.left.toDp(), it.bounds.right.toDp()) },
        )
    }
}
