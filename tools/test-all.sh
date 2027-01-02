#!/usr/bin/env bash
# Runs the checks of one part of ci, or all tests here, and times them with their compilation. Requires GNU timeout.
#
#   tools/test-all.sh                       every test that needs no device, UNITCAST_DEVICE_TESTS=1 adds the others
#   tools/test-all.sh core | app | device   what one machine of ci does; `device` needs a connected device
set -euo pipefail
cd "$(dirname "$0")/.."

# Cargo starts one test program after the other, and none of them keeps every processor busy until its end. Here all
# start at once. Each one has to write down that it has passed.
core() (
    set +e
    results=$(mktemp -d)
    cd core && cargo test --workspace --locked --no-run || exit 1
    cargo test --workspace --locked --no-run --message-format=json 2> /dev/null |
        jq -r 'select(.executable and .profile.test)
            | [.executable, .target.src_path, (.manifest_path | rtrimstr("/Cargo.toml"))] | @tsv' > "$results/list"
    count=0
    while IFS=$'\t' read -r program source folder; do
        count=$((count + 1))
        (cd "$folder" && "$program" && touch "$results/$count.passed") > "$results/$count.log" 2>&1 &
        sources[count]=$source
    done < "$results/list"
    wait
    for ((i = 1; i <= count; i++)); do
        echo "== ${sources[i]#"$PWD/"}"
        cat "$results/$i.log"
    done
    cargo test --workspace --locked --doc || exit 1
    passed=$(find "$results" -name '*.passed' | wc -l)
    echo "$passed of $count test programs have passed"
    rm -r "$results"
    ((count > 0 && passed == count))
)

device() {
    local status=0 fresh bindings booted
    fresh=$(mktemp -d)
    # In ci it starts during all of this.
    # shellcheck disable=SC2016
    (timeout 300 adb wait-for-device shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done' &&
        echo "The device was ready after ${SECONDS}s") &
    booted=$!
    # Cargo builds for the host here and for Android in Gradle, each mostly one crate after the other.
    (android/tools/generate-bindings.sh "$fresh" && diff -r android/bindings/generated "$fresh") > "$1" 2>&1 &
    bindings=$!
    (cd android && ./gradlew :bindings:test :rates:test :app:assembleDebug :app:assembleDebugAndroidTest \
        --continue) || status=$?
    wait "$booted" || return
    android/tools/test-app.sh || status=$?
    wait "$bindings" || { status=$?; echo "::error::Run android/tools/generate-bindings.sh"; }
    rm -r "$fresh"
    return "$status"
}

suites() {
    local tasks=() cargo="" status=0 gradle
    case "$1" in
        core)
            node --test .github/tests/*.test.mjs || status=$?
            core || status=$?
            return "$status"
            ;;
        app) tasks=(detekt lint :app:verifyRoborazziDebug :architecture-tests:test
            :device-tests:compileDebugAndroidTestKotlin) ;;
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
