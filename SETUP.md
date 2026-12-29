# SETUP.md — Local Android Build & S24 Ultra ADB Setup (Fedora)

Your PC (`fedora-1`) currently has Java 25 JRE only (`javac`, `adb`, and Android SDK are not installed yet). Run these steps once before starting T3 Code.

---

## 1. Install `adb` and JDK 21 (Temurin)

Fedora 44/45 only packages OpenJDK 25 in `dnf`, which breaks Android `sdkmanager` and Gradle 8.x/AGP. Installing Eclipse Temurin JDK 21 locally under `~/Android/jdk-21` keeps it isolated and 100% compatible with Android builds:

```bash
sudo dnf install -y android-tools unzip

mkdir -p ~/Android/jdk-21
curl -L "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse" \
  | tar -xz --strip-components=1 -C ~/Android/jdk-21
```

## 2. Install Android SDK Command-Line Tools (No Android Studio Required)

```bash
mkdir -p ~/Android/Sdk/cmdline-tools
cd /tmp
# Grab the latest Linux cmdline-tools zip URL from https://developer.android.com/studio#command-line-tools-only
curl -L -o cmdline-tools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip -q cmdline-tools.zip -d ~/Android/Sdk/cmdline-tools
mv ~/Android/Sdk/cmdline-tools/cmdline-tools ~/Android/Sdk/cmdline-tools/latest
rm cmdline-tools.zip
```

Add environment variables to `~/.bashrc` (and reload with `source ~/.bashrc`):
```bash
export JAVA_HOME="$HOME/Android/jdk-21"
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
```

Verify, accept licenses, and install SDK 35 + build tools:
```bash
source ~/.bashrc
javac -version
adb version
yes | sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

---

## 3. Connect Your Galaxy S24 Ultra via ADB

1. On your S24 Ultra: **Settings → About phone → Software information** → tap **Build number** 7 times.
2. **Settings → Developer options** → enable **USB debugging** (or **Wireless debugging** over home Wi-Fi).
3. Plug in via USB (or `adb pair <ip:port>` + `adb connect <ip:port>`) and approve the RSA prompt on your phone.
4. Verify:
   ```bash
   adb devices
   ```

---

## 4. Capture Real UI Fixtures for `:core:rules`

Open each screen on your S24 Ultra, then run `./scripts/dump-ui.sh <app> <screen_name>` from `~/code/antiscroll`. The script automatically redacts arbitrary text/messages while preserving view IDs, classes, bounds, and short chrome labels:

```bash
# Instagram (positive + negative)
./scripts/dump-ui.sh instagram reels
./scripts/dump-ui.sh instagram explore
./scripts/dump-ui.sh instagram dm
./scripts/dump-ui.sh instagram home
./scripts/dump-ui.sh instagram stories

# YouTube (positive + negative)
./scripts/dump-ui.sh youtube shorts
./scripts/dump-ui.sh youtube watch
./scripts/dump-ui.sh youtube home

# Facebook
./scripts/dump-ui.sh facebook reels
./scripts/dump-ui.sh facebook home

# X (Twitter)
./scripts/dump-ui.sh x for_you
./scripts/dump-ui.sh x following

# TikTok
./scripts/dump-ui.sh tiktok feed

# LinkedIn
./scripts/dump-ui.sh linkedin video
./scripts/dump-ui.sh linkedin home
./scripts/dump-ui.sh linkedin jobs
./scripts/dump-ui.sh linkedin messages
```

Fixtures are saved to `fixtures/<app>/<screen_name>.json` and can be committed safely after a quick visual check.

---

## 5. Installing & Updating APKs (for You & Friends)

- **Local debug install:**
  ```bash
  ./gradlew :app:assembleDebug
  adb install -r app/build/outputs/apk/debug/app-debug.apk
  ```
- **Shipping updates to friends (zero-internet design):**
  - Tag a release on GitHub (`git tag v0.1.0 && git push --tags`) to build and publish a signed APK on GitHub Releases.
  - Friends can install **Obtainium** and point it at your GitHub repo URL to receive one-tap APK update notifications whenever you push a new release — while AntiScroll itself keeps zero `INTERNET` permission.
- **Samsung One UI tip:** After installing, go to **Settings → Apps → AntiScroll → Battery → Unrestricted** so One UI never puts the AccessibilityService to sleep.
