package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DataStoreSettingsRepositoryTest {
    @Test
    fun `starts with defaults and emits updates`() = runTest {
        val repository = DataStoreSettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        assertThat(repository.settings.first()).isEqualTo(AntiScrollSettings())

        repository.updateSettings { it.copy(debugDumpEnabled = true) }

        assertThat(repository.settings.first().debugDumpEnabled).isTrue()
    }
}
