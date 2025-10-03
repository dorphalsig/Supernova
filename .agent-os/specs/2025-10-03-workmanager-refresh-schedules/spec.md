# Spec Requirements Document

> Spec: workmanager-refresh-schedules
> Created: 2025-10-03

## Overview

Configure WorkManager schedules for EPG, TMDB, and catalog refreshes as defined in the architecture, including manual refresh triggers and foreground checks.

## User Stories

### Data stays fresh automatically

As a viewer, I want Supernova to refresh guide and metadata on a predictable cadence so that the UI stays current without manual effort.

WorkManager must schedule EPG refresh every 20 hours, TMDB refresh weekly, and catalog incremental sync weekly, all with specified flex windows and constraints.

### Manual refresh when needed

As a user, I want to trigger a refresh manually from the UI so that I can get the latest catalog without waiting for the schedule.

Manual refresh should enqueue a unique one-shot incremental sync if the last success was over 24 hours ago.

## Spec Scope

1. **Periodic Work Requests** - Define WorkManager tasks for EPG (periodic 20h, flex 2h), TMDB (7 days, flex 12h), and catalog incremental (7 days) with constraints `CONNECTED`, `BATTERY_NOT_LOW` for EPG and catalog.
2. **Manual Refresh Trigger** - Implement manual refresh action accessible from UI, enqueuing `runIncremental()` when triggered.
3. **Foreground Triggers** - On Home entry, enqueue unique one-shot incremental if last success >24h, ensuring no duplicate runs.
4. **Worker Implementation** - Bind workers to sync engine methods, handle success/failure reporting via `SyncReport`.
5. **Testing** - Provide tests verifying scheduling parameters, unique work names, manual triggers, and last-success gating.

## Out of Scope

- Detailed sync logic (covered by ingestion spec).
- Notifications or UI progress beyond trigger states.
- Battery optimization overrides.

## Expected Deliverable

1. WorkManager configuration with periodic and manual sync triggers conforming to architecture schedules, validated by tests.
2. Documentation of work names, constraints, and manual trigger pathways for future reference.

