# Daymark — V1 Distribution, Privacy & Signing Operations Audit

**Phase:** Phase 10 (V1 Distribution Readiness & Physical-Device Validation)  
**Application Identity:** `com.daymark.app` (`versionCode = 241`, `versionName = 2.4.1`, `minSdk = 26`, `targetSdk = 35`, non-debuggable)  
**Release Database & Architecture:** Room V2 (`daymark.db`), Jetpack DataStore (`daymark_preferences.preferences_pb`), local-first task storage (`NoOpCloudSyncGateway`). Starting in v2.4.1, `INTERNET` and `REQUEST_INSTALL_PACKAGES` are declared strictly for optional GitHub Releases update discovery and user-approved APK installation.

---

## 1. Release Manifest & Permission Audit

Evidence verified directly from [AndroidManifest.xml](../app/src/main/AndroidManifest.xml), merged release `app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml`, and `app/build/intermediates/manifest_merge_blame_file/release/processReleaseMainManifest/manifest-merger-blame-release-report.txt`:

| Permission | Source / Blame | Purpose & Runtime Behavior |
|---|---|---|
| `android.permission.POST_NOTIFICATIONS` | Daymark manifest | Displays user-configured task reminders & daily overdue summary on Android 13+ (API 33+). Degrades to `PERMISSION_BLOCKED` in Room if denied. |
| `android.permission.SCHEDULE_EXACT_ALARM` | Daymark manifest | Requests exact `AlarmManager` delivery (`setExactAndAllowWhileIdle`) for user-scheduled reminders. Falls back honestly to `setAndAllowWhileIdle` (`INEXACT_FALLBACK`) if ungranted or revoked; reconciled on `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`. |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Daymark manifest | Restores valid future `AlarmManager` reminders after device reboot (`BootCompletedReceiver`). |
| `android.permission.VIBRATE` | Daymark manifest | Optional tactile completion/undo feedback controlled by DataStore `hapticsEnabled`. |
| `android.permission.ACCESS_NETWORK_STATE` | Transitive merge from `androidx.work:work-runtime:2.9.1` | Merged for WorkManager's internal `ConstraintProxy$NetworkStateProxy` (`android:enabled="false"` by default). Daymark's `DailyRolloverMaintenanceWorker` sets **no** network constraints and performs zero network checks or sockets. Does **not** grant network transmission (`INTERNET` is absent). |
| `android.permission.WAKE_LOCK` | Transitive merge from `androidx.work:work-runtime:2.9.1` | Held briefly by WorkManager `SystemJobService` / `ForceStopRunnable` while running deferrable analytics rollover. |
| `android.permission.FOREGROUND_SERVICE` | Transitive merge from `androidx.work:work-runtime:2.9.1` | Declared by WorkManager library for `SystemForegroundService`; Daymark workers never start foreground services. |
| `com.daymark.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Transitive merge from `androidx.core:core:1.15.0` | Signature-level internal broadcast guard (`protectionLevel="signature"`). |
| `android.permission.INTERNET` | Daymark manifest (added in v2.4.1) | Used strictly by `GitHubUpdateApiClient` to query public GitHub Releases (`api.github.com`) and download verified release APKs (`github.com` / `objects.githubusercontent.com` / `release-assets.githubusercontent.com`) over HTTPS. Zero task, profile, analytics, or device telemetry is transmitted. |
| `android.permission.REQUEST_INSTALL_PACKAGES` | Daymark manifest (added in v2.4.1) | Allows Daymark to hand off a SHA-256-verified update APK to Android Package Installer after explicit user consent. Restricted on Google Play; intended for direct GitHub Releases distribution. |
| `android.permission.USE_EXACT_ALARM` | **ABSENT** | Avoided intentionally so user consent governs exact alarms via `SCHEDULE_EXACT_ALARM`. |

### Backup & Data Flow Summary

- **OS Auto Backup:** `android:allowBackup="false"` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml) disables Android Auto Backup (`adb backup` / cloud key-value/drive auto-backup) of app-private SQLite (`daymark.db`) and DataStore (`daymark_preferences.preferences_pb`). **Pre-store review note:** On Android 12+ (API 31+), Device-to-Device (D2D) transfers can inspect `android:dataExtractionRules` separately from `android:allowBackup`; owner should confirm whether explicit `dataExtractionRules` XML should be added if D2D exclusion confirmation is desired.
- **On-Device Data Flows:** All task series, occurrences, recurrence rules, lifecycle events, reminders, daily snapshots, preferences, and local profile fields (`profileDisplayName`, `profilePhotoUri`, `dailyTaskTarget`) remain strictly inside app-sandboxed Room/DataStore storage. Confirmed local profile photos are copied into `filesDir/profile/` (temporary picks live in `cacheDir/profile-staging/` and are discarded if unsaved).
- **Backup Profile-Photo Limitation:** Encrypted `.daymark` backups serialize only the `profilePhotoUri` string reference, **not** raw image bytes. In-place app updates and same-device restores retain the photo while the file exists locally; cross-device restores do **not** transfer profile photo bytes and fall back to initials.
- **User-Initiated Export:** Triggered solely via Android Storage Access Framework (`CreateDocument` / `OpenDocument`) into `.daymark` files (passphrase-encrypted AES-256-GCM, PBKDF2-HMAC-SHA256 `600,000` iterations, 9-field canonical AAD) or read-only RFC-4180 `.csv` files. Once exported via SAF, storage/sync of that exported file is controlled by the user and their chosen document provider.

---

## 2. Release Runtime Dependency Audit

Verified via `.\gradlew.bat :app:dependencies --configuration releaseRuntimeClasspath --no-daemon`:

- **Included Libraries:** Strictly AndroidX (`activity`, `annotation`, `arch.core`, `autofill`, `collection`, `compose.*`, `core-ktx`, `customview`, `datastore`, `emoji2`, `fragment`, `graphics-path`, `hilt`, `interpolator`, `lifecycle`, `loader`, `navigation`, `profileinstaller:1.3.1`, `room:2.6.1`, `savedstate`, `sqlite:2.4.0`, `startup-runtime:1.1.1`, `tracing`, `versionedparcelable`, `viewpager`, `work-runtime-ktx:2.9.1`), Google Dagger/Hilt `2.52`, Kotlin stdlib `2.0.21`, Coroutines `1.9.0`, Kotlinx Serialization `1.7.3`, Square Okio `3.4.0` (DataStore file I/O), JSR305/ListenableFuture.
- **Networking / Telemetry / Ads / Crash SDKs:** **0 detected** (`okhttp`, `retrofit`, `ktor`, `volley`, `cronet`, `firebase`, `gms`, `play-services`, `crashlytics`, `analytics`, `admob`, `billing`, `amplitude`, `mixpanel`, `sentry` count = `0`).

---

## 3. Factual Play Data Safety Assessment (Pre-Submission)

*Notice: Absence of `INTERNET` permission establishes zero off-device transmission in current app code paths, **not** automatic legal or Google Play policy sign-off. Items below marked **(Owner Confirmation Required)** must be reviewed and confirmed by the publisher in Play Console.*

| Data Safety / Policy Area | Factual Technical Observation | Status / Owner Action |
|---|---|---|
| **Data Collection / Off-Device Transmission** | Core task/profile/settings data remains 100% local (`NoOpCloudSyncGateway`, `0` telemetry/analytics/ad SDKs). As of v2.4.1, `INTERNET` is declared solely for public read-only GitHub Releases update checks and APK downloads (`api.github.com` / GitHub release asset hosts). | Technical finding updated for v2.4.1. **(Owner Confirmation Required in Play Console Data Safety form)** |
| **Data Sharing with Third Parties** | App shares zero data with third parties. If user exports a `.daymark` or `.csv` via SAF to a third-party cloud provider, that action is user-initiated via OS DocumentsUI. | Technical finding: Zero third-party SDK sharing. **(Owner Confirmation Required)** |
| **Encryption & Security Practices** | Portable `.daymark` backups use AES-256-GCM + PBKDF2-HMAC-SHA256 (`600,000` iterations, 9-field canonical AAD). Local `daymark.db` uses standard OS file sandboxing (`allowBackup="false"`), **not** SQLCipher at-rest encryption. | Technical finding verified. **(Owner Confirmation Required for Play Data Safety security answers)** |
| **`SCHEDULE_EXACT_ALARM` Policy** | Required for user-configured local reminders (`AlarmScheduler`); falls back to inexact `setAndAllowWhileIdle` if denied/revoked and opens settings on prompt. | **Outstanding Store Declaration:** Play Console **Alarms and Reminders / Exact Alarm** policy justification must be confirmed by owner for targetSdk `35`. |
| **Privacy Policy URL** | Not packaged in app source (`v2.4.0`). | **Outstanding:** Publisher must host and declare an accurate Privacy Policy URL in Play Console before production release. |

---

## 4. Baseline Profile Status

- **App-Authored Baseline Profile (`app/src/main/baseline-prof.txt` / `baselineProfiles/`):** **ABSENT**. No custom app-level baseline profile or `androidx.benchmark` dependency was added.
- **Jetpack Library Profiles:** Merged transitive profiles (including `androidx.profileinstaller:profileinstaller:1.3.1`, Compose, Room, Lifecycle) are packaged in signed APK `assets/dexopt/baseline.prof` (`4,971` B) + `baseline.profm` (`641` B) and AAB `BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof` (`4,971` B) + `baseline.profm` (`641` B).

---

## 5. Signing-Key Operations & Key Lifecycle

- **Upload Key Configuration:** Stored **outside** the repository in an owner-controlled external directory (`RSA 2048`, `SHA256withRSA`, `10,000`-day validity, alias `daymark_upload`). Referenced via environment variables (`DAYMARK_KEYSTORE_PATH`, `DAYMARK_KEYSTORE_PASSWORD`, `DAYMARK_KEY_ALIAS`, `DAYMARK_KEY_PASSWORD`) or gitignored [local.properties](local.properties) (`daymark.signing.*`). Never printed in Gradle logs or committed (`.gitignore` excludes `local.properties`, `keystore.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pem`, `*.key`, `.env*`).
- **Backup & Recovery:** Maintain at least two offline encrypted copies of `daymark-upload.jks` and its keystore/key passphrases in separate secure hardware/password-manager vaults outside the build machine, and periodically verify recovery by verifying `keytool -list -keystore ...` on a restored copy.
- **Restricted Access:** Restrict keystore file filesystem ACLs strictly to authorized release maintainers / CI secret stores (`chmod 600` / Windows user-only ACL); rotate CI tokens if compromised.
- **Play App Signing & Key Rotation:** Enroll the app in **Google Play App Signing** before publishing `app-release.aab`. Under Play App Signing, Google holds the final Play distribution app-signing key while `daymark-upload.jks` acts solely as the **upload key**—if the upload key is lost or needs rotation, the Play Console owner can request an upload-key reset without losing app update continuity for installed users.
