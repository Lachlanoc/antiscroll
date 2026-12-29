package io.github.lachlanoc.antiscroll

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.rules.DefaultRuleEngine
import io.github.lachlanoc.antiscroll.service.UiSnapshotCapture
import io.github.lachlanoc.antiscroll.storage.DataStoreSettingsRepository
import io.github.lachlanoc.antiscroll.storage.RoomStatsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AppContainerIntegrationTest {
    @After
    fun tearDown() {
        UiSnapshotCapture.clear()
    }

    @Test
    fun `application wires real container and shares it with the accessibility service`() {
        val app = RuntimeEnvironment.getApplication() as AntiScrollApplication
        val container = app.container

        assertThat(app.serviceDependencies).isSameInstanceAs(container)
        assertThat(container.settingsRepository).isInstanceOf(DataStoreSettingsRepository::class.java)
        assertThat(container.statsRepository).isInstanceOf(RoomStatsRepository::class.java)
        assertThat(container.ruleEngine).isInstanceOf(DefaultRuleEngine::class.java)
        if (BuildConfig.DEBUG) {
            assertThat(container.debugSnapshotSource).isInstanceOf(ServiceDebugSnapshotSource::class.java)
            assertThat(container.debugSnapshotSource.isAvailable).isTrue()
        } else {
            assertThat(container.debugSnapshotSource).isSameInstanceAs(UnavailableDebugSnapshotSource)
            assertThat(container.debugSnapshotSource.isAvailable).isFalse()
        }
    }

    @Test
    fun `service debug snapshot source reflects capture lifecycle`() {
        val states = MutableStateFlow<UiSnapshotCapture.State>(UiSnapshotCapture.State.Idle)
        val source = ServiceDebugSnapshotSource(
            states = states,
            onRequest = { states.value = UiSnapshotCapture.State.Requested },
            onDiscard = { states.value = UiSnapshotCapture.State.Idle },
        )

        assertThat(source.isCapturing.value).isFalse()
        assertThat(source.redactedJson.value).isNull()

        source.requestCapture()
        assertThat(source.isCapturing.value).isTrue()
        assertThat(source.redactedJson.value).isNull()

        states.value = UiSnapshotCapture.State.Ready("""{"packageName":"com.instagram.android"}""")
        assertThat(source.isCapturing.value).isFalse()
        assertThat(source.redactedJson.value).contains("com.instagram.android")

        source.discard()
        assertThat(source.isCapturing.value).isFalse()
        assertThat(source.redactedJson.value).isNull()
    }
}
