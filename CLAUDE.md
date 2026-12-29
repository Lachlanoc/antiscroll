# CLAUDE.md — Rules for AI Coding Agents on AntiScroll

Read `SPEC.md` and `ARCHITECTURE.md` before writing any code.

## Non-Negotiable Privacy & Trust Rules
1. **NEVER add `INTERNET`, `ACCESS_NETWORK_STATE`, `SYSTEM_ALERT_WINDOW`, `PACKAGE_USAGE_STATS`, or `BIND_DEVICE_ADMIN` permissions** — directly or via a transitive dependency.
2. **NEVER add analytics, telemetry, Firebase, Sentry, or proprietary/closed-source dependencies.** Everything must remain F-Droid / GPLv3 compliant.
3. **NEVER log or persist `UiNodeSnapshot.text`, `AccessibilityNodeInfo.text`, or `contentDescription`.** No `Log.d`/`println` of screen content, even in debug builds.
4. **NEVER set `serviceInfo.packageNames` to `null` or an empty array** (Android treats both as "every app") and **NEVER watch `com.android.settings`**. Always set it through `scopedPackageNames()`.
5. **NEVER read a window's content before checking that its package is a watched app.** `packageNames` filters events, not screen reads. For any other app, only the focused window's package name may be read, and it must never be stored or logged.

## Architecture & Module Discipline
- Keep `:core:model` and `:core:rules` **100% pure JVM Kotlin** — zero `android.*` imports.
- Do not change locked public interfaces in `:core:model` from a parallel feature branch unless explicitly instructed; if you find a missing field, note it in your summary instead of silently breaking sibling branches.
- Stay inside the module(s) assigned to your branch/worktree.
- Use KSP (never `kapt`) and manual `AppContainer` DI (no Hilt).

## Testing & Verification Requirements
- **Fixture-driven TDD for `:core:rules`:** Every app detector MUST have both:
  - Positive fixtures (should block: e.g. Reels, Shorts, Explore, For You)
  - Negative fixtures (must allow: e.g. DMs, Stories, regular YouTube video, Following tab, LinkedIn Jobs/Messaging)
  - 1-item DM/external-link tests (item #1 allowed, swipe to item #2 blocked)
- **Before finishing ANY task**, run and ensure green:
  - Pure JVM changes: `./gradlew :core:model:check :core:rules:check`
  - Android / full project changes: `./gradlew check :app:assembleDebug`
- Never claim tests pass without actually running them and pasting the result summary.

## Code Quality
- Prefer small, pure, deterministic functions (inject clocks/time parameters — never call `System.currentTimeMillis()` or `LocalDateTime.now()` directly inside `:core:rules`).
- Guard Accessibility node tree traversal with strict depth/node-count limits to avoid UI jank or ANRs.
- Keep Compose screens dark-mode friendly, Material 3, clean, and free of bloated third-party UI libraries.
