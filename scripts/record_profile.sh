#!/usr/bin/env bash
# Writes down which code of the app runs at its start and on its main pages. Android prepares this code when the app is installed.
#
#   ./gradlew :app:assembleUniversalRelease -PkeepNames
#   scripts/record_profile.sh APK
#
# Needs a running emulator whose image allows "adb root" (the Google APIs images do, the Play Store ones do not).
set -euo pipefail
app=com.assessforge.proedge.debug
out=app/src/main/baseline-prof.txt
cd "$(dirname "$0")/.."

adb root > /dev/null; adb wait-for-device
adb uninstall "$app" > /dev/null 2>&1 || true
adb install "$1" > /dev/null
python3 scripts/smoke_test.py "$app" "$(mktemp -d)"
adb shell "kill -USR1 \$(pidof $app)"   # Android now writes what it has seen so far
sleep 5
apk=$(adb shell pm path "$app" | head -1 | tr -d '\r' | cut -d: -f2)
# Libraries bring lists of their own, so only the code of this repository is needed.
adb shell profman --dump-classes-and-methods --profile-file="/data/misc/profiles/cur/0/$app/primary.prof" --apk="$apk" --dex-location="$apk" |
    tr -d '\r' | grep -E '^[HSP]*L(com/assessforge|id/psychotez)/' | LC_ALL=C sort -u > "$out.new"
[ "$(wc -l < "$out.new")" -gt 1000 ] || { echo "only $(wc -l < "$out.new") lines, so something went wrong"; exit 1; }
mv "$out.new" "$out"
echo "$(wc -l < "$out") lines in $out"
