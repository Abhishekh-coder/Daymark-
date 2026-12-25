# Daymark — Roadmap Reference

Authoritative history is maintained in `docs/IMPLEMENTATION_ROADMAP.md`.

## Preserved Milestones
- **V1 Core Roadmap (Phases 0–10):** Approved & Completed (Room V2 `rootSeriesId` lineage, local notifications, strict tracking, SAF AES-256-GCM backups, R8 hardening, physical-device scrolling optimization on `LAVA LEX402`, GitHub Releases + Obtainium distribution).
- **v2.5.0 Upgrade:** Avatar consistency, live deadline countdowns, atomic Bulk Add, Material 3 typography & `DesignTokens`.
- **v2.5.1 Stabilization (Phases 1–6):**
  - Phase 1: Update Dialog Redesign (`ReleaseNotesFormatter`, `UpdateDialogs`) — Completed.
  - Phase 2: Edit Task & Checkbox Restoration UX — Completed.
  - Phase 3: Task Lifecycle Semantics (`Late` vs `Overdue`, `detectPrematureSameDayMissed`, Daily Pending Tasks Reminder) — Completed.
  - Phase 4: Start -> End Time Picker Chaining — Completed.
  - Phase 5: Notification Reliability & Permission Hub (`NotificationPostResult`, `PermissionsAccessScreen`, `Send Test Notification`, scheduled `1m/5m/15m` `AlarmManager` retry alarms, bounded `256`-entry guard, strict `ReminderReceiver` validation) — Completed.
  - Phase 6: R8 Verification, Documentation Sync & `v2.5.1` Release — Completed (`220/220` JVM tests; physical-device validation pending).

## Next Work
No feature phase is active. New feature/fix phases require explicit user scoping and approval.
