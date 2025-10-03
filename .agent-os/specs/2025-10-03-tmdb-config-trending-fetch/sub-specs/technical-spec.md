# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-tmdb-config-trending-fetch/spec.md

## Technical Requirements

- Implement `TmdbClient` backed by OkHttp + Moshi streaming that attaches bearer auth, honors timeout/backoff policy, and caches responses in a 50 MB disk cache.
- `CatalogSync.runTmdbRefresh()` fetches `/configuration`, persists config to Room/Domain state, then fetches trending movies and TV, normalizing payloads to `TmdbMetadata` rows with type flags.
- Persist refresh timestamps (epoch seconds) and prune stale metadata older than 14 days to keep storage bounded.
- After trending persistence, call `PopularityRefresher.recomputeFirstPage()` followed by `RailMaterializer.rebuildAll(null)` to reflect new recommendations.
- Tests cover token fallback precedence (`SecureStorage` override), caching semantics (304/Cache-Control), and ensures network errors propagate as retriable per error model with exponential backoff verified via fake clock.

