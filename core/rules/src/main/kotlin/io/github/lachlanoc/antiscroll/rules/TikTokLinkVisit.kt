package io.github.lachlanoc.antiscroll.rules

/**
 * Tracks whether TikTok is showing a video opened from another app (SPEC section 4.3). The engine
 * never sees the intent itself, so the evidence is the activity: a deep-link handler, or the video
 * detail screen when it is the first screen of the visit. Any other start counts as a normal launch.
 */
internal class TikTokLinkVisit {
    private class LinkedVideo(var session: SingleItemSession) {
        var isPlaying = false
        var hasOwnScreen = false
    }

    private var hasEnteredApp = false
    private var video: LinkedVideo? = null

    val allowsPlayback: Boolean get() = video?.session?.allowsPlayback == true

    fun onWindow(className: String?, nowMillis: Long) {
        val activity = className?.substringAfterLast('.')?.takeIf { "Activity" in it } ?: return
        val isVideoDetail = "DetailActivity" in activity
        val isLinkHandler = LINK_HANDLERS.any { activity.contains(it, ignoreCase = true) }
        if (isLinkHandler || (isVideoDetail && !hasEnteredApp)) {
            video = LinkedVideo(SingleItemSession(nowMillis, player = null))
        } else if (!isVideoDetail && video?.hasOwnScreen == true) {
            video = null // Another screen after the video's own.
        }
        hasEnteredApp = true
    }

    fun onScreen(tree: UiTree, nowMillis: Long) {
        val video = video ?: return
        val isMainFeed = TikTokDetector.isMainFeed(tree)
        // A link may open its video inside the main feed, but going there from the video leaves it.
        if (isMainFeed && video.hasOwnScreen) {
            this.video = null
            return
        }
        val player = TikTokDetector.player(tree) ?: return
        if (video.isPlaying || video.session.isPastFirstItem) {
            video.session.onPlayer(player)
        } else {
            // Loading can take seconds; the video starts now.
            video.session = SingleItemSession(nowMillis, player)
            video.isPlaying = true
        }
        if (!isMainFeed) video.hasOwnScreen = true
    }

    fun onScroll(deltaY: Int?, itemIndex: Int?, nowMillis: Long) {
        video?.session?.onScroll(deltaY, itemIndex, nowMillis)
    }

    private companion object {
        val LINK_HANDLERS = listOf("DeepLink", "AppLink")
    }
}
