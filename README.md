# AntiScroll

Offline, open-source (GPLv3) Android app that surgically blocks short-form feeds (Reels, Shorts, Explore, For You, TikTok, LinkedIn Video) and mindless scrolling while preserving DMs, search, and subscriptions.

- **Zero `INTERNET` permission** (enforced by an automated merged-manifest test)
- **Single scoped permission:** Android `AccessibilityService` restricted dynamically to only the apps you enable (for other apps it checks only the name of the one in front, to notice when you leave a watched app)
- **Zero telemetry, zero UsageStats, zero Device Admin, zero text logging**

## Screenshots

| Home | Per-app rules | Anti-Scroll |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" alt="Home screen showing active blocking and quick pause controls" width="250" /> | <img src="docs/screenshots/app-instagram.png" alt="Instagram per-surface blocking and rules" width="250" /> | <img src="docs/screenshots/anti-scroll.png" alt="Anti-Scroll thresholds and pause card preview" width="250" /> |

## Building & Testing
Requires JDK 21 and Android SDK 35 (`ANDROID_HOME` set).

```bash
./gradlew check :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

To capture a redacted UI fixture for `:core:rules` over ADB:
```bash
./scripts/dump-ui.sh <app> <screen_name>
```

## Project Docs
- [`SPEC.md`](SPEC.md) — product specification, features, and privacy invariants
- [`ARCHITECTURE.md`](ARCHITECTURE.md) — Gradle multi-module layout and locked Kotlin interfaces
- [`CLAUDE.md`](CLAUDE.md) — rules for AI coding agents
