package io.github.lachlanoc.antiscroll.model

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

interface SettingsRepository {
    val settings: Flow<AntiScrollSettings>
    suspend fun updateSettings(transform: (AntiScrollSettings) -> AntiScrollSettings)
}

@Serializable
enum class AntiScrollOutcome { LEFT_APP, CONTINUED }

data class DailyAppStats(
    val app: TargetApp,
    val blocksCount: Int,
    val antiScrollTriggers: Int,
    val antiScrollLeftCount: Int,
    val observedDurationMillis: Long,
)

interface StatsRepository {
    suspend fun recordBlock(app: TargetApp, surface: SurfaceType, timestampMillis: Long)
    suspend fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome, timestampMillis: Long)
    suspend fun recordSessionDuration(app: TargetApp, durationMillis: Long, endedAtMillis: Long)
    fun observeStatsSince(sinceMillis: Long): Flow<List<DailyAppStats>>
    suspend fun clearAllStats()
}
