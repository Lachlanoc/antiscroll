package io.github.lachlanoc.antiscroll

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where the debug exporter gets a captured screen from. The accessibility service does the
 * capturing, so `AppContainer` must connect its hook here when `feat/accessibility-service` lands.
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

/** Used until the service provides captures; the UI says that capturing is unavailable. */
object UnavailableDebugSnapshotSource : DebugSnapshotSource {
    override val isAvailable = false
    override val redactedJson = MutableStateFlow<String?>(null)
    override val isCapturing = MutableStateFlow(false)
    override fun requestCapture() = Unit
    override fun discard() = Unit
}
