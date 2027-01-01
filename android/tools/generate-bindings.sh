#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../core"
cargo rustc --locked -p unitcast-bindings --lib --crate-type cdylib
case "$(uname -s)" in
    Darwin) library=libunitcast_bindings.dylib ;;
    Linux) library=libunitcast_bindings.so ;;
    *) echo "Generate bindings on Linux or macOS" >&2; exit 1 ;;
esac
cargo run --locked -p unitcast-bindings --features generator --bin generate-bindings -- \
    generate --metadata-no-deps --no-format -l kotlin -o ../android/bindings/generated "target/debug/$library"
