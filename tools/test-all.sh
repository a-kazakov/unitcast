#!/usr/bin/env bash
# Runs the checks of one part of ci, or all tests here, and times them with their compilation. Requires GNU timeout.
#
#   tools/test-all.sh                       every test that needs no device, UNITCAST_DEVICE_TESTS=1 adds the others
#   tools/test-all.sh core | app | device   what one machine of ci does; `device` needs a connected device
set -euo pipefail
cd "$(dirname "$0")/.."

device() {
    local status=0 fresh bindings
    fresh=$(mktemp -d)
    # Cargo builds for the host here and for Android in Gradle, each mostly one crate after the other.
    (android/tools/generate-bindings.sh "$fresh" && diff -r android/bindings/generated "$fresh") > "$1" 2>&1 &
    bindings=$!
    (cd android && ./gradlew :bindings:test :rates:test :app:assembleDebug :app:assembleDebugAndroidTest \
        --continue) || status=$?
    # In ci it starts during all of this.
    # shellcheck disable=SC2016
    timeout 120 adb wait-for-device shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done' || return
    (cd android && ./gradlew :app:connectedDebugAndroidTest :device-tests:assembleDebugAndroidTest --continue) || status=$?
    echo "Seconds of each device test:"
    grep -rhoE '<testcase [^>]*' android/app/build/outputs/androidTest-results |
        sed -E 's/.* name="([^"]*)".* time="([^"]*)".*/\2 \1/' | sort -rn || true
    wait "$bindings" || { status=$?; echo "::error::Run android/tools/generate-bindings.sh"; }
    rm -r "$fresh"
    return "$status"
}

suites() {
    local tasks=() cargo="" status=0 gradle
    case "$1" in
        core) cargo=1 ;;
        app) tasks=(detekt lint :app:verifyRoborazziDebug :architecture-tests:test) ;;
        device)
            device "$2"
            return
            ;;
        all)
            cargo=1
            tasks=(test :app:verifyRoborazziDebug)
            [[ ${UNITCAST_DEVICE_TESTS:-} != 1 ]] || tasks+=(:app:connectedDebugAndroidTest)
            ;;
        *) echo "Unknown part $1" >&2; exit 2 ;;
    esac
    if [[ $cargo ]]; then
        node --test .github/tests/*.test.mjs
        # Much of Gradle's work has a single thread, so it runs beside the Rust tests.
        if ((${#tasks[@]})); then
            (cd android && ./gradlew "${tasks[@]}" --continue) > "$2" 2>&1 &
            gradle=$!
        fi
        (cd core && cargo test --workspace --locked --no-fail-fast) || status=$?
        [[ -z ${gradle:-} ]] || wait "$gradle" || status=$?
    else
        (cd android && ./gradlew "${tasks[@]}" --continue) || status=$?
    fi
    return "$status"
}

if [[ ${1:-} == --suites ]]; then
    suites "$2" "$3"
    exit
fi

part=${1:-all}
limit=$((180 + 1800 / $(nproc)))
# ci needs another minute for everything around this, so the warning at half of this limit comes at five minutes.
if [[ $part != all ]]; then limit=$((180 + 1200 / $(nproc))); fi
echo "Running the checks of '$part' with a limit of ${limit}s"
log=$(mktemp)
trap 'rm -f "$log"' EXIT
status=0
timeout --kill-after=10s "$limit" bash tools/test-all.sh --suites "$part" "$log" || status=$?
time=$SECONDS
if [[ -s $log ]]; then
    echo "Output of what ran beside it:"
    cat "$log"
fi
echo "The checks of '$part' took ${time}s"
if ((status == 124 || status == 137)); then
    echo "::error::The checks of '$part' exceeded the ${limit}s limit"
elif ((time * 2 > limit)); then
    slow="The checks of '$part' took ${time}s, more than half of the ${limit}s limit"
    echo "::warning::$slow"
    # CI publishes this as the status `test-time`.
    echo "slow=$slow" >> "${GITHUB_OUTPUT:-/dev/null}"
fi
exit "$status"
