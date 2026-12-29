package io.github.lachlanoc.antiscroll.ui

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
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

fun homeStatus(settings: AntiScrollSettings, serviceRunning: Boolean, now: ZonedDateTime): HomeStatus {
    val nowMillis = now.toInstant().toEpochMilli()
    val chosen = settings.appConfigs.values
        .filter { it.enabled && (it.blockedSurfaces.isNotEmpty() || it.antiScrollEnabled) }
    val active = chosen.filter {
        !settings.pauseState.isPaused(it.app, nowMillis) &&
            settings.scheduleFor(it).isActiveAt(now.dayOfWeek.value, now.hour * 60 + now.minute)
    }
    val blocking = active.count { it.blockedSurfaces.isNotEmpty() }
    return when {
        !serviceRunning -> HomeStatus.NotRunning
        settings.pauseState.isGloballyPaused(nowMillis) -> HomeStatus.Paused
        chosen.isEmpty() -> HomeStatus.NothingChosen
        active.isEmpty() -> HomeStatus.NothingActive
        blocking > 0 -> HomeStatus.Blocking(blocking)
        else -> HomeStatus.Watching(active.size)
    }
}
