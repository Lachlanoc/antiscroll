package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.SurfaceType

/** Stops Back or tab switches from repeating forever on one app's surfaces (SPEC section 4.1). */
internal class LoopGuard {
    enum class Outcome { WAIT, ATTEMPT, ESCALATE }

    private class History(val attempts: Int, val lastAttempt: Long, val quietUntil: Long)

    private val histories = mutableMapOf<SurfaceType, History>()

    /** Whether to act on [surface] now. Anything but [Outcome.WAIT] is recorded as done. */
    fun next(surface: SurfaceType, nowMillis: Long): Outcome {
        val history = histories[surface]
        if (history != null && nowMillis < history.quietUntil) return Outcome.WAIT

        // Measured from the previous attempt: a limit on the total time would let slow transitions loop forever.
        val attempts = if (history != null && nowMillis - history.lastAttempt <= WINDOW_MILLIS) history.attempts else 0
        if (attempts >= MAX_ATTEMPTS) {
            histories[surface] = History(attempts = 0, nowMillis, nowMillis + COOLDOWN_MILLIS)
            return Outcome.ESCALATE
        }
        histories[surface] = History(attempts + 1, nowMillis, nowMillis + SETTLE_MILLIS)
        return Outcome.ATTEMPT
    }

    private companion object {
        const val MAX_ATTEMPTS = 2
        const val WINDOW_MILLIS = 1_500L
        const val SETTLE_MILLIS = 500L
        const val COOLDOWN_MILLIS = 1_000L
    }
}
