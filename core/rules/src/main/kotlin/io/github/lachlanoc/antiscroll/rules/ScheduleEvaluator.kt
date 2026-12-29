package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow

/** For the UI, so that it agrees with the engine. [dayOfWeek] is ISO-8601 (1 = Monday). */
fun ScheduleProfile.isActiveAt(dayOfWeek: Int, minuteOfDay: Int): Boolean =
    ScheduleEvaluator.isActive(this, dayOfWeek, minuteOfDay)

/**
 * The config of [app] with only the surfaces and Anti-Scroll that are on schedule at this time, or
 * null if the app is off or nothing is. Pauses are not considered. Days and minutes as in [isActiveAt].
 */
fun AntiScrollSettings.rulesOnSchedule(app: TargetApp, dayOfWeek: Int, minuteOfDay: Int): AppRuleConfig? {
    val config = appConfigs[app]?.takeIf { it.enabled } ?: return null
    val surfaces = config.blockedSurfaces.filterTo(mutableSetOf()) {
        scheduleFor(config, it).isActiveAt(dayOfWeek, minuteOfDay)
    }
    val antiScroll = config.antiScrollEnabled && scheduleFor(config).isActiveAt(dayOfWeek, minuteOfDay)
    if (surfaces.isEmpty() && !antiScroll) return null
    return config.copy(blockedSurfaces = surfaces, antiScrollEnabled = antiScroll)
}

/** Evaluates schedules (SPEC section 6). Days are ISO-8601 (1 = Monday), minutes are 0..1439. */
internal object ScheduleEvaluator {
    const val DAYS_PER_WEEK = 7
    const val MINUTES_PER_DAY = 24 * 60

    fun isActive(profile: ScheduleProfile, dayOfWeek: Int, minuteOfDay: Int): Boolean =
        isAlwaysOn(profile) || profile.windows.any { isActive(it, dayOfWeek, minuteOfDay) }

    /** Whether [new] is active at every minute of the week at which [old] is. */
    fun covers(new: ScheduleProfile, old: ScheduleProfile): Boolean {
        if (isAlwaysOn(new) || (!isAlwaysOn(old) && new.windows.containsAll(old.windows))) return true
        return (1..DAYS_PER_WEEK).all { day ->
            (0 until MINUTES_PER_DAY).all { minute -> !isActive(old, day, minute) || isActive(new, day, minute) }
        }
    }

    private fun isAlwaysOn(profile: ScheduleProfile) =
        profile.isBuiltInAlwaysOn || profile.id == ScheduleProfile.ALWAYS_ON_ID

    /** The end is exclusive. Equal start and end times mean a full 24 hours from the start. */
    private fun isActive(window: TimeWindow, day: Int, minute: Int): Boolean {
        val startsToday = day in window.daysOfWeek
        if (window.startMinuteOfDay < window.endMinuteOfDay) {
            return startsToday && minute in window.startMinuteOfDay until window.endMinuteOfDay
        }
        val previousDay = if (day == 1) DAYS_PER_WEEK else day - 1
        return (startsToday && minute >= window.startMinuteOfDay) ||
            (previousDay in window.daysOfWeek && minute < window.endMinuteOfDay)
    }
}
