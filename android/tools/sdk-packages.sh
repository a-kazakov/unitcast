#!/usr/bin/env bash
# Installs the packages of the Android SDK that are missing, such as `platforms;android-37.2`. sdkmanager can
# spend more than a minute on packages that are already there.
set -euo pipefail
missing=()
for package in "$@"; do
    [[ -f "$ANDROID_HOME/${package//;//}/package.xml" ]] || missing+=("$package")
done
((${#missing[@]})) || exit 0
echo "Installing ${missing[*]}"
manager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
# It asks for the licences of these packages only, and a repeated answer ends with a closed pipe.
{ yes || true; } 2> /dev/null | "$manager" --install "${missing[@]}" > /dev/null
