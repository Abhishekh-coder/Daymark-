# Daymark — Update Guide (Obtainium & Manual Updates)

Daymark does **not** include a custom in-app APK downloader or silent installer. Updates are delivered through official **GitHub Releases**, discovered automatically by **Obtainium**, and installed only after you confirm them in Android Package Installer.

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

> **Best practice:** Before major updates, consider saving a quick encrypted `.daymark` backup via **Settings → Data & Backup → Create Local Backup (.daymark)**.

## Manual Updates (Without Obtainium)

1. Visit `https://github.com/Abhishekh-coder/Daymark-/releases`.
2. Download the latest `Daymark-<version>.apk`.
3. Open it and tap **Update** in Android Package Installer (do **not** uninstall your existing app first).
