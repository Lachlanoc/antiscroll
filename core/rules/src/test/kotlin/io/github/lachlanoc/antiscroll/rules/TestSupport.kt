package io.github.lachlanoc.antiscroll.rules

import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.model.UiNodeSnapshot

/** Builds a synthetic node with the bounds of a 1440x3120 phone unless told otherwise. */
fun node(
    id: String? = null,
    label: String? = null,
    text: String? = null,
    className: String = "android.view.View",
    bounds: NodeBounds? = NodeBounds(0, 0, 1440, 3120),
    selected: Boolean = false,
    scrollable: Boolean = false,
    clickable: Boolean = false,
    visible: Boolean = true,
    packageName: String = "com.example",
    children: List<UiNodeSnapshot> = emptyList(),
) = UiNodeSnapshot(
    packageName, className, id, text, label, selected, scrollable, clickable, visible, bounds, children,
)

fun UiNodeSnapshot.shortId() = viewIdResourceName?.substringAfter(":id/")

/** Changes every node for which [change] returns something else; null removes the node. */
fun UiNodeSnapshot.edit(change: (UiNodeSnapshot) -> UiNodeSnapshot?): UiNodeSnapshot? =
    change(this)?.let { edited -> edited.copy(children = edited.children.mapNotNull { it.edit(change) }) }

fun UiNodeSnapshot.without(vararg ids: String) = checkNotNull(edit { it.takeIf { node -> node.shortId() !in ids } })

fun UiNodeSnapshot.hiding(vararg ids: String) =
    checkNotNull(edit { if (it.shortId() in ids) it.copy(isVisibleToUser = false) else it })

fun UiNodeSnapshot.selectingOnly(isTab: (UiNodeSnapshot) -> Boolean) = checkNotNull(edit { it.copy(isSelected = isTab(it)) })

fun UiNodeSnapshot.plus(vararg nodes: UiNodeSnapshot) = copy(children = children + nodes)

fun settingsFor(
    app: TargetApp,
    vararg surfaces: SurfaceType,
    allowSingle: Boolean = false,
    antiScroll: Boolean = false,
    antiScrollConfig: AntiScrollConfig = AntiScrollConfig(),
) = AntiScrollSettings(
    appConfigs = mapOf(
        app to AppRuleConfig(
            app,
            enabled = true,
            blockedSurfaces = surfaces.toSet(),
            allowSingleItemFromDmOrLink = allowSingle,
            antiScrollEnabled = antiScroll,
        ),
    ),
    antiScroll = antiScrollConfig,
)

/** Feeds events for one app to a real engine, on a Monday at noon unless told otherwise. */
class EngineDriver(app: TargetApp, var settings: AntiScrollSettings) {
    var dayOfWeek = 1
    var minuteOfDay = 12 * 60
    val engine = DefaultRuleEngine()
    private val packageName = app.packageNames.first()

    fun content(at: Long, root: UiNodeSnapshot?) =
        send(AccessibilityInputEvent.WindowContentChanged(packageName, at, root))

    fun window(at: Long, root: UiNodeSnapshot? = null, className: String? = null) =
        send(AccessibilityInputEvent.WindowStateChanged(packageName, className, at, root))

    fun scroll(at: Long, deltaY: Int? = null, index: Int? = null, root: UiNodeSnapshot? = null) =
        send(AccessibilityInputEvent.ViewScrolled(packageName, deltaY, index, at, root))

    fun exit(at: Long) = send(AccessibilityInputEvent.AppExited(packageName, at))

    fun send(event: AccessibilityInputEvent): RuleDecision = engine.evaluate(event, settings, dayOfWeek, minuteOfDay)
}
