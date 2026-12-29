package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.RuleDecision.BlockAndGoBack
import io.github.lachlanoc.antiscroll.model.RuleDecision.CoverRegion
import io.github.lachlanoc.antiscroll.model.RuleDecision.SwitchTab
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot
import org.junit.Test

/** What the engine decides for a single screen, with every surface blocked and no exceptions. */
class SurfaceDetectionTest {
    private fun decide(screen: UiNodeSnapshot): RuleDecision {
        val app = checkNotNull(TargetApp.fromPackage(screen.packageName))
        return EngineDriver(app, settingsFor(app, *SurfaceType.entries.toTypedArray())).content(0, screen)
    }

    private fun decide(fixture: String) = decide(Fixtures.load(fixture))
    private fun allowed(screen: UiNodeSnapshot) = assertThat(decide(screen)).isEqualTo(RuleDecision.Allow)

    @Test
    fun `every captured screen gets the decision of its surface`() {
        val expected = mapOf(
            "facebook/home" to RuleDecision.Allow,
            "facebook/reels" to
                BlockAndGoBack(TargetApp.FACEBOOK, SurfaceType.REELS, "Reels blocked by AntiScroll"),
            "instagram/dm" to RuleDecision.Allow,
            "instagram/dm_reel" to
                BlockAndGoBack(TargetApp.INSTAGRAM, SurfaceType.REELS, "Reels blocked by AntiScroll"),
            "instagram/explore" to CoverRegion(
                TargetApp.INSTAGRAM, SurfaceType.EXPLORE, NodeBounds(0, 312, 1440, 2869), "Explore blocked by AntiScroll",
            ),
            "instagram/home" to CoverRegion(
                TargetApp.INSTAGRAM, SurfaceType.HOME_FEED, NodeBounds(0, 339, 1440, 2869), "Home feed blocked by AntiScroll",
            ),
            "instagram/reels" to
                BlockAndGoBack(TargetApp.INSTAGRAM, SurfaceType.REELS, "Reels blocked by AntiScroll"),
            "instagram/search" to RuleDecision.Allow,
            "instagram/stories" to RuleDecision.Allow,
            "linkedin/home" to CoverRegion(
                TargetApp.LINKEDIN, SurfaceType.HOME_FEED, NodeBounds(0, 294, 1440, 2880), "Home feed blocked by AntiScroll",
            ),
            "linkedin/video" to
                BlockAndGoBack(TargetApp.LINKEDIN, SurfaceType.VIDEO, "Video blocked by AntiScroll"),
            "tiktok/feed" to
                RuleDecision.ShowFullBlockOverlay(TargetApp.TIKTOK, SurfaceType.FULL_APP, "TikTok is blocked"),
            "x/following" to RuleDecision.Allow,
            "x/for_you" to SwitchTab(
                TargetApp.X_TWITTER, SurfaceType.FOR_YOU, NodeBounds(664, 354, 1245, 534), "Following", "For You blocked by AntiScroll",
            ),
            "youtube/home" to RuleDecision.Allow,
            "youtube/shorts" to
                BlockAndGoBack(TargetApp.YOUTUBE, SurfaceType.SHORTS, "Shorts blocked by AntiScroll"),
            "youtube/watch" to RuleDecision.Allow,
        )

        // A new capture must be given an expectation here.
        assertThat(expected.keys).containsAtLeastElementsIn(Fixtures.names())
        for ((name, decision) in expected) assertWithMessage(name).that(decide(name)).isEqualTo(decision)
    }

    @Test
    fun `a surface that is not blocked is allowed`() {
        val settings = settingsFor(TargetApp.INSTAGRAM, SurfaceType.EXPLORE)

        assertThat(EngineDriver(TargetApp.INSTAGRAM, settings).content(0, Fixtures.load("instagram/reels")))
            .isEqualTo(RuleDecision.Allow)
    }

    // --- Off-screen pages ---

