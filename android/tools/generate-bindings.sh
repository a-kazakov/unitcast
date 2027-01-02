#!/usr/bin/env bash
# Writes the Kotlin bindings of the engine.
#
#   android/tools/generate-bindings.sh [absolute path of another output directory]
set -euo pipefail
cd "$(dirname "$0")/../../core"
out=${1:-../android/bindings/generated}
cargo rustc --locked -p unitcast-bindings --features generator --lib --crate-type cdylib
case "$(uname -s)" in
    Darwin) library=libunitcast_bindings.dylib ;;
    Linux) library=libunitcast_bindings.so ;;
    *) echo "Generate bindings on Linux or macOS" >&2; exit 1 ;;
esac
cargo run --locked -p unitcast-bindings --features generator --bin generate-bindings -- \
    generate --metadata-no-deps --no-format -l kotlin -o "$out" "target/debug/$library"
