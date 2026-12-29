package io.github.lachlanoc.antiscroll.rules

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot
import org.junit.Test

class SingleItemExceptionTest {
    private val dm = Fixtures.load("instagram/dm")
    private val dmReel = Fixtures.load("instagram/dm_reel")
    private val reelsTab = Fixtures.load("instagram/reels")
    private val shortsTab = Fixtures.load("youtube/shorts")
    private val linkedShort = shortsTab.without("pivot_bar")
    private val reelsBlock =
        RuleDecision.BlockAndGoBack(TargetApp.INSTAGRAM, SurfaceType.REELS, "Reels blocked by AntiScroll")

    private fun instagram(allowSingle: Boolean = true) = EngineDriver(
        TargetApp.INSTAGRAM, settingsFor(TargetApp.INSTAGRAM, SurfaceType.REELS, allowSingle = allowSingle),
    )

    private fun youTube() =
        EngineDriver(TargetApp.YOUTUBE, settingsFor(TargetApp.YOUTUBE, SurfaceType.SHORTS, allowSingle = true))

    private fun assertAllowed(decision: RuleDecision) = assertThat(decision).isEqualTo(RuleDecision.Allow)

    @Test
    fun `a Reel from a DM plays and the swipe to the second one is blocked at once`() {
        val driver = instagram()
        assertAllowed(driver.window(0, dm))
        assertAllowed(driver.window(1_000, dmReel))
        assertAllowed(driver.content(20_000, dmReel))
        assertAllowed(driver.scroll(30_000, deltaY = 40, index = 0, root = dmReel))

        assertThat(driver.scroll(30_050, deltaY = 100, index = 1, root = dmReel)).isEqualTo(reelsBlock)
    }

    @Test
    fun `the swipe is blocked without a snapshot, from either signal alone`() {
        val byIndex = instagram()
        byIndex.window(0, dmReel)
        assertAllowed(byIndex.scroll(5_000, index = 0))
        assertThat(byIndex.scroll(5_100, index = 1)).isEqualTo(reelsBlock)

        val byDistance = instagram()
        byDistance.window(0, dmReel)
        assertAllowed(byDistance.scroll(5_000, deltaY = 400))
        assertThat(byDistance.scroll(5_020, deltaY = 400)).isEqualTo(reelsBlock)

        val withoutScrollDetails = instagram()
        withoutScrollDetails.window(0, dmReel)
        assertThat(withoutScrollDetails.scroll(5_000, index = 1)).isEqualTo(reelsBlock)
    }

    @Test
    fun `a new author means a second video even if no scroll event arrived`() {
        val next = checkNotNull(
            dmReel.edit { if (it.shortId() == "clips_author_username") it.copy(text = "someone else") else it },
        )
        val driver = instagram()
        assertAllowed(driver.window(0, dmReel))

        assertThat(driver.content(5_000, next)).isEqualTo(reelsBlock)
    }

    @Test
    fun `a partial drag that springs back is not a second video`() {
        val driver = instagram()
        driver.window(0, dmReel)
        repeat(5) {
            assertAllowed(driver.scroll(5_000L + it * 1_000, deltaY = 500, index = 0, root = dmReel))
            assertAllowed(driver.scroll(5_200L + it * 1_000, deltaY = -500, index = 0, root = dmReel))
        }
    }

    @Test
    fun `sideways scrolling and the jump of an opening pager are not a second video`() {
        val driver = instagram()
        driver.window(0, dmReel)
        assertAllowed(driver.scroll(50, deltaY = 27_100, index = 10, root = dmReel))
        assertAllowed(driver.scroll(5_000, deltaY = 0, index = 3, root = dmReel))
        assertAllowed(driver.scroll(6_000, deltaY = 30, index = 10, root = dmReel))

        assertThat(driver.scroll(7_000, deltaY = 30, index = 11, root = dmReel)).isEqualTo(reelsBlock)
    }

    @Test
    fun `reading the comments of the first video is allowed`() {
        val withComments = dmReel.plus(
            node(
                className = "androidx.recyclerview.widget.RecyclerView",
                scrollable = true,
                bounds = NodeBounds(0, 1200, 1440, 2900),
            ),
        )
        val driver = instagram()
        driver.window(0, dmReel)
        driver.content(3_000, withComments)
        assertAllowed(driver.scroll(4_000, deltaY = 2_000, index = 7, root = withComments))
        assertAllowed(driver.scroll(4_100, deltaY = 2_000, index = 12))
        assertAllowed(driver.content(5_000, dmReel))
    }

