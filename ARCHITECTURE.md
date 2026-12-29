# AntiScroll — Architecture & Locked Interfaces

This document defines the multi-module Gradle structure and locked Kotlin contracts so 4 parallel coding agents (git worktrees) can build AntiScroll concurrently without merge conflicts.

---

## 1. Module Dependency Graph

```
              ┌────────────────────┐
              │    :core:model     │  Pure JVM Kotlin (zero Android imports)
              └─────────┬──────────┘
         ┌──────────────┼──────────────┐
         ▼              ▼              ▼
┌────────────────┐ ┌──────────┐ ┌────────────────────────┐
│  :core:rules   │ │  :core:  │ │ :service:accessibility │
│ (Pure JVM Kt)  │ │  storage │ │ (Android Library)      │
└────────┬───────┘ └────┬─────┘ └───────────┬────────────┘
         │              │                   │
         └──────────────┴─────────┬─────────┘
                                  ▼
                         ┌─────────────────┐
                         │      :app       │  Compose UI + DI wiring + Manifest Guard test
                         └─────────────────┘
```

### Strict Rules
- `:core:model` and `:core:rules` MUST be `org.jetbrains.kotlin.jvm` modules with **zero Android SDK dependencies**. `./gradlew :core:rules:test` must run in < 3 seconds on any JVM.
- `:core:storage` depends ONLY on `:core:model` (plus AndroidX DataStore & Room).
- `:service:accessibility` depends on `:core:model`, `:core:rules`, and `:core:storage` (interfaces only).
- `:app` wires concrete implementations using a lightweight manual **`AppContainer`** (no Hilt/Kapt bloat — keeps builds fast and F-Droid reproducible).

---

## 2. Tech Stack & Versions

Use a Gradle Version Catalog (`gradle/libs.versions.toml`):
- **Kotlin:** `2.1.x` (KSP for Room — no `kapt`)
- **AGP:** `8.7.x` or `8.8.x`
- **JDK:** 21 (bytecode target 17)
- **Compose BOM:** latest stable Material 3 + Navigation Compose
- **Storage:** AndroidX DataStore Preferences (or Proto) + Room (KSP)
- **Serialization:** `kotlinx-serialization-json` (for fixtures, DataStore JSON, and redacted debug exports)
- **Testing:** JUnit 5 (or JUnit 4 + Truth/Kotest), `kotlinx-coroutines-test`, Robolectric (for `:core:storage` / `:service:accessibility` where helpful)

---

## 3. Locked Domain Models (`:core:model`)

All parallel worktrees compile against these exact types (package `io.github.lachlanoc.antiscroll.model`). **Do not break signatures in feature branches.**

### 3.1 Immutable UI Snapshot (Accessibility Boundary)

```kotlin
@Serializable
data class UiNodeSnapshot(
    val packageName: String,
    val className: String? = null,
    val viewIdResourceName: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val isSelected: Boolean = false,
    val isScrollable: Boolean = false,
    val isClickable: Boolean = false,
    val isVisibleToUser: Boolean = true,
    val bounds: NodeBounds? = null,
    val children: List<UiNodeSnapshot> = emptyList(),
)

@Serializable
data class NodeBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)
```

> **Privacy note:** `UiNodeSnapshot` lives strictly in memory during rule evaluation. Only `UiNodeRedactor.redact(snapshot)` (which strips free-form `text` / long `contentDescription`) may ever be serialized to a file, and only when the user manually triggers the hidden debug export.

### 3.2 Target Apps & Surfaces

```kotlin
@Serializable
enum class TargetApp(val packageNames: Set<String>, val displayName: String) {
    INSTAGRAM(setOf("com.instagram.android"), "Instagram"),
    YOUTUBE(setOf("com.google.android.youtube"), "YouTube"),
    FACEBOOK(setOf("com.facebook.katana"), "Facebook"),
    X_TWITTER(setOf("com.twitter.android"), "X (Twitter)"),
    TIKTOK(setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), "TikTok"),
    LINKEDIN(setOf("com.linkedin.android"), "LinkedIn");

    companion object {
        fun fromPackage(pkg: String): TargetApp? = entries.firstOrNull { pkg in it.packageNames }
    }
}

@Serializable
enum class SurfaceType {
    REELS,
    EXPLORE,
    SHORTS,
    FOR_YOU,
    VIDEO,
    HOME_FEED,
    FULL_APP,
}
```

