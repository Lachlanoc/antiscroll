package io.github.lachlanoc.antiscroll.ui

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.PauseConfig
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Uses only changes that weaken protection, so these hold for the stub evaluator and the real one. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    private val strict = AntiScrollSettings(strictMode = StrictModeConfig(enabled = true, countdownSeconds = 90))
        .withApp(TargetApp.INSTAGRAM) { it.copy(enabled = true) }
        .withApp(TargetApp.TIKTOK) { it.copy(enabled = true) }

    private fun disable(app: TargetApp): (AntiScrollSettings) -> AntiScrollSettings =
        { settings -> settings.withApp(app) { it.copy(enabled = false) } }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `without strict mode a change is saved at once`() {
        val repository = FakeSettingsRepository(strict.copy(strictMode = StrictModeConfig()))
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        val id = viewModel.change(disable(TargetApp.TIKTOK))

        assertThat(repository.current.configFor(TargetApp.TIKTOK).enabled).isFalse()
        assertThat(viewModel.lastAppliedId.value).isEqualTo(id)
        assertThat(viewModel.pendingChange.value).isNull()
    }

    @Test
    fun `a weakening change is saved only after the gate is passed`() {
        val repository = FakeSettingsRepository(strict)
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        val id = viewModel.change(disable(TargetApp.TIKTOK))
        assertThat(repository.current).isEqualTo(strict)
        assertThat(viewModel.lastAppliedId.value).isNull()

        viewModel.confirmPendingChange()
        assertThat(repository.current).isEqualTo(disable(TargetApp.TIKTOK)(strict))
        assertThat(viewModel.lastAppliedId.value).isEqualTo(id)
        assertThat(viewModel.pendingChange.value).isNull()
    }

    @Test
    fun `cancelling discards the change for good`() {
        val repository = FakeSettingsRepository(strict)
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        viewModel.change(disable(TargetApp.TIKTOK))
        viewModel.cancelPendingChange()
        viewModel.confirmPendingChange()

        assertThat(repository.current).isEqualTo(strict)
        assertThat(viewModel.rejectedChanges.value).isEqualTo(1)
    }

    @Test
    fun `turning strict mode off is gated by the settings it would replace`() {
        val repository = FakeSettingsRepository(strict)
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        viewModel.change { it.copy(strictMode = StrictModeConfig(enabled = false, countdownSeconds = 15)) }

        assertThat(viewModel.pendingChange.value?.strictMode).isEqualTo(strict.strictMode)
    }

    @Test
    fun `a second change cannot ride along with a pending one`() {
        val repository = FakeSettingsRepository(strict)
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        viewModel.change(disable(TargetApp.TIKTOK))
        viewModel.change(disable(TargetApp.INSTAGRAM))
        viewModel.confirmPendingChange()

        assertThat(repository.current).isEqualTo(disable(TargetApp.TIKTOK)(strict))
        assertThat(viewModel.rejectedChanges.value).isEqualTo(1)
    }

    @Test
    fun `a failed save is reported and not treated as applied`() {
        val repository = FakeSettingsRepository().apply { failWrites = true }
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        viewModel.change(disable(TargetApp.TIKTOK))

        assertThat(viewModel.saveFailed.value).isTrue()
        assertThat(viewModel.lastAppliedId.value).isNull()
        assertThat(viewModel.rejectedChanges.value).isEqualTo(1)
    }

    @Test
    fun `stats ranges start at local midnight, also across a clock change`() = runTest {
        // Clocks went forward in Sydney on 4 October 2026.
        val sydney = ZoneId.of("Australia/Sydney")
        val stats = FakeStatsRepository()
        val viewModel = MainViewModel(FakeSettingsRepository(), stats) {
            ZonedDateTime.of(2026, 10, 7, 15, 30, 0, 0, sydney)
        }
        viewModel.stats.launchIn(backgroundScope)
        testScheduler.runCurrent()
        viewModel.selectStatsRange(StatsRange.LAST_7_DAYS)
        testScheduler.runCurrent()

        fun midnight(month: Int, day: Int) =
            ZonedDateTime.of(2026, month, day, 0, 0, 0, 0, sydney).toInstant().toEpochMilli()
        assertThat(stats.requestedSince).containsExactly(midnight(10, 7), midnight(10, 1)).inOrder()
    }

    @Test
    fun `pauses 1 and 2 are instant even in strict mode and the 3rd consecutive pause triggers extra friction`() {
        var currentTime = ZonedDateTime.of(2026, 10, 7, 12, 0, 0, 0, ZoneId.of("UTC"))
        val repository = FakeSettingsRepository(strict)
        val viewModel = MainViewModel(repository, FakeStatsRepository()) { currentTime }

        // Pause 1 (per-app): instant even with Strict Mode on.
        viewModel.pauseApp(TargetApp.INSTAGRAM, 1)
        assertThat(viewModel.pendingChange.value).isNull()
        assertThat(repository.current.pauseState.consecutivePauses).isEqualTo(1)
        assertThat(repository.current.pauseState.isAppPausedDirectly(TargetApp.INSTAGRAM, viewModel.currentTimeMillis())).isTrue()

        // Early resume does not reset the streak.
        currentTime = currentTime.plusSeconds(30)
        viewModel.resumeApp(TargetApp.INSTAGRAM)
        assertThat(repository.current.pauseState.isAppPausedDirectly(TargetApp.INSTAGRAM, viewModel.currentTimeMillis())).isFalse()

        // Pause 2 (global, within 10 min): still instant.
        currentTime = currentTime.plusMinutes(2)
        viewModel.pauseGlobal(3)
        assertThat(viewModel.pendingChange.value).isNull()
        assertThat(repository.current.pauseState.consecutivePauses).isEqualTo(2)
        assertThat(repository.current.pauseState.isGloballyPaused(viewModel.currentTimeMillis())).isTrue()

        // Pause 3 (within 10 min after pause 2 ends): requires extra COUNTDOWN_AND_PHRASE friction.
        currentTime = currentTime.plusMinutes(5)
        viewModel.pauseGlobal(5)
        val pending = checkNotNull(viewModel.pendingChange.value)
        assertThat(pending.reason).isEqualTo(GateReason.REPEATED_PAUSE)
        assertThat(pending.strictMode.frictionMode).isEqualTo(FrictionMode.COUNTDOWN_AND_PHRASE)
        assertThat(repository.current.pauseState.isGloballyPaused(viewModel.currentTimeMillis())).isFalse()

        // Passing the gate applies the full 5 minutes starting at confirmation time.
        currentTime = currentTime.plusSeconds(90)
        val confirmedAt = viewModel.currentTimeMillis()
        viewModel.confirmPendingChange()
        assertThat(repository.current.pauseState.globalPausedUntilMillis).isEqualTo(confirmedAt + 5 * 60_000L)
        assertThat(repository.current.pauseState.consecutivePauses).isEqualTo(3)

        // Waiting past the streak window resets to instant pausing again.
        currentTime = currentTime.plusMinutes(16)
        viewModel.pauseApp(TargetApp.TIKTOK, 1)
        assertThat(viewModel.pendingChange.value).isNull()
        assertThat(repository.current.pauseState.consecutivePauses).isEqualTo(1)
    }

    @Test
    fun `raising pause preset durations requires strict mode friction`() {
        val repository = FakeSettingsRepository(strict)
        val viewModel = MainViewModel(repository, FakeStatsRepository())

        viewModel.change { it.copy(pauseConfig = PauseConfig(listOf(1, 3, 10))) }
        assertThat(viewModel.pendingChange.value?.reason).isEqualTo(GateReason.STRICT_MODE)
        assertThat(repository.current.pauseConfig.presetMinutes).containsExactly(1, 3, 5).inOrder()
    }
}
