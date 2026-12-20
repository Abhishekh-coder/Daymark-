# Daymark — Installation Guide

Daymark is a free, offline-first Android app distributed through **GitHub Releases** (not Google Play).

## Requirements

- **Android version:** Android 8.0 (API 26) or newer
- **Internet:** Not required to use Daymark (only needed to download the APK or check GitHub for updates)
- **Permissions (requested only as needed):**
  - Notifications (`POST_NOTIFICATIONS` on Android 13+) for local reminders
  - Exact alarms (`SCHEDULE_EXACT_ALARM`) for on-time reminders (optional; falls back to inexact alarms if unavailable)

## Option A — Recommended: Install via Obtainium (Automatic Update Alerts)

See [UPDATE_GUIDE.md](UPDATE_GUIDE.md) to install Daymark through Obtainium so future updates notify you automatically.

## Option B — Manual Installation from GitHub Releases

1. Open the official Daymark Releases page:
   `https://github.com/Abhishekh-coder/Daymark-/releases`
2. Under the latest release, download:
   - `Daymark-<version>.apk`
   - (Optional) `SHA256SUMS.txt` to verify file integrity
3. Open the downloaded `.apk` file on your Android phone.
4. If prompted by Android, allow your browser or file manager to **Install unknown apps** for this installation.
5. Tap **Install** to approve installation through Android Package Installer.
6. Launch **Daymark** and configure notifications in **Settings → Notifications**.

## Optional: Verify APK Integrity (SHA-256)

Compare the SHA-256 hash of your downloaded APK against `SHA256SUMS.txt` from the same GitHub Release:

- **Windows (PowerShell):**
  ```powershell
  Get-FileHash .\Daymark-<version>.apk -Algorithm SHA256
  ```
- **macOS / Linux:**
  ```bash
  sha256sum Daymark-<version>.apk
  ```

Only install APKs downloaded from `https://github.com/Abhishekh-coder/Daymark-/releases` whose SHA-256 matches `SHA256SUMS.txt`.

## Troubleshooting

- **"App not installed" / "Package conflicts with an existing package":**
  This happens if your phone already has a Daymark installation signed with a different certificate (for example, an old debug build). Before uninstalling anything, create an encrypted backup in **Settings → Data & Backup → Create Local Backup (.daymark)**. Only after saving that backup outside the app should you uninstall the conflicting build and install the official release APK, then restore your `.daymark` backup.
