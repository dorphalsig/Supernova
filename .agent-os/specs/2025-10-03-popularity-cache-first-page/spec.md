# Spec Requirements Document

> Spec: popularity-cache-first-page
> Created: 2025-10-03

## Overview

Implement a popularity cache to rank items for the first screenfuls of rails, refreshing from TMDB trending data to guide early rail ordering.

## User Stories

### Relevant First Impressions
As a viewer, I want the most popular items surfaced early so that discovery feels relevant without manual sorting.

Detailed workflow: When the TMDB refresh pipeline completes (architecture §§6‑7), invoke `PopularityRefresher.recomputeFirstPage()` to translate the refreshed TMDB trending payloads into scores. Persist them into `PopularityCache`, then allow `RailMaterializer.rebuildRails(...)` to consume those scores for the first screenfuls; beyond that, stable category ordering applies.

## Spec Scope

1. **Popularity computation** - `PopularityRefresher.recomputeFirstPage()` derives scores solely from TMDB trending responses captured during the refresh pipeline.
2. **Cache schema** - Persist results in `PopularityCache(content_type, content_id, score, as_of_epoch)` with unique (`content_type`, `content_id`).
3. **Integration** - `RailMaterializer` reads `PopularityCache` to drive ordering for the first screenfuls before falling back to stable category order.
4. **Refresh cadence** - Trigger recompute immediately after TMDB trending/config ingestion and ensure the weekly TMDB job re-runs the popularity update in the post-ingest order (FTS → popularity → rails).

## Out of Scope

- Personalized ranking beyond the first screenfuls governed by the cache.

## Expected Deliverable

1. Popularity scores computed efficiently and persisted.
2. Materialized rails reflect popularity in early positions.
3. Refresh cadence maintained without exceeding rate limits.