### 3.3 Configuration Models

```kotlin
@Serializable
data class AppRuleConfig(
    val app: TargetApp,
    val enabled: Boolean = false,
    val blockedSurfaces: Set<SurfaceType> = emptySet(),
    val allowSingleItemFromDmOrLink: Boolean = false, // only supported by Instagram, YouTube and TikTok
    val scheduleId: String = ScheduleProfile.ALWAYS_ON_ID,
    val antiScrollEnabled: Boolean = false,
    /** Schedules of single surfaces, by id. A surface that is not listed follows [scheduleId]. */
    val surfaceScheduleIds: Map<SurfaceType, String> = emptyMap(),
)

@Serializable
data class TimeWindow(
    val daysOfWeek: Set<Int>,  // ISO-8601: 1 = Monday .. 7 = Sunday; the day the window STARTS
    val startMinuteOfDay: Int, // 0..1439
    val endMinuteOfDay: Int,   // 0..1439; if < startMinuteOfDay, wraps past midnight
)

@Serializable
data class ScheduleProfile(
    val id: String,
    val name: String,
    val isBuiltInAlwaysOn: Boolean = false,
    val windows: List<TimeWindow> = emptyList(),
) {
    companion object {
        const val ALWAYS_ON_ID = "always_on"
        val ALWAYS_ON = ScheduleProfile(ALWAYS_ON_ID, "Always On", isBuiltInAlwaysOn = true)
    }
}

@Serializable
data class AntiScrollConfig(
    val scrollBurstThreshold: Int = 20,          // scroll bursts (not raw events) in rolling window
    val rollingWindowSeconds: Int = 90,
    val continuousScrollSeconds: Int = 180,      // active scrolling streak
    val inactivityResetSeconds: Int = 15,        // pause gap that resets active streak
    val pauseCountdownSeconds: Int = 10,
    val snoozeDurationSeconds: Int = 120,
    val customMessage: String = "Take a breath. Is this how you want to spend your time?",
    val showRecallPrompts: Boolean = true,
)

@Serializable
enum class FrictionMode {
    COUNTDOWN_ONLY,
    PHRASE_ONLY,
    COUNTDOWN_AND_PHRASE,
}

@Serializable
data class StrictModeConfig(
    val enabled: Boolean = false,
    val frictionMode: FrictionMode = FrictionMode.COUNTDOWN_ONLY,
    val countdownSeconds: Int = 60,
    val customPhrase: String? = null, // null = use rotating built-in mindfulness phrase
)

@Serializable
data class AntiScrollSettings(
    val appConfigs: Map<TargetApp, AppRuleConfig> = defaultAppConfigs(),
    val schedules: List<ScheduleProfile> = listOf(ScheduleProfile.ALWAYS_ON),
    val antiScroll: AntiScrollConfig = AntiScrollConfig(),
    val strictMode: StrictModeConfig = StrictModeConfig(),
    val fullAppBlockMessage: String? = null, // null = "<app name> is blocked"
    val debugDumpEnabled: Boolean = false,
) {
    /** The schedule assigned to [config], or Always On if that schedule no longer exists. */
    fun scheduleFor(config: AppRuleConfig): ScheduleProfile =
        schedules.firstOrNull { it.id == config.scheduleId } ?: ScheduleProfile.ALWAYS_ON

    /** The schedule for blocking [surface]: its own if it has one, and otherwise that of the app. */
    fun scheduleFor(config: AppRuleConfig, surface: SurfaceType): ScheduleProfile =
        config.surfaceScheduleIds[surface]
            ?.let { id -> schedules.firstOrNull { it.id == id } ?: ScheduleProfile.ALWAYS_ON }
            ?: scheduleFor(config)

    /** May be empty, which Android treats as "every app": the service must use `scopedPackageNames()`. */
    fun activePackageNames(): Set<String> =
        appConfigs.values
            .filter { it.enabled && (it.blockedSurfaces.isNotEmpty() || it.antiScrollEnabled) }
            .flatMap { it.app.packageNames }
            .toSet()
}
```

### 3.4 Rule Engine Contract (`:core:rules`)

