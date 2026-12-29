package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomStatsRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java).build()
    private val repository = RoomStatsRepository(database)

    @After
    fun closeDatabase() = database.close()

    @Test
    fun `totals each app separately`() = runTest {
        repository.recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000)
        repository.recordBlock(TargetApp.INSTAGRAM, SurfaceType.REELS, 1_000)
        repository.recordBlock(TargetApp.INSTAGRAM, SurfaceType.EXPLORE, 2_000)
        repository.recordAntiScroll(TargetApp.INSTAGRAM, AntiScrollOutcome.LEFT_APP, 3_000)
        repository.recordAntiScroll(TargetApp.INSTAGRAM, AntiScrollOutcome.CONTINUED, 4_000)
        repository.recordAntiScroll(TargetApp.INSTAGRAM, AntiScrollOutcome.LEFT_APP, 5_000)
        repository.recordSessionDuration(TargetApp.INSTAGRAM, 700, 5_000)
        repository.recordSessionDuration(TargetApp.INSTAGRAM, 300, 9_000)
        repository.recordSessionDuration(TargetApp.LINKEDIN, 50, 9_000)

        assertThat(repository.observeStatsSince(0).first()).containsExactly(
            DailyAppStats(TargetApp.INSTAGRAM, 2, 3, 2, 1_000),
            DailyAppStats(TargetApp.YOUTUBE, 1, 0, 0, 0),
            DailyAppStats(TargetApp.LINKEDIN, 0, 0, 0, 50),
        ).inOrder()
    }

    @Test
    fun `leaves out events before the cutoff and includes those exactly at it`() = runTest {
        for (time in listOf(999L, 1_000L, 1_001L)) {
            repository.recordBlock(TargetApp.TIKTOK, SurfaceType.FULL_APP, time)
            repository.recordAntiScroll(TargetApp.TIKTOK, AntiScrollOutcome.LEFT_APP, time)
        }
        repository.recordBlock(TargetApp.FACEBOOK, SurfaceType.REELS, 999)
        repository.recordSessionDuration(TargetApp.FACEBOOK, 500, 1_000)

        assertThat(repository.observeStatsSince(1_000).first())
            .containsExactly(DailyAppStats(TargetApp.TIKTOK, 2, 2, 2, 0))
    }

    @Test
    fun `counts only the part of a session after the cutoff`() = runTest {
        repository.recordSessionDuration(TargetApp.X_TWITTER, 600, 1_200) // started at 600
        repository.recordSessionDuration(TargetApp.X_TWITTER, 100, 2_000)

        assertThat(repository.observeStatsSince(1_000).first())
            .containsExactly(DailyAppStats(TargetApp.X_TWITTER, 0, 0, 0, 300))
    }

    @Test
    fun `ignores sessions without a positive duration`() = runTest {
        repository.recordSessionDuration(TargetApp.X_TWITTER, 0, 1_000)
        repository.recordSessionDuration(TargetApp.X_TWITTER, -5, 1_000)

        assertThat(repository.observeStatsSince(0).first()).isEmpty()
    }

    @Test
    fun `skips apps this version does not know`() = runTest {
        repository.recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000)
        database.openHelper.writableDatabase
            .execSQL("INSERT INTO block_events (app, surface, timestampMillis) VALUES ('FUTURE_APP', 'REELS', 1000)")

        assertThat(repository.observeStatsSince(0).first().map { it.app }).containsExactly(TargetApp.YOUTUBE)
    }

    @Test
    fun `clearing empties every table`() = runTest {
        recordOneOfEach()

        repository.clearAllStats()

        assertThat(repository.observeStatsSince(0).first()).isEmpty()
        for (table in listOf("block_events", "anti_scroll_events", "session_spans")) {
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst()
                assertThat(it.getInt(0)).isEqualTo(0)
            }
        }

        repository.recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000)
        assertThat(repository.observeStatsSince(0).first()).hasSize(1)
    }

    @Test
    fun `observers see new events and clearing`() = runTest {
        val emissions = Channel<List<DailyAppStats>>(Channel.UNLIMITED)
        val collector = launch { repository.observeStatsSince(0).collect(emissions::send) }
        assertThat(emissions.receive()).isEmpty()

        repository.recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000)
        assertThat(emissions.receive().single().blocksCount).isEqualTo(1)
        repository.recordAntiScroll(TargetApp.YOUTUBE, AntiScrollOutcome.CONTINUED, 1_000)
        assertThat(emissions.receive().single().antiScrollTriggers).isEqualTo(1)
        repository.recordSessionDuration(TargetApp.YOUTUBE, 40, 1_000)
        assertThat(emissions.receive().single().observedDurationMillis).isEqualTo(40)

        repository.clearAllStats()
        assertThat(emissions.receive()).isEmpty()
        collector.cancel()
    }

    @Test
    fun `stats survive reopening the database`() = runTest {
        AntiScrollDatabase.create(context).let { first ->
            RoomStatsRepository(first).recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000)
            first.close()
        }

        val second = AntiScrollDatabase.create(context)
        assertThat(RoomStatsRepository(second).observeStatsSince(0).first())
            .containsExactly(DailyAppStats(TargetApp.YOUTUBE, 1, 0, 0, 0))
        second.close()
    }

    @Test
    fun `clearing leaves no trace in the database files`() = runTest {
        val onDisk = AntiScrollDatabase.create(context)
        val diskRepository = RoomStatsRepository(onDisk)
        val directory = context.getDatabasePath("stats.db").parentFile!!
        fun filesWithEvents() = directory.listFiles()!!
            .filter { "YOUTUBESHORTS" in it.readBytes().decodeToString() }.map { it.name }

        repeat(500) { diskRepository.recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000) }
        assertThat(filesWithEvents()).isNotEmpty()

        diskRepository.clearAllStats()
        assertThat(filesWithEvents()).isEmpty()
        onDisk.close()
    }

    /** Free-form columns are how screen text could end up on disk. */
    @Test
    fun `the only text columns are the enum ones`() {
        val textColumns = mutableSetOf<String>()
        val db = database.openHelper.readableDatabase
        for (table in listOf("block_events", "anti_scroll_events", "session_spans")) {
            db.query("PRAGMA table_info($table)").use {
                while (it.moveToNext()) {
                    if (it.getString(it.getColumnIndexOrThrow("type")) != "INTEGER") {
                        textColumns += "$table.${it.getString(it.getColumnIndexOrThrow("name"))}"
                    }
                }
            }
        }

        assertThat(textColumns).containsExactly(
            "block_events.app", "block_events.surface",
            "anti_scroll_events.app", "anti_scroll_events.outcome",
            "session_spans.app",
        )
    }

    private suspend fun recordOneOfEach() {
        repository.recordBlock(TargetApp.YOUTUBE, SurfaceType.SHORTS, 1_000)
        repository.recordAntiScroll(TargetApp.YOUTUBE, AntiScrollOutcome.LEFT_APP, 1_000)
        repository.recordSessionDuration(TargetApp.YOUTUBE, 40, 1_000)
    }
}
