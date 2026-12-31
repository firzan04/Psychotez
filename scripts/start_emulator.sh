#!/usr/bin/env bash
# Starts an x86_64 emulator on a GitHub runner and waits until it can be used.  start_emulator.sh API_LEVEL
set -euo pipefail
API=$1
IMAGE="system-images;android-$API;google_apis;x86_64"
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
export ANDROID_AVD_HOME="$HOME/.android/avd" PATH="$ANDROID_HOME/platform-tools:$PATH"
mkdir -p "$ANDROID_AVD_HOME"
echo "$ANDROID_HOME/platform-tools" >> "$GITHUB_PATH"
TOOLS=$(ls -d "$ANDROID_HOME"/cmdline-tools/*/bin | tail -1)
yes | "$TOOLS/sdkmanager" --licenses >/dev/null || true
"$TOOLS/sdkmanager" "$IMAGE" emulator platform-tools >/dev/null
echo no | "$TOOLS/avdmanager" create avd --force --name test --package "$IMAGE" --device pixel_5
printf 'hw.ramSize=4096\ndisk.dataPartition.size=6G\n' >> "$ANDROID_AVD_HOME/test.avd/config.ini"
nohup "$ANDROID_HOME/emulator/emulator" -avd test -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -cores 4 > "$RUNNER_TEMP/emulator.log" 2>&1 &
timeout 420 bash -c 'adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 2; done' || { tail -50 "$RUNNER_TEMP/emulator.log"; exit 1; }
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $setting 0; done
adb shell input keyevent 82
echo "Emulator with API $API is ready"