```kotlin
sealed interface AccessibilityInputEvent {
    val packageName: String
    val timestampMillis: Long

    data class WindowStateChanged(
        override val packageName: String,
        val className: String?,
        override val timestampMillis: Long,
        val rootNode: UiNodeSnapshot?,
    ) : AccessibilityInputEvent

    data class WindowContentChanged(
        override val packageName: String,
        override val timestampMillis: Long,
        val rootNode: UiNodeSnapshot?,
    ) : AccessibilityInputEvent

    data class ViewScrolled(
        override val packageName: String,
        val scrollDeltaY: Int?,
        val itemIndex: Int?,
        override val timestampMillis: Long,
        val rootNode: UiNodeSnapshot?,
    ) : AccessibilityInputEvent

    data class AppExited(
        override val packageName: String,
        override val timestampMillis: Long,
    ) : AccessibilityInputEvent
}

sealed interface RuleDecision {
    /** Nothing to do. Removes any region cover that is showing. */
    data object Allow : RuleDecision

    data class BlockAndGoBack(
        val app: TargetApp,
        val surface: SurfaceType,
        val bannerMessage: String,
        val escalateToHome: Boolean = false,
    ) : RuleDecision

    /** Click the tab at [targetBounds] (screen coordinates) to leave the blocked one, e.g. X's Following tab. */
    data class SwitchTab(
        val app: TargetApp,
        val surface: SurfaceType,
        val targetBounds: NodeBounds,
        val bannerMessage: String,
    ) : RuleDecision

    /**
     * Cover only [bounds] (screen coordinates), leaving the rest of the app usable. The cover stays
     * until a different decision, so the engine repeats this one for as long as the surface is
     * showing, including for events that have no `rootNode`.
     */
    data class CoverRegion(
        val app: TargetApp,
        val surface: SurfaceType,
        val bounds: NodeBounds,
        val message: String,
    ) : RuleDecision

    data class ShowFullBlockOverlay(
        val app: TargetApp,
        val surface: SurfaceType,
        val message: String,
    ) : RuleDecision

    data class ShowAntiScrollOverlay(
        val app: TargetApp,
        val countdownSeconds: Int,
        val message: String,
        val recallPrompt: String?,
    ) : RuleDecision
}

interface RuleEngine {
    fun evaluate(
        event: AccessibilityInputEvent,
        settings: AntiScrollSettings,
        localDayOfWeek: Int,      // ISO-8601 1..7
        localMinuteOfDay: Int,    // 0..1439
    ): RuleDecision

    fun recordAntiScrollSnooze(app: TargetApp, nowMillis: Long, durationSeconds: Int)
    fun resetAppSession(app: TargetApp)
}
```

`:core:rules` also exposes `StrictModeEvaluator.requiresFriction(oldSettings, newSettings): Boolean`, called directly by `:app`.

### 3.5 Storage Contracts (`:core:storage`)

```kotlin
interface SettingsRepository {
    val settings: Flow<AntiScrollSettings>
    suspend fun updateSettings(transform: (AntiScrollSettings) -> AntiScrollSettings)
}

@Serializable
enum class AntiScrollOutcome { LEFT_APP, CONTINUED }

data class DailyAppStats(
    val app: TargetApp,
    val blocksCount: Int,
    val antiScrollTriggers: Int,
    val antiScrollLeftCount: Int,
    val observedDurationMillis: Long,
)

interface StatsRepository {
    suspend fun recordBlock(app: TargetApp, surface: SurfaceType, timestampMillis: Long)
    suspend fun recordAntiScroll(app: TargetApp, outcome: AntiScrollOutcome, timestampMillis: Long)
    suspend fun recordSessionDuration(app: TargetApp, durationMillis: Long, endedAtMillis: Long)
    fun observeStatsSince(sinceMillis: Long): Flow<List<DailyAppStats>>
    suspend fun clearAllStats()
}
```

---

## 4. AccessibilityService Technical Design (`:service:accessibility`)

1. **Manifest & XML config:**
   - `android:accessibilityFeedbackType="feedbackGeneric"`
   - `android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows"`
   - `android:canRetrieveWindowContent="true"`
   - `android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged|typeViewScrolled"`
   - `android:notificationTimeout="0"`. A non-zero timeout restarts on every scroll event, which can hold them all back until scrolling stops, and it only delays content changes without merging them. Throttle inside the service instead.
   - Initial `android:packageNames` is AntiScroll's own package. `onServiceConnected()` and every settings change replace it with `scopedPackageNames(settings, packageName)`, so Android filters events in the OS before they ever wake our process. Never leave it `null` or empty: Android treats both as "every app".
