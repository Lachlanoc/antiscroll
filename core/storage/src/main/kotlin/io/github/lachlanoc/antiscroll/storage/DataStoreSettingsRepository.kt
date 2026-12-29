package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Stub: keeps settings in memory only. DataStore persistence lands in `feat/storage`, which
 * should keep this constructor so `:app` compiles unchanged.
 */
class DataStoreSettingsRepository(@Suppress("UNUSED_PARAMETER") context: Context) : SettingsRepository {
    private val state = MutableStateFlow(AntiScrollSettings())

    override val settings: Flow<AntiScrollSettings> = state.asStateFlow()

    override suspend fun updateSettings(transform: (AntiScrollSettings) -> AntiScrollSettings) {
        state.update(transform)
    }
}
