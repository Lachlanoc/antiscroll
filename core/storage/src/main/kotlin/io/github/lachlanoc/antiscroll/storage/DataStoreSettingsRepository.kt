package io.github.lachlanoc.antiscroll.storage

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Stores the settings as a JSON file. The Always On schedule is part of every value read or written,
 * so removing it in [updateSettings] has no effect.
 */
class DataStoreSettingsRepository internal constructor(
    private val dataStore: DataStore<AntiScrollSettings>,
) : SettingsRepository {
    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    /** If the file cannot be read, emits the defaults and keeps trying, so collectors never crash. */
    override val settings: Flow<AntiScrollSettings> = dataStore.data
        .retryWhen { cause, attempt ->
            if (cause !is IOException) return@retryWhen false
            if (attempt == 0L) emit(SettingsSerializer.defaultValue)
            delay((attempt + 1).coerceAtMost(MAX_RETRY_DELAY_SECONDS) * 1000)
            true
        }
        .distinctUntilChanged()

    override suspend fun updateSettings(transform: (AntiScrollSettings) -> AntiScrollSettings) {
        dataStore.updateData { transform(it).normalized() }
    }

    private companion object {
        const val MAX_RETRY_DELAY_SECONDS = 60L
    }
}

internal object SettingsSerializer : Serializer<AntiScrollSettings> {
    override val defaultValue = AntiScrollSettings()

    override suspend fun readFrom(input: InputStream): AntiScrollSettings =
        try {
            SettingsJson.decode(input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            // No cause: its message quotes the file, which holds text the user wrote.
            throw CorruptionException("Settings file is not valid JSON (${e::class.simpleName})")
        }

    override suspend fun writeTo(t: AntiScrollSettings, output: OutputStream) =
        output.write(SettingsJson.encode(t).encodeToByteArray())
}

/** Replaces an unreadable settings file with the defaults. */
internal val settingsCorruptionHandler = ReplaceFileCorruptionHandler { SettingsSerializer.defaultValue }

// DataStore allows only one instance per file, which this delegate guarantees.
private val Context.settingsDataStore: DataStore<AntiScrollSettings> by dataStore(
    fileName = "settings.json",
    serializer = SettingsSerializer,
    corruptionHandler = settingsCorruptionHandler,
)
