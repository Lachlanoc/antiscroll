package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.SurfaceType
import kotlin.math.abs

internal object YouTubeDetector : SurfaceDetector {
    // Exact IDs only: ordinary screens keep a `reel_time_bar`.
    private val PLAYER_IDS = arrayOf("reel_recycler", "reel_player_page_container")

    override fun detect(tree: UiTree): DetectedSurface? {
        val player = tree.withId(*PLAYER_IDS).firstOrNull { tree.fills(it) } ?: return null
        val entry = if (tree.selectedBottomTab("Shorts") != null) PlayerEntry.TAB else PlayerEntry.OTHER
        return DetectedSurface(SurfaceType.SHORTS, SurfaceAction.GoBack, tree.shortFormPlayer(player, entry))
    }
}

/**
 * Facebook strips its resource names, so this relies on layout and labels: a near full-screen item
 * labelled "Reel" in a vertical pager, plus at least one part of the player's controls.
 */
internal object FacebookDetector : SurfaceDetector {
    override fun detect(tree: UiTree): DetectedSurface? {
        // Where the main tabs are showing, a tall item is a post in a feed unless this is the Reels tab.
        val tabs = tree.nodes.filter { it.className.endsWith("Tab") }
        if (tabs.isNotEmpty() && tabs.none { it.isSelected && it.isLabelled("Reels") }) return null

        val pagers = tree.nodes.filter { it.isScrollable && tree.fills(it, width = 0.9, height = 0.75) }
        val isReel = tree.nodes.any { item ->
            item.isLabelled("Reel", levels = 0) && tree.fills(item, width = 0.9, height = 0.75) &&
                pagers.any { item.isInside(it) } && hasPlayerControls(tree, item)
        }
        return if (isReel) DetectedSurface(SurfaceType.REELS, SurfaceAction.GoBack) else null
    }

    private fun hasPlayerControls(tree: UiTree, item: UiNode): Boolean {
        val inside = tree.nodes.filter { it.isInside(item) }
        return inside.any { it.isLabelled("Video", levels = 0) && tree.fills(it, width = 0.9, height = 0.75) } ||
            tree.nodes.any { it.className.endsWith("SeekBar") && tree.fills(it, width = 0.8, height = 0.0) } ||
            (inside.any { it.isLabelled("Comment", levels = 0) } && inside.any { it.isLabelled("Share", levels = 0) })
    }
}

internal object XDetector : SurfaceDetector {
    private const val ROW_TOLERANCE_PX = 16
    private const val FOLLOWING_LABEL = "Following"

    override fun detect(tree: UiTree): DetectedSurface? {
        // Explore also has a "For you" tab, and must stay usable for search.
        val homeTab = tree.selectedBottomTab("Home")
        val otherTab = tree.nodes.any { it.isSelected && it !== homeTab && tree.isInBottomBar(it) }
        if (homeTab == null && (otherTab || !tree.has("scaffold_home_tabbed"))) return null

        val forYou = tree.nodes.firstOrNull {
            it.isSelected && it.isLabelled("For you") && !tree.fills(it, width = 0.0, height = 0.2)
        } ?: return null
        val row = forYou.bounds ?: return null

        // "Following" is also the label of follow buttons in the feed, so stay in the same row.
        val following = tree.nodes.firstOrNull {
            it !== forYou && it.isClickable && it.isLabelled(FOLLOWING_LABEL) &&
                it.bounds?.isInRow(row) == true
        }?.bounds
        return if (following != null) {
            DetectedSurface(SurfaceType.FOR_YOU, SurfaceAction.SwitchTab(following, FOLLOWING_LABEL))
        } else {
            cover(SurfaceType.FOR_YOU, tree.region(top = row.bottom, bottom = homeTab?.bounds?.top))
        }
    }

    /** Both edges must match, so a button that merely touches the row does not count. */
    private fun NodeBounds.isInRow(row: NodeBounds) =
        abs(top - row.top) <= ROW_TOLERANCE_PX && abs(bottom - row.bottom) <= ROW_TOLERANCE_PX
}

internal object LinkedInDetector : SurfaceDetector {
    override fun detect(tree: UiTree): DetectedSurface? = when {
        isSelected(tree, "tab_video") &&
            tree.withId("media_viewer_vertical_view_pager").any { tree.fills(it) } ->
            DetectedSurface(SurfaceType.VIDEO, SurfaceAction.GoBack)

        // The home top bar tells the feed from other screens opened while the Home tab is selected.
        isSelected(tree, "tab_feed") && tree.has("home_top_bar") -> cover(
            SurfaceType.HOME_FEED,
            tree.region(
                top = tree.withId("home_top_bar").lowestEdge(),
                bottom = tree.withId("home_bottom_bar", "tab_feed").highestEdge(),
            ),
        )

        else -> null
    }

    private fun isSelected(tree: UiTree, id: String) = tree.withId(id).any { it.isSelected }
}

/** TikTok is blocked as a whole, so this only serves the exception for a video opened from a link. */
internal object TikTokDetector {
    fun player(tree: UiTree): ShortFormPlayer? {
        val player = tree.nodes.lastOrNull { it.id == "viewpager" && it.isScrollable && tree.fills(it) }
            ?: tree.nodes.firstOrNull {
                (it.id == "long_press_layout" || it.isLabelled("Video", levels = 0)) && tree.fills(it)
            }
            ?: return null
        return tree.shortFormPlayer(player, PlayerEntry.OTHER)
    }

    /** Whether the bottom tabs are showing, which a video opened on its own screen does not have. */
    fun isMainFeed(tree: UiTree): Boolean =
        listOf("Home", "Friends", "Inbox", "Profile").any { tree.selectedBottomTab(it) != null }
}
