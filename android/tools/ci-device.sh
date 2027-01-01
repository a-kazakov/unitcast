#!/usr/bin/env bash
# A disposable device on the Linux CI runner. Nothing is installed on a developer's device.
set -euo pipefail
sudo chgrp "$(id -gn)" /dev/kvm
image='system-images;android-36;google_apis;x86_64'
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
"$tools/sdkmanager" --install emulator "$image"
echo no | "$tools/avdmanager" create avd --name unitcast --package "$image"
"$ANDROID_HOME/emulator/emulator" -avd unitcast -no-window -no-snapshot -no-audio -no-boot-anim -gpu swiftshader_indirect &
timeout 180 adb wait-for-device
timeout 180 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
UNITCAST_DEVICE_TESTS=1 tools/test-all.sh
