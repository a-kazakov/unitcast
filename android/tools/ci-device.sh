#!/usr/bin/env bash
# A disposable device on the Linux CI runner. Nothing is installed on a developer's device.
set -euo pipefail
sudo chgrp "$(id -gn)" /dev/kvm
# Exercise native handle lifetimes on the oldest supported ART runtime.
image='system-images;android-26;google_apis;x86_64'
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
"$tools/sdkmanager" --install platform-tools emulator "$image"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
adb start-server
"$tools/avdmanager" create avd --name unitcast --package "$image" --path "$ANDROID_AVD_HOME/unitcast.avd" <<< no
"$ANDROID_HOME/emulator/emulator" -list-avds | grep -Fx unitcast
"$ANDROID_HOME/emulator/emulator" -avd unitcast -no-window -no-snapshot -no-audio -no-boot-anim -gpu swiftshader_indirect &
timeout 180 adb wait-for-device
timeout 180 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
UNITCAST_DEVICE_TESTS=1 UNITCAST_RELEASE_APK=android/app/build/outputs/apk/release/app-release-unsigned.apk tools/test-all.sh
