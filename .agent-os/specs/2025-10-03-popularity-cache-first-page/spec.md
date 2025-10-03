# Spec Requirements Document

> Spec: popularity-cache-first-page
> Created: 2025-10-03

## Overview

Implement a popularity cache to rank items for the first two screenfuls of rails, updating incrementally and weekly to guide rail ordering and hero candidates.

## User Stories

### Relevant First Impressions
As a viewer, I want the most popular items surfaced early so that discovery feels relevant without manual sorting.

Detailed workflow: Compute popularity scores from TMDB trending and local signals; write to `PopularityCache`; materializer uses this to order the first two screenfuls; beyond that, stable category order applies.

## Spec Scope

1. **Popularity computation** - `PopularityRefresher.recomputeFirstPage()` aggregates signals into scores.
2. **Cache schema** - Use `PopularityCache(content_type, content_id, score, as_of_epoch)` with unique index.
3. **Integration** - Materializer reads cache; rail ordering influenced for first two screenfuls.
4. **Refresh cadence** - Incremental updates after TMDB fetches; weekly recompute.

## Out of Scope

- Personalized ranking beyond first two screenfuls.

## Expected Deliverable

1. Popularity scores computed efficiently and persisted.
2. Materialized rails reflect popularity in early positions.
3. Refresh cadence maintained without exceeding rate limits.

