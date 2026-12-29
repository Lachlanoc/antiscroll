package io.github.lachlanoc.antiscroll.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.FrictionMode
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.StrictModeConfig
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.rules.StrictModeEvaluator
import java.io.IOException
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GateReason { STRICT_MODE, REPEATED_PAUSE }

/** A weakening change or repeated pause that waits for the friction gate. */
class PendingChange(
    val id: String,
    /** The configuration in force when the change was made, not the one it would set. */
    val strictMode: StrictModeConfig,
    /** Picks a built-in phrase; kept here so that rotating the phone does not change it. */
    val phraseSeed: Int,
    val reason: GateReason = GateReason.STRICT_MODE,
    internal val transform: (AntiScrollSettings) -> AntiScrollSettings,
)

enum class StatsRange(private val daysBack: Long) {
    TODAY(0),
    LAST_7_DAYS(6);

    fun startMillis(now: ZonedDateTime): Long =
        now.toLocalDate().minusDays(daysBack).atStartOfDay(now.zone).toInstant().toEpochMilli()
}

class MainViewModel(
    private val settingsRepository: SettingsRepository,
    private val statsRepository: StatsRepository,
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
) : ViewModel() {
    /** Null until loaded. */
    val settings: StateFlow<AntiScrollSettings?> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _pendingChange = MutableStateFlow<PendingChange?>(null)
    val pendingChange = _pendingChange.asStateFlow()

    private val _lastAppliedId = MutableStateFlow<String?>(null)
    /** The id returned by [change] for the most recently saved change. */
    val lastAppliedId = _lastAppliedId.asStateFlow()

    private val _rejectedChanges = MutableStateFlow(0)
    /** Goes up whenever a change is not saved, so that controls can return to the saved value. */
    val rejectedChanges = _rejectedChanges.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)
    val saveFailed = _saveFailed.asStateFlow()

    private val _statsRange = MutableStateFlow(StatsRange.TODAY)
    val statsRange = _statsRange.asStateFlow()

    /** Null until loaded. Resubscribing, e.g. on returning to the app, works out "today" again. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val stats: StateFlow<List<DailyAppStats>?> = _statsRange
        .flatMapLatest { range ->
            flow { emitAll(statsRepository.observeStatsSince(range.startMillis(now()))) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** How often feeds were blocked today. Null until loaded. Works out "today" again like [stats]. */
    val blocksToday: StateFlow<Int?> =
        flow { emitAll(statsRepository.observeStatsSince(StatsRange.TODAY.startMillis(now()))) }
            .map { stats -> stats.sumOf { it.blocksCount } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * The only way the UI changes settings. Saves right away, or opens the friction gate if Strict
     * Mode requires it. [transform] must set values rather than toggle them: it may run repeatedly.
     */
    fun change(transform: (AntiScrollSettings) -> AntiScrollSettings): String {
        val id = UUID.randomUUID().toString()
        viewModelScope.launch {
            if (_pendingChange.value != null) return@launch reject()
            // Checked inside the update, so the check and the save see the same settings.
            var gatedBy: StrictModeConfig? = null
            val saved = save { current ->
                val changed = transform(current)
                val needsFriction = StrictModeEvaluator.requiresFriction(current, changed)
                gatedBy = current.strictMode.takeIf { needsFriction }
                if (needsFriction) current else changed
            }
            val strictMode = gatedBy
            when {
                !saved -> reject()
                strictMode == null -> _lastAppliedId.value = id
                !_pendingChange.compareAndSet(
                    null,
                    PendingChange(id, strictMode, Random.nextInt(Int.MAX_VALUE), GateReason.STRICT_MODE, transform),
                ) -> reject()
            }
        }
        return id
    }

    fun currentTimeMillis(): Long = now().toInstant().toEpochMilli()

    /** Pauses all restrictions for [minutes]. The 3rd+ consecutive pause opens an extra friction gate. */
    fun pauseGlobal(minutes: Int) = requestPause(app = null, minutes = minutes)

    /** Pauses [app]'s restrictions for [minutes]. The 3rd+ consecutive pause opens an extra friction gate. */
    fun pauseApp(app: TargetApp, minutes: Int) = requestPause(app = app, minutes = minutes)

    fun resumeGlobal() {
        change { it.withoutGlobalPause(currentTimeMillis()) }
    }

    fun resumeApp(app: TargetApp) {
        change { it.withoutAppPause(app, currentTimeMillis()) }
    }

    private fun requestPause(app: TargetApp?, minutes: Int) {
        val id = UUID.randomUUID().toString()
        viewModelScope.launch {
            if (_pendingChange.value != null) return@launch reject()
            var extraGate: StrictModeConfig? = null
            val saved = save { current ->
                val nowMillis = currentTimeMillis()
                if (current.pauseState.requiresExtraFriction(nowMillis)) {
                    extraGate = StrictModeConfig(
                        enabled = true,
                        frictionMode = FrictionMode.COUNTDOWN_AND_PHRASE,
                        countdownSeconds = current.strictMode.countdownSeconds.coerceIn(COUNTDOWN_RANGE),
                        customPhrase = current.strictMode.customPhrase,
                    )
                    current
                } else {
                    current.withPause(app, minutes, nowMillis)
                }
            }
            val gateConfig = extraGate
            when {
                !saved -> reject()
                gateConfig == null -> _lastAppliedId.value = id
                !_pendingChange.compareAndSet(
                    null,
                    PendingChange(
                        id = id,
                        strictMode = gateConfig,
                        phraseSeed = Random.nextInt(Int.MAX_VALUE),
                        reason = GateReason.REPEATED_PAUSE,
                        // Compute start time when the gate is passed so the pause lasts its full duration.
                        transform = { it.withPause(app, minutes, currentTimeMillis()) },
                    ),
                ) -> reject()
            }
        }
    }

    /** Call only once the friction gate is passed. */
    fun confirmPendingChange() {
        val pending = _pendingChange.value ?: return
        _pendingChange.value = null
        viewModelScope.launch {
            if (save(pending.transform)) _lastAppliedId.value = pending.id else reject()
        }
    }

    fun cancelPendingChange() {
        _pendingChange.value = null
        reject()
    }

    fun saveFailureShown() {
        _saveFailed.value = false
    }

    fun selectStatsRange(range: StatsRange) {
        _statsRange.value = range
    }

    fun clearStats() {
        viewModelScope.launch { statsRepository.clearAllStats() }
    }

    private fun reject() = _rejectedChanges.update { it + 1 }

    private suspend fun save(transform: (AntiScrollSettings) -> AntiScrollSettings): Boolean =
        try {
            settingsRepository.updateSettings(transform)
            true
        } catch (_: IOException) {
            _saveFailed.value = true
            false
        }
}
