#!/bin/sh
# Runs the Steps UI test on one simulator after setting the reader's saved settings, so a screen can be checked
# from a known place. Build first with `xcodebuild ... -derivedDataPath build/ios-derived build-for-testing`.
#
#   iosApp/scripts/run-steps.sh <simulator udid> '<steps>' ['<key> -<type> <value>' ...]
#
# For example, the study view at 2:3 with Al-Mukhtasar under each ayah:
#
#   iosApp/scripts/run-steps.sh "$udid" 'tap:الآية ٣،|tap:=دراسة السورة|wait:الآية ٤|shot:mukhtasar' \
#     'surah -int 2' 'ayah -int 3' 'tafseerEdition -string arabic_mokhtasar' 'studyTafseerBeneath -bool YES'
#
# Each settings argument is passed to `defaults write` for the `reader` suite. With RESET=1 the app is removed
# first, which clears its settings and saved notes. Screenshots go to SHOTS_DIR, by default build/ios-shots/steps.
set -eu

udid=$1
steps=$2
shift 2
root=$(cd "$(dirname "$0")/../.." && pwd)
derived=${DERIVED_DATA:-$root/build/ios-derived}
app="$derived/Build/Products/Debug-iphonesimulator/Quran.app"
bundle=io.github.mrafik92.quran

xcrun simctl bootstatus "$udid" -b > /dev/null
if [ "${RESET:-0}" = 1 ]; then
    xcrun simctl uninstall "$udid" "$bundle" || true
fi
xcrun simctl install "$udid" "$app"
xcrun simctl terminate "$udid" "$bundle" 2> /dev/null || true
preferences="$(xcrun simctl get_app_container "$udid" "$bundle" data)/Library/Preferences/reader"
for setting in "$@"; do
    # Word splitting is wanted here: each argument is a key, a type flag and a value.
    # shellcheck disable=SC2086
    xcrun simctl spawn "$udid" defaults write "$preferences" $setting
done

TEST_RUNNER_STEPS="$steps" TEST_RUNNER_SHOTS_DIR="${SHOTS_DIR:-$root/build/ios-shots/steps}" \
    xcodebuild -project "$root/iosApp/iosApp.xcodeproj" -scheme iosApp -destination "platform=iOS Simulator,id=$udid" \
    -derivedDataPath "$derived" test-without-building -only-testing:iosAppUITests/Steps/testSteps 2>&1 |
    grep -E 'STEP |error|failed|passed|Fail|\*\* ' || true
