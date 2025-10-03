# Spec Requirements Document

> Spec: xc-catalog-epg-ingestion
> Created: 2025-10-03

## Overview

Implement streaming ingestion for XC IPTV catalog and XMLTV EPG into Room with batching and post-ingest hooks to keep the local catalog current and power live overlays.

## User Stories

### Fresh Catalog & EPG Offline
As an IPTV viewer, I want the app to ingest and update the catalog and EPG regularly so that I can browse and tune channels even when the network is flaky.

Detailed workflow: Stream-parse XC catalog endpoints for live, VOD, and series; for EPG, stream XMLTV and persist `Program`. Use batched transactions (200–500 rows), shadow tables + atomic swap, then refresh FTS, recompute PopularityCache, and rebuild rails.

## Spec Scope

1. **XC catalog ingestion** - `get_live_streams`, `get_vod_streams`, `get_series`, `get_series_info` via streaming clients.
2. **EPG ingestion** - Parse `/xmltv.php` with `XmlPullParser` and persist `Program`.
3. **Batching & swaps** - 200–500 rows per transaction; shadow tables + atomic swap into production tables.
4. **Post-ingest hooks** - Refresh FTS → recompute first-page popularity → rebuild rails.

## Out of Scope

- `/get.php` M3U ingestion; multi-provider merge; ad tech.

## Expected Deliverable

1. Streaming pipelines write catalog/EPG with bounded memory and retries.
2. Post-ingest hooks run in fixed order; UI reflects updated data deterministically.
3. Incremental runs handle partial updates safely.

