# Product Roadmap

## Phase 1: MVP Foundation

**Goal:** Local‑first IPTV experience with fast navigation and reliable playback
**Success Criteria:** Auth + initial sync succeeds; Home/Movies/Series/Search usable; live playback with EPG overlay; search returns relevant results fast

### Features

- [ ] Quick‑auth ping and provider domain guard `[S]`
- [ ] Room schema (core entities, FTS4) and DAOs `[M]`
- [ ] XC catalog + EPG ingestion (streaming parsers) `[L]`
- [ ] TMDB configuration + trending fetch (stream + cache) `[M]`
- [ ] UI shell with Home/Movies/Series/Search routes `[M]`
- [ ] Player overlay (seek ±10s, audio/subtitles) `[M]`
- [ ] EPG overlay (Now/Next, channel/day navigation) `[M]`
- [ ] Secure storage for creds and TMDB token `[S]`

### Dependencies

- Room schema before ingestion and UI
- Network clients before sync engine

## Phase 2: Differentiators

**Goal:** Deterministic browsing with pre‑materialized rails and enriched discovery
**Success Criteria:** Rails render instantly in stable order; hero follows 7‑day no‑repeat; images and metadata enhance lists

### Features

- [ ] Rail materializer and UI ordering by position `[M]`
- [ ] Popularity cache for first two screenfuls `[M]`
- [ ] Hero selection logic with 7‑day de‑dup `[S]`
- [ ] TMDB metadata enrichment + Coil image loading/preload `[M]`
- [ ] Offline‑tolerant flows and graceful error states `[S]`
- [ ] Config/About screens with TMDB attribution and privacy notice `[S]`

### Dependencies

- MVP ingestion and UI from Phase 1

## Phase 3: Scale & Polish

**Goal:** Operational excellence, quality gates, and TV‑friendly ergonomics
**Success Criteria:** Scheduled refreshes work; quality gates green (TestGate); remote mappings and accessibility pass audits

### Features

- [ ] WorkManager schedules (EPG 20h, TMDB weekly, catalog weekly + manual) `[S]`
- [ ] HTTP policies (timeouts, backoff with jitter, rate limits, caching) `[S]`
- [ ] Dev menu (debug): seed fixtures, toggle fakes, clear DB `[S]`
- [ ] Testing harness integration and ≥70% coverage gate `[M]`
- [ ] TV remote mappings and accessibility/I18n enforcement `[S]`

### Dependencies

- Phase 1–2 complete; CI/TestGate configured

## Effort Scale

- XS: 1 day
- S: 2–3 days
- M: 1 week
- L: 2 weeks
- XL: 3+ weeks

