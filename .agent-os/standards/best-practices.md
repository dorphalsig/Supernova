# Supernova — Standards: Best Practices (Android TV)

> Operational guidance distilled from the Architecture Design Document and Agents operating guide. Follow these rules to deliver consistent, correct changes.

---

## 1) Ground Rules
- **Single source of truth**: follow the Architecture Design Document.
- **No scope creep**: do not add excluded features (DVR, full grid EPG, M3U, skip‑intro/outro).
- **Version pins**: use `libs.versions.toml` exactly. No upgrades without instruction.
- **FTS**: use **FTS4** with `unicode61` and `remove_diacritics=2`.
- **Streaming only**: OkHttp + Moshi `JsonReader`; `XmlPullParser` for XMLTV. Never buffer entire payloads.
- **Rails/Queries**: UI orders rails by `RailEntry.position`; queries remain simple (`ORDER BY position`).
- **Hero**: resolver + 7‑day de‑duplication.
- **Simplicity first**: implement the minimum logic; avoid speculative abstractions.

## 2) Modules & Composition
- Modules: `:app`, `:domain`, `:data`, `:network`, `:sync`, `:security`, `:testing-harness`, `:testing-instrumented`.
- Dependency shape is fixed; composition happens in `:app` via `Providers.kt` factories.
- All cross‑module usage goes through interfaces defined in `:domain`.

## 3) Entry Points & CI Tasks
- **Default (unit‑only)**: `:app:check`.
- **Run `:app:ciAllTests`** when touching: `src/androidTest/**`, FTS schema/DAO, or secure storage code.
- After tests: parse **TestGate JSON** at `build/TestGate.json` (root).

## 4) Testing Harness & Policies
- Frameworks: Unit = JUnit 5; Instrumented = AndroidJUnit4. Robolectric forbidden.
- Naming: `given_When_Then`; one behavior per test.
- Annotations: use `@UseTestHarness` (or `@PureUnitTest` for POJOs).
- Harness (§10.3): `RoomTestDbBuilder`, `JsonFixtureLoader`, `MockWebServerExtensions`, `DbAssertionHelpers`, `FtsTestKit`, `SecureStorageTestKit`.
- Coverage gate: ≥70% (enforced by TestGate). Instrumented scope: FTS parity & secure storage only.

## 5) Data & Search Rules
- **FTS sources**: Stream, Episode, Program; max results = 30.
- **Ranking**: exact > fuzzy > boosted (`title_norm×2.0`, `keywords×1.2`, `cast×1.0`).
- **Provider change**: same host ⇒ keep data; different host ⇒ wipe & re‑sync.
- **TMDB cadence**: preload ~7k once; weekly top‑up 200; on refresh recompute PopularityCache + rebuild rails.

## 6) Ingestion Rules
- **Transport**: OkHttp streaming; gzip preferred.
- **Parsing**: Moshi streaming for JSON, `XmlPullParser` for XMLTV.
- **Batching**: 200–500 rows per transaction; shadow tables + atomic swap.
- **Retries**: exponential backoff ×3; bounded memory (~1–2 MB).
- **Post‑hooks**: after ingest → refresh FTS, recompute PopularityCache, rebuild rails.

## 7) Rails, Hero & Popularity
- **Rails**: workers compute slices, write `RailEntry.position`.
- **Hero**: Personalized → Editorial → None; exclude CW/Trending; 7‑day no‑repeat.
- **Popularity**: applies to first ~6 rails; recomputed incrementally + weekly.

## 8) Screen Flow & Guards
- **Splash**: network + quick‑auth → Offline/Config/Profile.
- **PIN**: 4‑digit, 3 attempts, 5‑min lockout.
- **Resume thresholds**: <5% restart; 5–94% resume; ≥95% clear CW.

## 9) Agent Responsibilities
- Add small fixtures in `src/test/resources` (≤8 KiB).
- If FTS or secure storage are touched, add/update `androidTest`.
- Keep test DBs file‑backed; unique file per test.
- Update PopularityCache/RailEntry rebuild triggers when relevant code changes.
- Respect exclusions (no M3U, no DVR, etc.).

## 10) Pull Request Template
- **Commit**: `[Single-Task] <short summary>`
- **Title**: `<Module>: <Concrete change>  (Stateless Task)`
- **Body** includes:
  - Change label: Behavior‑preserving / Scoped addition / Behavior change
  - 3‑line summary (what changed, what didn’t, why)
  - Acceptance criteria checklist
  - Spec references (sections from Architecture Doc)
  - Self‑audit summary (TestGate): compile ok; tests pass; coverage ≥70%; Detekt/Lint ok; harness/fixtures ok; I18n ok/n.a.; instrumented ok/n.a.

## 11) Clean Code Guidelines
- **Simplicity first**: minimum logic; no speculative abstractions.
- **Tight scope**: each PR solves one requirement only.
- **DRY + SOLID**: avoid duplication; single responsibility; inject collaborators.
- **Size limits (soft)**: classes ≤350 LOC; methods ≤50 LOC.
- **Max nesting** ≤3 levels; prefer early returns.
- **Name intent**: clear helpers (e.g., `needsInitialSync()`).
- **Side effects at edges**: IO/time/random/keystore/db.
- **Concurrency**: no `GlobalScope`; inject dispatchers; use `runTest` in tests.
- **Logging**: never `System.out`; use project logger.
- **Error handling**: fail fast; never swallow exceptions.

## 12) Escalation Rules
If after **3 total attempts** the TestGate report still fails:
1) **Commit** what you have so far (normal commit style)
2) **Open a GitHub issue** with:
   - links to each failed TestGate report
   - the task instructions verbatim
   - suspected cause
   - commit hash reference
3) **Stop coding** until clarified; do not attempt a 4th change.

---

These practices are normative. Review against them after every change; refactor immediately if violated.
