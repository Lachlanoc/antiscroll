package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Stub: discards everything and reports no stats. The Room database lands in `feat/storage`,
 * which should keep this constructor so `:app` compiles unchanged.
 */
class RoomStatsRepository(@Suppress("UNUSED_PARAMETER") context: Context) : StatsRepository {
    override suspend fun recordBlock(app: TargetApp, surface: SurfaceType, timestampMillis: Long) = Unit

    override suspend fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome, timestampMillis: Long) = Unit

    override suspend fun recordSessionDuration(app: TargetApp, durationMillis: Long, endedAtMillis: Long) = Unit

    override fun observeStatsSince(sinceMillis: Long): Flow<List<DailyAppStats>> = flowOf(emptyList())

    override suspend fun clearAllStats() = Unit
}
