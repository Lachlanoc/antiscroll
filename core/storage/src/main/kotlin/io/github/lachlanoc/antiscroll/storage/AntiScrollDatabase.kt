package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

// Privacy: entities hold only enums, numbers and timestamps. Never add a free-form text column, so
// that screen text, post content and usernames cannot be stored even by mistake. Room saves enums by
// name, so renaming a value needs a migration.

@Entity(tableName = "block_events", indices = [Index("timestampMillis")])
internal data class BlockEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val app: TargetApp,
    val surface: SurfaceType,
    val timestampMillis: Long,
)

@Entity(tableName = "anti_scroll_events", indices = [Index("timestampMillis")])
internal data class AntiScrollEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val app: TargetApp,
    val outcome: AntiScrollOutcome,
    val timestampMillis: Long,
)

@Entity(tableName = "session_spans", indices = [Index("endedAtMillis")])
internal data class SessionSpanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val app: TargetApp,
    val durationMillis: Long,
    val endedAtMillis: Long,
)

@Database(
    entities = [BlockEventEntity::class, AntiScrollEventEntity::class, SessionSpanEntity::class],
    version = 1,
)
internal abstract class AntiScrollDatabase : RoomDatabase() {
    abstract fun blockEventDao(): BlockEventDao
    abstract fun antiScrollEventDao(): AntiScrollEventDao
    abstract fun sessionSpanDao(): SessionSpanDao
    abstract fun statsDao(): StatsDao

    companion object {
        fun create(context: Context): AntiScrollDatabase =
            Room.databaseBuilder(context.applicationContext, AntiScrollDatabase::class.java, "stats.db").build()
    }
}