    @Test
    fun `it stays blocked until the player is left, then the next DM Reel is allowed`() {
        val driver = instagram()
        driver.window(0, dmReel)
        driver.scroll(5_000, index = 0)
        assertThat(driver.scroll(5_100, index = 1)).isEqualTo(reelsBlock)
        // Going back to the first video does not bring the exception back.
        assertThat(driver.scroll(5_700, index = 0, root = dmReel)).isEqualTo(reelsBlock)

        assertAllowed(driver.window(6_000, dm))
        assertAllowed(driver.window(9_000, dmReel))
    }

    @Test
    fun `leaving the app or resetting the session clears the exception`() {
        val leave = listOf<(EngineDriver) -> Unit>({ it.exit(6_000) }, { it.engine.resetAppSession(TargetApp.INSTAGRAM) })
        for (action in leave) {
            val driver = instagram()
            driver.window(0, dmReel)
            driver.scroll(5_000, index = 0)
            assertThat(driver.scroll(5_100, index = 1)).isEqualTo(reelsBlock)
            action(driver)
            assertAllowed(driver.window(7_000, dmReel))
        }
    }

    @Test
    fun `the Reels tab gets no exception, even after its tabs disappear`() {
        val driver = instagram()
        assertThat(driver.window(0, reelsTab)).isEqualTo(reelsBlock)
        val fullScreen = reelsTab.without("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab")

        assertThat(driver.content(600, fullScreen)).isEqualTo(reelsBlock)
        // A Reel in a DM is a different visit, even if no screen in between was seen.
        assertAllowed(driver.window(5_000, dmReel))
    }

    @Test
    fun `switching to the Reels tab ends the exception`() {
        val driver = instagram()
        assertAllowed(driver.window(0, dmReel))

        assertThat(driver.window(5_000, reelsTab)).isEqualTo(reelsBlock)
    }

    @Test
    fun `a DM Reel is blocked when the exception is off`() {
        assertThat(instagram(allowSingle = false).window(0, dmReel)).isEqualTo(reelsBlock)
    }

    // --- Instagram Reels opened from the home feed ---

    // Not captured: a DM Reel without its DM parts, which leaves the plain player.
    private val plainReel = checkNotNull(
        dmReel.edit { node ->
            node.takeUnless { it.shortId().orEmpty().run { startsWith("reply_bar_") || startsWith("sender_") } }
        },
    )
    private val home = Fixtures.load("instagram/home")
    private val postIds = arrayOf("row_feed_profile_header", "row_feed_photo_profile_name", "row_feed_photo_imageview")
    private val backButton = node(id = "com.instagram.android:id/action_bar_button_back")

    @Test
    fun `a Reel opened from the home feed is blocked at once`() {
        val feeds = mapOf(
            "posts in sight" to home,
            "only suggested Reels in sight" to
                home.without(*postIds, "action_bar_left_button", "action_bar_title_view", "news_tab"),
            "bottom tabs hidden" to home.without("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab"),
        )
        for ((name, feed) in feeds) {
            val driver = instagram()
            driver.window(0, feed)
            // Nothing may happen on screen for a long time before the tap.
            assertWithMessage(name).that(driver.window(60_000, plainReel)).isEqualTo(reelsBlock)
            // Back in the feed, the next one is blocked as well.
            driver.window(60_600, feed)
            assertWithMessage(name).that(driver.window(61_200, plainReel)).isEqualTo(reelsBlock)
        }
    }

    @Test
    fun `an unfamiliar screen while the Reel opens does not hide that it came from the feed`() {
        val driver = instagram()
        driver.window(0, home)
        driver.content(5_000, node(packageName = "com.instagram.android"))

        assertThat(driver.content(5_300, plainReel)).isEqualTo(reelsBlock)
    }

    @Test
    fun `a Reel from a DM still plays after the home feed`() {
        val viaThread = instagram()
        viaThread.window(0, home)
        viaThread.window(5_000, dm)
        assertAllowed(viaThread.window(8_000, plainReel))

        val replyBar = instagram()
        replyBar.window(0, home)
        assertAllowed(replyBar.window(5_000, dmReel))
    }

    @Test
    fun `a Reel from a link still plays, even if the feed shows for a moment first`() {
        assertAllowed(instagram().window(0, plainReel))

        val driver = instagram()
        driver.window(0, home)
        assertAllowed(driver.window(800, plainReel))
        // A screen over the video, and back again.
        driver.content(9_000, node(packageName = "com.instagram.android"))
        assertAllowed(driver.content(9_300, plainReel))

        val returning = instagram()
        returning.window(0, home)
        returning.exit(20_000)
        assertAllowed(returning.window(30_000, plainReel))
    }

    @Test
    fun `a Reel from a profile that was opened from the feed still plays once`() {
        val driver = instagram()
        driver.window(0, home)
        driver.window(5_000, home.plus(backButton))
        assertAllowed(driver.window(8_000, plainReel))
    }

