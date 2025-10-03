# Spec Requirements Document

> Spec: popularity-cache-first-page
> Created: 2025-10-03

## Overview

Implement the popularity cache that powers the first **two** screenfuls of rails purely from the TMDB-triggered refresh
pipeline described in architecture §§6–7. When TMDB trending/config ingestion finishes, the refresh hooks call
`PopularityRefresher.recomputeFirstPage()` to translate the new TMDB payloads into cache scores that `RailMaterializer`
consumes while rebuilding rails.

## User Stories

### Relevant First Impressions
As a viewer, I want the most popular items surfaced early so that discovery feels relevant without manual sorting.

Detailed workflow: the TMDB refresh pipeline (weekly full + incremental trending pulls) emits a
`tmdb_refresh_complete` hook. That hook runs `PopularityRefresher.recomputeFirstPage()` which
calculates popularity from the TMDB trending payload, writes the results into `PopularityCache`, then invokes
`RailMaterializer.rebuildRails(...)` so that the first two screenfuls order by popularity before stable category order
resumes.

## Spec Scope

1. **Popularity computation** – `PopularityRefresher.recomputeFirstPage()` derives scores exclusively from TMDB trending
   responses captured during the refresh pipeline and normalizes them to the `score` semantics in `PopularityCache`.
2. **Cache schema alignment** – Persist results in `PopularityCache(content_type, content_id, score, as_of_epoch)` with the
   (`content_type`, `content_id`) uniqueness constraint and descending score reads as defined in §7.
3. **Refresh hooks** – Wire the TMDB refresh completion hook so the sequence remains `FTS → PopularityCache → rails`
   rebuilds, matching the architecture’s refresh order.
4. **Consumers** – Ensure `RailMaterializer` pulls the cache entries to rank the first two screenfuls for each rail, while
   downstream consumers beyond that point continue to use stable category ordering.

## Out of Scope

- Personalized ranking, hero impressions, search boosting, or any local play-count feedback loops.
- Schema changes to `PopularityCache` or new refresh entry points beyond the TMDB pipeline.

## Expected Deliverable

1. Popularity scores computed from TMDB refresh payloads and persisted in `PopularityCache` with fresh `as_of_epoch`.
2. Materialized rails reflect cache-driven ordering for the first two screenfuls immediately after TMDB refresh hooks run.
3. Refresh cadence honors TMDB ingest ordering without introducing additional signal sources or rate-limit risk.
