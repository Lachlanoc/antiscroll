package io.github.lachlanoc.antiscroll.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import io.github.lachlanoc.antiscroll.model.AccessibilityInputEvent
import io.github.lachlanoc.antiscroll.model.AntiScrollOutcome
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.DailyAppStats
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.RuleEngine
import io.github.lachlanoc.antiscroll.model.SettingsRepository
import io.github.lachlanoc.antiscroll.model.StatsRepository
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAccessibilityService
import org.robolectric.shadows.ShadowAccessibilityWindowInfo

/** Adds the calls that need a system connection, which Robolectric does not simulate. */
@Implements(AccessibilityService::class)
class ConnectedAccessibilityServiceShadow : ShadowAccessibilityService() {
    var activeRoot: AccessibilityNodeInfo? = null
    var info = AccessibilityServiceInfo()

    @Implementation
    fun getRootInActiveWindow(): AccessibilityNodeInfo? = activeRoot

    @Implementation(minSdk = 33)
    fun getRootInActiveWindow(@Suppress("UNUSED_PARAMETER") prefetchingStrategy: Int): AccessibilityNodeInfo? = activeRoot

    @Implementation
    fun getServiceInfo(): AccessibilityServiceInfo = info

    @Implementation
    fun setServiceInfo(newInfo: AccessibilityServiceInfo) {
        info = newInfo
    }
}

@Implements(AccessibilityWindowInfo::class)
class WindowWithRootShadow : ShadowAccessibilityWindowInfo() {
    @Implementation(minSdk = 33)
    fun getRoot(@Suppress("UNUSED_PARAMETER") prefetchingStrategy: Int): AccessibilityNodeInfo? = getRoot()
}

class TestApplication : Application(), ServiceDependenciesProvider {
    val settings = FakeSettingsRepository()
    val stats = FakeStatsRepository()
    val engine = FakeRuleEngine()

    override val serviceDependencies = object : ServiceDependencies {
        override val settingsRepository = settings
        override val statsRepository = stats
        override val ruleEngine = engine
    }
}

class FakeSettingsRepository : SettingsRepository {
    override val settings = MutableStateFlow(AntiScrollSettings())
    override suspend fun updateSettings(transform: (AntiScrollSettings) -> AntiScrollSettings) = settings.update(transform)
}

class FakeStatsRepository : StatsRepository {
    val blocks = mutableListOf<Pair<TargetApp, SurfaceType>>()
    val outcomes = mutableListOf<Pair<TargetApp, AntiScrollOutcome>>()
    val sessions = mutableListOf<Pair<TargetApp, Long>>()

    override suspend fun recordBlock(app: TargetApp, surface: SurfaceType, timestampMillis: Long) {
        blocks += app to surface
    }

    override suspend fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome, timestampMillis: Long) {
        outcomes += app to outcome
    }

    override suspend fun recordSessionDuration(app: TargetApp, durationMillis: Long, endedAtMillis: Long) {
        sessions += app to durationMillis
    }

    override fun observeStatsSince(sinceMillis: Long): Flow<List<DailyAppStats>> = flowOf(emptyList())
    override suspend fun clearAllStats() = Unit
}

/** Returns [decision] for every event except `AppExited`. */
class FakeRuleEngine : RuleEngine {
    var decision: RuleDecision = RuleDecision.Allow
    val events = mutableListOf<AccessibilityInputEvent>()
    val snoozes = mutableListOf<Pair<TargetApp, Int>>()

    override fun evaluate(
        event: AccessibilityInputEvent,
        settings: AntiScrollSettings,
        localDayOfWeek: Int,
        localMinuteOfDay: Int,
        nowWallMillis: Long,
    ): RuleDecision {
        events += event
        return if (event is AccessibilityInputEvent.AppExited) RuleDecision.Allow else decision
    }

    override fun recordAntiScrollSnooze(app: TargetApp, nowMillis: Long, durationSeconds: Int) {
        snoozes += app to durationSeconds
    }

    override fun resetAppSession(app: TargetApp) = Unit
}

fun settingsWith(vararg apps: TargetApp, debugDump: Boolean = false): AntiScrollSettings {
    val defaults = AntiScrollSettings(debugDumpEnabled = debugDump)
    return defaults.copy(
        appConfigs = defaults.appConfigs.mapValues { (app, config) -> config.copy(enabled = app in apps) },
    )
}

@Suppress("DEPRECATION")
fun node(
    packageName: String?,
    vararg children: AccessibilityNodeInfo,
    text: String? = null,
    bounds: NodeBounds = NodeBounds(0, 0, 100, 100),
    clickable: Boolean = false,
    visible: Boolean = true,
): AccessibilityNodeInfo = AccessibilityNodeInfo.obtain().also { node ->
    node.packageName = packageName
    node.text = text
    node.isClickable = clickable
    node.isVisibleToUser = visible
    node.setBoundsInScreen(Rect(bounds.left, bounds.top, bounds.right, bounds.bottom))
    children.forEach { shadowOf(node).addChild(it) }
}

@Suppress("DEPRECATION")
fun focusedAppWindow(root: AccessibilityNodeInfo): AccessibilityWindowInfo =
    AccessibilityWindowInfo.obtain().also {
        shadowOf(it).apply {
            setType(AccessibilityWindowInfo.TYPE_APPLICATION)
            setFocused(true)
            setRoot(root)
        }
    }

val View.windowParams get() = layoutParams as WindowManager.LayoutParams

fun View.allTexts(): List<TextView> = when (this) {
    is TextView -> listOf(this)
    is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).allTexts() }
    else -> emptyList()
}