    @Test
    fun `a linked Short plays once but the Shorts tab does not`() {
        val driver = youTube()
        assertAllowed(driver.window(0, linkedShort))
        assertAllowed(driver.scroll(5_000, deltaY = 20, index = 0))
        assertThat(driver.scroll(5_100, deltaY = 900, index = 1)).isInstanceOf(RuleDecision.BlockAndGoBack::class.java)

        assertThat(youTube().window(0, shortsTab)).isInstanceOf(RuleDecision.BlockAndGoBack::class.java)
    }

    @Test
    fun `unsupported apps ignore the exception setting`() {
        val settings = settingsFor(TargetApp.FACEBOOK, SurfaceType.REELS, allowSingle = true)

        assertThat(EngineDriver(TargetApp.FACEBOOK, settings).window(0, Fixtures.load("facebook/reels")))
            .isInstanceOf(RuleDecision.BlockAndGoBack::class.java)
    }

    // --- TikTok ---

    private val feed = Fixtures.load("tiktok/feed")
    private val linkedVideo = feed.without("q7i")
    private val deepLink = "com.ss.android.ugc.aweme.deeplink.DeepLinkActivityV2"
    private val detail = "com.ss.android.ugc.aweme.detail.ui.DetailActivity"
    private val main = "com.ss.android.ugc.aweme.main.MainActivity"
    private val overlay =
        RuleDecision.ShowFullBlockOverlay(TargetApp.TIKTOK, SurfaceType.FULL_APP, "TikTok is blocked")

    private fun tikTok(allowSingle: Boolean = true) = EngineDriver(
        TargetApp.TIKTOK, settingsFor(TargetApp.TIKTOK, SurfaceType.FULL_APP, allowSingle = allowSingle),
    )

    @Test
    fun `TikTok is blocked on every screen without needing a snapshot`() {
        val driver = tikTok()
        assertThat(driver.window(0, className = main)).isEqualTo(overlay)
        assertThat(driver.content(100, null)).isEqualTo(overlay)
        assertThat(driver.content(200, feed)).isEqualTo(overlay)
        assertThat(driver.scroll(300)).isEqualTo(overlay)
    }

    @Test
    fun `TikTok shows the custom message`() {
        val driver = tikTok()
        driver.settings = driver.settings.copy(fullAppBlockMessage = "Go outside")
        assertThat((driver.content(0, feed) as RuleDecision.ShowFullBlockOverlay).message).isEqualTo("Go outside")

        driver.settings = driver.settings.copy(fullAppBlockMessage = " ")
        assertThat(driver.content(1, feed)).isEqualTo(overlay)
    }

    @Test
    fun `a TikTok link plays one video when opted in`() {
        for ((name, entry) in mapOf("deep link" to deepLink, "detail screen first" to detail)) {
            val driver = tikTok()
            assertAllowed(driver.window(0, className = entry))
            assertAllowed(driver.window(2_000, linkedVideo, detail))
            assertAllowed(driver.scroll(9_000, deltaY = 20, index = 0))
            assertWithMessage(name).that(driver.scroll(9_100, deltaY = 1_000, index = 1)).isEqualTo(overlay)
            assertWithMessage(name).that(driver.content(20_000, linkedVideo)).isEqualTo(overlay)
        }
        assertThat(tikTok(allowSingle = false).window(0, linkedVideo, deepLink)).isEqualTo(overlay)
    }

    @Test
    fun `a linked TikTok video inside the main feed also plays once`() {
        val driver = tikTok()
        driver.window(0, className = deepLink)
        assertAllowed(driver.window(1_000, feed, main))
        assertAllowed(driver.scroll(5_000, deltaY = 20, index = 0))
        assertThat(driver.scroll(5_100, deltaY = 1_000, index = 1)).isEqualTo(overlay)
    }

    @Test
    fun `going from a linked TikTok video to the feed ends the exception`() {
        val driver = tikTok()
        driver.window(0, className = deepLink)
        assertAllowed(driver.window(1_000, linkedVideo, detail))

        assertThat(driver.content(5_000, feed)).isEqualTo(overlay)
        assertThat(driver.window(6_000, linkedVideo, detail)).isEqualTo(overlay)
    }

    @Test
    fun `a normal TikTok launch gets no exception from opening a video`() {
        val driver = tikTok()
        driver.window(0, className = main)

        assertThat(driver.window(1_000, linkedVideo, detail)).isEqualTo(overlay)
    }

    @Test
    fun `the exception never depends on screen text being kept`() {
        val named = checkNotNull(
            dmReel.edit { if (it.shortId() == "clips_author_username") it.copy(text = "secret_name") else it },
        )
        val player = InstagramDetector.detect(UiTree(named))?.player

        assertThat(player?.itemKeys).isNotEmpty()
        assertThat(player.toString()).doesNotContain("secret_name")
    }
}
