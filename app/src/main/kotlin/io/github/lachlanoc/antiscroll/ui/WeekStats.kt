package io.github.lachlanoc.antiscroll.ui

import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest

const val DAYS_SHOWN = 7

data class DayStats(val date: LocalDate, val apps: List<DailyAppStats>) {
    val blocks: Int get() = apps.sumOf { it.blocksCount }
}

/** The last [DAYS_SHOWN] days, today last. Days run from midnight to midnight in the zone of [now]. */
@OptIn(ExperimentalCoroutinesApi::class)
fun StatsRepository.observeWeek(now: ZonedDateTime): Flow<List<DayStats>> {
    val days = (DAYS_SHOWN - 1L downTo 0L).map { now.toLocalDate().minusDays(it) }
    val starts = days.map { it.atStartOfDay(now.zone).toInstant().toEpochMilli() }
    // Every new event changes the total of the whole week, so that is the only one to keep watching.
    return observeStatsSince(starts.first()).mapLatest { whole ->
        val totals = listOf(whole) + starts.drop(1).map { observeStatsSince(it).first() }
        days.zip(splitByDay(totals), ::DayStats)
    }
}

/**
 * Turns totals "since the start of day n" into totals of each single day, by subtracting the next
 * day's. Never negative, even if an event arrives between two reads.
 */
fun splitByDay(totalsSince: List<List<DailyAppStats>>): List<List<DailyAppStats>> =
    totalsSince.mapIndexed { index, totals ->
        val later = totalsSince.getOrNull(index + 1).orEmpty().associateBy { it.app }
        totals.map { total -> later[total.app]?.let { total - it } ?: total }.filter { it.hasActivity }
    }

private operator fun DailyAppStats.minus(other: DailyAppStats) = copy(
    blocksCount = (blocksCount - other.blocksCount).coerceAtLeast(0),
    antiScrollTriggers = (antiScrollTriggers - other.antiScrollTriggers).coerceAtLeast(0),
    antiScrollLeftCount = (antiScrollLeftCount - other.antiScrollLeftCount).coerceAtLeast(0),
    observedDurationMillis = (observedDurationMillis - other.observedDurationMillis).coerceAtLeast(0),
)

private val DailyAppStats.hasActivity get() = blocksCount > 0 || antiScrollTriggers > 0 || observedDurationMillis > 0

/** One total per app over all these days, in [TargetApp] order. */
fun List<DayStats>.combined(): List<DailyAppStats> =
    flatMap { it.apps }.groupBy { it.app }.toSortedMap().map { (app, days) ->
        DailyAppStats(
            app = app,
            blocksCount = days.sumOf { it.blocksCount },
            antiScrollTriggers = days.sumOf { it.antiScrollTriggers },
            antiScrollLeftCount = days.sumOf { it.antiScrollLeftCount },
            observedDurationMillis = days.sumOf { it.observedDurationMillis },
        )
    }
