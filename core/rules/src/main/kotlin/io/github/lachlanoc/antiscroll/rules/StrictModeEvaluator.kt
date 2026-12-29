package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings

/** Decides whether a settings change must pass the Strict Mode friction gate (SPEC section 7). */
object StrictModeEvaluator {
    /**
     * Stub: while strict mode is on, every change needs friction. Telling weakening changes from
     * tightening ones lands in `feat/rules-engine`, which must keep this signature.
     */
    fun requiresFriction(oldSettings: AntiScrollSettings, newSettings: AntiScrollSettings): Boolean =
        oldSettings.strictMode.enabled && oldSettings != newSettings
}
