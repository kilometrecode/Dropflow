#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
assets=app/src/androidTest/assets
ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=160x90:rate=10 -t 1 -c:v libx264 -f mpegts "$assets/video.ts"
ffmpeg -loglevel error -y -f lavfi -i anullsrc=r=48000:cl=stereo -t 1 -c:a aac -f adts "$assets/audio.aac"
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --max-workers=4 -PmediaTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
result=$(adb shell am instrument -w org.cdl.mobile.mediatest.test/org.cdl.mobile.MediaTest)
echo "$result"
grep -q '^INSTRUMENTATION_RESULT: verified=' <<<"$result"
