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
# A sound card that nobody hears. Without one, sound never "ends" on newer Android versions.
sudo apt-get install -y -qq pulseaudio >/dev/null 2>&1 && pulseaudio --start && pactl load-module module-null-sink >/dev/null || echo "no sound card"
nohup "$ANDROID_HOME/emulator/emulator" -avd test -no-window -audio pa -no-boot-anim -no-snapshot -gpu swiftshader_indirect -cores 4 -camera-front emulated -camera-back emulated > "$RUNNER_TEMP/emulator.log" 2>&1 &
timeout 420 bash -c 'adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 2; done' || { tail -50 "$RUNNER_TEMP/emulator.log"; exit 1; }
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $setting 0; done
adb shell settings put global hide_error_dialogs 1 # of other apps. A crash of this app is found in the log.
adb shell input keyevent 82
# With a camera hole, "uiautomator dump" of Android 11 gives no position for anything near the lower edge.
# Right after the start Android sometimes forgets the order to fill it, so look whether it is really gone.
if [ "$API" -lt 31 ]; then
  hole=com.android.internal.emulation.pixel_5
  for _ in $(seq 20); do
    adb shell cmd overlay disable "$hole" || true
    sleep 5
    if adb shell cmd overlay list | tr -d '\r' | grep -qF "[ ] $hole" && ! adb shell dumpsys window displays | grep -qE 'DisplayCutout\{insets=Rect\([0-9]+, [1-9]'; then break; fi
    echo "the camera hole is still there"
  done
fi
echo "Emulator with API $API is ready"
