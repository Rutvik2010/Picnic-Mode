# Picnic Mode

**Picnic Mode** is a native Android app (Kotlin, Jetpack Compose, Material 3, `minSdk 26`, `targetSdk 34`) designed to restrict a student's phone during a school picnic or field trip to **only**:
- **Camera**
- **Gallery**
- **One chosen Music app** (Spotify, Apple Music, YouTube Music, Amazon Music, or the default music app)
- **Emergency calls / Dialer** (always allowed)

It runs **100% offline** with **no `INTERNET` permission**, no analytics, and no data leaving the device.

---

## Honesty Rule: Lock Layers & Limits

A normal Android app **cannot hard-lock a phone** against a determined user. Picnic Mode implements **4 lock layers**, auto-detects which ones are active on the device, and clearly displays the active layers in the app. **Picnic Mode never claims to be "fully locked" unless Layer 1 (Device Owner Lock Task) is active.**

| Layer | Mechanism | What it does | Limits |
| :--- | :--- | :--- | :--- |
| **1. Lock Task Mode (Strongest)** | `DevicePolicyManager.setLockTaskPackages` + `DeviceAdminReceiver` | Locks the device into an allowlist of Camera, Gallery, chosen Music app, Dialer, and Picnic Mode. Disables status bar, notifications, home/recents, and keyguard features. | Requires **Device Owner** provisioning via ADB on a device with no existing user accounts (or a dedicated/wiped school device). |
| **2. Custom Home Launcher** | `MAIN` + `HOME` + `DEFAULT` intent filter | Replaces the phone's home screen with 3 large buttons (Camera, Gallery, Music) and blocks Back/Recents exit from the launcher. | User can switch default home back in Settings unless Layer 1 or Layer 3 blocks Settings. |
| **3. Foreground Watchdog** | `AccessibilityService` + fallback `UsageStatsManager` polling | Detects when any non-allowed app (like Settings, Browser, or Games) comes to the foreground and immediately returns to Picnic Mode, logging a bounce. | On non-Device-Owner phones, the user could disable the Accessibility Service in Settings if they reach it fast enough, or OEM battery killers may stop background services. |
| **4. Screen Pinning Fallback** | `Activity.startLockTask()` | Prompts Android's built-in Screen Pinning when Device Owner is not active. | User can unpin using Android's system gesture (e.g., hold Back + Recents / swipe & hold) and then needs the watchdog/launcher layers. |

---

## Installation (Sideloading)

