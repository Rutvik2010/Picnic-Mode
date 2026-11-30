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

## 2. Unit Tests, ktlint, Android Lint & Release APK Build

**Command:**
```powershell
.\gradlew.bat ktlintCheck testDebugUnitTest lintDebug assembleRelease --no-daemon
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\34.0.0\apksigner.bat" verify --verbose --print-certs "app-release.apk"
```
**Observed Output:**
- `BUILD SUCCESSFUL in 1m 32s` (93 actionable tasks: 29 executed, 64 up-to-date).
- `ktlintCheck`: **PASSED** (0 violations).
- `testDebugUnitTest`: **PASSED** (`PicnicCryptoTest`, `QrPayloadTest`, `SessionPolicyTest`, `ActivationIntentHookTest`).
- `lintDebug` & `lintVitalRelease`: **PASSED** (0 errors).
- `apksigner verify`:
  - `Verifies`
  - `Verified using v2 scheme (APK Signature Scheme v2): true`
  - `Signer #1 certificate SHA-256 digest: 31bc5c0872d1d5ae931c2100a593416e7dcb5d6653b345c32826a51daa09d97e`

---

## 3. Instrumented & UI Tests (`connectedDebugAndroidTest`)

**Command:**
```powershell
.\gradlew.bat connectedDebugAndroidTest --no-daemon
```
**Observed Output (`app/build/outputs/androidTest-results/connected/debug/TEST-emulator-5554-app-.xml`):**
- `BUILD SUCCESSFUL in 59s`
- `<testsuites tests="6" failures="0" errors="0" skipped="0">` on `emulator-5554` (`PicnicMode_API_34(AVD) - 14`):
  - `rejectsTamperedExpiredAndReplayedQr`: passed (`6.900s`)
  - `teacherGeneratesSignedQrPasses`: passed (`5.356s`)
  - `studentActivationHomeButtonsWrongCodeAndUnlock`: passed (`6.068s`)
  - `releaseModeIgnoresDebugActivationIntentExtras`: passed (`1.049s`)
  - `autoUnlockAtEndTime`: passed (`3.718s`)
  - `onboardingAndRoleSelectionFlow`: passed (`1.597s`)

### Release Build Debug-Hook Rejection Verification (API 34 Emulator)
```powershell
adb install -r "app-release.apk"
adb shell am start -n com.picnicmode.app/.ui.MainActivity --es extra_school_code PICNIC-2026 --es extra_qr_base64 <base64_signed_qr>
adb shell dumpsys activity services com.picnicmode.app | Select-String "PicnicForegroundService"
```
**Observed Output:**
- `PicnicForegroundService in release after intent extras: ''` (release build ignored `extra_qr_base64` / `extra_school_code` because `BuildConfig.DEBUG == false`).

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

### 4c. Watchdog Bounce, Allowed Apps & Reboot Resume (Release APK on API 34) — **PASSED**

**1. Install release APK, enable AccessibilityService, and set Default Home:**
```powershell
adb install -r "app-release.apk"
adb shell settings put secure enabled_accessibility_services com.picnicmode.app/com.picnicmode.app.lock.PicnicAccessibilityService
adb shell settings put secure accessibility_enabled 1
adb shell cmd role add-role-holder android.app.role.HOME com.picnicmode.app
```
- `Performing Streamed Install` → `Success`

**2. Start a 5-minute session via signed QR intent (`extra_school_code` + `extra_qr_base64`):**
```powershell
adb shell am start -n com.picnicmode.app/.ui.MainActivity --es extra_school_code PICNIC-2026 --es extra_qr_base64 <base64_signed_qr>
adb shell dumpsys activity services com.picnicmode.app | Select-String "ServiceRecord|isForeground"
```
**Observed Output:**
```text
  * ServiceRecord{350f51b u0 com.picnicmode.app/.lock.PicnicAccessibilityService}
  * ServiceRecord{1637455 u0 com.picnicmode.app/.lock.PicnicForegroundService}
    isForeground=true foregroundId=1001 types=40000000
```

**3. Watchdog Bounce (Settings & Chrome):**
```powershell
adb shell am start -n com.android.settings/.Settings
Start-Sleep -Seconds 2
adb shell dumpsys activity activities | Select-String "mResumedActivity|topResumedActivity"

adb shell am start -n com.android.chrome/com.google.android.apps.chrome.Main
Start-Sleep -Seconds 2
adb shell dumpsys activity activities | Select-String "mResumedActivity|topResumedActivity"
```
**Observed Output:**
```text
Starting: Intent { cmp=com.android.settings/.Settings }
    topResumedActivity=ActivityRecord{d3e05ab u0 com.picnicmode.app/.ui.MainActivity t7}

Starting: Intent { cmp=com.android.chrome/com.google.android.apps.chrome.Main }
    topResumedActivity=ActivityRecord{d3e05ab u0 com.picnicmode.app/.ui.MainActivity t7}
```
Both non-allowed apps were bounced back to `com.picnicmode.app/.ui.MainActivity`.

**4. Allowed Apps NOT Bounced (Camera, Gallery, Music):**
```powershell
adb shell am start -a android.media.action.IMAGE_CAPTURE
Start-Sleep -Seconds 2
adb shell dumpsys activity activities | Select-String "topResumedActivity"

adb shell monkey -p com.google.android.apps.photos -c android.intent.category.LAUNCHER 1
Start-Sleep -Seconds 2
adb shell dumpsys activity activities | Select-String "topResumedActivity"

adb shell monkey -p com.google.android.apps.youtube.music -c android.intent.category.LAUNCHER 1
Start-Sleep -Seconds 2
adb shell dumpsys activity activities | Select-String "topResumedActivity"
```
**Observed Output:**
```text
    topResumedActivity=ActivityRecord{8ab8f74 u0 com.android.camera2/com.android.camera.CaptureActivity t10}
    topResumedActivity=ActivityRecord{306a2b5 u0 com.google.android.apps.photos/.home.HomeActivity t11}
    topResumedActivity=ActivityRecord{dbad8dd u0 com.google.android.apps.youtube.music/.activities.MusicActivity t12}
```
None of the 3 allowed apps were bounced.

**5. Mid-Session `adb reboot` Resume:**
```powershell
adb reboot
adb wait-for-device
# (after sys.boot_completed == 1)
adb shell dumpsys activity services com.picnicmode.app | Select-String "ServiceRecord|isForeground|foregroundNoti"
adb shell dumpsys activity activities | Select-String "topResumedActivity"
adb shell uiautomator dump /sdcard/ui.xml
adb shell cat /sdcard/ui.xml | Select-String -Pattern "Snapshot|0[0-9]:[0-9]{2}" -AllMatches
```
**Observed Output:**
```text
  * ServiceRecord{96a9c09 u0 com.picnicmode.app/.lock.PicnicAccessibilityService}
  * ServiceRecord{1ef7c55 u0 com.picnicmode.app/.lock.PicnicForegroundService}
    isForeground=true foregroundId=1001 types=40000000
      topResumedActivity=ActivityRecord{8fce22f u0 com.picnicmode.app/.ui.MainActivity t13}
Snapshot
03:48
```
Session, foreground service, accessibility watchdog, and accurate remaining countdown (`03:48`) all resumed automatically after reboot.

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
