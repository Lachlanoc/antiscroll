package io.github.lachlanoc.antiscroll.rules

import kotlin.math.abs

/**
 * One visit to a short-form player, for the one-video exception (SPEC section 4.3). It remembers
 * how the player was opened, and whether the user has moved past the first video. The caller
 * drops the session when the player is left.
 */
internal class SingleItemSession(private val startedAtMillis: Long, private var player: ShortFormPlayer?) {
    private var openedByBrowsing = false
    private var firstItemKeys = emptySet<Int>()
    private var firstIndex: Int? = null
    private var scrolledBy = 0

    var isPastFirstItem = false
        private set

    val allowsPlayback: Boolean get() = !openedByBrowsing && !isPastFirstItem

    init {
        player?.let(::onPlayer)
    }

    /** Whether [next] cannot be the same visit: a Reel in a DM is never a continuation of the Reels tab or feed. */
    fun isReplacedBy(next: ShortFormPlayer): Boolean = openedByBrowsing && next.entry == PlayerEntry.DM

    fun onPlayer(next: ShortFormPlayer) {
        player = next
        if (next.entry == PlayerEntry.TAB || next.entry == PlayerEntry.HOME_FEED) openedByBrowsing = true
        if (firstItemKeys.isEmpty()) {
            firstItemKeys = next.itemKeys
        } else if (next.itemKeys.isNotEmpty() && next.itemKeys.none { it in firstItemKeys }) {
            isPastFirstItem = true
        }
    }

    fun onScroll(deltaY: Int?, itemIndex: Int?, nowMillis: Long) {
        // A zero delta is sideways movement, e.g. through the photos of a single post.
        if (deltaY == 0 || player?.isListOpen == true) return
        val index = itemIndex?.takeIf { it >= 0 }

        // A pager jumps to its starting position while it opens.
        if (nowMillis - startedAtMillis < OPENING_MILLIS) {
            if (index != null) firstIndex = index
            return
        }

        val first = firstIndex
        scrolledBy += deltaY ?: 0
        val swipeDistance = (player?.height ?: DEFAULT_HEIGHT) / 4
        isPastFirstItem = isPastFirstItem || abs(scrolledBy) >= swipeDistance || when {
            index == null -> false
            first != null -> index != first
            else -> deltaY == null && index > 0
        }
        if (first == null) firstIndex = index
    }

    private companion object {
        const val OPENING_MILLIS = 300L
        const val DEFAULT_HEIGHT = 2000
    }
}