1. Download or copy `app-release.apk` to the phone.
2. On Android 8+, open **Settings → Apps → Special app access → Install unknown apps** and allow your file manager or browser to install APKs.
3. Tap `app-release.apk` and confirm **Install**.
4. Open **Picnic Mode**, choose **Student** (or **Teacher** on the teacher's phone), and complete the permissions onboarding:
   - Camera (for scanning QR passes)
   - Notifications (keeps the foreground watchdog alive)
   - Accessibility Service (**Picnic Mode Watchdog**)
   - Usage Access (fallback watchdog)
   - Default Home Launcher (**Picnic Mode**)
   - Battery Optimization Exemption (**Unrestricted / Don't optimize**)

---

## Device Owner Setup & Removal (Layer 1 — Strongest Lock)

> **Prerequisite:** Device Owner can only be set via ADB on a device with **no Google/work accounts** signed in (or right after a factory reset before adding accounts).

### Set Device Owner
1. Enable **Developer Options** and **USB Debugging** on the student phone.
2. Connect via USB and run:
   ```bash
   adb shell dpm set-device-owner com.picnicmode.app/.lock.PicnicDeviceAdminReceiver
   ```
3. Verify it outputs `Success: Device owner set to package com.picnicmode.app`.
4. You can now disable USB Debugging in Developer Options.

### Remove Device Owner (After the Trip)
1. Ensure any active Picnic Mode session is unlocked first.
2. Run:
   ```bash
   adb shell dpm remove-active-admin com.picnicmode.app/.lock.PicnicDeviceAdminReceiver
   ```
   *(If `testOnly` is false and `remove-active-admin` is blocked by OEM policy on some builds, you can also clear it via **Settings → Security → Device admin apps** after ending Lock Task, or factory reset.)*

---

## How Teacher & Student Flows Work

### Teacher Flow
1. Select **I am a Teacher** and set a **Teacher PIN** (stored as a PBKDF2-HMAC-SHA256 hash).
2. Enter the **School Unlock Code** (e.g., `PICNIC-2026`), choose the **Session Duration** (end time), and enter student names (or a student count).
3. Tap **Generate Signed QRs**. Each QR contains JSON:
   `{studentId, name, startTime, endTime, nonce, salt, signature}`
   where `signature` is **HMAC-SHA256** over the payload fields using a key derived from the school code via **PBKDF2WithHmacSHA256 (100,000 iterations)** and a random 16-byte salt.
4. Export individual **PNG** passes or a multi-page printable **PDF**.

### Student Flow
1. Select **I am a Student** and complete permissions onboarding.
2. Enter the **School Code** once (stored **only as a PBKDF2 hash + salt**, never plaintext).
3. Pick one **Music app** from the installed apps detected on the phone.
4. Scan the teacher's QR pass with the in-app **CameraX + ZXing** scanner (or import a QR image).
5. The app rejects invalid, tampered, expired, or already-used (replayed `nonce`) QRs.
6. On success, Picnic Mode starts: foreground service, lock layers, and countdown timer.
7. **Unlocking:**
   - **Auto-unlock:** Unlocks automatically when `endTime` is reached.
   - **Manual unlock:** Tap **Exit Picnic Mode** and enter the school code. After **5 wrong attempts**, unlock is locked out for **1 minute**, doubling on each subsequent lockout (`1m → 2m → 4m → 8m...`).
   - **Clock-tamper protection:** Tracks `SystemClock.elapsedRealtime()` alongside wall clock; if the clock is moved backwards, the session stays active using monotonic elapsed time and logs a tamper event.
8. **Session Report:** On unlock, a Room-persisted report shows session duration, watchdog bounces, photos taken during the session (`MediaStore`), and clock-tamper events.

---

## Troubleshooting OEM Battery Killers

Many Android OEMs aggressively kill background services and Accessibility Services. Follow these steps (inspired by [dontkillmyapp.com](https://dontkillmyapp.com)):

- **Samsung (One UI):**
  - **Settings → Apps → Picnic Mode → Battery → Unrestricted**.
  - **Settings → Battery and device care → Battery → Background usage limits**: add Picnic Mode to **Never sleeping apps**.
- **Xiaomi / Redmi / POCO (MIUI / HyperOS):**
  - **Settings → Apps → Manage apps → Picnic Mode → Autostart** (enable).
  - **Battery saver → No restrictions**.
  - Lock the app in Recents (long-press app card → tap the padlock icon).
- **Oppo / Realme (ColorOS):**
  - **Settings → Battery → App battery management → Picnic Mode**: allow **Foreground activity**, **Background activity**, and **Auto launch**.
- **Vivo (Funtouch OS):**
  - **Settings → Battery → Background power consumption management → Picnic Mode → High background power consumption**.
- **OnePlus (OxygenOS):**
  - **Settings → Apps → App management → Picnic Mode → Battery usage**: allow **Foreground** and **Background** activity + **Auto launch**.

---

## Known Bypasses & Mitigations

1. **Disabling Accessibility Service:** Without Device Owner, a student who reaches Settings can toggle off *Picnic Mode Watchdog*.
   - *Mitigation:* Enable both **Layer 2 (Default Home)** and **Layer 3 (Accessibility + Usage Access)** so Settings is immediately bounced before they can tap through. Use **Layer 1 (Device Owner)** for school-owned devices.
2. **Android Safe Mode:** Holding the power-off menu can reboot into Safe Mode, which disables third-party Accessibility Services and launchers.
   - *Mitigation:* Device Owner (`UserManager.DISALLOW_SAFE_BOOT`) or physical supervision.
3. **Factory Reset:** Hardware recovery keys can wipe the phone.
   - *Mitigation:* Not preventable by any app; school policy / physical supervision.
4. **ADB / USB Debugging:** A student with a laptop and USB debugging enabled could uninstall the app or run `adb` commands.
   - *Mitigation:* Keep **Developer Options / USB Debugging disabled** on student devices before the trip.
