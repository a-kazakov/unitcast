#!/usr/bin/env bash
# Uses a signed release build like a user, on the connected device. Removes the app from it, with its data,
# and puts the setting that it changes back.
#
#   android/tools/test-release.sh <app.apk> <device-tests.apk> [arguments of `am instrument`]
set -euo pipefail
app=${1:?Supply the signed APK of the app}
tests=${2:?Supply the APK of :device-tests}
shift 2
package=net.akazakov.unitcast
output=$(mktemp)
remove() {
    adb uninstall "$package" || true
    adb uninstall "$package.device.test" || true
} > /dev/null 2>&1
finish() {
    remove
    if [ "$dialogs" = null ]; then
        adb shell settings delete global hide_error_dialogs > /dev/null || true
    else
        adb shell settings put global hide_error_dialogs "$dialogs" || true
    fi
    rm -f "$output"
}
dialogs=$(adb shell settings get global hide_error_dialogs | tr -d '\r')
trap finish EXIT
remove
adb install --no-incremental "$app"
adb install --no-incremental "$tests"
# The dialog about a crash would hide the next screens. The log contains the crash anyway.
adb shell settings put global hide_error_dialogs 1
# The exit code of `am instrument` does not reflect the tests, only its output does.
{ adb shell am instrument -w "$@" "$package.device.test/androidx.test.runner.AndroidJUnitRunner" || true; } | tee "$output"
grep -q '^OK ([1-9]' "$output"
