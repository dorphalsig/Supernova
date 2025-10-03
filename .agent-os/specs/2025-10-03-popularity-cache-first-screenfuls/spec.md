# Spec Requirements Document

> Spec: popularity-cache-first-screenfuls
> Created: 2025-10-03

## Overview

Develop the popularity cache that ranks live, movie, series, and episode content to power the first two screenfuls of rails, refreshing whenever TMDB data updates.

## User Stories

### Popular hits bubble to the top

As a user, I want the Home screen’s initial rails to show trending and high-engagement content so that I can decide quickly what to watch.

The popularity cache must compute scores from TMDB trending lists and local engagement signals, storing them in `PopularityCache` for quick ordering.

### Cache stays current with refreshes

As an operator, I want popularity rankings to refresh after metadata updates so that stale scores don’t linger.

`PopularityRefresher.recomputeFirstPage()` should run after TMDB refreshes or catalog updates, recomputing scores and timestamps.

## Spec Scope

1. **Scoring Inputs** - Combine TMDB trending results with local play counts or hero impressions (where available) to produce normalized scores.
2. **Cache Persistence** - Persist scores in `PopularityCache` table with `content_type`, `content_id`, `score`, and `as_of_epoch`, ensuring uniqueness constraints.
3. **Refresh Workflow** - Implement `PopularityRefresher.recomputeFirstPage()` to recompute top N entries and prune stale records, triggered post-TMDB fetch and ingestion.
4. **Consumption Interface** - Expose API for rail materializer and search booster to read ordered popularity data limited to the first two screenfuls (~6 rails worth).
5. **Testing** - Provide unit tests verifying scoring normalization, timestamp updates, and fallback when TMDB data missing (e.g., degrade to local play counts).

## Out of Scope

- UI rendering of rails (handled elsewhere).
- TMDB fetch mechanics (covered by TMDB spec).
- Long-term analytics pipelines beyond caching first-screenful popularity.

## Expected Deliverable

1. Popularity cache subsystem with tests ensuring deterministic ordering, freshness timestamps, and integration hooks for rail materializer.
2. Documentation of scoring algorithm and fixtures proving fallback behavior when TMDB trending data unavailable.

