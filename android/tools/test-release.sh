#!/usr/bin/env bash
# Uses a signed release build like a person, on the connected device. Removes the app from it, with its data,
# and puts the settings that it changes back.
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
# Changes a setting until the end. Without a new value, it has none.
setting() {
    local space=$1 name=$2 old
    old=$(adb shell settings get "$space" "$name" | tr -d '\r')
    restore+=("$space $name $old")
    write "$space" "$name" "${3:-null}"
}
write() {
    if [ "$3" = null ]; then adb shell settings delete "$1" "$2"; else adb shell settings put "$1" "$2" "$3"; fi
} > /dev/null
restore=()
finish() {
    remove
    local space name old
    for line in "${restore[@]}"; do
        read -r space name old <<< "$line"
        write "$space" "$name" "$old" || true
    done
    rm -f "$output"
}
trap finish EXIT
remove
adb install --no-incremental "$app"
adb install --no-incremental "$tests"
# The dialog about a crash would hide the next screens. The log has the crash in any case.
setting global hide_error_dialogs 1
# Without an account, autofill only shows a message, and Android 8 can crash when the screen turns under it.
setting secure autofill_service
# Neither success nor failure of `am instrument` says anything about the tests, only its output does.
{ adb shell am instrument -w "$@" "$package.device.test/androidx.test.runner.AndroidJUnitRunner" || true; } | tee "$output"
grep -q '^OK ([1-9]' "$output"
