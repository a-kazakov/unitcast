#!/usr/bin/env bash
# Starts a disposable device on a Linux CI runner and waits until it can be used. Never run it on a
# developer's computer: it installs packages and creates a device named unitcast.
#
#   android/tools/start-emulator.sh <system image> <model, or "" for the default> [arguments of the emulator]
set -euo pipefail
image=${1:?Supply the package of the system image}
model=${2?Supply the model of the device}
shift 2
sudo chgrp "$(id -gn)" /dev/kvm
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
"$(dirname "$0")/sdk-packages.sh" platform-tools emulator "$image"
echo "The packages were there after ${SECONDS}s"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
adb start-server
"$tools/avdmanager" create avd --name unitcast --package "$image" ${model:+--device "$model"} \
    --path "$ANDROID_AVD_HOME/unitcast.avd" <<< no
"$ANDROID_HOME/emulator/emulator" -list-avds | grep -Fx unitcast
"$ANDROID_HOME/emulator/emulator" -avd unitcast -no-window -no-snapshot -no-audio -no-boot-anim \
    -gpu swiftshader_indirect "$@" > emulator.log 2>&1 &
timeout 180 adb wait-for-device
timeout 240 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
echo "The device was ready after ${SECONDS}s"
