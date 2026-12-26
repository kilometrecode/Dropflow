#!/bin/sh
set -eu
cd "$(dirname "$0")"
adb="${ANDROID_HOME:-/opt/android-sdk}/platform-tools/adb"
if [ ! -x "$adb" ]; then adb=adb; fi
"$adb" devices -l
"$adb" -d install -r CDL-Direct-debug.apk
"$adb" -d shell am start -W -n org.cdl.mobile.direct/org.cdl.mobile.MainActivity
