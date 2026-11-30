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
- `BUILD SUCCESSFUL in 1m 30s` (93 actionable tasks: 52 executed, 41 up-to-date).
- `ktlintCheck`: **PASSED** (0 violations).
- `testDebugUnitTest`: **PASSED** (`PicnicCryptoTest`, `QrPayloadTest`, `SessionPolicyTest`).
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
- `BUILD SUCCESSFUL in 46s`
- `<testsuites tests="5" failures="0" errors="0" skipped="0">` on `emulator-5554` (`PicnicMode_API_34(AVD) - 14`):
  - `rejectsTamperedExpiredAndReplayedQr`: passed (`7.521s`)
  - `teacherGeneratesSignedQrPasses`: passed (`5.690s`)
  - `studentActivationHomeButtonsWrongCodeAndUnlock`: passed (`6.395s`)
  - `autoUnlockAtEndTime`: passed (`3.767s`)
  - `onboardingAndRoleSelectionFlow`: passed (`1.723s`)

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

### 4c. Watchdog Bounce & Reboot Resume — **Not Tested via ADB**
- **Watchdog bounce (`am start -n com.android.settings/.Settings` during an active session):** **not tested** via raw ADB on `app-release.apk` (requires scanning a live QR to activate a session first).
- **Reboot resume (`adb reboot` during an active session):** **not tested** via raw ADB on `app-release.apk` (requires an active session prior to reboot).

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
