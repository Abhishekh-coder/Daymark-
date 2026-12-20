# Daymark — Update Guide (In-App Updates, Obtainium & Manual Updates)

Starting with **v2.4.1**, Daymark checks **GitHub Releases** automatically (throttled to every 6 hours on launch/resume) and manually via **Settings → Check for Updates**. Updates are verified against `SHA256SUMS.txt`, checked for package ID and signing certificate match, and installed only after you confirm them in Android Package Installer.

> **Upgrading from v2.4.0 or earlier:** Older builds distributed before v2.4.1 do **not** include the in-app updater. Existing users must install **v2.4.1** once manually (or through Obtainium) without uninstalling; all subsequent releases (**v2.4.2+**) will notify them inside Daymark.

Daymark also remains compatible with **Obtainium** if you prefer external background update notifications.

## Recommended: Set Up Obtainium for Update Notifications

1. Install **Obtainium** on your Android device from its official source:
   `https://github.com/ImranR98/Obtainium/releases`
2. Open **Obtainium** and tap **Add App**.
3. Enter the official Daymark GitHub repository URL:
   `https://github.com/Abhishekh-coder/Daymark-`
4. Confirm Obtainium selects **GitHub** as the app source.
   - Leave prereleases **disabled** for stable updates.
   - Each release publishes a single signed APK (`Daymark-<version>.apk`), so Obtainium selects it cleanly.
5. Tap **Add**, then **Install** (if installing fresh) or **Track only** (if you already installed the official signed release APK).
6. Enable Obtainium background update checks and notifications in Obtainium's settings.

## Updating When a New Release Is Available

1. When a new Daymark version is published, Obtainium sends you a notification.
2. Tap the notification (or open Obtainium) and tap **Update**.
3. Obtainium downloads the signed `Daymark-<version>.apk` from GitHub Releases.
4. Android Package Installer asks you to confirm updating Daymark.
5. Tap **Update**.

## Will My Tasks & Settings Be Kept?

**Yes**, as long as both your existing installation and the new APK are signed with the same official Daymark release certificate and `versionCode` increases. Your tasks, recurring series, history, analytics, and settings remain intact on your device.

> **Best practice:** Before major updates, consider saving a quick encrypted `.daymark` backup via **Settings → Data & Backup → Create Local Backup (.daymark)**. Note: current encrypted backups store only the local `profilePhotoUri` reference (not raw image bytes), so cross-device restores do not transfer profile photos and fall back to initials.

## Manual Updates (Without Obtainium)

1. Visit `https://github.com/Abhishekh-coder/Daymark-/releases`.
2. Download the latest `Daymark-<version>.apk`.
3. Open it and tap **Update** in Android Package Installer (do **not** uninstall your existing app first).
