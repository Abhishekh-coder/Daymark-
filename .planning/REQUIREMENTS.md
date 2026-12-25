# Daymark — Authoritative Requirements & Invariants

All functional and architectural requirements are frozen in `docs/` and `AGENTS.md`:
1. **Offline-first:** Core task management operates 100% offline; `INTERNET` and `REQUEST_INSTALL_PACKAGES` are restricted solely to the GitHub Releases updater.
2. **4-layer architecture:** Presentation -> Domain -> Data -> Platform; no direct DAO access from UI or ViewModels.
3. **Room V2 freeze:** No schema or migration changes without explicit user approval.
4. **Release identity:** `applicationId = "com.daymark.app"`, signing certificate SHA-256 `3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`.
5. **Testing & honesty:** Never skip regression tests or fabricate results; distinguish JVM/Robolectric tests from physical-device verification.
