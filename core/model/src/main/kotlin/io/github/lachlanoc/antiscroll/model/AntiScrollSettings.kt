package io.github.lachlanoc.antiscroll.model

import kotlinx.serialization.Serializable

@Serializable
data class AppRuleConfig(
    val app: TargetApp,
    val enabled: Boolean = false,
    val blockedSurfaces: Set<SurfaceType> = emptySet(),
    val allowSingleItemFromDmOrLink: Boolean = false, // only supported by Instagram, YouTube and TikTok
    val scheduleId: String = ScheduleProfile.ALWAYS_ON_ID,
    val antiScrollEnabled: Boolean = false,
    /** Schedules of single surfaces, by id. A surface that is not listed follows [scheduleId]. */
    val surfaceScheduleIds: Map<SurfaceType, String> = emptyMap(),
)

@Serializable
data class TimeWindow(
    val daysOfWeek: Set<Int>,  // ISO-8601: 1 = Monday .. 7 = Sunday; the day the window STARTS
    val startMinuteOfDay: Int, // 0..1439
    val endMinuteOfDay: Int,   // 0..1439; if < startMinuteOfDay, wraps past midnight
)

@Serializable
data class ScheduleProfile(
    val id: String,
    val name: String,
    val isBuiltInAlwaysOn: Boolean = false,
    val windows: List<TimeWindow> = emptyList(),
) {
    companion object {
        const val ALWAYS_ON_ID = "always_on"
        val ALWAYS_ON = ScheduleProfile(ALWAYS_ON_ID, "Always On", isBuiltInAlwaysOn = true)
    }
}

@Serializable
data class AntiScrollConfig(
    val scrollBurstThreshold: Int = 20,          // scroll bursts (not raw events) in rolling window
    val rollingWindowSeconds: Int = 90,
    val continuousScrollSeconds: Int = 180,      // active scrolling streak
    val inactivityResetSeconds: Int = 15,        // pause gap that resets active streak
    val pauseCountdownSeconds: Int = 10,
    val snoozeDurationSeconds: Int = 120,
    val customMessage: String = "Take a breath. Is this how you want to spend your time?",
    val showRecallPrompts: Boolean = true,
)

@Serializable
enum class FrictionMode {
    COUNTDOWN_ONLY,
    PHRASE_ONLY,
    COUNTDOWN_AND_PHRASE,
}

@Serializable
data class StrictModeConfig(
    val enabled: Boolean = false,
    val frictionMode: FrictionMode = FrictionMode.COUNTDOWN_ONLY,
    val countdownSeconds: Int = 60,
    val customPhrase: String? = null, // null = use rotating built-in mindfulness phrase
)

@Serializable
data class PauseConfig(
    val presetMinutes: List<Int> = DEFAULT_PRESETS,
) {
    fun normalizedPresets(): List<Int> {
        val valid = presetMinutes
            .map { it.coerceIn(MIN_MINUTES, MAX_MINUTES) }
            .take(PRESET_COUNT)
        return if (valid.size == PRESET_COUNT) valid else DEFAULT_PRESETS
    }

    companion object {
        val DEFAULT_PRESETS = listOf(1, 3, 5)
        const val PRESET_COUNT = 3
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 60
        /** Quick pauses allowed before the next consecutive pause triggers an extra friction gate. */
        const val FREE_CONSECUTIVE_PAUSES = 2
        /** Gap after the previous pause ends within which a new pause counts as consecutive. */
        const val STREAK_RESET_MILLIS = 10 * 60_000L
    }
}

@Serializable
data class PauseState(
    val globalPausedUntilMillis: Long = 0L,
    val appPausedUntilMillis: Map<TargetApp, Long> = emptyMap(),
    val consecutivePauses: Int = 0,
    val lastPauseEndMillis: Long = 0L,
) {
    fun pausedUntil(app: TargetApp): Long =
        maxOf(globalPausedUntilMillis, appPausedUntilMillis[app] ?: 0L)

    fun isGloballyPaused(nowMillis: Long): Boolean = nowMillis < globalPausedUntilMillis

    fun isAppPausedDirectly(app: TargetApp, nowMillis: Long): Boolean =
        nowMillis < (appPausedUntilMillis[app] ?: 0L)

    fun isPaused(app: TargetApp, nowMillis: Long): Boolean = nowMillis < pausedUntil(app)

    fun effectiveStreak(nowMillis: Long): Int = when {
        consecutivePauses <= 0 -> 0
        nowMillis <= lastPauseEndMillis + PauseConfig.STREAK_RESET_MILLIS -> consecutivePauses
        else -> 0
    }

    fun requiresExtraFriction(nowMillis: Long): Boolean =
        effectiveStreak(nowMillis) >= PauseConfig.FREE_CONSECUTIVE_PAUSES

    /** Earliest future timestamp at which any active pause expires, or null if none is active. */
    fun nextExpiryAfter(nowMillis: Long): Long? =
        (listOf(globalPausedUntilMillis) + appPausedUntilMillis.values)
            .filter { it > nowMillis }
            .minOrNull()
}

@Serializable
data class AntiScrollSettings(
    val appConfigs: Map<TargetApp, AppRuleConfig> = defaultAppConfigs(),
    val schedules: List<ScheduleProfile> = listOf(ScheduleProfile.ALWAYS_ON),
    val antiScroll: AntiScrollConfig = AntiScrollConfig(),
    val strictMode: StrictModeConfig = StrictModeConfig(),
    val pauseConfig: PauseConfig = PauseConfig(),
    val pauseState: PauseState = PauseState(),
    val fullAppBlockMessage: String? = null, // null = "<app name> is blocked"
    val debugDumpEnabled: Boolean = false,
) {
    /** The schedule assigned to [config], or Always On if that schedule no longer exists. */
    fun scheduleFor(config: AppRuleConfig): ScheduleProfile =
        schedules.firstOrNull { it.id == config.scheduleId } ?: ScheduleProfile.ALWAYS_ON

    /** The schedule for blocking [surface]: its own if it has one, and otherwise that of the app. */
    fun scheduleFor(config: AppRuleConfig, surface: SurfaceType): ScheduleProfile =
        config.surfaceScheduleIds[surface]
            ?.let { id -> schedules.firstOrNull { it.id == id } ?: ScheduleProfile.ALWAYS_ON }
            ?: scheduleFor(config)

    /** May be empty, which Android treats as "every app": the service must use `scopedPackageNames()`. */
    fun activePackageNames(): Set<String> =
        appConfigs.values
            .filter { it.enabled && (it.blockedSurfaces.isNotEmpty() || it.antiScrollEnabled) }
            .flatMap { it.app.packageNames }
            .toSet()
}
