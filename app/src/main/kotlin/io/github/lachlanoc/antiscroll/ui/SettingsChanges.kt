package io.github.lachlanoc.antiscroll.ui

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.PauseConfig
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

/** Gives [surface] its own schedule, or with null lets it follow the app's again. */
fun AppRuleConfig.withSurfaceSchedule(surface: SurfaceType, scheduleId: String?): AppRuleConfig = copy(
    surfaceScheduleIds =
        if (scheduleId == null) surfaceScheduleIds - surface else surfaceScheduleIds + (surface to scheduleId),
)

/** The apps for which [schedule] decides something, now or once they are turned on. */
fun AntiScrollSettings.appsUsing(schedule: ScheduleProfile): List<TargetApp> = TargetApp.entries.filter { app ->
    val config = configFor(app)
    scheduleFor(config).id == schedule.id || config.blockedSurfaces.any { scheduleFor(config, it).id == schedule.id }
}

/** Deletes a schedule and moves its apps and surfaces to Always On. Always On cannot be deleted. */
fun AntiScrollSettings.withoutSchedule(id: String): AntiScrollSettings {
    if (id == ScheduleProfile.ALWAYS_ON_ID) return this
    return copy(
        schedules = schedules.filterNot { it.id == id },
        appConfigs = appConfigs.mapValues { (_, config) ->
            fun replaced(scheduleId: String) = if (scheduleId == id) ScheduleProfile.ALWAYS_ON_ID else scheduleId
            config.copy(
                scheduleId = replaced(config.scheduleId),
                surfaceScheduleIds = config.surfaceScheduleIds.mapValues { replaced(it.value) },
            )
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

/** Pauses [app] (or all apps when [app] is null) for [minutes] and increments the consecutive pause streak. */
fun AntiScrollSettings.withPause(app: TargetApp?, minutes: Int, nowMillis: Long): AntiScrollSettings {
    val clamped = minutes.coerceIn(PauseConfig.MIN_MINUTES, PauseConfig.MAX_MINUTES)
    val until = nowMillis + clamped * 60_000L
    val old = pauseState
    val nextStreak = old.effectiveStreak(nowMillis) + 1
    val nextLastEnd = maxOf(old.lastPauseEndMillis, until)
    val updated = if (app == null) {
        old.copy(
            globalPausedUntilMillis = until,
            consecutivePauses = nextStreak,
            lastPauseEndMillis = nextLastEnd,
        )
    } else {
        old.copy(
            appPausedUntilMillis = old.appPausedUntilMillis + (app to until),
            consecutivePauses = nextStreak,
            lastPauseEndMillis = nextLastEnd,
        )
    }
    return copy(pauseState = updated)
}

/** Ends an active global pause early while keeping the streak window anchored to [nowMillis]. */
fun AntiScrollSettings.withoutGlobalPause(nowMillis: Long): AntiScrollSettings {
    val old = pauseState
    if (!old.isGloballyPaused(nowMillis)) return this
    val remainingEnd = old.appPausedUntilMillis.values.filter { it > nowMillis }.maxOrNull() ?: nowMillis
    return copy(
        pauseState = old.copy(
            globalPausedUntilMillis = 0L,
            lastPauseEndMillis = maxOf(nowMillis, remainingEnd),
        ),
    )
}

/** Ends an active per-app pause early while keeping the streak window anchored to [nowMillis]. */
fun AntiScrollSettings.withoutAppPause(app: TargetApp, nowMillis: Long): AntiScrollSettings {
    val old = pauseState
    if (!old.isAppPausedDirectly(app, nowMillis)) return this
    val remainingApps = old.appPausedUntilMillis - app
    val remainingEnd = (remainingApps.values + old.globalPausedUntilMillis).filter { it > nowMillis }.maxOrNull()
        ?: nowMillis
    return copy(
        pauseState = old.copy(
            appPausedUntilMillis = remainingApps,
            lastPauseEndMillis = maxOf(nowMillis, remainingEnd),
        ),
    )
}
