#!/usr/bin/env bash
# All suites with a disposable device on the Linux CI runner.
set -euo pipefail
# Exercise native handle lifetimes on the oldest supported ART runtime.
android/tools/start-emulator.sh 'system-images;android-26;google_apis;x86_64' ''
export PATH="$ANDROID_HOME/platform-tools:$PATH"
UNITCAST_DEVICE_TESTS=1 tools/test-all.sh
