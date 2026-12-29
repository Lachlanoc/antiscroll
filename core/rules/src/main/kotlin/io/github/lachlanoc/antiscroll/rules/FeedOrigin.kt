package io.github.lachlanoc.antiscroll.rules

/**
 * Whether a short-form player is opened from the app's home feed, e.g. from a row of suggested Reels.
 * That is browsing, so it gets no one-video exception (SPEC section 4.3). Covers one visit to the app.
 */
internal class FeedOrigin {
    private var firstSeenAt: Long? = null
    private var isActive = false
    private var leftAt: Long? = null

    /** Call for every screen without a player. */
    fun onScreen(isHomeScreen: Boolean, nowMillis: Long) {
        if (isHomeScreen) {
            firstSeenAt = firstSeenAt ?: nowMillis
            isActive = true
            leftAt = null
        } else if (leftAt == null) {
            leftAt = nowMillis
        }
    }

    /** Whether a player that opens now comes from the feed. */
    fun isOriginAt(nowMillis: Long): Boolean {
        val seenAt = firstSeenAt ?: return false
        val left = leftAt
        return isActive && nowMillis - seenAt >= LINK_OPENING_MILLIS &&
            (left == null || nowMillis - left <= TRANSITION_MILLIS)
    }

    /** Call when a player opens from elsewhere, so that a screen over it does not bring the feed back. */
    fun clear() {
        isActive = false
    }

    private companion object {
        /** An app that is started by a link may show its feed for a moment before the video. */
        const val LINK_OPENING_MILLIS = 1_500L

        /** How long an unfamiliar screen may show while the player opens. */
        const val TRANSITION_MILLIS = 1_000L
    }
}
