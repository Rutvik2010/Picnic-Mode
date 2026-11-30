# Snapshot

**Snapshot** is a native Android app (Kotlin, Jetpack Compose, Material 3, `minSdk 26`, `targetSdk 34`) designed to keep a student's phone **restricted and supervised** during a school trip to **only**:
- **Camera**
- **Gallery**
- **One chosen Music app** (Spotify, Apple Music, YouTube Music, Amazon Music, or the default music app)
- **Emergency calls / Dialer** (always allowed)

It runs **100% offline** with **no `INTERNET` permission**, no analytics, and no data leaving the device.

---

## Honesty Rule: Lock Layers & Limits

A normal Android app **cannot hard-lock a phone** against a determined user. Snapshot implements **4 restriction layers**, auto-detects which ones are active on the device, and clearly displays the active layers in the app. **Snapshot never claims a phone is "fully locked" — even with all layers enabled, the device is "restricted and supervised".**

| Layer | Mechanism | What it does | Limits |
| :--- | :--- | :--- | :--- |
| **1. Lock Task Mode (Strongest — UNVERIFIED end-to-end)** | `DevicePolicyManager.setLockTaskPackages` + `DeviceAdminReceiver` | Restricts the device to an allowlist of Camera, Gallery, chosen Music app, Dialer, and Snapshot, and disables status bar, notifications, home/recents, and keyguard features. | Requires **Device Owner** provisioning via ADB on a device with no existing accounts. Full Lock Task behavior is **UNVERIFIED** end-to-end on a physical device. |
| **2. Custom Home Launcher** | `MAIN` + `HOME` + `DEFAULT` intent filter | Replaces the phone's home screen with 3 large buttons (Camera, Gallery, Music) and blocks Back/Recents exit from the launcher. | User can switch default home back in Settings unless Layer 1 or Layer 3 blocks Settings. |
| **3. Foreground Watchdog** | `AccessibilityService` + fallback `UsageStatsManager` polling | Detects when any non-allowed app (like Settings, Browser, or Games) comes to the foreground and immediately returns to Snapshot, logging a bounce. | On non-Device-Owner phones, the user could disable the Accessibility Service in Settings if they reach it fast enough, or OEM battery killers may stop background services. |
| **4. Screen Pinning Fallback** | `Activity.startLockTask()` | Prompts Android's built-in Screen Pinning when Device Owner is not active. | User can unpin using Android's system gesture (e.g., hold Back + Recents / swipe & hold). |

---

## Installation (Sideloading)