2. **Throttling & Performance:**
   - `TYPE_WINDOW_STATE_CHANGED`: process immediately (screen transition).
   - `TYPE_WINDOW_CONTENT_CHANGED`: coalesce/debounce per package (~150ms) and only snapshot the root node when needed.
   - `TYPE_VIEW_SCROLLED`: lightweight fast path for Anti-Scroll cadence + 1-item swipe detection; only snapshot tree if inside a short-form candidate session.
   - **Check the package before reading a screen.** `packageNames` filters events, not reads: after a debounce, the active window may already be another app. Get the root (on API 33+ with `getRootInActiveWindow(0)`, which disables prefetching), compare its `packageName` with the event's and with the active packages, and drop it on any mismatch. Then walk that same node; do not fetch the root again.
   - Guard all node traversal with max depth (`<= 30`) and max node count (`<= 400`) to prevent ANRs on deeply nested feeds.
3. **Overlays (`TYPE_ACCESSIBILITY_OVERLAY`):**
   - Attach via `WindowManager` from the `AccessibilityService` context.
   - **Feed block banner:** `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN`, positioned top/bottom, auto-dismissed after 1.8s.
   - **Region cover (`CoverRegion`):** `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN`, sized to `bounds`, touchable so the covered feed cannot be used. Reuse the same view when the bounds change; record one block when it first appears.
   - **Full-screen pause / TikTok block card:** `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN`, captures touch so user cannot tap behind it. It must not take focus: Android omits fully covered, unfocused windows from `getWindows()`, which would hide the app behind the card from the foreground check below; countdown timer runs on main looper; "Leave app" calls `performGlobalAction(GLOBAL_ACTION_HOME)` and dismisses overlay; "Continue 2 min" calls `ruleEngine.recordAntiScrollSnooze(...)`, logs stats, and dismisses overlay.
4. **Loop Protection (in `:core:rules` + enforced in `:service:accessibility`):**
   - Count attempts (`BlockAndGoBack` or `SwitchTab`) for the same `(app, surface)` within `1500ms`.
   - After each attempt, the engine returns `Allow` for that surface for `500ms`, so events from the transition animation are not counted. The service re-evaluates a fresh snapshot once that time is up, in case no further event arrives.
   - Attempt 1 & 2: Back or tab switch.
   - Attempt 3+: emit `BlockAndGoBack` with `escalateToHome = true` → `performGlobalAction(GLOBAL_ACTION_HOME)` + 1000ms cooldown.
5. **Tab switching (`SwitchTab`):** find the clickable node whose bounds equal `targetBounds` in the live tree (same package check) and perform `ACTION_CLICK`. If it is gone, do nothing and let the next evaluation decide.
6. **Detecting that the user left a watched app:**
   - No event arrives from unwatched apps, so while a watched app is active, check the foreground app every ~500ms. Stop when it is left or the screen turns off.
   - Use the window from `getWindows()` with `type == TYPE_APPLICATION && isFocused`, and read only its root's `packageName` (API 33+: `getRoot(0)`). If there is no such window (notification shade, mid-transition), change nothing.
   - When the package changes: remove all overlays, send `AppExited`, and record the session duration.
7. **Schedules that start or end while the app is open:** no event arrives if the user sits still, so the same 500ms check compares `rulesOnSchedule(...)` with what was last applied. On a change, remove a full-app block card that no longer applies (events are ignored while a card shows) and evaluate a fresh snapshot. If the app is not the active window, for example under the notification shade, try again at the next check.

---

## 5. Merged Manifest Privacy Guard Test (`:app`)

`:app` includes an automated test (run as part of `./gradlew check`) that reads the merged manifest generated by AGP (`build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml` or via Robolectric `PackageManager`) and **fails the build** if the app requests any permission outside a short allowlist (currently only the app-private `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` that AndroidX adds), or if any of these appear anywhere in the manifest, including on components:
- `android.permission.INTERNET`
- `android.permission.ACCESS_NETWORK_STATE`
- `android.permission.SYSTEM_ALERT_WINDOW`
- `android.permission.PACKAGE_USAGE_STATS`
- `android.permission.BIND_DEVICE_ADMIN`
- `android.permission.READ_CONTACTS` / `CAMERA` / `RECORD_AUDIO` / `ACCESS_FINE_LOCATION`
