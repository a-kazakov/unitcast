#!/usr/bin/env bash
# Time the suites together, including test compilation. Requires GNU timeout.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ${1:-} == --suites ]]; then
    node --test .github/tests/*.test.mjs
    (cd core && cargo test --workspace --locked --no-fail-fast)
    cd android
    ./gradlew test :app:verifyRoborazziDebug --continue
    if [[ ${UNITCAST_DEVICE_TESTS:-} == 1 ]]; then
        ./gradlew :app:connectedDebugAndroidTest
    fi
    exit
fi
cores=$(nproc)
limit=$((180 + 1800 / cores))
echo "Running all tests on $cores CPUs with a limit of ${limit}s"
status=0
timeout --kill-after=10s "$limit" bash tools/test-all.sh --suites || status=$?
echo "Tests took ${SECONDS}s"
if ((status == 124 || status == 137)); then
    echo "::error::Tests exceeded the ${limit}s limit"
elif ((SECONDS * 2 > limit)); then
    echo "::warning::Tests took more than half of the ${limit}s limit"
fi
exit "$status"
