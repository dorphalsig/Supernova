# Spec Requirements Document

> Spec: tmdb-config-trending-fetch
> Created: 2025-10-03

## Overview

Implement TMDB configuration and trending fetch routines that hydrate image base URLs, poster/backdrop sizes, and daily trending lists while respecting caching, rate limits, and token handling defined in the architecture.

## User Stories

### Images scale correctly across the UI

As a viewer browsing rails, I want posters and backdrops to load at crisp resolutions so that card art and hero backgrounds look sharp on TV.

Fetching TMDB `/configuration` must populate base URL and size options, persisting them locally for at least seven days to inform Coil image requests.

### Trending rails stay fresh

As a product manager, I want daily TMDB trending movies and TV lists available offline so that the Home screen’s editorial rails remain current even when the device loses connectivity.

The trending fetcher must call `/trending/movie/day` and `/trending/tv/day`, persist minimal metadata, and trigger popularity/rail refresh hooks per architecture guidance.

## Spec Scope

1. **TMDB Configuration Fetcher** - Retrieve `/configuration`, persist `base_url`, `poster_sizes`, and `backdrop_sizes`, and expose them through the domain layer for image loader sizing.
2. **Trending Fetcher** - Fetch daily movie and TV trending lists, persist minimal metadata (`id`, `title/name`, `release/first_air_date`, `genres`, `keywords`, `type`) into `TmdbMetadata` table with a refresh timestamp.
3. **Caching & Rate Limits** - Apply the shared OkHttp cache (50 MB), respect Cache-Control headers, and enforce TMDB token-bucket limits (10 rps, burst 20) with exponential backoff on 429/5xx responses.
4. **Token Handling** - Attach bearer token from `SecureStorage["tmdb.token"]` fallback to `BuildConfig.TMDB_TOKEN` without logging, aligning with Security §15.
5. **Post-Fetch Hooks** - After trending refresh, recompute first-page popularity and rebuild rails to reflect new scores.

## Out of Scope

- Metadata enrichment for catalog titles beyond trending (covered by enrichment spec).
- UI components that render trending rails.
- Scheduling cadence (handled by WorkManager spec).

## Expected Deliverable

1. Sync routines and domain interfaces that fetch TMDB configuration and trending data with tests covering caching behavior, token fallback, and hook invocation.
2. Data persistence verified via tests to ensure trending entries update timestamps, prune stale rows, and trigger popularity/rail rebuild sequences.

