# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-xc-catalog-epg-ingestion/spec.md

## Technical Requirements

- Clients: `XcClient.streamLiveStreams`, `.streamVod`, `.streamSeries`, `.seriesInfo`; `XcClient.streamEpg` for XMLTV.
- Parsing: Moshi `JsonReader` streaming; `XmlPullParser` for EPG; bounded memory (~1–2 MB).
- Batching: 200–500 rows; write into shadow tables; atomic swap into production.
- Retries: exponential backoff ×3 with full jitter; honor `Retry-After`; OkHttp timeouts per policy.
- Hooks: After ingest → refresh FTS → recompute first-page popularity → rebuild rails.
- Scheduling: See WorkManager spec for periodic runs; manual Refresh triggers catalog incremental.

