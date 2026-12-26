#!/usr/bin/env bash
set -eu
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb install -r probe/build/outputs/apk/debug/probe-debug.apk
app=com.videolingo.live.next
adb shell pm grant "$app" android.permission.RECORD_AUDIO
adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
adb shell appops set "$app" SYSTEM_ALERT_WINDOW allow
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
adb shell settings get global airplane_mode_on
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abi
adb logcat -c
adb shell am instrument -w -r "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee instrumentation.txt
adb logcat -d 'VLTEST:I' 'AndroidRuntime:E' '*:S' | tail -80
grep -F 'OK (3 tests)' instrumentation.txt
