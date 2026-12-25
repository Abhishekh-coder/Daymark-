# Daymark — Authoritative Agent & Engineering Instructions

This `AGENTS.md` file is the single authoritative workspace instruction file for the **Daymark** Android repository (`com.daymark.app`). Do not create duplicate or contradictory `GEMINI.md` files.

---

## 1. Authority & Precedence Hierarchy

1. **Approved Daymark Architecture & Explicit User Decisions** (`docs/` and explicit user approvals) **override all tool defaults**.
2. **GSD Core** (`.agents/`, `.planning/`): Owns project requirements, specifications, phase planning, dependency/risk analysis, and implementation tracking (`Discuss -> Plan -> Execute -> Verify -> Ship`).
3. **Superpowers** (Antigravity Marketplace plugin): Owns in-phase engineering skills (`brainstorming`, `test-driven-development`, `systematic-debugging`, `verification-before-completion`). Never let Superpowers create a competing phase/project-management lifecycle when GSD is managing phases.
4. **CodeRabbit** (`.coderabbit.yaml` via GitHub App): Provides independent **advisory** Pull Request reviews. Never automatically accept or apply CodeRabbit suggestions—evaluate every finding independently against Daymark code and approved architecture.

---

## 2. Non-Negotiable Project Safety Rules

- **No unapproved Room migrations:** Room database is **Version 2** (`app/schemas/.../2.json`). Never modify entities, DAOs, or schema versions without explicit user approval.
- **No identity or signing changes:** Preserve `applicationId = "com.daymark.app"` and the established release signing identity (`SHA-256: 3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`).
- **Preserve 4-layer offline-first architecture:** Presentation (Jetpack Compose + Material 3 + ViewModels) -> Domain (Pure Kotlin engines & use cases) -> Data (Room V2, DataStore, SAF AES-256-GCM backup) -> Platform (`AlarmManager`, `NotificationManager`, WorkManager analytics-only). Compose UI and ViewModels must never access Room DAOs directly.
- **No silent architectural rewrites:** Preserve existing approved behavior (including Phase 3 `Late` vs `Overdue` semantics, Phase 4 Start->End picker chaining, Phase 5 `NotificationPostResult` + bounded `AlarmManager` `1m/5m/15m` retry alarms, and in-app GitHub Releases updater).
- **No skipped or fabricated tests:** Never skip regression tests or claim a check passed without actual execution output after the final edit. Distinguish JVM/Robolectric simulation from physical-device verification (`adb devices -l`).
- **No automatic Git or release actions:** Never commit, push, merge, tag, bump `versionCode`/`versionName`, or publish a GitHub Release without explicit user authorization.
- **Phase gates:** Every significant feature requires an implementation plan and acceptance criteria. Stop at phase boundaries and wait for user approval.

---

## 3. Standard Engineering Workflow

1. **Understand & Plan (GSD Core):** Inspect existing code/docs (`docs/` + `.planning/`) and prepare a phased plan with acceptance criteria; await approval.
2. **Execute with Discipline (Superpowers + Antigravity):** Apply only relevant skills (`brainstorming`, `systematic-debugging`, `test-driven-development`, `verification-before-completion`) during approved implementation.
3. **Verify Locally:** Run `.\gradlew.bat testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin` (and `assembleRelease` / `lintDebug` when applicable). Check `adb devices -l` for hardware availability.
4. **PR & Independent Review (When Authorized):** Push a feature/fix branch and open a Pull Request; let CodeRabbit review it; evaluate findings against Daymark architecture before fixing; re-run regression tests and await approval before merge or release.
