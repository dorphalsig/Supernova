# Spec Requirements Document

> Spec: tmdb-config-trending-cache
> Created: 2025-10-03

## Overview

Fetch TMDB configuration and trending lists (day) and cache responses for ≥7 days to support image sizing and enriched discovery across the app.

## User Stories

### TMDB Configuration & Trending
As a user, I want posters and backdrops to load correctly and see what’s trending so that discovery feels rich and up-to-date.

Detailed workflow: Retrieve `/configuration` (image base URL and sizes) and trending movie/tv (day); cache responses; use device locale; fallback to `en` if empty.

## Spec Scope

1. **Configuration fetch** - `TmdbClient.configuration()` and persist config.
2. **Trending fetch** - `TmdbClient.trendingMovieDay`, `.trendingTvDay` using locale.
3. **Caching** - Disk cache (50 MB) with Cache-Control; weekly refresh via WorkManager.
4. **Token management** - `BuildConfig.TMDB_TOKEN` with `SecureStorage["tmdb.token"]` override.

## Out of Scope

- Full details for every item; multi-week history beyond caching TTL.

## Expected Deliverable

1. Config and trending load with streaming parsing; cached for ≥7 days.
2. Images size hints applied to Coil; locale handling correct.
3. Token management is secure and log-free.

