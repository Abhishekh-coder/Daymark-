# Daymark — Project State

- **Active Release Baseline:** `v2.5.1` (`versionCode = 251`, published on GitHub Releases)
- **Completed History:**
  - Core Roadmap Phases 0–10: **Approved & Completed**
  - v2.5.1 Stabilization & Notification Reliability Phases 1–6: **Approved & Completed**
- **Current Phase:** Tooling Integration (`GSD Core` + `Superpowers` + `CodeRabbit`) — no active Daymark feature phase started.
- **Verification Baseline:** `220/220` JVM/Robolectric tests (`44` suites, `0` failed, `0` skipped); `assembleDebug`, `compileDebugAndroidTestKotlin`, and signed R8-minified `assembleRelease` passed.
- **Hardware Status:** Physical-device validation on Android hardware (OnePlus Nord 4 / OxygenOS notifications, Doze, and `androidTest`) is **pending** (`NOT VERIFIED`).
- **Constraints:** Room V2 frozen without explicit approval; `applicationId` and signing identity immutable; no auto-commit/push/tag/release.
