# Daymark — Release Process

Daymark is distributed for free directly through **GitHub Releases** as a signed, non-debuggable APK. Starting in **v2.4.1**, Daymark includes an optional in-app update checker (GitHub Releases API) and also remains compatible with **Obtainium**. All updates are approved by the user through the standard **Android Package Installer**.

No Google Play Console, Firebase App Distribution, paid hosting, or custom backend is used.

## 1. Versioning Convention

Keep `applicationId` permanently set to `com.daymark.app`.

| `versionName` | `versionCode` | Notes |
|---|---|---|
| `2.4.0` | `1` | Pre-distribution build baseline |
| `2.4.1` | `241` | First public release with four fixes & in-app update discovery (`MAJOR * 100 + MINOR * 10 + PATCH`) |
| `2.5.0` | `250` | Minor feature release |
| `3.0.0` | `300` | Major release |

Rules:
- Every published release must have a **strictly higher** `versionCode` than every previously distributed APK.
- Never reuse or lower `versionCode`.
- Never change `applicationId`.
- If a future patch/minor segment ever exceeds `9`, switch monotonically upward (for example, `MAJOR * 10000 + MINOR * 100 + PATCH`).

## 2. Pre-Release Checklist

1. **Clean working tree:** Confirm `git status` is clean and no secrets, keystores, `local.properties`, or APK binaries are staged.
2. **Confirm version bump:** Update `versionCode` and `versionName` in `app/build.gradle.kts` and document changes in `CHANGELOG.md`.
3. **Run automated checks:**
   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:lintRelease
   ./gradlew :app:assembleRelease
   ```
4. **Verify signing identity:** Confirm the release keystore exists **outside** the repository and matches the owner-recorded production release SHA-256 certificate fingerprint (see `docs/SIGNING_SECURITY.md`).
5. **Verify APK metadata and signature:**
   ```bash
   apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   aapt2 dump badging app/build/outputs/apk/release/app-release.apk
   ```
   Confirm:
   - `package: name='com.daymark.app'`
   - Expected `versionCode` and `versionName`
   - `sdkVersion:'26'` / `targetSdkVersion:'35'`
   - `application-debuggable` is **absent** (`debuggable=false`)
   - Signing certificate DN and SHA-256 fingerprint match the original release certificate
6. **Generate SHA-256 checksum:**
   Copy `app/build/outputs/apk/release/app-release.apk` outside the repo (or into ignored `release-artifacts/`) as `Daymark-<versionName>.apk`, then generate `SHA256SUMS.txt`:
   - PowerShell:
     ```powershell
     $hash = (Get-FileHash "release-artifacts\Daymark-<versionName>.apk" -Algorithm SHA256).Hash.ToLower()
     "$hash  Daymark-<versionName>.apk" | Set-Content "release-artifacts\SHA256SUMS.txt" -Encoding ascii
     ```
   - macOS / Linux:
     ```bash
     cd release-artifacts && sha256sum Daymark-<versionName>.apk > SHA256SUMS.txt
     ```
7. **Test in-place update on a separate test device:**
   - Install the previous release APK signed with the same certificate and add test tasks.
   - Install the new `Daymark-<versionName>.apk` over it without uninstalling.
   - Confirm Room data, recurrence rules, preferences, and reminders remain intact.
   - Confirm notification sound, vibration, Quick Complete, and keyboard behaviour work on hardware.

## 3. Publishing on GitHub Releases

Do not publish until the owner explicitly approves the release.

1. Tag the verified release commit:
   - Tag: `v<versionName>` (e.g., `v2.4.1`)
   - Release title: `Daymark <versionName>` (e.g., `Daymark 2.4.1`)
2. Upload exactly these three release assets (never commit APKs into Git history):
   - `Daymark-<versionName>.apk`
   - `SHA256SUMS.txt`
   - `version-info.json` — required by Daymark's in-app updater for authoritative `versionCode` comparison:
     ```json
     {"versionName":"<versionName>","versionCode":<versionCode>,"applicationId":"com.daymark.app"}
     ```
3. Include in the release description:
   - New features, bug fixes, and improvements
   - Known issues / limitations
   - Minimum Android version (`Android 8.0 / API 26`)
   - SHA-256 checksum of `Daymark-<versionName>.apk`
   - Brief installation and Obtainium update instructions
4. Verify after publishing:
   - Download `Daymark-<versionName>.apk` directly from GitHub Releases and re-check its SHA-256.
   - Refresh Obtainium on a test device and confirm it detects the new version cleanly.
