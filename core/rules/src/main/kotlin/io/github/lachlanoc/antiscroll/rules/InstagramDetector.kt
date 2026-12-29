package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.SurfaceType

internal object InstagramDetector : SurfaceDetector {
    // Exact IDs only: Stories use `reel_viewer_*`, and other screens have `clips_*` nodes.
    private val PLAYER_IDS = arrayOf("clips_viewer_view_pager", "clips_viewer_video_layout")
    private val PLAYER_IDS_IN_REELS_TAB = arrayOf("clips_video_container", "clips_media_component")
    private val TAB_IDS = arrayOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab")
    private val HOME_BAR_IDS = arrayOf("action_bar_left_button", "action_bar_title_view", "title_logo", "news_tab")
    private val DM_THREAD_IDS = arrayOf("thread_fragment_container", "direct_thread_lazy_column_host")
    private val POST_IDS = arrayOf("row_feed_profile_header", "row_feed_photo_profile_name", "row_feed_photo_imageview")

    override fun detect(tree: UiTree): DetectedSurface? = reels(tree) ?: explore(tree) ?: homeFeed(tree)

    /** An open chat or the inbox, but not a Reel or a profile that was opened from there. */
    override fun isInMessages(tree: UiTree): Boolean {
        val isInbox = tree.withId("direct_tab").any { it.isSelected } && !hasBackButton(tree)
        return (isInbox || tree.has(*DM_THREAD_IDS)) && detect(tree) == null
    }

    private fun reels(tree: UiTree): DetectedSurface? {
        val inReelsTab = tree.isTabSelected("clips_tab", "Reels")
        val player = tree.withId(*PLAYER_IDS).firstOrNull { tree.fills(it) }
            ?: tree.withId(*PLAYER_IDS_IN_REELS_TAB).firstOrNull { inReelsTab && tree.fills(it) }
            ?: return null
        val entry = when {
            tree.nodes.any { it.isDmReplyBar() } -> PlayerEntry.DM
            inReelsTab -> PlayerEntry.TAB
            else -> PlayerEntry.OTHER
        }
        val authors = tree.withId("clips_author_username").mapNotNull { it.text?.hashCode() }.toSet()
        return DetectedSurface(SurfaceType.REELS, SurfaceAction.GoBack, tree.shortFormPlayer(player, entry, authors))
    }

    /** Search results reuse the grid's IDs, but have a back button and no bottom tabs. */
    private fun explore(tree: UiTree): DetectedSurface? {
        val searchBar = tree.withId("action_bar_search_edit_text")
        val hasGrid = tree.has("grid_card_layout_container") || (tree.has("recycler_view") && searchBar.isNotEmpty())
        if (!hasGrid || hasBackButton(tree) || !tree.isTabSelected("search_tab", "Search and explore")) return null
        return cover(SurfaceType.EXPLORE, tree.region(top = searchBar.lowestEdge(), bottom = tabsTop(tree)))
    }

    private fun homeFeed(tree: UiTree): DetectedSurface? {
        val homeBar = tree.withId(*HOME_BAR_IDS)
        val hasFeed = tree.has(*POST_IDS) || (tree.has("list") && homeBar.isNotEmpty())
        if (!hasFeed || hasBackButton(tree) || !tree.isTabSelected("feed_tab", "Home")) return null
        val top = listOfNotNull(homeBar.lowestEdge(), storiesTray(tree)?.bounds?.bottom).maxOrNull()
        return cover(SurfaceType.HOME_FEED, tree.region(top, bottom = tabsTop(tree)))
    }

    /**
     * Looser than [homeFeed]: a row of suggested Reels can fill the screen, with no post or top bar in
     * sight. The bottom tabs may be hidden too. Profiles and single posts have a back button.
     */
    override fun isHomeScreen(tree: UiTree): Boolean = !hasBackButton(tree) &&
        (tree.isTabSelected("feed_tab", "Home") || (!tree.has(*TAB_IDS) && tree.has(*POST_IDS)))

    /** The Stories tray: by ID, or else a short horizontal row above the first post. */
    private fun storiesTray(tree: UiTree): UiNode? {
        tree.withId("reels_tray_container").firstOrNull()?.let { return it }
        val firstPostTop = tree.withId(*POST_IDS).highestEdge() ?: Int.MAX_VALUE
        return tree.nodes.firstOrNull { node ->
            val bounds = node.bounds
            val window = tree.window
            bounds != null && window != null && node.isScrollable && node.isHorizontalRow() &&
                tree.fills(node, width = 0.8, height = 0.0) &&
                bounds.height <= window.height / 4 && bounds.top < firstPostTop && !tree.isInBottomBar(node)
        }
    }

    private fun UiNode.isHorizontalRow(): Boolean {
        val items = children.mapNotNull { it.bounds }
        return items.size >= 2 && items.zipWithNext().all { (first, next) -> next.left >= first.right }
    }

    private fun UiNode.isDmReplyBar() = id != null && (id.startsWith("reply_bar_") || id.startsWith("sender_"))

    private fun hasBackButton(tree: UiTree) = tree.has("action_bar_button_back")

    private fun UiTree.isTabSelected(id: String, label: String) =
        withId(id).any { it.isSelected } || (!has(id) && selectedBottomTab(label) != null)

    private fun tabsTop(tree: UiTree): Int? =
        (tree.withId(*TAB_IDS) + tree.nodes.filter { it.isSelected && tree.isInBottomBar(it) }).highestEdge()
}
