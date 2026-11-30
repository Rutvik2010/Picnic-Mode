# Testing Report — Snapshot

All automated tests, lint checks, and release APK verification were executed after the rename to **Snapshot** against **API 34 (`PicnicMode_API_34` x86_64 emulator running Android 14)** and **Gradle 9.6.0 / AGP 9.5.3 / Kotlin 2.4.20**.

---

## 1. Secret & Git History Audit

**Commands:**
```powershell
git ls-files | Select-String -Pattern "jks|keystore|properties|apk"
git log --all --stat --oneline
git log -p -S "PicnicMode2026" --oneline
git log -p -S "storePassword" --oneline
```
**Observed Output:**
- `git ls-files`: only `gradle.properties` and `gradle/wrapper/gradle-wrapper.properties` matched `properties`; zero `.jks`, `.keystore`, `release-keystore.properties`, `local.properties`, or `.apk` files are tracked.
- `git log -p -S "PicnicMode2026"` returned empty; `git log -p -S "storePassword"` showed only `app/build.gradle.kts` reading `keystoreProperties.getProperty("storePassword")` from the gitignored `release-keystore.properties`.
- `.gitignore` excludes `*.jks`, `*.keystore`, `release-keystore.properties`, `local.properties`, and `app-release.apk`.

---

## 2. Unit Tests, ktlint, Android Lint & Release APK Builds

**Empty-Key Release Guard Verification:**
```powershell
.\gradlew.bat assembleStudentRelease -PTEACHER_PUBLIC_KEY_BASE64="" --no-daemon
```
**Observed Output:**
- **Exit code 1**: `TEACHER_PUBLIC_KEY_BASE64 must not be empty for release builds. Pass -PTEACHER_PUBLIC_KEY_BASE64=<base64> or set it in gradle.properties.`

**Build, Lint & Unit Tests:**
```powershell
.\gradlew.bat ktlintCheck testStudentDebugUnitTest testTeacherDebugUnitTest lintStudentDebug assembleStudentRelease assembleTeacherRelease --no-daemon
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\34.0.0\apksigner.bat" verify --verbose "app-release.apk"
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\34.0.0\apksigner.bat" verify --verbose "app\build\outputs\apk\teacher\release\app-teacher-release.apk"
```
**Observed Output:**
- `BUILD SUCCESSFUL in 3m 2s` (174 actionable tasks: 160 executed, 14 up-to-date).
- `ktlintCheck`: **PASSED** (0 violations).
- `testStudentDebugUnitTest` & `testTeacherDebugUnitTest`: **PASSED** (`PicnicCryptoTest`, `QrPayloadTest`, `SessionPolicyTest`, `ActivationIntentHookTest`).
- `lintStudentDebug`, `lintVitalStudentRelease`, `lintVitalTeacherRelease`: **PASSED** (0 errors).
- `apksigner verify`: **Verifies** (`APK Signature Scheme v2: true`) for both `app-release.apk` (`studentRelease`) and `app-teacher-release.apk` (`teacherRelease`).

---

## 3. Instrumented & UI Tests (`connectedStudentDebugAndroidTest` & `connectedTeacherDebugAndroidTest`)

**Commands:**
```powershell
.\gradlew.bat connectedStudentDebugAndroidTest --no-daemon
.\gradlew.bat connectedTeacherDebugAndroidTest --no-daemon
```
**Observed Output (`student` flavor — `flavors/student/TEST-PicnicMode_API_34(AVD) - 14.xml`):**
- `tests="8" failures="0" errors="0" skipped="1"` (`teacherFlavorShowsPublicKeyRejectsWeakCodeAndGeneratesQr` skipped via `assumeTrue(BuildConfig.IS_TEACHER_FLAVOR)`):
  - `studentReleaseIgnoresAnyOtherKeyAndRejectsOverride`: passed (`2.415s`)
  - `studentFlavorHasNoTeacherEntryPointAndCompletesOnboarding`: passed (`1.811s`)
  - `challengeResponseHappyPathAndReplayRejection`: passed (`1.500s`)
  - `rejectsForgedTamperedExpiredAndReplayedQr`: passed (`1.392s`)
  - `studentActivationHomeButtonsWrongCodeAndUnlock`: passed (`15.876s`)
  - `releaseModeIgnoresDebugActivationIntentExtras`: passed (`1.175s`)
  - `autoUnlockAtEndTime`: passed (`3.891s`)

