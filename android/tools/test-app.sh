#!/usr/bin/env bash
# Runs the device tests of :app on the connected device and says how many seconds each one takes. Gradle does the same
# with `connectedDebugAndroidTest`, but needs half a minute more. Removes the debug app from the device, with its data.
#
#   android/tools/test-app.sh [arguments of `am instrument`]
set -euo pipefail
cd "$(dirname "$0")/../app/build/outputs/apk"
package=net.akazakov.unitcast.debug
output=$(mktemp)
remove() {
    adb uninstall "$package" || true
    adb uninstall "$package.test" || true
} > /dev/null 2>&1
trap 'remove; rm -f "$output"' EXIT
# The device of ci is new, and its package manager is slow at first.
[[ ${CI:-} ]] || remove
adb install debug/app-debug.apk
adb install androidTest/debug/app-debug-androidTest.apk
echo "Installed after ${SECONDS}s"
{ adb shell am instrument -w -r "$@" "$package.test/net.akazakov.unitcast.ModelRunner" || true; } | stdbuf -oL tr -d '\r' > "$output" &
running=$!
# Each test has the status 1 at its start and another one at its end.
tail -n +1 -f --pid="$running" "$output" | while IFS= read -r line; do
    case "$line" in
        "INSTRUMENTATION_STATUS: test="*) name=${line#*test=} ;;
        "INSTRUMENTATION_STATUS_CODE: 1") start=${EPOCHREALTIME/./} ;;
        "INSTRUMENTATION_STATUS_CODE: "*)
            printf '%6d ms  %s%s\n' $(((${EPOCHREALTIME/./} - start) / 1000)) "$name" \
                "$([[ $line == *": 0" ]] || echo "  FAILED")"
            ;;
    esac
done
wait "$running"
# Neither success nor failure of `am instrument` says anything about the tests, only its output does.
if ! grep '^OK ([1-9]' "$output"; then
    grep -v '^INSTRUMENTATION_STATUS: \(class\|current\|id\|numtests\|test\|stream\)=\|^INSTRUMENTATION_STATUS_CODE' "$output"
    adb logcat -d -t 400 '*:E'
    exit 1
fi
