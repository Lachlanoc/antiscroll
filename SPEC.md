# AntiScroll — Product & Privacy Specification (v1)

**AntiScroll** is an offline, open-source (GPLv3) Android app that blocks algorithmic short-form feeds and mindless scrolling ("zombie scrolling") while keeping useful social features (DMs, search, subscriptions, jobs, messaging) intact.

It exists specifically to eliminate the trust gap of closed-source screen-time apps that hold Android Accessibility permissions alongside network access and analytics SDKs.

---

## 1. Hard Privacy & Trust Invariants (Non-Negotiable)

Every module, PR, and third-party dependency MUST preserve these invariants:

1. **Zero `INTERNET` permission:** The *merged* `AndroidManifest.xml` MUST NOT contain `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE`. Enforced automatically by a Gradle test in `:app`.
2. **Single special permission (`AccessibilityService` only):**
   - NO `SYSTEM_ALERT_WINDOW` ("Display over other apps") — all overlays use `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY`.
   - NO `PACKAGE_USAGE_STATS` — stats are derived strictly from local events observed by the service.
   - NO `BIND_DEVICE_ADMIN`.
   - NO analytics, telemetry, crash-reporting SDKs (no Firebase, Sentry, etc.), or proprietary blobs (F-Droid compliant).
3. **Dynamic `packageNames` scoping:**
   - The `AccessibilityService` MUST dynamically set `serviceInfo.packageNames` to **only** the packages the user currently has enabled (blocking or Anti-Scroll).
   - `packageNames` MUST never be `null` **or empty**: Android treats both as "every app on the phone". When no apps are enabled, it is set to AntiScroll's own package.
   - AntiScroll NEVER receives events from, or reads the screen content of, any other app (banking apps, password managers, `com.android.settings`, ...). `packageNames` filters events only, so every screen read MUST also check the window's package first.
   - The one thing read about other apps is the **package name of the focused app**, and only while a watched app is active, to notice that the user has left it. It is compared in memory and never stored or logged.
   - The manifest's `<queries>` lists exactly the package names in section 3, so the UI can show each app's own icon and whether it is installed. This is not a permission. A Gradle test in `:app` fails if anything else is listed.
4. **Zero screen-content logging or persistence:**
   - `AccessibilityNodeInfo.text` and `contentDescription` MUST NEVER be logged (`android.util.Log`, Timber, etc.) or written to disk/Room/DataStore.
   - Any optional debug UI-structure export MUST redact arbitrary text content by default and only run on explicit manual user action.

---

## 2. Platform & Distribution

- **Platform:** Android-only native (**Kotlin + Jetpack Compose + Material 3**).
- **SDK:** `minSdk = 29` (Android 10+), `targetSdk = 35`, `compileSdk = 35`.
- **Package ID:** `io.github.lachlanoc.antiscroll`.
- **Theme:** always dark, whatever the phone's own setting.
- **License:** GNU GPLv3. The bundled heading font, Red Hat Display, is under the SIL Open Font License 1.1.
- **Updates:** Signed APKs published via GitHub Releases (Obtainium-compatible for easy updates without giving AntiScroll network access) and F-Droid-ready metadata/reproducible build hygiene.

---

## 3. v1 Target Apps & Granular Blocking Toggles

Each app has an overall enable toggle, a **Schedule Profile** assignment (default `"Always On"`), granular surface toggles, and an independent **Anti-Scroll** toggle. Each surface follows the app's schedule unless it is given its own (section 6).

| App | Package Name(s) | Blocked Surfaces (Granular Toggles) | Default On | Explicitly Preserved |
|---|---|---|---|---|
| **Instagram** | `com.instagram.android` | • Reels (`REELS`)<br>• Explore (`EXPLORE`)<br>• Home Feed (`HOME_FEED`, optional) | Reels, Explore | DMs, Stories, Search bar, Profiles, Posting |
| **YouTube** | `com.google.android.youtube` | • Shorts (`SHORTS`) | Shorts | Regular videos, Subscriptions, Search, Library |
| **Facebook** | `com.facebook.katana` | • Reels (`REELS`) | Reels | Marketplace, Groups, Messages, Events, Profiles |
| **X / Twitter** | `com.twitter.android` | • "For You" tab (`FOR_YOU`) | For You | "Following" tab, DMs, Search, Profiles |
| **TikTok** | `com.zhiliaoapp.musically`<br>`com.ss.android.ugc.trill` | • Full App (`FULL_APP`) | Full App | Optional 1-video DM/external-link exception |
| **LinkedIn** | `com.linkedin.android` | • Video tab (`VIDEO`)<br>• Home Feed (`HOME_FEED`, optional) | Video | Jobs, Messaging, Profiles, Notifications |

