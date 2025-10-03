# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-xc-catalog-epg-ingestion/spec.md

## Technical Requirements

- Implement `CatalogSync.runXcCatalog` to invoke `XcClient` flows (`streamLiveStreams`, `streamVod`, `streamSeries`) and persist DTOs into Room via batched transactions using suspend-friendly cursors; call `seriesInfo` lazily per series to hydrate episodes.
- Implement `CatalogSync.runEpg` to stream XMLTV entries via pull parser, converting to `Program` rows keyed by `epg_channel_id` with Unix epoch boundaries; handle optional start/end filters from scheduling.
- Use `withContext(dispatcher)` to bound ingestion concurrency, limiting simultaneous network calls per dispatcher configuration (max 2 per host) and applying exponential backoff with jitter for 429/5xx responses per Architecture §8.2.
- Maintain `SyncState` records storing last cursor/offset counts for each endpoint to resume partial ingestions and skip unchanged data when domain guard retains provider identity.
- On successful ingestion, call `SearchIndexer.refresh()`, `PopularityRefresher.recomputeFirstPage()`, and `RailMaterializer.rebuildAll(profileId = null)` sequentially to uphold post-ingest order.
- Tests simulate streaming flows using fixtures, verifying batch sizes (200–500 rows), failure recovery, and hook invocation order using the sync module’s harness utilities.

