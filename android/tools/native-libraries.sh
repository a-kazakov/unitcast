#!/usr/bin/env bash
# Build the same optimized core for debug and release. Screen tests use no native libraries.
set -euo pipefail
out=${1:?provide the output directory}
ndk=${2:?provide the Android NDK directory}
cd "$(dirname "$0")/../../core"
case "$(uname -s)" in
    Linux) host=linux-x86_64 ;;
    Darwin) host=darwin-x86_64 ;;
    *) echo "Build Android libraries on Linux or macOS" >&2; exit 1 ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
build() {
    local abi=$1 target=$2 clang=$3
    local linker="$bin/${clang}26-clang"
    if [[ ! -x "$linker" ]]; then
        echo "Missing $linker. Install the Android NDK version specified by the app." >&2
        exit 1
    fi
    local variable
    variable=$(printf '%s' "$target" | tr '[:lower:]-' '[:upper:]_')
    # The lines stay in the file under target/, which every release publishes for crash reports.
    env "CARGO_TARGET_${variable}_LINKER=$linker" \
        CARGO_PROFILE_RELEASE_DEBUG=line-tables-only CARGO_PROFILE_RELEASE_STRIP=none \
        cargo rustc --locked --release --target "$target" -p unitcast-bindings --lib --crate-type cdylib \
        -- -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,--build-id
    mkdir -p "$out/$abi"
    "$bin/llvm-strip" --strip-unneeded -o "$out/$abi/libunitcast_bindings.so" \
        "${CARGO_TARGET_DIR:-target}/$target/release/libunitcast_bindings.so"
}
build arm64-v8a aarch64-linux-android aarch64-linux-android
build armeabi-v7a armv7-linux-androideabi armv7a-linux-androideabi
build x86_64 x86_64-linux-android x86_64-linux-android
build x86 i686-linux-android i686-linux-android
