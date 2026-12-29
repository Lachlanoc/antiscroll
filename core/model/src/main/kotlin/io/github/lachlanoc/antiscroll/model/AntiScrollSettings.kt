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
data class AntiScrollSettings(
    val appConfigs: Map<TargetApp, AppRuleConfig> = defaultAppConfigs(),
    val schedules: List<ScheduleProfile> = listOf(ScheduleProfile.ALWAYS_ON),
    val antiScroll: AntiScrollConfig = AntiScrollConfig(),
    val strictMode: StrictModeConfig = StrictModeConfig(),
    val fullAppBlockMessage: String? = null, // null = "<app name> is blocked"
    val debugDumpEnabled: Boolean = false,
) {
    /** The schedule assigned to [config], or Always On if that schedule no longer exists. */
    fun scheduleFor(config: AppRuleConfig): ScheduleProfile =
        schedules.firstOrNull { it.id == config.scheduleId } ?: ScheduleProfile.ALWAYS_ON

    /** May be empty, which Android treats as "every app": the service must use `scopedPackageNames()`. */
    fun activePackageNames(): Set<String> =
        appConfigs.values
            .filter { it.enabled && (it.blockedSurfaces.isNotEmpty() || it.antiScrollEnabled) }
            .flatMap { it.app.packageNames }
            .toSet()
}