    @Test
    fun `blocked surfaces on invisible pages are ignored`() {
        val reelsPage = Fixtures.load("instagram/reels").children.first().copy(isVisibleToUser = false)
        allowed(Fixtures.load("instagram/dm").plus(reelsPage))

        val shortsPage = Fixtures.load("youtube/shorts").children.first().copy(isVisibleToUser = false)
        allowed(Fixtures.load("youtube/watch").plus(shortsPage))

        val facebookReels = Fixtures.load("facebook/reels").children.first().copy(isVisibleToUser = false)
        allowed(Fixtures.load("facebook/home").plus(facebookReels))

        allowed(Fixtures.load("linkedin/video").hiding("media_viewer_vertical_view_pager"))
        allowed(Fixtures.load("instagram/explore").hiding("search_tab"))
        allowed(Fixtures.load("x/for_you").hiding("scaffold_home_tabbed"))
    }

    @Test
    fun `players that are laid out outside the window are ignored`() {
        val offScreen = checkNotNull(
            Fixtures.load("instagram/dm_reel").edit {
                if (it.shortId().orEmpty().startsWith("clips_viewer")) {
                    it.copy(bounds = NodeBounds(1440, 129, 2880, 2839))
                } else {
                    it
                }
            },
        )
        allowed(offScreen)
    }

    @Test
    fun `a root from another package is not inspected`() {
        val driver = EngineDriver(TargetApp.INSTAGRAM, settingsFor(TargetApp.INSTAGRAM, SurfaceType.REELS))

        assertThat(driver.content(0, Fixtures.load("instagram/reels").copy(packageName = "com.bank")))
            .isEqualTo(RuleDecision.Allow)
    }

    // --- Instagram ---

    @Test
    fun `Instagram Reels are found when one ID changes`() {
        val reels = Fixtures.load("instagram/reels")
        fun renamed(old: String) =
            checkNotNull(reels.edit { if (it.shortId() == old) it.copy(viewIdResourceName = "x:id/abc") else it })

        assertThat(decide(renamed("clips_viewer_view_pager"))).isInstanceOf(BlockAndGoBack::class.java)
        assertThat(decide(renamed("clips_tab"))).isInstanceOf(BlockAndGoBack::class.java)
    }

    @Test
    fun `an Instagram profile opened from the Search tab is allowed`() {
        val profile = Fixtures.load("instagram/explore")
            .plus(node(id = "com.instagram.android:id/action_bar_button_back", label = "Back"))

        allowed(profile)
    }

    @Test
    fun `the Explore cover starts at the grid when the search bar is scrolled away`() {
        val decision = decide(Fixtures.load("instagram/explore").without("action_bar_search_edit_text"))

        assertThat((decision as CoverRegion).bounds).isEqualTo(NodeBounds(0, 0, 1440, 2869))
    }

    @Test
    fun `the Home cover leaves the Stories tray usable`() {
        val stories = (0..3).map { node(bounds = NodeBounds(it * 360, 339, (it + 1) * 360, 800), clickable = true) }
        fun home(trayId: String?) = checkNotNull(
            Fixtures.load("instagram/home").edit {
                when (it.shortId()) {
                    "row_feed_profile_header", "row_feed_photo_profile_name", "row_feed_photo_imageview" ->
                        it.copy(bounds = NodeBounds(0, 900, 1440, 1100))
                    else -> it
                }
            },
        ).plus(
            node(id = trayId, bounds = NodeBounds(0, 339, 1440, 800), scrollable = true, children = stories),
        )

        for (id in listOf("com.instagram.android:id/reels_tray_container", null)) {
            assertThat((decide(home(id)) as CoverRegion).bounds).isEqualTo(NodeBounds(0, 800, 1440, 2869))
        }
    }

    // --- YouTube ---

    @Test
    fun `other YouTube tabs are allowed`() {
        allowed(Fixtures.load("youtube/home").selectingOnly { it.contentDescription == "You" })
    }

    // --- Facebook ---

    @Test
    fun `a tall reel in the Facebook feed is allowed but the Reels tab is not`() {
        fun screen(selected: String): UiNodeSnapshot {
            val reels = Fixtures.load("facebook/reels")
            val tabs = listOf("Home, tab 1 of 6", "Reels, tab 2 of 6").mapIndexed { index, label ->
                node(
                    label = label,
                    className = "android.app.ActionBar\$Tab",
                    bounds = NodeBounds(index * 240, 294, (index + 1) * 240, 459),
                    selected = label.startsWith(selected),
                )
            }
            return reels.plus(*tabs.toTypedArray())
        }

        allowed(screen(selected = "Home"))
        assertThat(decide(screen(selected = "Reels"))).isInstanceOf(BlockAndGoBack::class.java)
    }

