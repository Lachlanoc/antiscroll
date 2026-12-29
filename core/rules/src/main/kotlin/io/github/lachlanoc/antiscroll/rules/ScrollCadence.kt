package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AntiScrollConfig

/** Recognises autopilot scrolling in one app from the timing of its scroll events (SPEC section 5). */
internal class ScrollCadence {
    private val burstStarts = ArrayDeque<Long>()
    private var streakStart = 0L
    private var lastScroll: Long? = null

    /** Records a scroll event and returns whether the user should be interrupted. */
    fun onScroll(nowMillis: Long, config: AntiScrollConfig): Boolean {
        val gap = lastScroll?.let { nowMillis - it }
        if (gap == null || gap >= BURST_GAP_MILLIS) burstStarts.addLast(nowMillis)
        if (gap == null || gap >= config.inactivityResetSeconds * 1000L) streakStart = nowMillis
        lastScroll = nowMillis

        val windowStart = nowMillis - config.rollingWindowSeconds * 1000L
        while (burstStarts.isNotEmpty() && burstStarts.first() < windowStart) burstStarts.removeFirst()

        return burstStarts.size >= config.scrollBurstThreshold.coerceAtLeast(1) ||
            nowMillis - streakStart >= config.continuousScrollSeconds.coerceAtLeast(1) * 1000L
    }

    fun clear() {
        burstStarts.clear()
        lastScroll = null
    }

    private companion object {
        const val BURST_GAP_MILLIS = 300L
    }
}

internal object RecallPrompts {
    val ALL = listOf(
        "What was the last post even about?",
        "Did you open this app on purpose?",
        "What were you about to do before this?",
        "How do you feel compared to when you started scrolling?",
        "What would you rather remember about today?",
        "Can you name three things you just saw?",
    )
}
