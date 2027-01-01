#!/usr/bin/env bash
# Run only on the disposable CI emulator. Exercise the shrunk APK using
# its launcher and keyboard so the test cannot keep binding classes alive.
set -euo pipefail
apk=${1:?Supply the unsigned release APK}
package=net.akazakov.unitcast
temporary=$(mktemp -d)
layout=/data/local/tmp/unitcast-release.xml
trap 'rm -rf "$temporary"' EXIT
STORE_PASSWORD=$(openssl rand -hex 24)
export STORE_PASSWORD
keytool -genkeypair -keystore "$temporary/key.p12" -storepass:env STORE_PASSWORD \
    -alias test -dname CN=Unitcast -keyalg RSA -validity 1
"$ANDROID_HOME/build-tools/36.0.0/apksigner" sign --ks "$temporary/key.p12" \
    --ks-pass env:STORE_PASSWORD --out "$temporary/test.apk" "$apk"
adb install --no-incremental "$temporary/test.apk"
trap 'adb uninstall "$package"; adb shell rm -f "$layout"; rm -rf "$temporary"' EXIT
adb shell am start -W "$package/.MainActivity"

wait_for_view() {
    for _ in {1..8}; do
        adb shell uiautomator dump "$layout" >/dev/null || continue
        adb exec-out cat "$layout" > "$temporary/ui.xml"
        if grep -Eq "$1" "$temporary/ui.xml"; then return; fi
        sleep 1
    done
    echo "::error::The release app did not show $1"
    cat "$temporary/ui.xml"
    exit 1
}

wait_for_view 'class="android.widget.EditText"'
adb shell input text 123+4
wait_for_view '(text|content-desc)="127"'
