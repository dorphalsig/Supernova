# Spec Requirements Document

> Spec: workmanager-refresh-schedules  
> Created: 2025-10-03

## Overview

Define WorkManager schedules that keep Supernova data fresh by aligning periodic refresh cadence and foreground/manual triggers with the Architecture Design Document §8.4.

## User Stories

### Manual refresh action
As a viewer who expects the Refresh action to work immediately, I want pressing Refresh to always queue the incremental catalog sync right away so the Home rails reflect any provider-side changes without delay.

**Detailed workflow:** Selecting the manual Refresh action enqueues a **unique** one-shot WorkManager request that runs the incremental catalog sync. The request uses the incremental worker entry point, **replaces any existing pending incremental work for that name**, and **runs without a last-run guard** so manual refresh always executes.

### Background schedules stay current
As an operator, I want the automated background schedules to keep EPG, TMDB, and catalog data within the supported freshness windows so nightly and weekly maintenance runs without manual intervention.

**Detailed workflow:** Configure WorkManager to run the EPG refresh as a **20h periodic** task (**2h flex**, constraints: `CONNECTED` + `BATTERY_NOT_LOW`), schedule **TMDB configuration/trending every 7 days** (**12h flex**), and issue a **7-day periodic incremental catalog sync** so background data is maintained even without manual refreshes.

### Foreground home entry guard
As a returning viewer opening the app, I want the app to queue a catch-up incremental sync only when the previous run is stale so foreground entry does not spam the provider while still updating old data.

**Detailed workflow:** When the app foregrounds onto Home, check the last successful incremental sync timestamp. If it exceeds **24 hours**, enqueue a **unique one-shot incremental** WorkManager request (keeping the most recent). The ≥24h guard **applies only to this foreground trigger**.

## Spec Scope

1. **EPG periodic worker** — Schedule a **20-hour** WorkManager periodic refresh with **2-hour flex** and constraints `CONNECTED` + `BATTERY_NOT_LOW`.
2. **TMDB periodic worker** — Schedule WorkManager periodic jobs for **configuration and trending every 7 days** with a **12-hour flex** window.
3. **Catalog periodic worker** — Maintain a **7-day periodic** WorkManager incremental catalog sync to ensure weekly baseline freshness.
4. **Manual refresh enqueue** — Ensure the manual Refresh action **always enqueues a unique one-shot incremental sync without a 24-hour guard**, replacing any pending incremental work.
5. **Foreground guard** — On entering Home, **only** enqueue the unique one-shot incremental sync if the last success **exceeds 24 hours**, keeping the guard **solely on the foreground trigger**.

## Out of Scope

- Changes to ingestion worker implementations beyond scheduling.
- Altering UI affordances beyond ensuring the Refresh action triggers the worker.

## Expected Deliverable

1. WorkManager configuration covering all periodic cadences and unique manual/foreground triggers defined above.
2. Documentation and instrumentation updated so manual refresh and guarded foreground triggers behave per §8.4.
