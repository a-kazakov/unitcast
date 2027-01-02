#!/usr/bin/env bash
# Uses a signed release build like a person, on the connected device. Removes the app from it, with its data.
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
trap 'remove; rm -f "$output"' EXIT
remove
adb install --no-incremental "$app"
adb install --no-incremental "$tests"
# The dialog about a crash would hide the next screens. The log has the crash in any case.
adb shell settings put global hide_error_dialogs 1
# Without an account, autofill only shows a message, and Android 8 can crash when the screen turns under it.
adb shell settings delete secure autofill_service
# Neither success nor failure of `am instrument` says anything about the tests, only its output does.
{ adb shell am instrument -w "$@" "$package.device.test/androidx.test.runner.AndroidJUnitRunner" || true; } | tee "$output"
grep -q '^OK ([1-9]' "$output"