    @Test
    fun `a small reel or a video without the reel label is allowed on Facebook`() {
        val small = checkNotNull(
            Fixtures.load("facebook/reels").edit {
                if (it.contentDescription == "Reel") it.copy(bounds = NodeBounds(0, 700, 700, 1900)) else it
            },
        )
        val marketplaceVideo = checkNotNull(
            Fixtures.load("facebook/reels").edit {
                if (it.contentDescription == "Reel") it.copy(contentDescription = "Marketplace") else it
            },
        )
        allowed(small)
        allowed(marketplaceVideo)
    }

    // --- X ---

    private fun UiNodeSnapshot.isFollowingTab() =
        bounds == NodeBounds(664, 354, 1245, 534)

    @Test
    fun `X's Following tab may be slightly out of line with For you`() {
        fun decideWithTabAt(bounds: NodeBounds) = decide(
            checkNotNull(Fixtures.load("x/for_you").edit { if (it.isFollowingTab()) it.copy(bounds = bounds) else it }),
        )

        val shifted = NodeBounds(664, 370, 1245, 518)
        assertThat((decideWithTabAt(shifted) as SwitchTab).targetBounds).isEqualTo(shifted)
        assertThat(decideWithTabAt(NodeBounds(664, 371, 1245, 534))).isInstanceOf(CoverRegion::class.java)
        // A follow button right below the tabs.
        assertThat(decideWithTabAt(NodeBounds(1000, 530, 1400, 650))).isInstanceOf(CoverRegion::class.java)
    }

    @Test
    fun `X covers the feed when the Following tab is missing`() {
        val screen = checkNotNull(Fixtures.load("x/for_you").edit { it.takeIf { node -> !node.isFollowingTab() } })
        val expected = CoverRegion(
            TargetApp.X_TWITTER, SurfaceType.FOR_YOU, NodeBounds(0, 534, 1440, 2854), "For You blocked by AntiScroll",
        )

        assertThat(decide(screen)).isEqualTo(expected)

        // Follow buttons in the feed carry the same label.
        val button = node(label = "Following", clickable = true, bounds = NodeBounds(1000, 700, 1400, 820))
        assertThat(decide(screen.plus(button))).isEqualTo(expected)
    }

    @Test
    fun `the For you tab of X's Explore screen is allowed`() {
        val homeTab = NodeBounds(0, 2854, 264, 3064)
        val exploreTab = NodeBounds(294, 2854, 558, 3064)
        val explore = Fixtures.load("x/for_you").selectingOnly {
            (it.isSelected && it.bounds != homeTab) || it.bounds == exploreTab
        }
        assertThat(XDetector.detect(UiTree(Fixtures.load("x/for_you")))).isNotNull()
        allowed(explore)
    }

    @Test
    fun `X messages are allowed`() {
        allowed(node(packageName = "com.twitter.android", children = listOf(node(label = "Messages", selected = true))))
    }

    // --- LinkedIn ---

    @Test
    fun `LinkedIn Jobs, notifications and a video opened from elsewhere are allowed`() {
        for (tab in listOf("tab_jobs", "tab_notifications", "tab_relationships")) {
            allowed(Fixtures.load("linkedin/home").selectingOnly { it.shortId() == tab })
            allowed(Fixtures.load("linkedin/video").selectingOnly { it.shortId() == tab })
        }
        allowed(Fixtures.load("linkedin/video").without("home_bottom_bar"))
    }

    @Test
    fun `LinkedIn messaging without the home top bar is allowed`() {
        allowed(Fixtures.load("linkedin/home").without("home_top_bar"))
    }

    // --- Limits ---

    @Test
    fun `huge and deep trees are cut off without losing the tabs`() {
        var deep = node()
        repeat(5_000) { deep = node(children = listOf(deep)) }
        val crowded = checkNotNull(
            Fixtures.load("instagram/explore").edit {
                if (it.shortId() == "recycler_view") it.copy(children = it.children + List(2_000) { node() }) else it
            },
        )

        assertThat(UiTree(crowded).nodes).hasSize(400)
        assertThat(decide(crowded)).isEqualTo(decide("instagram/explore"))
        allowed(Fixtures.load("instagram/dm").plus(deep))
    }
}
