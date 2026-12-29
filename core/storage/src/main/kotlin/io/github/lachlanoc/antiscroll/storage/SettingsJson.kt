package io.github.lachlanoc.antiscroll.storage

import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.defaultAppConfigs
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Converts settings to and from JSON, keeping as much as possible of what another version wrote. */
internal object SettingsJson {
    private val json = Json {
        ignoreUnknownKeys = true
        // Written out in full, so changing a default later does not change what users already have.
        encodeDefaults = true
    }

    fun encode(settings: AntiScrollSettings): String =
        json.encodeToString(AntiScrollSettings.serializer(), settings)

    /** @throws SerializationException if [text] is not a JSON object. */
    fun decode(text: String): AntiScrollSettings {
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw SerializationException("Settings are not a JSON object")
        val serializer = AntiScrollSettings.serializer()
        val readable = readablePart(root, serializer.descriptor, keepWhole = false) ?: JsonObject(emptyMap())
        return json.decodeFromJsonElement(serializer, readable).normalized()
    }

    /**
     * Returns [element] without the parts that do not fit [type], such as an enum value this version
     * does not know, or null if nothing usable is left. Removed properties get their default value.
     *
     * List items that are objects are kept whole or dropped ([keepWhole]). Otherwise a schedule could
     * lose its time windows and never be active; when it is dropped, its apps fall back to Always On.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private fun readablePart(element: JsonElement, type: SerialDescriptor, keepWhole: Boolean): JsonElement? {
        if (element is JsonNull) return element.takeIf { type.isNullable }
        return when (type.kind) {
            StructureKind.CLASS -> {
                if (element !is JsonObject) return null
                val properties = mutableMapOf<String, JsonElement>()
                for (index in 0 until type.elementsCount) {
                    val name = type.getElementName(index)
                    val stored = element[name]
                    val value = stored?.let { readablePart(it, type.getElementDescriptor(index), keepWhole) }
                    when {
                        value != null -> properties[name] = value
                        !type.isElementOptional(index) -> return null
                        stored != null && keepWhole -> return null
                    }
                }
                JsonObject(properties)
            }

            StructureKind.LIST -> {
                if (element !is JsonArray) return null
                val itemType = type.getElementDescriptor(0)
                val items = element.mapNotNull {
                    readablePart(it, itemType, keepWhole || itemType.kind == StructureKind.CLASS)
                }
                if (keepWhole && items.size < element.size) null else JsonArray(items)
            }

            StructureKind.MAP -> {
                if (element !is JsonObject) return null
                val (keyType, valueType) = type.getElementDescriptor(0) to type.getElementDescriptor(1)
                val entries = mutableMapOf<String, JsonElement>()
                for ((key, stored) in element) {
                    if (readablePart(JsonPrimitive(key), keyType, keepWhole) == null) continue
                    entries[key] = readablePart(stored, valueType, keepWhole) ?: continue
                }
                if (keepWhole && entries.size < element.size) null else JsonObject(entries)
            }

            else -> element.takeIf { it is JsonPrimitive && it.fits(type) }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun JsonPrimitive.fits(type: SerialDescriptor): Boolean = when (type.kind) {
        SerialKind.ENUM -> isString && content in type.elementNames
        PrimitiveKind.STRING -> isString
        PrimitiveKind.BOOLEAN -> !isString && booleanOrNull != null
        PrimitiveKind.INT -> !isString && intOrNull != null
        PrimitiveKind.LONG -> !isString && longOrNull != null
        // Fails the tests as soon as the settings use a type that is not handled above.
        else -> error("Unsupported settings type: ${type.serialName}")
    }
}

/**
 * Restores what the rest of the app relies on: exactly one, unmodified Always On schedule, unique
 * schedule IDs, and a config for every app, including apps added after the settings were saved.
 */
internal fun AntiScrollSettings.normalized(): AntiScrollSettings {
    val customSchedules = schedules
        .filter { it.id != ScheduleProfile.ALWAYS_ON_ID }
        .map { it.copy(isBuiltInAlwaysOn = false) }
    return copy(
        appConfigs = defaultAppConfigs() + appConfigs.mapValues { (app, config) -> config.copy(app = app) },
        schedules = (listOf(ScheduleProfile.ALWAYS_ON) + customSchedules).distinctBy { it.id },
        pauseConfig = pauseConfig.copy(presetMinutes = pauseConfig.normalizedPresets()),
    )
}
