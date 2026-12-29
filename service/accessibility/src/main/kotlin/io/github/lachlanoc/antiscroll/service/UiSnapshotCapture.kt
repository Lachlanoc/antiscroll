package io.github.lachlanoc.antiscroll.service

import io.github.lachlanoc.antiscroll.model.UiNodeRedactor
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * The hidden debug export of a watched app's UI structure (SPEC section 9). Held in memory only.
 *
 * The UI calls [request] when the user taps its capture button. The user then opens a watched app,
 * and the service captures the screen [CAPTURE_DELAY_MILLIS] later. When [state] becomes [State.Ready]
 * the UI offers the redacted JSON to the system file saver, then calls [clear].
 *
 * A request does nothing unless `debugDumpEnabled` is on, and expires after [REQUEST_EXPIRY_MILLIS].
 */
object UiSnapshotCapture {
    /** Time to reach the wanted screen, counted from the request or from opening the app. */
    const val CAPTURE_DELAY_MILLIS = 5_000L
    const val REQUEST_EXPIRY_MILLIS = 120_000L

    sealed interface State {
        data object Idle : State
        data object Requested : State

        /** [json] is already redacted and has the same format as the files in `fixtures/`. */
        data class Ready(val json: String) : State
    }

    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState.asStateFlow()

    fun request() {
        mutableState.value = State.Requested
    }

    /** Cancels a request, or forgets a finished capture. */
    fun clear() {
        mutableState.value = State.Idle
    }

    /** Ignored if the request was cancelled in the meantime. */
    internal fun deliver(snapshot: UiNodeSnapshot) {
        mutableState.compareAndSet(State.Requested, State.Ready(redactedJson(snapshot)))
    }
}

@OptIn(ExperimentalSerializationApi::class)
private val captureJson = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
    encodeDefaults = true
}

/** The only place where a snapshot is serialized. */
internal fun redactedJson(snapshot: UiNodeSnapshot): String =
    captureJson.encodeToString(UiNodeSnapshot.serializer(), UiNodeRedactor.redact(snapshot))
