# Testing Report — Picnic Mode

All automated tests, lint checks, and release APK verification were executed against **API 34 (`PicnicMode_API_34` x86_64 emulator running Android 14)** and **Gradle 9.6.0 / AGP 9.5.3 / Kotlin 2.4.20**.

---

## 1. Unit Tests (`./gradlew testDebugUnitTest`)

**Result:** **PASSED** (0 failures, 0 skipped)

| Test Class | What Was Tested | Result |
| :--- | :--- | :--- |
| `PicnicCryptoTest` | PBKDF2-HMAC-SHA256 (>= 100,000 iterations enforcement), HMAC-SHA256 QR signing & verification, wrong school code rejection, tampered payload rejection (`studentId`, `name`, `endTime`, `nonce`, `salt`, `signature`), secret hashing & verification, unique salt/nonce generation | Passed |
| `QrPayloadTest` | JSON serialization/deserialization round-trip, malformed JSON rejection, invalid time range (`endTime <= startTime`) rejection | Passed |
| `SessionPolicyTest` | Rate limiter (lockout after 5 wrong attempts for 1 minute, doubling `1m → 2m → 4m`), clock-tamper detection (wall clock moved backwards switches to monotonic `elapsedRealtime` and keeps session active), countdown expiration at `endTime`, `formatDuration` | Passed |

---

## 2. Instrumented & UI Tests (`./gradlew connectedDebugAndroidTest`)

**Device:** `PicnicMode_API_34(AVD) - Android 14`  
**Result:** **PASSED** (5 / 5 tests passed)

| Test | What Was Tested | Result |
| :--- | :--- | :--- |
| `onboardingAndRoleSelectionFlow` | First-run Role Selection → Student → Permissions Onboarding → Student Activation screen | Passed |
| `teacherGeneratesSignedQrPasses` | Teacher PIN setup (`1234`), school code entry, and signed QR pass generation (`STU-001` card rendered) | Passed |
| `studentActivationHomeButtonsWrongCodeAndUnlock` | Full QR encode → `Bitmap` → `QrDecoder.decodeBitmap` pipeline, Picnic Home showing only the 3 app buttons (Camera, Gallery, Music) + countdown + Exit, wrong unlock code rejection, correct code unlock → `SessionReportScreen` | Passed |
| `autoUnlockAtEndTime` | Short 2.5s session auto-unlocks at `endTime` and transitions to `SessionReportScreen` | Passed |
| `rejectsTamperedExpiredAndReplayedQr` | Tampered QR rejected, expired QR rejected, valid QR succeeds once and replayed `nonce` is rejected | Passed |

---

## 3. Code Quality & Static Analysis

| Check | Command | Result |
| :--- | :--- | :--- |
| **ktlint** | `./gradlew ktlintCheck` | **PASSED** (0 violations) |
| **Android Lint (Debug)** | `./gradlew lintDebug` | **PASSED** (0 errors) |
| **Android Lint (Release Vital)** | `./gradlew lintVitalRelease` | **PASSED** (0 errors) |

---

## 4. Release APK Build & Emulator Verification

- **Keystore:** Generated outside the repository (`~/.android/picnic-release.jks`), configured via gitignored `release-keystore.properties`.
- **Build:** `./gradlew assembleRelease` succeeded with R8 minification (`isMinifyEnabled = true`) and resource shrinking (`isShrinkResources = true`).
- **Signature Verification:** `apksigner verify --verbose --print-certs app-release.apk` → **Verifies (APK Signature Scheme v2: true)**.
- **Emulator Install & Launch:** `adb install -r app-release.apk` → `Success`; `MainActivity` launched cleanly.
- **Default Home Launcher (Layer 2):** `adb shell cmd role add-role-holder android.app.role.HOME com.picnicmode.app` → `resolve-activity` confirmed `com.picnicmode.app/.ui.MainActivity` (`isDefault=true`), and `input keyevent 3` (HOME) resumed `MainActivity`.
- **Device Owner Provisioning (Layer 1):** `adb shell dpm set-device-owner com.picnicmode.app/.lock.PicnicDeviceAdminReceiver` → `Success`. *(Note: `dpm remove-active-admin` throws `SecurityException: Attempt to remove non-test admin` on non-`testOnly` release builds, which is standard Android 14 behavior.)*

---

## 5. What Could NOT Be Tested Without a Physical Device

- **Live CameraX QR Scanning:** The emulator has no physical rear camera pointed at a printed QR sheet; the `QrGenerator` → `Bitmap` → `QrDecoder` (ZXing) pipeline was verified instead, and `CameraX` `PreviewView` + `ImageAnalysis` was compiled and linted.
- **OEM Battery Killers & Lock Screen:** Samsung One UI, Xiaomi MIUI/HyperOS, Oppo ColorOS, and Vivo Funtouch background restrictions cannot be reproduced on AOSP/Google APIs emulators.
- **Physical Emergency Dialer & Hardware Power/Volume/Safe-Mode Keys:** Carrier emergency calling and OEM-specific hardware key combinations require a real SIM/device.
- **Installed Third-Party Music Apps:** Spotify, Apple Music, YouTube Music, and Amazon Music are not preinstalled on the API 34 emulator; `PackageResolver` was verified with Android's package visibility `<queries>`.

---

## 6. Real-Phone Human Test Checklist

- [ ] Install `app-release.apk` via Unknown Sources on a real Android phone.
- [ ] Complete onboarding: Camera, Notifications, Accessibility Service, Usage Access, Default Home, Battery Optimization.
- [ ] Generate a QR on the Teacher phone and scan it live with the Student phone's CameraX scanner.
- [ ] Tap **Camera** (take 2 photos), **Gallery**, and **Music** (verify your chosen music app opens).
- [ ] Try pressing **Home**, **Recents**, or opening **Settings** and confirm Picnic Mode bounces you back.
- [ ] Reboot the phone mid-session and confirm Picnic Mode restarts automatically.
- [ ] Enter the wrong school code 5 times and confirm the 1-minute lockout activates.
- [ ] Unlock with the real school code and verify the Session Report shows duration, bounces, and `photosTakenCount >= 2`.
