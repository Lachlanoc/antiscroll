package io.github.lachlanoc.antiscroll.ui

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.model.defaultAppConfigs

/** The surfaces each app offers, in display order (SPEC section 3). */
val TargetApp.surfaces: List<SurfaceType>
    get() = when (this) {
        TargetApp.INSTAGRAM -> listOf(SurfaceType.REELS, SurfaceType.EXPLORE, SurfaceType.HOME_FEED)
        TargetApp.YOUTUBE -> listOf(SurfaceType.SHORTS)
        TargetApp.FACEBOOK -> listOf(SurfaceType.REELS)
        TargetApp.X_TWITTER -> listOf(SurfaceType.FOR_YOU)
        TargetApp.TIKTOK -> listOf(SurfaceType.FULL_APP)
        TargetApp.LINKEDIN -> listOf(SurfaceType.VIDEO, SurfaceType.HOME_FEED)
    }

val TargetApp.supportsSingleItem: Boolean
    get() = this == TargetApp.INSTAGRAM || this == TargetApp.YOUTUBE || this == TargetApp.TIKTOK

private val defaults = defaultAppConfigs()

/** Falls back to the defaults, in case the stored settings are missing an app. */
fun AntiScrollSettings.configFor(app: TargetApp): AppRuleConfig = appConfigs[app] ?: defaults.getValue(app)

fun AntiScrollSettings.withApp(app: TargetApp, change: (AppRuleConfig) -> AppRuleConfig): AntiScrollSettings =
    copy(appConfigs = appConfigs + (app to change(configFor(app))))

/** Adds [profile], or replaces the one with the same id. Always On cannot be changed. */
fun AntiScrollSettings.withSchedule(profile: ScheduleProfile): AntiScrollSettings = when {
    profile.id == ScheduleProfile.ALWAYS_ON_ID -> this
    schedules.any { it.id == profile.id } ->
        copy(schedules = schedules.map { if (it.id == profile.id) profile else it })
    else -> copy(schedules = schedules + profile)
}

/** Deletes a schedule and moves its apps to Always On. Always On cannot be deleted. */
fun AntiScrollSettings.withoutSchedule(id: String): AntiScrollSettings {
    if (id == ScheduleProfile.ALWAYS_ON_ID) return this
    return copy(
        schedules = schedules.filterNot { it.id == id },
        appConfigs = appConfigs.mapValues { (_, config) ->
            if (config.scheduleId == id) config.copy(scheduleId = ScheduleProfile.ALWAYS_ON_ID) else config
        },
    )
}

val TimeWindow.wrapsOvernight: Boolean get() = endMinuteOfDay < startMinuteOfDay

/** Equal times mean a full 24 hours from the start, as in `ScheduleEvaluator`. */
val TimeWindow.lasts24Hours: Boolean get() = endMinuteOfDay == startMinuteOfDay

enum class ScheduleError { NAME_BLANK, NAME_TAKEN, NO_DAYS }

/** The first problem that stops [profile] from being saved among [existing], or null. */
fun validateSchedule(profile: ScheduleProfile, existing: List<ScheduleProfile>): ScheduleError? = when {
    profile.name.isBlank() -> ScheduleError.NAME_BLANK
    (existing + ScheduleProfile.ALWAYS_ON).any {
        it.id != profile.id && it.name.trim().equals(profile.name.trim(), ignoreCase = true)
    } -> ScheduleError.NAME_TAKEN
    profile.windows.isEmpty() || profile.windows.any { it.daysOfWeek.isEmpty() } -> ScheduleError.NO_DAYS
    else -> null
}
