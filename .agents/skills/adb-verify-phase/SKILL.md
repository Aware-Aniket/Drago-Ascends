---
name: adb-verify-phase
description: Compiles the Android debug APK, runs unit tests, checks connected POCO F6 via ADB (supporting Second Space user targeting and adb reverse for the local laptop Ollama server), installs the APK, and captures filtered logcat diagnostics for manual phase verification.
---

# ADB Phase Build & Device Verification Skill

Execute these steps whenever asked to verify a completed implementation phase:

1. Run unit tests and debug assembly:
   `./gradlew testDebugUnitTest assembleDebug`
   - If compilation or tests fail, diagnose and fix errors immediately before reporting completion.

2. Check ADB device connectivity and target Android user (First Space vs Second Space):
   - `adb devices -l`
   - Confirm one physical device is in `device` state (`POCO F6` / `peridot_in`). If none is connected, report the exact APK path (`app/build/outputs/apk/debug/app-debug.apk`) and stop cleanly.
   - Check users on the phone: `adb shell pm list users` and `adb shell am get-current-user`
   - On this POCO F6, Second Space is `UserInfo{10:security space:...}` (ID `10`). Always verify/target `--user 10` (or the active non-zero secondary space ID) rather than `--user 0` so the personal First Space remains untouched.

3. Forward Laptop AI Server port over USB (if using local Ollama server):
   - `adb reverse tcp:11434 tcp:11434`

4. Install the debug APK over the existing build for the target user:
   - `adb install -r --user <id> app/build/outputs/apk/debug/app-debug.apk`

5. Verify runtime process health & memory:
   - Launch main activity: `adb shell am start --user <id> -n com.skydive.mobileuse/.MainActivity`
   - Capture filtered crash and diagnostic logs:
     `adb logcat -d -s MobileUse:D AccessibilityCore:D MediaProj:D LocalServerBrain:D LiteRtBrain:D GeminiLive:D SafetyGate:D AndroidRuntime:E`
   - Capture RSS memory snapshot if process is running:
     `adb shell dumpsys meminfo com.skydive.mobileuse`

6. Report unit test pass/fail counts, APK build status, target user ID, and the exact manual test checklist for the developer to verify on-device.
