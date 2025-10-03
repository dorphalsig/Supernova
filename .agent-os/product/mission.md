# Product Mission

## Pitch

Supernova is a lean Android TV application that helps IPTV subscribers discover and watch live channels, movies, and series faster by locally ingesting XC catalogs with TMDB metadata, pre‑materializing rails, and delivering an offline‑tolerant, deterministic TV UI.

## Users

### Primary Customers

- IPTV subscribers on Android TV: Want fast, reliable browsing and playback using provider credentials.
- Households with a shared TV device: Need simple profiles and predictable first‑screen content.

### User Personas

**Tech‑savvy IPTV Viewer** (25–45 years old)
- Role: Subscriber using an Android TV device
- Context: Logs in with XC provider credentials; browses VOD/live regularly
- Pain Points: Laggy, network‑bound UIs; inconsistent hero/rails; unreliable EPG
- Goals: Instant tune‑in, smooth navigation, predictable ordering, low data use

**Household Profile User** (10–70 years old)
- Role: Family member using shared device
- Context: Wants quick access to favorites with minimal setup
- Pain Points: Confusing layouts; repeated hero items; hard to find recent shows
- Goals: Clear sections, stable rails, non‑repeating hero highlights

## The Problem

### Network‑bound UIs cause stutter and timeouts
Remote calls during navigation lead to slow lists and inconsistent first paint. User confidence drops when the first screen changes unpredictably.

Our Solution: Stream‑parse data into a local Room DB and pre‑materialize rails for instant, deterministic ordering.

### Discovery suffers without high‑quality metadata
Sparse or inconsistent provider metadata makes it hard to surface relevant items and power search.

Our Solution: Enrich with TMDB metadata and use FTS4 with tuned ranking to power fast, relevant search.

### Live TV needs context at a glance
Without Now/Next overlays and predictable channel navigation, tuning live content is frustrating.

Our Solution: Local EPG ingestion and a TV‑friendly overlay with Now/Next and quick surf controls.

## Differentiators

### Deterministic, pre‑materialized rails
Unlike typical IPTV apps that query on focus, Supernova computes rails ahead of time and the UI always orders by position. This yields immediate navigation and a stable first impression (see Architecture §§5–6, 7.1 Rail/RailEntry).

### Local‑first with streaming ingestion
Unlike UIs that fetch on demand, Supernova stream‑parses XC/TMDB and persists locally, reducing round‑trips and eliminating list jank (Architecture §§2, 8.1–8.3).

### Predictable hero with 7‑day de‑dup
Instead of ad‑hoc featured items, Supernova enforces a 7‑day no‑repeat policy per profile and falls back deterministically (Architecture §6 and Operative §8).

## Key Features

### Core Features

- Quick‑auth and provider domain guard to protect local catalogs
- Local Room DB with FTS4 search and bm25 boosts
- XC catalog + EPG ingestion with Moshi/XmlPull streaming parsers
- TMDB metadata integration for richer discovery and artwork
- Pre‑materialized rails; UI orders strictly by position
- Hero selection with editorial/personalized fallback and 7‑day de‑dup
- Player overlay for VOD/Live: seek, audio/subtitle tracks, info
- EPG overlay (Live): Now/Next, day/channel navigation
- Offline‑tolerant UI: browse from local cache with graceful errors
- Secure storage for credentials and TMDB token (AES‑GCM)

### Collaboration Features

- Profiles and stable first‑screen experience for households
- Config and About (with TMDB attribution and privacy notice)
- Developer/dev‑menu seeding in debug for team workflows

