package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot
import java.io.File
import kotlinx.serialization.json.Json

/** Loads the redacted UI dumps in the repository's `fixtures/` directory. */
object Fixtures {
    private val root = File(checkNotNull(System.getProperty("antiscroll.fixturesDir")) { "Run through Gradle" })

    /** Loads a dump by relative path without its extension, e.g. `instagram/reels`. */
    fun load(name: String): UiNodeSnapshot =
        Json.decodeFromString(UiNodeSnapshot.serializer(), root.resolve("$name.json").readText())

    fun names(): List<String> = root.walkTopDown()
        .filter { it.extension == "json" }
        .map { it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".json") }
        .sorted()
        .toList()
}
