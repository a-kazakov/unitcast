#!/usr/bin/env bash
# Time the suites together, including test compilation. Requires GNU timeout.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ${1:-} == --suites ]]; then
    node --test .github/tests/*.test.mjs
    tasks=(test :app:verifyRoborazziDebug)
    if [[ ${UNITCAST_DEVICE_TESTS:-} == 1 ]]; then
        tasks+=(:app:connectedDebugAndroidTest)
    fi
    # Much of Gradle's work has a single thread, so it runs beside the Rust tests.
    (cd android && ./gradlew "${tasks[@]}" --continue) > "$2" 2>&1 &
    gradle=$!
    status=0
    (cd core && cargo test --workspace --locked --no-fail-fast) || status=$?
    wait "$gradle" || status=$?
    if [[ $status == 0 && ${UNITCAST_DEVICE_TESTS:-} == 1 && -n ${UNITCAST_RELEASE_APK:-} ]]; then
        android/tools/check-release.sh "$UNITCAST_RELEASE_APK"
    fi
    exit "$status"
fi
cores=$(nproc)
limit=$((180 + 1800 / cores))
echo "Running all tests on $cores CPUs with a limit of ${limit}s"
log=$(mktemp)
trap 'rm -f "$log"' EXIT
status=0
timeout --kill-after=10s "$limit" bash tools/test-all.sh --suites "$log" || status=$?
time=$SECONDS
echo "Output of Gradle:"
cat "$log"
echo "Tests took ${time}s"
if ((status == 124 || status == 137)); then
    echo "::error::Tests exceeded the ${limit}s limit"
elif ((time * 2 > limit)); then
    slow="Tests took ${time}s, more than half of the ${limit}s limit"
    echo "::warning::$slow"
    # CI publishes this as the status `test-time`.
    echo "slow=$slow" >> "${GITHUB_OUTPUT:-/dev/null}"
fi
exit "$status"
