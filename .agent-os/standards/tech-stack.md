# Supernova — Standards: Tech Stack (Android TV)

> Authoritative inventory of technologies, modules, and policies for the Supernova Android TV application. Derived from the Architecture Design Document and Agents operating guide.

---

## Platforms & Language
- **Target**: Android TV API 24+
- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3
- **Media**: Media3
- **Persistence**: Room (SQLite) with **FTS4** (`unicode61`, `remove_diacritics=2`)
- **Networking**: OkHttp (streaming) + Moshi `JsonReader`; XML via `XmlPullParser`
- **Concurrency**: Kotlin Coroutines + Flow
- **Image Loading**: Coil
- **Scheduling**: WorkManager

## Repository Modules (Gradle subprojects)
- `:app` — UI shell, navigation, view models, composition root (providers)
- `:domain` — pure Kotlin models, mappers, use cases, shared interfaces
- `:data` — Room DB (FTS4), rails, popularity caches, DAO implementations
- `:network` — XC/TMDB clients (OkHttp/Moshi/XMLPull)
- `:sync` — ingestion pipelines, workers, cursors
- `:security` — Keystore secure storage
- `:testing-harness` — JVM test utilities
- `:testing-instrumented` — Android test utilities (FTS, secure storage)

Dependency shape (fixed):
```
:app ─► :domain, :sync, :security
:sync ─► :network, :data, :domain
:data ─► :domain
:network ─► (independent)
```

## DI & Composition
- **No DI framework.** Composition occurs in `:app` via `Providers.kt` factories.
- Cross‑module usage goes through **interfaces in `:domain`**. Concrete bindings in Providers.

## Data & Search
- **FTS engine**: `FTS4` virtual table `SearchFts(content="ContentIndex", title_norm, cast, keywords)`
- **Ranking**: bm25 boosts `title_norm×2.0`, `keywords×1.2`, `cast×1.0`
- **Queries**: simple PK lookups, FTS `MATCH`, and `ORDER BY position` for rails

## Networking & HTTP Policy
- OkHttp timeouts: connect 2s, read 3s, write 3s; call timeout 10s
- Backoff: on 429/5xx use exponential backoff with full jitter (base 250ms, factor×2, max 8s); honor `Retry‑After`
- Concurrency & rate:
  - **TMDB**: token‑bucket 10 rps (burst 20); Dispatcher `maxRequestsPerHost=8`, `maxRequests=16`; on 429 halve bucket for 60s
  - **XC**: Dispatcher `maxRequestsPerHost=2`, `maxRequests=4`
- Caching: TMDB responses cached 50 MB disk; XC no cache
- Compression: gzip enabled; transparent decoding

## Sync Engine & Scheduling
- Interfaces in `:domain.sync`: `SyncEngine`, `CatalogSync`, `RailMaterializer`, `PopularityRefresher`
- Post‑ingest sequence: refresh **FTS** → recompute **Popularity** (first page) → rebuild **Rails**
- Schedules:
  - **EPG** periodic 20h (flex 2h)
  - **TMDB trending/config** weekly
  - **XC catalog incremental** weekly + manual Refresh
  - Foreground: unique one‑shot `runIncremental()` if last success >24h on Home enter

## UI Components & Behavior
- Focusable primitives: focus ring, scale 1.06×, elevation 8dp
- Fixed sizes: Poster 180×270dp; Landscape 320×180dp; Rail gap 16dp; H spacing 24dp; banner 88dp; safe‑area left inset 90dp
- Preload policy: hero + first 3 rails on screen enter; subsequent rails preload on focus‑enter

## Security
- **SecureStorage** interface backed by Android Keystore (AES‑GCM). Keys per install
- **Credentials**: XC creds stored only in SecureStorage
- **TMDB token**: `BuildConfig.TMDB_TOKEN` injected via Gradle; runtime override `SecureStorage["tmdb.token"]` preferred if present; never log

## Testing & Quality Gates
- Unit tests: JUnit 5; instrumented tests: AndroidJUnit4 (only FTS parity & secure storage)
- Harness: `RoomTestDbBuilder`, `JsonFixtureLoader`, `MockWebServerExtensions`, `DbAssertionHelpers`, `FtsTestKit`, `SecureStorageTestKit`
- Coverage gate: ≥70% enforced by **TestGate** (`build/TestGate.json`)
- CI entries: default `:app:check`; run `:app:ciAllTests` when touching FTS schema/DAOs, secure storage, or instrumented paths

## I18n & Accessibility
- App strings in English; all strings translatable; UI text via `stringResource(R.string.*)`
- Lint: `HardcodedText` and `SetTextI18n` = error; TestGate audits I18n
- Accessibility: focusables have `contentDescription`; high‑contrast focus ring; TalkBack announces titles + ordinal

## Observability & Performance
- Logging: thin wrapper over `android.util.Log`; verbose in debug, errors only in release; no PII
- Performance: lazy image loading with TMDB size hints; preload hero + first 3 rails; log sync/materialization stats

## Non‑Goals (MVP)
- No Robolectric, Espresso, Compose UI tests; no DVR, M3U ingestion, skip‑intro/outro, ad tech, multi‑provider merge

---

This stack is normative for Supernova. Do not substitute libraries or change module contracts without an explicit architecture change.