1. Download or copy `app-release.apk` to the phone.
2. On Android 8+, open **Settings → Apps → Special app access → Install unknown apps** and allow your file manager or browser to install APKs.
3. Tap `app-release.apk` and confirm **Install**.
4. Open **Snapshot**, choose **Student** (or **Teacher** on the teacher's phone), and complete the permissions onboarding:
   - Camera (for scanning QR passes)
   - Notifications (keeps the foreground watchdog alive)
   - Accessibility Service (**Snapshot Watchdog**)
   - Usage Access (fallback watchdog)
   - Default Home Launcher (**Snapshot**)
   - Battery Optimization Exemption (**Unrestricted / Don't optimize**)

---

## Device Owner Setup & Removal (Layer 1 — UNVERIFIED end-to-end)

> **Prerequisite:** Device Owner can only be set via ADB on a device with **no Google/work accounts** signed in (or right after a factory reset before adding accounts).

### Set Device Owner
1. Enable **Developer Options** and **USB Debugging** on the student phone.
2. Connect via USB and run:
   ```bash
   adb shell dpm set-device-owner com.picnicmode.app/.lock.PicnicDeviceAdminReceiver
   ```
3. Verify it outputs `Success: Device owner set to package com.picnicmode.app/.lock.PicnicDeviceAdminReceiver`.
4. You can now disable USB Debugging in Developer Options.

### Removing Device Owner (After the Trip)
- On a non-`testOnly` release APK, `adb shell dpm remove-active-admin com.picnicmode.app/.lock.PicnicDeviceAdminReceiver` **fails with `SecurityException: Attempt to remove non-test admin`**.
- Removing a non-test Device Owner on Android 14 requires a **factory reset** (or provisioning only on dedicated school-owned trip devices).

---

## How the School Sets Up Trust

Snapshot uses **separate `teacher` and `student` build flavors** and **compile-time ECDSA P-256 public-key pinning** so students cannot replace or bypass the trusted teacher key on their device:

1. **Generate the key on the teacher phone:**
   - Build/install the **`teacher` flavor** (`assembleTeacherRelease`) on the teacher's phone.
   - Open Snapshot, set the **Teacher PIN**, and tap **Show Teacher Public Key (Text & QR for `TEACHER_PUBLIC_KEY_BASE64`)**.
   - The ECDSA P-256 private key is generated inside **Android Keystore** and never leaves the teacher's device.
2. **Build the student APK with the pinned key:**
   - Copy the teacher's Base64 public key into `gradle.properties` as `TEACHER_PUBLIC_KEY_BASE64=...` (or pass `-PTEACHER_PUBLIC_KEY_BASE64=...` on the command line).
   - Build the **`student` release APK**:
     ```bash
     ./gradlew assembleStudentRelease -PTEACHER_PUBLIC_KEY_BASE64="<base64-key>"
     ```
   - Release builds **fail with a Gradle error** if `TEACHER_PUBLIC_KEY_BASE64` is empty.
   - In release builds, `BuildConfig.PINNED_TEACHER_KEY` is the **only** trusted key (no Trust QR scanning, no DataStore override).
3. **Distribute to students:**
   - Distribute `app-student-release.apk` (copied to `app-release.apk`). The student flavor contains **no teacher role, no key generation, and no QR signing UI**.

---

## How Teacher & Student Flows Work

### Teacher Flow (`teacher` flavor)
1. Set a **Teacher PIN** (stored as a PBKDF2-HMAC-SHA256 hash).
2. Choose an unlock mode:
   - **Mode A (Unlock Code):** Enter a school unlock code (minimum 8 characters; common codes like `1234`, `password`, `picnic`, `school` are rejected), use the live **strength meter**, or tap **Generate 4-Word Passphrase**. The QR stores **only `unlockHash` (PBKDF2-HMAC-SHA256, 600,000 iterations) + random `unlockSalt`**—the plain code never appears in the QR, logs, or storage.
   - **Mode B (Challenge-Response Only):** No unlock code or hash is stored on the student phone (`unlockHash = null`).
3. Choose the **Session Duration** (end time), enter student names (or a count), and tap **Generate Signed QRs**. Each QR `{studentId, name, startTime, endTime, nonce, unlockSalt, unlockHash, iterations, signature}` is signed with the teacher's Android Keystore ECDSA private key.
4. Export individual **PNG** passes or a multi-page printable **PDF**.

### Student Flow (`student` flavor)
1. Complete permissions onboarding.
2. Confirm the **Pinned School Public Key** (compiled into `BuildConfig.PINNED_TEACHER_KEY`; no typed activation code, no key-pinning override).
3. Pick one **Music app** from the installed apps detected on the phone.
4. Scan the teacher's signed QR pass with the in-app **CameraX + ZXing** scanner (or import a QR image).
5. The app verifies the ECDSA signature against the pinned public key and rejects forged, tampered, expired, or already-used (replayed `nonce`) QRs.
6. On success, Snapshot starts: foreground service, restriction layers, and countdown timer.
7. **Unlocking:**
   - **Auto-unlock:** Unlocks automatically when `endTime` is reached.
   - **Mode A (Unlock Code):** Tap **Exit Snapshot** and enter the unlock code (verified against the 600k-iteration PBKDF2 `unlockHash`). After **5 wrong attempts**, unlock is locked out for **1 minute**, doubling on each subsequent lockout (`1m → 2m → 4m → 8m...`).
   - **Mode B (Challenge-Response):** Student phone shows a Challenge QR (16 random bytes + `sessionId`); Teacher app scans and signs it with the Keystore private key and shows a Response QR; Student phone verifies the signature and consumes the challenge (replays rejected).
   - **Clock-tamper protection:** Tracks `SystemClock.elapsedRealtime()` alongside wall clock; if the clock is moved backwards, the session stays active using monotonic elapsed time and logs a tamper event.
8. **Session Report:** On unlock, a Room-persisted report shows session duration, watchdog bounces, photos taken during the session (`MediaStore`), and clock-tamper events.

---

## Troubleshooting OEM Battery Killers

Many Android OEMs aggressively kill background services and Accessibility Services. Follow these steps (inspired by [dontkillmyapp.com](https://dontkillmyapp.com)):

- **Samsung (One UI):**
  - **Settings → Apps → Snapshot → Battery → Unrestricted**.
  - **Settings → Battery and device care → Battery → Background usage limits**: add Snapshot to **Never sleeping apps**.
- **Xiaomi / Redmi / POCO (MIUI / HyperOS):**
  - **Settings → Apps → Manage apps → Snapshot → Autostart** (enable).
  - **Battery saver → No restrictions**.
  - Lock the app in Recents (long-press app card → tap the padlock icon).
- **Oppo / Realme (ColorOS):**
  - **Settings → Battery → App battery management → Snapshot**: allow **Foreground activity**, **Background activity**, and **Auto launch**.
- **Vivo (Funtouch OS):**
  - **Settings → Battery → Background power consumption management → Snapshot → High background power consumption**.
- **OnePlus (OxygenOS):**
  - **Settings → Apps → App management → Snapshot → Battery usage**: allow **Foreground** and **Background** activity + **Auto launch**.

---

## Known Bypasses & Mitigations

1. **Disabling Accessibility Service:** Without Device Owner, a student who reaches Settings can toggle off *Snapshot Watchdog*.
   - *Mitigation:* Enable both **Layer 2 (Default Home)** and **Layer 3 (Accessibility + Usage Access)** so Settings is immediately bounced before they can tap through. Use **Layer 1 (Device Owner)** for dedicated school-owned devices.
2. **Android Safe Mode:** Holding the power-off menu can reboot into Safe Mode, which disables third-party Accessibility Services and launchers.
   - *Mitigation:* Physical supervision or dedicated school-managed devices.
3. **Factory Reset:** Hardware recovery keys can wipe the phone.
   - *Mitigation:* Not preventable by any app; school policy / physical supervision.
4. **ADB / USB Debugging:** A student with a laptop and USB debugging enabled could uninstall the app or run `adb` commands.
   - *Mitigation:* Keep **Developer Options / USB Debugging disabled** on student devices before the trip.
