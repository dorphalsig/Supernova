# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-tmdb-metadata-enrichment/spec.md

## Technical Requirements

- Implement enrichment worker that reads catalog entries lacking TMDB IDs, performs TMDB search (movie/tv) with locale fallback, caches ID, and fetches detailed metadata with appended keywords.
- Persist metadata into `TmdbMetadata` and link to catalog tables via `tmdb_id`; update `VodItem`/`Series` rows accordingly.
- Provide helper to build image URLs selecting optimal size (e.g., `poster_sizes` choose 780 width for hero, 500 for cards) and fallback to placeholders when null.
- Configure Coil singleton with crossfade, disk cache, and custom preloader that preloads hero and first 3 rails on screen entry, using Compose `LaunchedEffect` for focus preloads.
- Tests cover ID matching heuristics, metadata persistence, and Coil request configuration using fake image loader verifying requested URLs and caching behavior.

