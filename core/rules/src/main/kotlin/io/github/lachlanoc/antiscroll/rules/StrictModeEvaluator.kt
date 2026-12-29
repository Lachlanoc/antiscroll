package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.PauseConfig
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

/** Decides whether a settings change must pass the Strict Mode friction gate (SPEC section 7). */
object StrictModeEvaluator {
    /**
     * True only if strict mode is on in [oldSettings] and [newSettings] protects less in any respect,
     * even if it protects more in others. Rules of a disabled app, and schedules no enabled app
     * uses, protect nothing yet and can be changed freely.
     *
     * Quick pauses (`pauseState`) are not gated here: pauses 1–2 are instant and the 3rd consecutive
     * pause triggers its own extra friction gate. Raising the pause preset durations is gated here.
     */
    fun requiresFriction(oldSettings: AntiScrollSettings, newSettings: AntiScrollSettings): Boolean =
        oldSettings.strictMode.enabled && (
            isGateWeaker(oldSettings.strictMode, newSettings.strictMode) ||
                isAntiScrollLooser(oldSettings.antiScroll, newSettings.antiScroll) ||
                isPauseConfigLooser(oldSettings.pauseConfig, newSettings.pauseConfig) ||
                TargetApp.entries.any { isAppLessProtected(it, oldSettings, newSettings) }
            )

    private fun isGateWeaker(old: StrictModeConfig, new: StrictModeConfig): Boolean =
        !new.enabled ||
            (old.usesCountdown && (!new.usesCountdown || new.countdownSeconds < old.countdownSeconds)) ||
            (old.usesPhrase && (!new.usesPhrase || isPhraseChanged(old.customPhrase, new.customPhrase)))

    /**
     * Any change counts as weaker, because length says little about effort: "aaaaaaaa" is easier to
     * type than a sentence just as long.
     */
    private fun isPhraseChanged(old: String?, new: String?): Boolean = old?.trim() != new?.trim()

    private fun isAntiScrollLooser(old: AntiScrollConfig, new: AntiScrollConfig): Boolean =
        new.scrollBurstThreshold > old.scrollBurstThreshold ||
            new.rollingWindowSeconds < old.rollingWindowSeconds ||
            new.continuousScrollSeconds > old.continuousScrollSeconds ||
            new.inactivityResetSeconds < old.inactivityResetSeconds ||
            new.pauseCountdownSeconds < old.pauseCountdownSeconds ||
            new.snoozeDurationSeconds > old.snoozeDurationSeconds

    private fun isPauseConfigLooser(old: PauseConfig, new: PauseConfig): Boolean {
        val oldSorted = old.normalizedPresets().sorted()
        val newSorted = new.normalizedPresets().sorted()
        return newSorted.size > oldSorted.size ||
            newSorted.zip(oldSorted).any { (n, o) -> n > o }
    }

    private fun isAppLessProtected(app: TargetApp, old: AntiScrollSettings, new: AntiScrollSettings): Boolean {
        val oldConfig = old.appConfigs[app]?.takeIf { it.isProtecting } ?: return false
        val newConfig = new.appConfigs[app]?.takeIf { it.isProtecting } ?: return true
        return !newConfig.blockedSurfaces.containsAll(oldConfig.blockedSurfaces) ||
            oldConfig.blockedSurfaces.any { surface ->
                !ScheduleEvaluator.covers(
                    new = new.scheduleFor(newConfig, surface),
                    old = old.scheduleFor(oldConfig, surface),
                )
            } ||
            (oldConfig.antiScrollEnabled && !isAntiScrollKept(oldConfig, newConfig, old, new)) ||
            (!oldConfig.allowsSingleItem && newConfig.allowsSingleItem && oldConfig.blocksShortForm)
    }

    /** Anti-Scroll follows the app's own schedule, whatever those of its surfaces. */
    private fun isAntiScrollKept(
        oldConfig: AppRuleConfig,
        newConfig: AppRuleConfig,
        old: AntiScrollSettings,
        new: AntiScrollSettings,
    ): Boolean = newConfig.antiScrollEnabled &&
        ScheduleEvaluator.covers(new = new.scheduleFor(newConfig), old = old.scheduleFor(oldConfig))

    private val StrictModeConfig.usesCountdown get() = frictionMode != FrictionMode.PHRASE_ONLY
    private val StrictModeConfig.usesPhrase get() = frictionMode != FrictionMode.COUNTDOWN_ONLY

    private val AppRuleConfig.isProtecting get() = enabled && (blockedSurfaces.isNotEmpty() || antiScrollEnabled)
    private val AppRuleConfig.blocksShortForm
        get() = blockedSurfaces.any { it == SurfaceType.REELS || it == SurfaceType.SHORTS || it == SurfaceType.FULL_APP }
}

/** The one-video exception, which only some apps support (SPEC section 4.3). */
internal val AppRuleConfig.allowsSingleItem: Boolean
    get() = allowSingleItemFromDmOrLink && when (app) {
        TargetApp.INSTAGRAM, TargetApp.YOUTUBE, TargetApp.TIKTOK -> true
        TargetApp.FACEBOOK, TargetApp.X_TWITTER, TargetApp.LINKEDIN -> false
    }
