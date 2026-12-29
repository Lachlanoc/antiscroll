package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Stores usage stats in a local Room database. Create only one per process. */
class RoomStatsRepository internal constructor(private val database: AntiScrollDatabase) : StatsRepository {
    constructor(context: Context) : this(AntiScrollDatabase.create(context))

    override suspend fun recordBlock(app: TargetApp, surface: SurfaceType, timestampMillis: Long) =
        database.blockEventDao()
            .insert(BlockEventEntity(app = app, surface = surface, timestampMillis = timestampMillis))

    override suspend fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome, timestampMillis: Long) =
        database.antiScrollEventDao()
            .insert(AntiScrollEventEntity(app = app, outcome = outcome, timestampMillis = timestampMillis))

    /** Ignores durations that are not positive, which a change of the system clock can cause. */
    override suspend fun recordSessionDuration(app: TargetApp, durationMillis: Long, endedAtMillis: Long) {
        if (durationMillis <= 0) return
        database.sessionSpanDao()
            .insert(SessionSpanEntity(app = app, durationMillis = durationMillis, endedAtMillis = endedAtMillis))
    }

    /** One total per app with any activity since [sinceMillis], in [TargetApp] order. */
    override fun observeStatsSince(sinceMillis: Long): Flow<List<DailyAppStats>> =
        database.statsDao().observeSince(sinceMillis, AntiScrollOutcome.LEFT_APP)
            .map { rows -> rows.mapNotNull { it.toStats() }.sortedBy { it.app } }
            .distinctUntilChanged()

    override suspend fun clearAllStats() = withContext(Dispatchers.IO) {
        database.clearAllTables()
        // SQLite's write-ahead log still holds the deleted rows, so empty it too.
        database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        Unit
    }

    private fun AppStatsRow.toStats(): DailyAppStats? {
        val knownApp = TargetApp.entries.firstOrNull { it.name == app } ?: return null
        return DailyAppStats(
            app = knownApp,
            blocksCount = blocksCount,
            antiScrollTriggers = antiScrollTriggers,
            antiScrollLeftCount = antiScrollLeftCount,
            observedDurationMillis = observedDurationMillis,
        )
    }
}
