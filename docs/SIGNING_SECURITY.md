# Daymark — Signing Identity & Security Policy

## Critical Rule: Preserve the Release Signing Certificate

Android only permits in-place app updates when the incoming APK is signed with the **exact same signing certificate** as the installed app and carries a **strictly higher `versionCode`**.

- **Never** regenerate or replace the production release keystore.
- **Never** sign a distributed release with the Android **debug** keystore.
- **Never** commit any keystore (`*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pem`, `*.key`), `local.properties`, `keystore.properties`, or password into Git or GitHub Actions logs.

## How Release Signing Is Configured

`app/build.gradle.kts` reads signing credentials strictly from:

1. **Environment variables** (preferred for automation / ephemeral shells):
   - `DAYMARK_KEYSTORE_PATH`
   - `DAYMARK_KEYSTORE_PASSWORD`
   - `DAYMARK_KEY_ALIAS`
   - `DAYMARK_KEY_PASSWORD`
2. **Gitignored `local.properties`** (local maintainer machine only):
   - `daymark.signing.storeFile`
   - `daymark.signing.storePassword`
   - `daymark.signing.keyAlias`
   - `daymark.signing.keyPassword`

If none of these are provided (for example, in CI validation builds), `assembleRelease` produces an **unsigned** APK for compilation and R8 verification only.

## Verifying Certificate Identity Before Every Release

Run `apksigner` on every candidate release APK before uploading it to GitHub Releases:

```bash
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

Compare the output `certificate SHA-256 digest` against the owner-controlled private record of the original release signing certificate:

```
Expected Release Certificate SHA-256:
3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807
```

- **Do not** confuse the **debug** certificate (`CN=Android Debug`, SHA-256 `3350e32f...`) with the **release** certificate.
- If the certificate digest does not match — or if it is unknown which certificate signed existing testers' installations — **STOP** and do not publish the release.

## Safe Procedure: Inspecting an Already-Installed Tester APK (No Uninstall)

To confirm whether an existing tester's Daymark installation can update in place **without uninstalling** or exposing any keystore secrets:

### Option A — ADB (Developer Laptop, Read-Only)
1. Connect the tester's phone with USB Debugging enabled (do **not** uninstall or clear app data).
2. Locate the installed base APK path (read-only):
   ```bash
   adb shell pm path com.daymark.app
   ```
3. Pull a temporary copy of that APK to a local temp directory (never commit it):
   ```bash
   adb pull <path-from-step-2> installed-tester-daymark.apk
   ```
4. Print its signing certificate digest using `apksigner`:
   ```bash
   apksigner verify --print-certs installed-tester-daymark.apk
   ```
5. Compare the `certificate SHA-256 digest` (ignoring colons/case) against:
   `3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`
6. Check the installed `versionCode` (read-only):
   ```bash
   adb shell dumpsys package com.daymark.app | grep -E "versionCode|versionName"
   ```
   *(PowerShell: `adb shell dumpsys package com.daymark.app | Select-String "versionCode|versionName"`)*
7. Delete the temporary `installed-tester-daymark.apk` copy when finished.

### Option B — No Laptop / On-Device (Read-Only)
- Install a reputable offline APK inspector from F-Droid/Play (such as **App Manager** or **APK Analyzer**), inspect **Daymark** (`com.daymark.app`) → **Signature / Certificates**, and compare the **SHA-256** digest against `3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`.

### Interpreting the Result
- **Exact SHA-256 match (`3607b7d6...`) + lower `versionCode`:** In-place update is compatible.
- **Mismatch (e.g., `3350e32f...` debug key or another key):** Android will reject an in-place update (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Do **not** uninstall without first exporting an encrypted `.daymark` backup via **Settings → Data & Backup**.

## Keystore Storage & Backup

1. Keep the release keystore **outside** the repository directory.
2. Restrict filesystem permissions strictly to the release maintainer account.
3. Maintain at least two encrypted offline backups of both the keystore file and its passwords in separate secure vaults.
4. Periodically test backup recovery using `keytool -list -keystore <restored-copy>`.
5. Never share the keystore or passwords over chat, email, or GitHub Issues.

## GitHub Actions Signing Secrets

Automatic production publishing is intentionally **disabled**. Do not add release signing secrets to GitHub Actions until the owner explicitly approves a secret-management and environment-protection strategy.
