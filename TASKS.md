# TASKS.md — T3 Code Parallel Execution Playbook + Gemini Review Gates

This playbook is designed to maximize Claude throughput in **T3 Code** using parallel git worktrees, with **Gemini** acting as your architecture and security reviewer before each merge to `main`.

---

## Step 0: Local Setup & Capture Real Fixtures (You, ~10 min)
1. Follow `SETUP.md` to install JDK 21 (`javac`), `adb`, and Android SDK CLI tools on this PC.
2. Plug in your Galaxy S24 Ultra (or enable Wireless Debugging) and capture real, redacted UI dumps with `./scripts/dump-ui.sh`:
   - `instagram`: `reels`, `explore`, `dm`, `home`, `stories`, `search` (typing a search, with results showing), `dm_reel` (a Reel opened from a DM)
   - `youtube`: `shorts`, `watch`, `home`, `subscriptions`
   - `facebook`: `reels`, `home`, `marketplace`
   - `x`: `for_you`, `following`, `dm`
   - `tiktok`: `feed`
   - `linkedin`: `video`, `home`, `jobs`, `messages`

   **Not captured, optional:** `x dm`, `facebook marketplace`, `linkedin jobs`, `linkedin messages`, `youtube subscriptions`. These are only extra must-allow tests. Check those screens by hand in Phase 4 instead.

*(You can start Commit 1 immediately and drop fixtures into `fixtures/` before launching Worktree 1.)*

---

## Commit 1 (Single Claude Thread on `main`): Project Skeleton

Open **1 T3 Code thread on `main`** with this prompt:

> Read `SPEC.md`, `ARCHITECTURE.md`, and `CLAUDE.md`.
> Scaffold the complete Gradle multi-module Android project for **AntiScroll** (`io.github.lachlanoc.antiscroll`, `minSdk 29`, `targetSdk 35`, `compileSdk 35`, Kotlin 2.1, KSP, Material 3 Compose, GPLv3 `LICENSE`).
>
> Create all 5 modules with stub/minimal compiling code:
> 1. `:core:model` (pure JVM Kotlin): implement all locked domain models, `UiNodeSnapshot`, `TargetApp`, `SurfaceType`, `AppRuleConfig`, `ScheduleProfile`, `AntiScrollConfig`, `StrictModeConfig`, `AntiScrollSettings`, `UiNodeRedactor`, and `RuleEngine`/`SettingsRepository`/`StatsRepository` interfaces exactly as defined in `ARCHITECTURE.md`.
> 2. `:core:rules` (pure JVM Kotlin): wire `kotlinx-serialization-json` + JUnit tests + stub `DefaultRuleEngine` implementing `RuleEngine`.
> 3. `:core:storage` (Android library): DataStore + Room dependencies configured with KSP, stub repositories.
> 4. `:service:accessibility` (Android library): stub `AntiScrollAccessibilityService` + `accessibility_service_config.xml` (no catch-all `packageNames`).
> 5. `:app` (Android app): minimal `MainActivity` Compose hello screen, `AppContainer`, AND the **Merged Manifest Privacy Guard Test** that fails if `INTERNET`, `ACCESS_NETWORK_STATE`, `SYSTEM_ALERT_WINDOW`, `PACKAGE_USAGE_STATS`, or `BIND_DEVICE_ADMIN` appear in the merged manifest.
> 6. Add `.github/workflows/ci.yml` running `./gradlew check :app:assembleDebug` and `.github/workflows/release.yml` (manual/tag-triggered signed APK build via GitHub Secrets for Obtainium).
>
> Run `./gradlew check :app:assembleDebug` and confirm everything builds and passes.

