# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-popularity-cache-first-screenfuls/spec.md

## Technical Requirements

- Implement `PopularityRefresher` with coroutine pipeline combining TMDB trending (scores normalized to 0–1) and local metrics (e.g., hero impressions decay) into final scores.
- Persist results in `PopularityCache` table, updating `as_of_epoch` and ensuring uniqueness on (`content_type`, `content_id`); remove stale entries beyond configured limit (e.g., keep top 200).
- Provide DAO queries returning ordered results by `score DESC` limited to required count for first screenful rails.
- Trigger recomputation after TMDB refresh and after ingestion completes; ensure pipeline runs off main thread and handles transient failures with retries/backoff.
- Tests cover scoring normalization, upsert behavior, pruning, and fallback when TMDB data unavailable (use local metrics only).

