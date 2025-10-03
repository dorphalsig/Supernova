# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-workmanager-refresh-schedules/spec.md

## Technical Requirements

- Create WorkManager periodic requests: `EpgRefreshWorker` (20h interval, 2h flex, constraints CONNECTED + BATTERY_NOT_LOW), `TmdbRefreshWorker` (7d interval, 12h flex), `CatalogIncrementalWorker` (7d interval, CONNECTED + BATTERY_NOT_LOW).
- Manual refresh action enqueues unique work `manual-incremental-sync` with `ExistingWorkPolicy.KEEP`, invoking `SyncEngine.runIncremental()`.
- On Home resume, check last sync timestamp; if >24h, enqueue unique one-shot incremental work with `ExistingWorkPolicy.KEEP`.
- Workers report success/failure and reschedule with exponential backoff on failure per WorkManager defaults.
- Tests use WorkManager test APIs to verify intervals, constraints, unique work names, and gating logic.