### -> Gemini Review Gate #1 (Before Fanning Out!)
Have Gemini review Commit 1's diff (`git show --stat` + key files):
- Verify `:core:model` and `:core:rules` have zero Android imports.
- Verify the merged manifest guard test actually catches a forbidden permission (e.g. test logic isn't vacuous).
- Verify all interfaces match `ARCHITECTURE.md` cleanly so the 4 worktrees won't collide.

---

## Phase 2: Parallel Fan-Out (4 T3 Code Worktrees Simultaneously)

Create 4 git worktrees / parallel T3 Code threads branching off the reviewed `main`:

### Thread 1 — Branch `feat/rules-engine` (Owns ONLY `:core:rules`)
> Read `SPEC.md`, `ARCHITECTURE.md`, and `CLAUDE.md`. You own `:core:rules` ONLY — do not modify other modules.
>
> Implement the complete pure-Kotlin rule engine:
> 1. **Schedule evaluator:** evaluates `ScheduleProfile` windows including overnight wrap (`22:00` → `07:00`) and `"Always On"`. Get the profile from `settings.scheduleFor(config)`. An overnight window belongs to its start day: test Sunday into Monday, and Monday `06:00` with only Monday selected (inactive).
> 2. **Multi-signal per-app detectors** for all 6 apps (`Instagram`, `YouTube`, `Facebook`, `X`, `TikTok`, `LinkedIn`) using layered heuristics (resource IDs + structural layout + selected-tab accessibility labels). Load any real JSON fixtures present in `fixtures/` (plus add synthetic edge-case fixtures if any app dump isn't captured yet). Match exact player IDs, never a loose "reel" or "clips": `instagram/stories` (`reel_viewer_*`) and `youtube/home` (`reel_time_bar`) contain such IDs and MUST be allowed. Ignore nodes with `isVisibleToUser = false`; the captured dumps contain only visible nodes, so add synthetic tests with a blocked surface on an off-screen page. LinkedIn Video is `tab_video` selected plus `media_viewer_vertical_view_pager`.
>    - Choose the decision per surface using the table in SPEC section 4.1: `SwitchTab` for X For You (`targetBounds` = the clickable Following tab), `CoverRegion` for Explore and Home Feed (below the search bar or Stories tray, above the bottom tabs), `BlockAndGoBack` otherwise. `instagram/dm_reel` has the same `clips_viewer_*` player as `instagram/reels`; tell them apart by the DM reply bar (`reply_bar_*`, `sender_*`) versus the bottom tabs (`clips_tab` selected). `instagram/search` MUST be allowed although it shares `grid_card_layout_container` and `recycler_view` with `instagram/explore`: search has `action_bar_button_back` and no bottom tabs, while Explore has `search_tab` selected. If X's Following tab cannot be found, use `CoverRegion` on the feed.
> 3. **1-Video DM / External-Link Exception state machine:** tracks entry context (DM/external link vs bottom tab), allows item #1, and triggers block immediately on vertical swipe/scroll to item #2; resets on exit.
> 4. **Loop protection:** after 2 attempts (`BlockAndGoBack` or `SwitchTab`) for the same `(app, surface)` within 1.5s, emit `BlockAndGoBack` with `escalateToHome = true` + 1s cooldown. Return `Allow` for that surface for 500ms after each attempt, and test that events during that time are not counted.
> 5. **Anti-Scroll scroll-cadence engine:** detects rapid scroll bursts (rolling window; a burst is a run of `TYPE_VIEW_SCROLLED` events less than 300ms apart, so test that one long swipe counts once) or continuous active scrolling (reset after `inactivityResetSeconds` gap so passive video watching never triggers). Supports 2-min snooze and rotating built-in Recall prompts.
> 6. **Strict Mode weakening detector:** replace the `StrictModeEvaluator` stub, keeping its signature. Pure function `requiresFriction(oldSettings, newSettings): Boolean` returning `true` ONLY when strict mode is currently enabled and protection is weakened (disabling rules/strict mode/anti-scroll, loosening thresholds, shrinking schedule coverage) and `false` when tightening.
>
> Write thorough unit tests (positive, negative, DM 1-video swipe, overnight schedules, passive-video non-trigger, loop escalation, strict-mode tighten vs weaken). Run `./gradlew :core:rules:check`.

### Thread 2 — Branch `feat/storage` (Owns ONLY `:core:storage`)
> Read `SPEC.md`, `ARCHITECTURE.md`, and `CLAUDE.md`. You own `:core:storage` ONLY — do not modify other modules.
>
> Implement:
> 1. **`DataStoreSettingsRepository`** implementing `SettingsRepository` using AndroidX DataStore + `kotlinx-serialization-json` (with safe defaults, migration resilience on unknown/new enum values, and ensuring `"Always On"` schedule cannot be deleted).
> 2. **Room database (`AntiScrollDatabase`)** + DAOs + **`RoomStatsRepository`** implementing `StatsRepository`:
>    - Entities for block events (`app`, `surface`, `timestampMillis`), anti-scroll events (`app`, `outcome`, `timestampMillis`), and observed session spans (`app`, `durationMillis`, `endedAtMillis`).
>    - Aggregated `observeStatsSince(sinceMillis)` query returning `List<DailyAppStats>`.
>    - `clearAllStats()` wiping all tables cleanly.
>    - NEVER store any screen text, post content, or usernames.
> 3. Write unit/Robolectric tests covering round-trip settings persistence, corruption fallback, stats aggregation, date filtering, and `clearAllStats()`. Run `./gradlew :core:storage:check`.

### Thread 3 — Branch `feat/accessibility-service` (Owns ONLY `:service:accessibility`)
> Read `SPEC.md`, `ARCHITECTURE.md`, and `CLAUDE.md`. You own `:service:accessibility` ONLY — do not modify other modules.
>
> Implement:
> 1. **`AntiScrollAccessibilityService`:**
>    - Observes `SettingsRepository.settings` on a service `CoroutineScope` and dynamically updates `serviceInfo.packageNames` through the existing `scopedPackageNames(settings, packageName)` (never `null` or empty, which both mean "every app"; never `com.android.settings`).
>    - Checks the root's package before reading any screen content, and polls the focused app's package name while a watched app is active, exactly as described in ARCHITECTURE sections 4.2 and 4.6.
>    - Throttles/debounces `TYPE_WINDOW_CONTENT_CHANGED` (~150ms per package), handles `TYPE_WINDOW_STATE_CHANGED` immediately, and tracks foreground session durations for `StatsRepository` when switching away from a watched app.
>    - Maps `AccessibilityNodeInfo` → `UiNodeSnapshot` with hard limits (`maxDepth = 30`, `maxNodes = 400`). NEVER logs `text` or `contentDescription`.
>    - Executes `RuleDecision`:
>      - `BlockAndGoBack` → `performGlobalAction(GLOBAL_ACTION_BACK)` (or `GLOBAL_ACTION_HOME` when `escalateToHome`) + non-blocking `TYPE_ACCESSIBILITY_OVERLAY` banner (1.8s) + logs block stat.
>      - `SwitchTab` → click the node at `targetBounds` + banner + logs block stat.
>      - `CoverRegion` → touchable overlay over `bounds` only, kept until a different decision arrives + logs one block stat when it first appears.
>      - After `BlockAndGoBack` or `SwitchTab`, re-evaluates a fresh snapshot once the 500ms settle time is up.
>      - `ShowFullBlockOverlay` → full-screen `TYPE_ACCESSIBILITY_OVERLAY` block card with "Leave app" (`GLOBAL_ACTION_HOME`) + logs block stat.
>      - `ShowAntiScrollOverlay` → full-screen `TYPE_ACCESSIBILITY_OVERLAY` pause card with live countdown, custom message, optional Recall prompt, "Leave app" button, and "Continue 2 min" button (unlocked after countdown), recording outcome to `StatsRepository` and snooze to `RuleEngine`.
>      - All overlays are `FLAG_NOT_FOCUSABLE` and are removed as soon as the user leaves the watched app.
> 2. **Optional redacted UI snapshot capture hook:** exposes a safe in-memory callback/flow triggered only when `debugDumpEnabled == true` and explicitly requested by the user, passing through `UiNodeRedactor.redact(...)` before handing JSON to the UI's file saver.
> 3. Add unit/Robolectric tests for dynamic `packageNames` scoping, dropping a root from another package after a debounce, removing overlays when the focused app changes, tree depth/node-count capping, and overlay lifecycle cleanup on `onDestroy`/`onInterrupt`. Run `./gradlew :service:accessibility:check`.

### Thread 4 — Branch `feat/compose-ui` (Owns ONLY `:app`)
> Read `SPEC.md`, `ARCHITECTURE.md`, and `CLAUDE.md`. You own `:app` ONLY — do not modify other modules (use repository/model interfaces from `:core:model` and `:core:storage`, with fake/stub bindings in `AppContainer` if needed until integration).
>
> Implement the complete Material 3 Jetpack Compose UI (clean dark-first design, dynamic color on Android 12+):
> 1. **Onboarding / Service Status banner:** detects if `AntiScrollAccessibilityService` is enabled, deep-links to Android Accessibility settings, and includes a concise **Samsung One UI / Android battery guide** ("Set Battery to Unrestricted so Android doesn't kill the service"). On Android 13+, also explain the **restricted settings** block that some sideloaded installs hit: try to enable the service once, then App info → ⋮ → "Allow restricted settings", then enable it again.
> 2. **Dashboard & Per-App Rules screen:** cards for all 6 apps with master toggle, granular surface chips (IG Reels/Explore/Home, YT Shorts, FB Reels, X For You, TikTok Full App, LinkedIn Video/Home), 1-video DM/link toggle (for IG/YT/TikTok), assigned Schedule picker, and Anti-Scroll toggle.
> 3. **Schedules screen:** view `"Always On"` + create/edit/delete reusable named schedule profiles with day-of-week chips and start/end time pickers (supporting overnight wrap). Deleting a schedule moves its apps to `"Always On"`.
> 4. **Anti-Scroll settings screen:** sliders/inputs for scroll burst threshold, active scroll minutes, pause countdown seconds, custom break message, and Recall prompts toggle. Also the full-app block message (`fullAppBlockMessage`, used by TikTok).
> 5. **Strict Mode screen & Friction Gate dialog/screen:** configure friction mode (`Countdown`, `Phrase`, `Both`), duration, and optional custom phrase. Call `StrictModeEvaluator.requiresFriction` (a stub until Thread 1 merges: while strict mode is on, it treats every change as weakening) so any weakening change opens the full-screen friction gate (countdown keeps screen awake and resets on `ON_PAUSE`/background; phrase input disables paste).
> 6. **Local Stats screen:** Today / 7-day summary of blocks triggered, Anti-Scroll pauses (left vs continued), and rough observed time in watched apps + "Clear all stats" button.
> 7. **Settings / Trust & Debug screen:** displays the offline/zero-network trust badge, GPLv3 info, and the hidden/opt-in Debug UI-structure exporter (`ACTION_CREATE_DOCUMENT`).
>
> Ensure the Merged Manifest Privacy Guard Test still passes. Run `./gradlew :app:check :app:assembleDebug`.

---

## Phase 3: Gemini Review Gate #2 (Per Branch Before Merging)

Before merging each branch into `main`, run `git diff main...<branch>` and ask **Gemini** to audit against this checklist:
1. **Privacy & Manifest:** Any new permissions, `INTERNET` transitives, `com.android.settings` references, or `Log.*` statements touching `text`/`contentDescription`?
2. **Accessibility Footguns:** Any unthrottled `TYPE_WINDOW_CONTENT_CHANGED` loops, missing depth/node caps, infinite `GLOBAL_ACTION_BACK` loops, leaked overlays on service crash/stop, or `packageNames` that can be `null` or empty? Is any screen content read before the package check? Do overlays disappear when switching to an unwatched app?
3. **False Positives:** Could any detector block Instagram DMs, Stories, regular YouTube videos, X Following tab, or LinkedIn Jobs/Messages? Does passive video watching wrongly trigger Anti-Scroll?
4. **Strict Mode & Schedules:** Can weakening a rule bypass the friction gate? Do midnight-wrapping schedules (e.g. `22:00–07:00`) evaluate day-of-week accurately after midnight?
5. **Samsung One UI Resilience:** Does the overlay work cleanly across rotation/gesture nav, and are battery-optimization instructions clear?

---

## Phase 4: Integration & Real-Device Testing (`feat/integration`)

After merging all 4 branches to `main`, run 1 final T3 Code thread to:
1. Wire `AppContainer` (`DataStoreSettingsRepository`, `RoomStatsRepository`, `DefaultRuleEngine`, `StrictModeEvaluator`, and service binding).
2. Run `./gradlew check :app:assembleDebug`.
3. Install on your Galaxy S24 Ultra (`adb install -r app/build/outputs/apk/debug/app-debug.apk`), test all 6 apps + DM 1-video swipe + Anti-Scroll + Strict Mode friction, Instagram search with Explore blocked, X opening on For You, and going Home or to another app while a block card is showing, and tune any selector tweaks using fresh `./scripts/dump-ui.sh` captures.
4. Also install the APK once by opening it on the phone (from Files or a browser, not `adb`, which skips the check) and confirm the "Allow restricted settings" steps match One UI.
