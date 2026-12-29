package io.github.lachlanoc.antiscroll.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import kotlinx.coroutines.flow.Flow

@Dao
internal interface BlockEventDao {
    @Insert
    suspend fun insert(event: BlockEventEntity)
}

@Dao
internal interface AntiScrollEventDao {
    @Insert
    suspend fun insert(event: AntiScrollEventEntity)
}

@Dao
internal interface SessionSpanDao {
    @Insert
    suspend fun insert(span: SessionSpanEntity)
}

/** [app] is a plain string so that a row for an app this version does not know can be skipped. */
internal data class AppStatsRow(
    val app: String,
    val blocksCount: Int,
    val antiScrollTriggers: Int,
    val antiScrollLeftCount: Int,
    val observedDurationMillis: Long,
)

@Dao
internal interface StatsDao {
    /**
     * Totals per app from [sinceMillis] (inclusive) on. A session that started earlier counts only
     * from [sinceMillis], so a session across midnight does not add yesterday's time to today.
     */
    @Query(
        """
        SELECT app,
            SUM(blocks) AS blocksCount,
            SUM(triggers) AS antiScrollTriggers,
            SUM(leftApp) AS antiScrollLeftCount,
            SUM(duration) AS observedDurationMillis
        FROM (
            SELECT app, 1 AS blocks, 0 AS triggers, 0 AS leftApp, 0 AS duration
            FROM block_events WHERE timestampMillis >= :sinceMillis
            UNION ALL
            SELECT app, 0, 1, outcome = :leftOutcome, 0
            FROM anti_scroll_events WHERE timestampMillis >= :sinceMillis
            UNION ALL
            SELECT app, 0, 0, 0, MIN(durationMillis, endedAtMillis - :sinceMillis)
            FROM session_spans WHERE endedAtMillis > :sinceMillis
        )
        GROUP BY app
        """,
    )
    fun observeSince(sinceMillis: Long, leftOutcome: AntiScrollOutcome): Flow<List<AppStatsRow>>
}
