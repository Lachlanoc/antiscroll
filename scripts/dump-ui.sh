#!/usr/bin/env bash
# Capture the current Android UI hierarchy over ADB and convert it to a
# privacy-redacted UiNodeSnapshot JSON fixture for :core:rules unit tests.
#
# Usage:
#   ./scripts/dump-ui.sh <app> <screen_name> [--unredacted]
# Example:
#   ./scripts/dump-ui.sh instagram reels
#   ./scripts/dump-ui.sh youtube watch

set -euo pipefail

if [[ $# -lt 2 ]]; then
    echo "Usage: $0 <app> <screen_name> [--unredacted]" >&2
    exit 1
fi

APP="$1"
SCREEN="$2"
UNREDACTED=0
if [[ "${3:-}" == "--unredacted" ]]; then
    UNREDACTED=1
    echo "WARNING: --unredacted enabled. Do NOT commit files containing private messages or usernames!" >&2
fi

if ! command -v adb >/dev/null 2>&1; then
    echo "Error: adb not found. Install with: sudo dnf install -y android-tools" >&2
    exit 1
fi

if ! adb get-state >/dev/null 2>&1; then
    echo "Error: no authorized Android device connected (check 'adb devices')." >&2
    exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
OUT_DIR="$REPO_ROOT/fixtures/$APP"
OUT_FILE="$OUT_DIR/${SCREEN}.json"
mkdir -p "$OUT_DIR"

TMP_XML="$(mktemp /tmp/antiscroll-ui-XXXXXX.xml)"
REMOTE_XML="/sdcard/antiscroll_window_dump.xml"

ORIG_ANIM=""
ORIG_WIN=""
ORIG_TRANS=""
ANIM_MODIFIED=0

cleanup() {
    rm -f "$TMP_XML"
    if [[ "$ANIM_MODIFIED" -eq 1 ]]; then
        adb shell settings put global animator_duration_scale "${ORIG_ANIM:-1.0}" >/dev/null 2>&1 || true
        adb shell settings put global window_animation_scale "${ORIG_WIN:-1.0}" >/dev/null 2>&1 || true
        adb shell settings put global transition_animation_scale "${ORIG_TRANS:-1.0}" >/dev/null 2>&1 || true
    fi
}
trap cleanup EXIT

try_dump() {
    local flags="$1"
    local out
    adb shell rm -f "$REMOTE_XML" >/dev/null 2>&1 || true
    # shellcheck disable=SC2086
    out="$(adb shell uiautomator dump $flags "$REMOTE_XML" 2>&1 || true)"
    if [[ "$out" == *"UI hierchary dumped to"* || "$out" == *"UI hierarchy dumped to"* ]]; then
        return 0
    fi
    return 1
}

echo "Capturing UI hierarchy from device..."
if ! try_dump "--compressed"; then
    echo "Screen is busy (animations/video); temporarily disabling Android animation scales and retrying..."
    ORIG_ANIM="$(adb shell settings get global animator_duration_scale 2>/dev/null | tr -d '\r')"
    ORIG_WIN="$(adb shell settings get global window_animation_scale 2>/dev/null | tr -d '\r')"
    ORIG_TRANS="$(adb shell settings get global transition_animation_scale 2>/dev/null | tr -d '\r')"
    [[ "$ORIG_ANIM" == "null" || -z "$ORIG_ANIM" ]] && ORIG_ANIM="1.0"
    [[ "$ORIG_WIN" == "null" || -z "$ORIG_WIN" ]] && ORIG_WIN="1.0"
    [[ "$ORIG_TRANS" == "null" || -z "$ORIG_TRANS" ]] && ORIG_TRANS="1.0"
    ANIM_MODIFIED=1
    adb shell settings put global animator_duration_scale 0.0 >/dev/null
    adb shell settings put global window_animation_scale 0.0 >/dev/null
    adb shell settings put global transition_animation_scale 0.0 >/dev/null
    sleep 0.4

    if ! try_dump "--compressed" && ! try_dump ""; then
        echo "" >&2
        echo "ERROR: uiautomator still could not reach idle state (likely an auto-playing video)." >&2
        echo "Quick workarounds:" >&2
        echo "  1. On Reels/Shorts/TikTok: tap or press-and-hold the video to pause it, then re-run." >&2
        echo "  2. On Instagram Explore: scroll slightly onto static photo tiles (or toggle Airplane Mode for 2s)." >&2
        echo "  3. Or skip animated screens for now — AntiScroll's own AccessibilityService debug dumper has NO waitForIdle limit." >&2
        exit 1
    fi
fi

adb pull "$REMOTE_XML" "$TMP_XML" >/dev/null
adb shell rm -f "$REMOTE_XML" >/dev/null

python3 - "$TMP_XML" "$OUT_FILE" "$UNREDACTED" <<'PY'
import json
import re
import sys
import xml.etree.ElementTree as ET

xml_path, out_path, unredacted_flag = sys.argv[1], sys.argv[2], sys.argv[3] == "1"

# Short, non-sensitive UI chrome labels commonly used for tab/surface detection.
# Everything else is redacted by default so DMs, post captions, and usernames never leak.
SAFE_UI_LABELS = {
    "home", "reels", "reel", "explore", "search", "shorts", "short",
    "subscriptions", "you", "library", "for you", "following", "video",
    "watch", "jobs", "my network", "post", "notifications", "messaging",
    "messages", "inbox", "profile", "marketplace", "groups", "menu",
    "back", "navigate up", "close", "like", "comment", "share", "send",
    "subscribe", "follow", "create", "shop", "friends", "feeds",
}

# Compose test tags can embed runtime identifiers, e.g. in Instagram's DM composer.
UUID_RE = re.compile(r"[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
ZERO_UUID = "00000000-0000-0000-0000-000000000000"

BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def parse_bounds(raw: str | None):
    if not raw:
        return None
    m = BOUNDS_RE.match(raw)
    if not m:
        return None
    return {
        "left": int(m.group(1)),
        "top": int(m.group(2)),
        "right": int(m.group(3)),
        "bottom": int(m.group(4)),
    }


def sanitize_text(val: str | None) -> str | None:
    if not val:
        return None
    if unredacted_flag:
        return val
    cleaned = val.strip()
    if not cleaned:
        return None
    if cleaned.lower() in SAFE_UI_LABELS:
        return cleaned
    return f"[REDACTED len={len(cleaned)}]"


def sanitize_id(val: str | None) -> str | None:
    if not val:
        return None
    return val if unredacted_flag else UUID_RE.sub(ZERO_UUID, val)


def convert_node(el: ET.Element) -> dict:
    a = el.attrib
    return {
        "packageName": a.get("package", ""),
        "className": a.get("class") or None,
        "viewIdResourceName": sanitize_id(a.get("resource-id")),
        "text": sanitize_text(a.get("text")),
        "contentDescription": sanitize_text(a.get("content-desc")),
        "isSelected": a.get("selected") == "true",
        "isScrollable": a.get("scrollable") == "true",
        "isClickable": a.get("clickable") == "true",
        "isVisibleToUser": True,  # uiautomator leaves invisible nodes out of its dump
        "bounds": parse_bounds(a.get("bounds")),
        "children": [convert_node(child) for child in el if child.tag == "node"],
    }


tree = ET.parse(xml_path)
root = tree.getroot()
top_nodes = [convert_node(child) for child in root if child.tag == "node"]
snapshot = top_nodes[0] if len(top_nodes) == 1 else {
    "packageName": top_nodes[0]["packageName"] if top_nodes else "",
    "className": "hierarchy",
    "viewIdResourceName": None,
    "text": None,
    "contentDescription": None,
    "isSelected": False,
    "isScrollable": False,
    "isClickable": False,
    "isVisibleToUser": True,
    "bounds": None,
    "children": top_nodes,
}

with open(out_path, "w", encoding="utf-8") as f:
    json.dump(snapshot, f, indent=2)
    f.write("\n")

print(f"Wrote {out_path} (package={snapshot.get('packageName') or 'unknown'})")
PY
