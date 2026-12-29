package io.github.lachlanoc.antiscroll.ui

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.rules.isActiveAt
import java.time.ZonedDateTime

/** What Home says at the top. It must never claim more protection than there is right now. */
sealed interface HomeStatus {
    data object NotRunning : HomeStatus
    data object Paused : HomeStatus

    /** No app is on, or none of those that are has anything chosen. */
    data object NothingChosen : HomeStatus

    /** Every app that is on is paused by itself or outside its schedule. */
    data object NothingActive : HomeStatus
    data class Blocking(val apps: Int) : HomeStatus

    /** Only Anti-Scroll is active. */
    data class Watching(val apps: Int) : HomeStatus
}

/** The surfaces of [config] that are blocked at [now] by schedule. Pauses are not considered. */
fun AntiScrollSettings.surfacesOnSchedule(config: AppRuleConfig, now: ZonedDateTime): Set<SurfaceType> =
    config.blockedSurfaces.filterTo(mutableSetOf()) { scheduleFor(config, it).isActiveAt(now) }

/** Whether Anti-Scroll is on for this app and applies at [now]. It follows the app's own schedule. */
fun AntiScrollSettings.isAntiScrollOnSchedule(config: AppRuleConfig, now: ZonedDateTime): Boolean =
    config.antiScrollEnabled && scheduleFor(config).isActiveAt(now)

fun ScheduleProfile.isActiveAt(now: ZonedDateTime): Boolean =
    isActiveAt(now.dayOfWeek.value, now.hour * 60 + now.minute)

fun homeStatus(settings: AntiScrollSettings, serviceRunning: Boolean, now: ZonedDateTime): HomeStatus {
    val nowMillis = now.toInstant().toEpochMilli()
    val chosen = settings.appConfigs.values
        .filter { it.enabled && (it.blockedSurfaces.isNotEmpty() || it.antiScrollEnabled) }
    val unpaused = chosen.filter { !settings.pauseState.isPaused(it.app, nowMillis) }
    val blocking = unpaused.count { settings.surfacesOnSchedule(it, now).isNotEmpty() }
    val watching = unpaused.count { settings.isAntiScrollOnSchedule(it, now) }
    return when {
        !serviceRunning -> HomeStatus.NotRunning
        settings.pauseState.isGloballyPaused(nowMillis) -> HomeStatus.Paused
        chosen.isEmpty() -> HomeStatus.NothingChosen
        blocking > 0 -> HomeStatus.Blocking(blocking)
        watching > 0 -> HomeStatus.Watching(watching)
        else -> HomeStatus.NothingActive
    }
}
