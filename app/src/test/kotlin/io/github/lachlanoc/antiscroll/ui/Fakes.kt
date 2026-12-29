package io.github.lachlanoc.antiscroll.ui

import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeSettingsRepository(initial: AntiScrollSettings = AntiScrollSettings()) : SettingsRepository {
    override val settings = MutableStateFlow(initial)
    val current get() = settings.value
    var failWrites = false

    override suspend fun updateSettings(transform: (AntiScrollSettings) -> AntiScrollSettings) {
        if (failWrites) throw IOException("disk full")
        settings.update(transform)
    }
}

class FakeDebugSnapshotSource : DebugSnapshotSource {
    override val isAvailable = true
    override val redactedJson = MutableStateFlow<String?>(null)
    override val isCapturing = MutableStateFlow(false)

    override fun requestCapture() {
        isCapturing.value = true
    }

    fun deliver(json: String) {
        isCapturing.value = false
        redactedJson.value = json
    }

    override fun discard() {
        isCapturing.value = false
        redactedJson.value = null
    }
}

/** [initial] counts as today. [earlier] has the time at which each other entry happened. */
class FakeStatsRepository(
    initial: List<DailyAppStats> = emptyList(),
    earlier: List<Pair<Long, DailyAppStats>> = emptyList(),
) : StatsRepository {
    private val stats = MutableStateFlow(earlier + initial.map { Long.MAX_VALUE to it })
    val requestedSince = mutableListOf<Long>()

    override fun observeStatsSince(sinceMillis: Long): Flow<List<DailyAppStats>> {
        requestedSince += sinceMillis
        return stats.map { all ->
            listOf(DayStats(LocalDate.EPOCH, all.filter { (time, _) -> time >= sinceMillis }.map { it.second })).combined()
        }
    }

    override suspend fun clearAllStats() {
        stats.value = emptyList()
    }

    override suspend fun recordBlock(app: TargetApp, surface: SurfaceType, timestampMillis: Long) = Unit
    override suspend fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome, timestampMillis: Long) = Unit
    override suspend fun recordSessionDuration(app: TargetApp, durationMillis: Long, endedAtMillis: Long) = Unit
}