**Observed Output (`teacher` flavor — `flavors/teacher/TEST-PicnicMode_API_34(AVD) - 14.xml`):**
- `BUILD SUCCESSFUL in 53s` (`tests="8" failures="0" errors="0" skipped="3"` student-only UI tests skipped via `assumeFalse(BuildConfig.IS_TEACHER_FLAVOR)`):
  - `teacherFlavorShowsPublicKeyRejectsWeakCodeAndGeneratesQr`: passed
  - `studentReleaseIgnoresAnyOtherKeyAndRejectsOverride`: passed
  - `challengeResponseHappyPathAndReplayRejection`: passed
  - `rejectsForgedTamperedExpiredAndReplayedQr`: passed
  - `releaseModeIgnoresDebugActivationIntentExtras`: passed

### Release Build Debug-Hook Rejection Verification (API 34 Emulator)
```powershell
adb -s emulator-5554 install -r "app-release.apk"
adb -s emulator-5554 shell am start -n com.picnicmode.app/.ui.MainActivity --es extra_pub_key_base64 <pub> --es extra_qr_base64 <qr>
adb -s emulator-5554 shell dumpsys activity services com.picnicmode.app | Select-String "PicnicForegroundService"
```
**Observed Output:**
- `Release PicnicForegroundService after debug extras: ''` (release build ignored `extra_qr_base64` / `extra_pub_key_base64` because `BuildConfig.DEBUG == false`).

---

## 4. ADB Emulator Verification

### 4a. Release APK Install, Default Home Launcher (Layer 2) & Accessibility Registration
**Commands:**
```powershell
adb install -r "app-release.apk"
adb shell cmd role add-role-holder android.app.role.HOME com.picnicmode.app
adb shell cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN
adb shell settings put secure enabled_accessibility_services com.picnicmode.app/com.picnicmode.app.lock.PicnicAccessibilityService
adb shell settings put secure accessibility_enabled 1
adb shell input keyevent 3
adb shell dumpsys activity activities | Select-String "topResumedActivity" | Select-Object -First 2
```
**Observed Output:**
- `Performing Streamed Install` → `Success`
- `resolve-activity`: `priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true` → `com.picnicmode.app/.ui.MainActivity`
- `input keyevent 3` (HOME): `topResumedActivity=ActivityRecord{7fad8b6 u0 com.picnicmode.app/.ui.MainActivity t17}`

### 4b. Layer 1 (Device Owner Lock Task) — **UNVERIFIED**
**Commands:**
```powershell
adb shell dpm set-device-owner com.picnicmode.app/.lock.PicnicDeviceAdminReceiver
adb shell dpm remove-active-admin com.picnicmode.app/.lock.PicnicDeviceAdminReceiver
```
**Observed Output:**
- `dpm set-device-owner` → `Success: Device owner set to package com.picnicmode.app/.lock.PicnicDeviceAdminReceiver` (exit code 0).
- `dpm remove-active-admin` → **Exit code 1**: `java.lang.SecurityException: Attempt to remove non-test admin ComponentInfo{com.picnicmode.app/com.picnicmode.app.lock.PicnicDeviceAdminReceiver} 0`.
- Full Lock Task (`startLockTask()` with Device Owner active, status bar/keyguard disable) was **not** exercised end-to-end; therefore **Layer 1 is marked UNVERIFIED**.

### 4c. Watchdog Bounce & Reboot Resume (`studentDebug` on API 34) — **PASSED**

**1. Install `app-student-debug.apk`, enable AccessibilityService, and set Default Home:**
```powershell
adb -s emulator-5554 install -r "app\build\outputs\apk\student\debug\app-student-debug.apk"
adb -s emulator-5554 shell settings put secure enabled_accessibility_services com.picnicmode.app/com.picnicmode.app.lock.PicnicAccessibilityService
adb -s emulator-5554 shell settings put secure accessibility_enabled 1
adb -s emulator-5554 shell cmd role add-role-holder android.app.role.HOME com.picnicmode.app
```

