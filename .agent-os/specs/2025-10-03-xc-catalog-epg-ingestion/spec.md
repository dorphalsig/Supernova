# Spec Requirements Document

> Spec: xc-catalog-epg-ingestion
> Created: 2025-10-03

## Overview

Build the XC catalog and XMLTV EPG ingestion pipelines that stream parse provider responses, batch writes into the Room schema, and honor the mandated post-ingest refresh order so the app maintains a fresh local catalog without overwhelming provider servers.

## User Stories

### Initial sync hydrates catalog locally

As a new subscriber, I want Supernova to ingest live channels, VOD, series, and EPG data during initial sync so that Home, Movies, Series, and Now/Next overlays have data even when offline.

The ingestion pipelines must stream responses from `/player_api.php` actions and `/xmltv.php`, persist minimal fields into Room tables, and record sync progress for resumability.

### Incremental updates respect provider load

As a provider operator, I want Supernova’s incremental sync to throttle requests and batch writes so that the service is not overloaded.

The sync implementation must reuse the shared OkHttp client with dispatcher limits, apply exponential backoff with jitter, and chunk database writes (200–500 rows per transaction) while maintaining `SyncState` cursors.

## Spec Scope

1. **Catalog Streaming Pipelines** - Implement streaming ingestion for live streams, VOD, series lists, and per-series episode info using the defined `XcClient` flows and persist to Room tables.
2. **XMLTV EPG Parser** - Parse `/xmltv.php` via `XmlPullParser`, emitting `Program` rows with start/end epochs while respecting optional `start`/`end` query bounds.
3. **Batching & Transactions** - Write ingestion batches of 200–500 rows using shadow tables and atomic swaps to minimize downtime and keep memory below 2 MB, per architecture guidance.
4. **Post-Ingest Hooks** - After each successful run, trigger FTS refresh, popularity recompute, and rail rebuild in the mandated order using `PopularityRefresher` and `RailMaterializer` interfaces.
5. **SyncState & Error Handling** - Maintain `SyncState` entries for each endpoint, resume partial ingestions, and surface failures with retry semantics aligning with the error model.

## Out of Scope

- TMDB configuration or metadata enrichment (handled by separate specs).
- WorkManager scheduling cadence (covered by the scheduling spec).
- UI updates or notifications; ingestion only exposes reports to higher layers.

## Expected Deliverable

1. Sync engine capable of `runInitial()` and `runIncremental()` that fully hydrates catalog and EPG data using streaming parsers with automated tests verifying batching, cursors, and hook invocation order.
2. Integration tests using fixtures to prove ingest pipelines persist expected rows, respect rate limits/backoff, and recover from mid-stream failures without corrupting the catalog.

