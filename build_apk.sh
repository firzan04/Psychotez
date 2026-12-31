#!/usr/bin/env bash
# Builds the phone APK (arm64-v8a) into dist/. Works on Linux, macOS and in Git Bash.
#   ./build_apk.sh              optimised release build
#   ./build_apk.sh debug        debug build
#   ./build_apk.sh universal    release build that also runs on PC emulators (x86_64)
#   ./build_apk.sh --stub ...   the same without llama.cpp and sherpa-onnx, for a quick look at the screens
set -euo pipefail
cd "$(dirname "$0")"

fail() { echo "ERROR: $1" >&2; exit 1; }

STUB=false
[ "${1:-}" = "--stub" ] && { STUB=true; shift; }
case "${1:-release}" in
  release)   TASK=assembleArm64Release;     DIR=arm64/release;     NAME=AssessForge_Pro_Edge_Release ;;
  debug)     TASK=assembleArm64Debug;       DIR=arm64/debug;       NAME=AssessForge_Pro_Edge_Debug ;;
  universal) TASK=assembleUniversalRelease; DIR=universal/release; NAME=AssessForge_Pro_Edge_Universal ;;
  *) fail "unknown build '$1'. Use release, debug or universal." ;;
esac

# ---------- tools ----------
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
command -v "$JAVA" >/dev/null || fail "Java not found. Install JDK 17 or newer, for example from https://adoptium.net, and set JAVA_HOME."
JAVA_MAJOR=$("$JAVA" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)
[ "${JAVA_MAJOR:-0}" -ge 17 ] || fail "Java $JAVA_MAJOR found, but the build needs 17 or newer."

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -z "$SDK" ] && [ -f local.properties ] && SDK=$(sed -n 's/^sdk\.dir=//p' local.properties)
for candidate in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk"; do [ -z "$SDK" ] && [ -d "$candidate" ] && SDK="$candidate"; done
[ -n "$SDK" ] && [ -d "$SDK" ] || fail "Android SDK not found. Install Android Studio, or set ANDROID_HOME."
export ANDROID_HOME="$SDK"

version() { sed -n "s/^$1 = \"\(.*\)\"/\1/p" gradle/libs.versions.toml; }
NDK=$(version ndk); CMAKE=$(version cmake); MISSING=()
[ -d "$SDK/ndk/$NDK" ] || MISSING+=("ndk;$NDK")
[ -d "$SDK/cmake/$CMAKE" ] || MISSING+=("cmake;$CMAKE")
if [ ${#MISSING[@]} -gt 0 ]; then
  MANAGER=$(ls "$SDK"/cmdline-tools/*/bin/sdkmanager 2>/dev/null | tail -1 || true)
  [ -n "$MANAGER" ] || fail "missing: ${MISSING[*]}. Install them in Android Studio: SDK Manager, SDK Tools, Show Package Details."
  echo "Installing ${MISSING[*]}"
  "$MANAGER" "${MISSING[@]}"
fi
$STUB || command -v git >/dev/null || fail "git not found. It is needed to fetch llama.cpp."

# ---------- build ----------
SIGNED=release-signed
for name in KEYSTORE_FILE KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD; do [ -n "${!name:-}" ] || SIGNED=debug-signed; done
[[ $TASK == *Debug ]] && SIGNED=debug-signed
[ $SIGNED = debug-signed ] && echo "Signing with the public debug key. For your own key, see signing/README.md."

./gradlew ":app:$TASK" -PUSE_STUB_NATIVE=$STUB

mkdir -p dist
APK=$(ls app/build/outputs/apk/$DIR/*.apk | head -1)
[ -f "$APK" ] || fail "the build made no APK"
OUT="${NAME}_$SIGNED.apk"; $STUB && OUT="${NAME}_no-ai_$SIGNED.apk"
cp "$APK" "dist/$OUT"
(cd dist && { sha256sum "$OUT" 2>/dev/null || shasum -a 256 "$OUT"; } > "$OUT.sha256" && cat "$OUT.sha256")
echo "Done: dist/$OUT ($(($(wc -c < "dist/$OUT") / 1000000)) MB)"