**2. Start a 5-minute ECDSA-signed session via debug intent hook (`extra_pub_key_base64` + `extra_qr_base64`):**
```powershell
adb -s emulator-5554 shell am start -n com.picnicmode.app/.ui.MainActivity --es extra_pub_key_base64 <pub> --es extra_qr_base64 <qr>
adb -s emulator-5554 shell dumpsys activity services com.picnicmode.app | Select-String "ServiceRecord|isForeground"
```
**Observed Output:**
```text
  * ServiceRecord{f000f52 u0 com.picnicmode.app/.lock.PicnicAccessibilityService}
  * ServiceRecord{c95e83d u0 com.picnicmode.app/.lock.PicnicForegroundService}
    isForeground=true foregroundId=1001 types=40000000
```

**3. Watchdog Bounce (Settings & Chrome):**
```powershell
adb -s emulator-5554 shell am start -n com.android.settings/.Settings
Start-Sleep -Seconds 3
adb -s emulator-5554 shell dumpsys activity activities | Select-String "topResumedActivity"

adb -s emulator-5554 shell am start -n com.android.chrome/com.google.android.apps.chrome.Main
Start-Sleep -Seconds 3
adb -s emulator-5554 shell dumpsys activity activities | Select-String "topResumedActivity"
```
**Observed Output:**
```text
    topResumedActivity=ActivityRecord{11786ce u0 com.picnicmode.app/.ui.MainActivity t166}
    topResumedActivity=ActivityRecord{11786ce u0 com.picnicmode.app/.ui.MainActivity t166}
```

**4. Mid-Session `adb reboot` Resume:**
```powershell
adb -s emulator-5554 reboot
adb -s emulator-5554 wait-for-device
# (after sys.boot_completed == 1)
adb -s emulator-5554 shell dumpsys activity services com.picnicmode.app | Select-String "ServiceRecord|isForeground"
adb -s emulator-5554 shell dumpsys activity activities | Select-String "topResumedActivity"
adb -s emulator-5554 shell uiautomator dump /sdcard/ui.xml
adb -s emulator-5554 shell cat /sdcard/ui.xml | Select-String -Pattern "Snapshot|0[0-9]:[0-9]{2}" -AllMatches
```
**Observed Output:**
```text
  * ServiceRecord{280b6ad u0 com.picnicmode.app/.lock.PicnicAccessibilityService}
  * ServiceRecord{deec0e4 u0 com.picnicmode.app/.lock.PicnicForegroundService}
    isForeground=true foregroundId=1001 types=40000000
      topResumedActivity=ActivityRecord{ac59892 u0 com.picnicmode.app/.ui.MainActivity t163}
Snapshot
03:42
```
Session, foreground service, accessibility watchdog, and accurate remaining countdown (`03:42`) all resumed automatically after reboot.

---

## 5. What Could NOT Be Tested Without a Physical Device

- **Live CameraX QR Scanning:** The emulator has no physical rear camera pointed at a printed QR sheet; the `QrGenerator` → `Bitmap` → `QrDecoder` (ZXing) pipeline was verified instead.
- **OEM Battery Killers & Lock Screen:** Samsung One UI, Xiaomi MIUI/HyperOS, Oppo ColorOS, and Vivo Funtouch background restrictions cannot be reproduced on AOSP/Google APIs emulators.
- **Physical Emergency Dialer & Hardware Power/Volume/Safe-Mode Keys:** Carrier emergency calling and OEM-specific hardware key combinations require a real SIM/device.
- **Installed Third-Party Music Apps:** Spotify, Apple Music, YouTube Music, and Amazon Music are not preinstalled on the API 34 emulator.

---

## 6. Real-Phone Human Test Checklist

- [ ] Install `app-release.apk` via Unknown Sources on a real Android phone.
- [ ] Complete onboarding: Camera, Notifications, Accessibility Service, Usage Access, Default Home, Battery Optimization.
- [ ] Generate a QR on the Teacher phone and scan it live with the Student phone's CameraX scanner.
- [ ] Tap **Camera** (take 2 photos), **Gallery**, and **Music** (verify your chosen music app opens).
- [ ] Try pressing **Home**, **Recents**, or opening **Settings** and confirm Snapshot bounces you back.
- [ ] Reboot the phone mid-session and confirm Snapshot restarts automatically.
- [ ] Enter the wrong school code 5 times and confirm the 1-minute lockout activates.
- [ ] Unlock with the real school code and verify the Session Report shows duration, bounces, and `photosTakenCount >= 2`.
