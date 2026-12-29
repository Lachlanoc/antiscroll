package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.TimeWindow
import io.github.lachlanoc.antiscroll.model.defaultAppConfigs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class DataStoreSettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file: File by lazy { File(folder.root, "settings.json") }

    /** Runs [block] on a new repository for [file], then closes it, as if the app process ended. */
    private suspend fun <T> withRepository(block: suspend (DataStoreSettingsRepository) -> T): T {
        val job = Job()
        val dataStore = DataStoreFactory.create(
            serializer = SettingsSerializer,
            corruptionHandler = settingsCorruptionHandler,
            scope = CoroutineScope(Dispatchers.IO + job),
            produceFile = { file },
        )
        return try {
            block(DataStoreSettingsRepository(dataStore))
        } finally {
            job.cancelAndJoin()
        }
    }

    // The only test that uses the public constructor: its DataStore lives as long as the process.
    @Test
    fun `starts with defaults and emits updates`() = runTest {
        val repository = DataStoreSettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        assertThat(repository.settings.first()).isEqualTo(AntiScrollSettings())

        repository.updateSettings { it.copy(debugDumpEnabled = true) }

        assertThat(repository.settings.first().debugDumpEnabled).isTrue()
    }

    @Test
    fun `every setting survives a restart`() = runTest {
        val saved = AntiScrollSettings(
            appConfigs = defaultAppConfigs() + mapOf(
                TargetApp.LINKEDIN to AppRuleConfig(
                    app = TargetApp.LINKEDIN,
                    enabled = true,
                    blockedSurfaces = setOf(SurfaceType.VIDEO, SurfaceType.HOME_FEED),
                    allowSingleItemFromDmOrLink = true,
                    scheduleId = "bed",
                    antiScrollEnabled = true,
                    surfaceScheduleIds = mapOf(
                        SurfaceType.VIDEO to ScheduleProfile.ALWAYS_ON_ID,
                        SurfaceType.HOME_FEED to "mornings",
                    ),
                ),
            ),
            schedules = listOf(
                ScheduleProfile.ALWAYS_ON,
                ScheduleProfile("bed", "Bedtime 🌙", windows = listOf(TimeWindow(setOf(5, 7), 1320, 420))),
                ScheduleProfile("mornings", "Mornings", windows = listOf(TimeWindow((1..7).toSet(), 420, 540))),
            ),
            antiScroll = AntiScrollConfig(30, 60, 240, 20, 15, 180, "Stop \"scrolling\"\n", false),
            strictMode = StrictModeConfig(true, FrictionMode.COUNTDOWN_AND_PHRASE, 120, "I mean it"),
            fullAppBlockMessage = "Go outside",
            debugDumpEnabled = true,
        )

        withRepository { repository -> repository.updateSettings { saved } }

        assertThat(withRepository { it.settings.first() }).isEqualTo(saved)
    }

    @Test
    fun `a corrupt file falls back to defaults and can be written again`() = runTest {
        for (content in listOf("", "{\"appConfigs\": {\"INSTA", "not json")) {
            file.writeText(content)

            withRepository { repository ->
                assertThat(repository.settings.first()).isEqualTo(AntiScrollSettings())
                repository.updateSettings { it.copy(fullAppBlockMessage = "Saved") }
            }

            assertThat(withRepository { it.settings.first() }.fullAppBlockMessage).isEqualTo("Saved")
        }
    }

    @Test
    fun `the Always On schedule cannot be deleted`() = runTest {
        withRepository { repository ->
            repository.updateSettings { it.copy(schedules = emptyList()) }

            assertThat(repository.settings.first().schedules).containsExactly(ScheduleProfile.ALWAYS_ON)
        }
    }

    @Test
    fun `a read error emits defaults, then the settings once they can be read`() = runTest {
        val stored = AntiScrollSettings(debugDumpEnabled = true)
        var reads = 0
        val failsTwice = object : DataStore<AntiScrollSettings> {
            override val data: Flow<AntiScrollSettings> = flow {
                if (++reads <= 2) throw IOException("disk")
                emit(stored)
            }

            override suspend fun updateData(transform: suspend (AntiScrollSettings) -> AntiScrollSettings) =
                error("Not used")
        }

        val emitted = DataStoreSettingsRepository(failsTwice).settings.take(2).toList()

        assertThat(emitted).containsExactly(AntiScrollSettings(), stored).inOrder()
    }
}