---

## 4. Blocking Mechanics & Edge Cases

### 4.1 Surgical Feed Blocking
When a blocked surface (`REELS`, `EXPLORE`, `SHORTS`, `FOR_YOU`, `VIDEO`, `HOME_FEED`) is detected during an active schedule:
1. Act according to the surface, so that preserved features stay reachable:

   | Surface | Action |
   |---|---|
   | `REELS`, `SHORTS`, `VIDEO` | `GLOBAL_ACTION_BACK` |
   | X `FOR_YOU` | Switch to the "Following" tab. Back could exit X, because it can open on For You. |
   | Instagram `EXPLORE` | Cover only the grid. The search bar and bottom tabs stay usable, and the cover goes away while the user is searching. |
   | `HOME_FEED` (Instagram, LinkedIn) | Cover only the feed. Back would exit the app from its launch screen. The top bar, bottom tabs and Instagram's Stories tray stay usable. |

2. For Back and tab switches, show a brief, non-blocking `TYPE_ACCESSIBILITY_OVERLAY` toast/banner (~1.8s, e.g. *"Reels blocked by AntiScroll"*) that does not intercept touch input.
3. **Loop protection:** If the same blocked surface is still active after **2 attempts (Back or tab switch) within 1.5s** (e.g., an app's bottom-tab navigation traps Back on the Reels/Shorts tab), escalate to `GLOBAL_ACTION_HOME` (or show the full-screen pause card with a "Leave Instagram" button) and apply a short 1s cooldown so the user is never stuck in an infinite loop. The same surface is ignored for **500ms after each attempt**, so events sent during the transition animation do not count as new attempts.

### 4.2 Full-App Blocking (TikTok)
When TikTok is launched during an active schedule (and no 1-video external-link exception is active):
- Show a **full-screen `TYPE_ACCESSIBILITY_OVERLAY` block card** displaying the user's custom message (`fullAppBlockMessage`, or default *"TikTok is blocked"*) with a **"Leave TikTok"** button (`GLOBAL_ACTION_HOME`).

### 4.3 One-Video DM / External-Link Exception
Users can optionally allow viewing a **single** short-form video sent by a friend (Instagram Reels, YouTube Shorts, and optionally TikTok):
- **Entry detection:**
  - *Instagram / YouTube:* Allowed when the user transitions directly into a Reel/Short player **from a DM screen, external link/intent, or non-tab entry** (as opposed to tapping the Reels/Shorts bottom navigation tab directly).
  - *Instagram home feed:* A Reel opened from the home feed, e.g. from a row of suggested Reels, counts as browsing and is blocked like the Reels tab. A Reel with a DM reply bar is always treated as coming from a DM.
  - *TikTok (opt-in toggle):* Allowed when opened from an external link/intent (first video only).
- **Enforcement:**
  - Item #1 plays normally.
  - The moment the user **swipes/scrolls vertically to a second video** (detected via `TYPE_VIEW_SCROLLED` / pager index or video container change inside the short-form player), the exception terminates and the normal block fires immediately.
- **Reset:** Leaving the short-form player (Back, Home, or switching apps) clears the session state cleanly.

---

## 5. Anti-Scroll Mode ("Zombie Scroll" Detection)

Designed to break autopilot scrolling **without** interrupting calm, intentional use (like watching a 15-minute YouTube video or reading one long post).

- **Scope:** Opt-in per watched app (among the 6 supported apps; still strictly respects dynamic `packageNames`).
- **Detection (scroll-cadence + active scrolling window):**
  - Tracks `TYPE_VIEW_SCROLLED` events in a rolling window (configurable; default e.g. **>= 20 scroll bursts within 90 seconds** OR **>= 3 minutes of continuous active scrolling** with gaps `< 15s` between scrolls).
  - A **scroll burst** is a run of scroll events less than 300ms apart. One swipe sends many events but counts as one burst.
  - Scrolling in Instagram DMs (an open chat or the inbox) does not count. Reels and profiles opened from a DM do.
  - Passive viewing without scrolling resets the active-scroll streak after the inactivity gap (`15s`), so watching a normal video will NOT trigger Anti-Scroll.
- **Interruption (`TYPE_ACCESSIBILITY_OVERLAY` full-screen pause card):**
  - Displays a configurable **countdown** (default `10s`, range `5–30s`) before the continue action unlocks.
  - Displays the user's **custom break message** and an optional rotating **Recall / Mindfulness prompt** (e.g. *"What was the last post even about?"*, *"Did you open this app on purpose?"*).
  - Actions:
    - **"Leave Instagram"** (the app's own name; always immediately enabled) → `GLOBAL_ACTION_HOME`, logs `LEFT_APP`.
    - **"Continue 2 min"** (enabled after countdown finishes) → grants a 2-minute snooze for that app, logs `CONTINUED`.

---

## 6. Reusable Schedules

- Named schedule profiles stored locally; `"Always On"` is built-in and non-deletable (default for all apps).
- Users can create/edit custom profiles (e.g. `"Work Hours"`, `"Bedtime"`), each containing 1+ time windows:
  - Days of week (`Mon..Sun`)
  - Start time (`HH:mm`) & End time (`HH:mm`), supporting overnight wrap (e.g. `22:00` → `07:00`). An overnight window belongs to the day it **starts**: Sunday `22:00` → `07:00` is active on Monday at `06:00`, even if Monday is not selected.
- Each app is assigned a schedule profile. If that profile no longer exists, the app falls back to `"Always On"`, so a deleted schedule never silently stops blocking.
- Each surface can be assigned its own profile, e.g. Instagram Reels always and the home feed only from `07:00` to `09:00`. A surface without one follows the app's profile. A surface whose own profile no longer exists falls back to `"Always On"`, not to the app's profile.
- A surface is only blocked while its schedule is active at the current local time. Anti-Scroll always follows the app's own profile, whatever the schedules of its surfaces. A pause applies to the whole app.
- A schedule that starts or ends while the app is open takes effect within about a second, even if the user does nothing: covers and the full-app block card appear or go away. An open Anti-Scroll pause card stays until the user answers it.

---

## 7. Strict Mode (Friction-Only)

Prevents impulsive mid-craving rule weakening without spying on Android Settings or requiring Device Admin.

- **Asymmetric gating:**
  - **Tightening protection** (enabling a blocker, enabling Strict Mode, adding schedule hours, lowering scroll thresholds) is **always instant**.
  - **Weakening protection** (disabling an app/surface blocker, disabling Anti-Scroll, disabling Strict Mode, shortening a schedule or moving to one that leaves out hours that were covered, raising scroll thresholds) requires passing the configured friction gate.
  - Schedules are compared per surface: each surface that was blocked must stay blocked at every time of the week at which it was. The app's own schedule is compared only for Anti-Scroll, if that was on, and for the surfaces that follow it.
- **Configurable friction types:**
  1. **Hold-screen countdown** (configurable `15–180s`, default `60s`): screen stays awake; leaving the app or backgrounding resets the timer to 0.
  2. **Confirmation phrase:** user must type an exact phrase (random mindfulness sentence or user-defined phrase; paste disabled).
  3. **Both:** countdown followed by confirmation phrase.

---

## 8. Local Usage Stats

Stored in a local Room database (never leaves the device, clearable in one tap):
- **Blocks triggered:** timestamp, app, surface type (daily/weekly counts).
- **Anti-Scroll pauses:** timestamp, app, outcome (`LEFT_APP` vs `CONTINUED`).
- **Rough observed session time:** active foreground time in watched apps from the first event of a watched app until the focused app changes or the screen turns off (clearly labeled in UI as estimated active time in watched apps).

---

## 9. UI-Change Resilience & Debug Diagnostics

Because social apps change view IDs frequently and AntiScroll has zero network access:
1. **Layered heuristics in `:core:rules`:** Never rely on a single obfuscated view ID. Combine:
   - Resource ID hints (`viewIdResourceName`)
   - Structural patterns (e.g. full-screen `ViewPager2` / `RecyclerView` + selected bottom tab + player layout)
   - Selected-tab accessibility labels (`isSelected` + known locale-tolerant cues)
2. **External ADB capture:** `scripts/dump-ui.sh` captures and redacts real trees from an Android phone straight into `:core:rules` JSON test fixtures.
3. **Optional hidden Debug toggle in Settings:** When manually toggled on, adds a notification/quick-action or debug button that captures the current `UiNodeSnapshot`, **redacts all non-structural text**, and exports JSON via Android's system file saver (`ACTION_CREATE_DOCUMENT`) so users/friends can attach a fixture to a GitHub issue or PR.

---

## 10. Explicit Non-Goals for v1

- No iOS / Safari / desktop browser extension.
- No Reddit or mobile browser blocking (can be added cleanly in v1.1 via `:core:rules`).
- No daily time allowances / budgets.
- No Device Admin, password lockout, or watching `com.android.settings`.
- No remote rule fetching, cloud sync, or accounts.
