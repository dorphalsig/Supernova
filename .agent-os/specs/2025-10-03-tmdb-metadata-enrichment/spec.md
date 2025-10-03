# Spec Requirements Document

> Spec: tmdb-metadata-enrichment
> Created: 2025-10-03

## Overview

Augment catalog items with TMDB metadata (genres, keywords, release dates) and configure Coil image loading/preloading per architecture UI token requirements.

## User Stories

### Rich details on rails and hero

As a viewer, I want posters and metadata (genres, release year) to display on rails and detail screens so that the content feels premium.

The enrichment pipeline must map XC titles to TMDB IDs, fetch metadata, and store it in `TmdbMetadata` for UI consumption.

### Images appear instantly

As a viewer scrolling rails, I want poster images to appear immediately without lag so that browsing feels smooth.

The UI layer must use Coil with the prescribed preload policy (hero + first 3 rails) and appropriate size selection from TMDB configuration.

## Spec Scope

1. **Metadata Matching** - Implement mapping from XC catalog items to TMDB IDs using search endpoints and caching results in `VodItem.tmdb_id`/`Series.tmdb_id`.
2. **Metadata Persistence** - Fetch details via TMDB `movie/{id}` / `tv/{id}` with keywords appended, storing genres, keywords, release dates in `TmdbMetadata` table.
3. **Image URL Construction** - Combine TMDB base URL and size configuration to generate poster/backdrop URLs for rails, hero, and detail screens.
4. **Coil Integration** - Configure Coil image loader with crossfade, disk cache, and preload policy (hero + first 3 rails on screen enter; on-focus preloads thereafter).
5. **Testing** - Provide tests verifying metadata enrichment, ID caching, and Coil request configuration (size selection) using fake image loader.

## Out of Scope

- TMDB configuration/trending fetch (handled separately).
- Offline placeholder artwork beyond default fallback assets.
- UI layout changes; only data binding and image loading behavior.

## Expected Deliverable

1. Metadata enrichment pipeline with persisted TMDB data linked to catalog entries and tests covering matching accuracy and caching.
2. Image loading configuration applying correct URLs and preload strategy validated via UI tests or screenshot comparisons.

