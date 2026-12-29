package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

/** How to get the user off a surface without losing preserved features (SPEC section 4.1). */
internal sealed interface SurfaceAction {
    data object GoBack : SurfaceAction
    data class SwitchTab(val target: NodeBounds, val label: String) : SurfaceAction
    data class Cover(val bounds: NodeBounds) : SurfaceAction
}

/** How a player was opened. Detectors see a single screen, so only the engine can tell [HOME_FEED] from [OTHER]. */
internal enum class PlayerEntry { TAB, HOME_FEED, DM, OTHER }

/** A full-screen short-form player, as far as the one-video exception needs to know it. */
internal data class ShortFormPlayer(
    val entry: PlayerEntry,
    val height: Int?,
    /** Whether a list on top of the player, such as the comments, takes the scrolling. */
    val isListOpen: Boolean,
    /** Hashes identifying the items on screen; never the text itself. Empty if the app offers none. */
    val itemKeys: Set<Int> = emptySet(),
)

internal data class DetectedSurface(
    val surface: SurfaceType,
    val action: SurfaceAction,
    val player: ShortFormPlayer? = null,
)

/** Finds the blockable surface that is on screen, whether or not the user blocks it. */
internal fun interface SurfaceDetector {
    fun detect(tree: UiTree): DetectedSurface?

    /** Whether the user is in their private messages, where scrolling is not mindless (SPEC section 5). */
    fun isInMessages(tree: UiTree): Boolean = false

    companion object {
        /** TikTok is blocked as a whole, so it has [TikTokDetector] instead. */
        fun forApp(app: TargetApp): SurfaceDetector? = when (app) {
            TargetApp.INSTAGRAM -> InstagramDetector
            TargetApp.YOUTUBE -> YouTubeDetector
            TargetApp.FACEBOOK -> FacebookDetector
            TargetApp.X_TWITTER -> XDetector
            TargetApp.LINKEDIN -> LinkedInDetector
            TargetApp.TIKTOK -> null
        }
    }

    /** Whether this is the home feed, even if it cannot be covered. Used to tell where a player was opened from. */
    fun isHomeScreen(tree: UiTree): Boolean = false
}

internal fun UiTree.shortFormPlayer(node: UiNode, entry: PlayerEntry, itemKeys: Set<Int> = emptySet()) =
    ShortFormPlayer(entry, node.bounds?.height, hasListOver(node), itemKeys)

internal fun cover(surface: SurfaceType, bounds: NodeBounds?): DetectedSurface? =
    bounds?.let { DetectedSurface(surface, SurfaceAction.Cover(it)) }

internal fun Iterable<UiNode>.lowestEdge(): Int? = mapNotNull { it.bounds?.bottom }.maxOrNull()
internal fun Iterable<UiNode>.highestEdge(): Int? = mapNotNull { it.bounds?.top }.minOrNull()
