package io.github.lachlanoc.antiscroll

import io.github.lachlanoc.antiscroll.service.UiSnapshotCapture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Where the debug exporter gets a captured screen from. The accessibility service does the
 * capturing, and [AppContainer] connects its [UiSnapshotCapture] hook here.
 */
interface DebugSnapshotSource {
    val isAvailable: Boolean

    /** JSON that has already been through `UiNodeRedactor`. Held in memory only. */
    val redactedJson: StateFlow<String?>

    /** True from [requestCapture] until a capture is ready, cancelled or expired. */
    val isCapturing: StateFlow<Boolean>

    /** Captures one screen of a watched app. Only call this on an explicit user action. */
    fun requestCapture()

    /** Cancels a pending capture, or forgets a finished one. */
    fun discard()
}

/** Connects [DebugSnapshotSource] to the accessibility service's in-memory [UiSnapshotCapture]. */
class ServiceDebugSnapshotSource(
    states: StateFlow<UiSnapshotCapture.State> = UiSnapshotCapture.state,
    private val onRequest: () -> Unit = UiSnapshotCapture::request,
    private val onDiscard: () -> Unit = UiSnapshotCapture::clear,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
) : DebugSnapshotSource {
    override val isAvailable = true

    override val redactedJson: StateFlow<String?> = states
        .map { (it as? UiSnapshotCapture.State.Ready)?.json }
        .stateIn(scope, SharingStarted.Eagerly, (states.value as? UiSnapshotCapture.State.Ready)?.json)

    override val isCapturing: StateFlow<Boolean> = states
        .map { it is UiSnapshotCapture.State.Requested }
        .stateIn(scope, SharingStarted.Eagerly, states.value is UiSnapshotCapture.State.Requested)

    override fun requestCapture() = onRequest()

    override fun discard() = onDiscard()
}

/** Fallback when capture is unavailable (e.g. UI previews or tests without the service). */
object UnavailableDebugSnapshotSource : DebugSnapshotSource {
    override val isAvailable = false
    override val redactedJson = MutableStateFlow<String?>(null)
    override val isCapturing = MutableStateFlow(false)
    override fun requestCapture() = Unit
    override fun discard() = Unit
}
