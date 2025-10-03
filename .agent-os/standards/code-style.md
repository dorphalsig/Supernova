# Supernova — Standards: Code Style (Kotlin/Android)

> Opinionated rules to keep code predictable, testable, and aligned with the Architecture Design Document. Exceptions require an explicit architecture change.

---

## Global
- **Formatting & Lint**: Detekt + Android Lint. Keep lines ≤100 chars, UTF‑8, LF, final newline.
- **Naming**: expressive, human‑readable. Avoid abbreviations. Name intent (e.g., `needsInitialSync()`).
- **Comments**: explain **why**, not what; keep current or delete.
- **Structure**: tests mirror prod packages (`src/test`, `src/androidTest`). Compose UI stays thin; logic in ViewModels/use‑cases.

## Kotlin Conventions
- **Packages**: `lowercase`.
- **Classes**: `PascalCase`; files one top‑level class when practical.
- **Functions/Vars**: `camelCase`; constants `UPPER_SNAKE_CASE`.
- **Nullability**: avoid `!!`; prefer safe calls and early returns.
- **Imports order**: stdlib → third‑party → project; blank line between groups.
- **Data classes**: small, focused; avoid anemic god models.
- **Side effects**: isolate IO/time/random/keystore/db at edges.
- **Error handling**: fail fast; never swallow exceptions; no `printStackTrace`.
- **Logging**: never `System.out`; use the project logger (wrapper over `android.util.Log`).
- **Concurrency**: no `GlobalScope`; inject dispatchers; structured tests with `runTest`.

## Compose UI
- **Strings**: user‑visible text via `stringResource(R.string.*)` only.
- **Focus & tokens**: scale 1.06× on focus; elevation 8dp; safe‑area left inset 90dp.
- **Components**: keep composables small; move business logic to ViewModels/use‑cases.
- **Images**: Coil with crossfade; preload hero + first 3 rails; subsequent on focus.

## Database & Querying
- Room with **FTS4** (`unicode61`, `remove_diacritics=2`).
- Queries remain simple: PK lookups, FTS `MATCH`, `ORDER BY position` for rails.
- DAO interfaces live in `:domain`; implementations in `:data`.

## Clean Code Limits (soft)
- **Classes** ≤ 350 LOC; **methods** ≤ 50 LOC.
- **Max nesting** ≤ 3 levels; use early return/refactor if deeper.
- **DRY + SOLID**: single responsibility; inject collaborators.

## Tests
- **Frameworks**: Unit = JUnit 5; Instrumented = AndroidJUnit4. Robolectric forbidden.
- **Naming**: `given_When_Then`; one behavior per test.
- **Annotations**: `@UseTestHarness` or `@PureUnitTest` for POJOs.
- **Harness**: `RoomTestDbBuilder`, `JsonFixtureLoader`, `MockWebServerExtensions`, `DbAssertionHelpers`, `FtsTestKit`, `SecureStorageTestKit`.
- **Coverage gate**: ≥70% enforced by **TestGate** (`build/TestGate.json`).

## Git & PRs
- **Commit message**:
  `[Single-Task] <short summary>`
- **PR title**:
  `<Module>: <Concrete change>  (Stateless Task)`
- **PR body must include**:
  - Change label: Behavior‑preserving / Scoped addition / Behavior change
  - 3‑line summary: what changed, what didn’t, why
  - Acceptance criteria checklist
  - Spec references (sections from Architecture Doc)
  - Self‑audit summary (TestGate): compile ok; tests pass; coverage ≥70%; Detekt/Lint ok; harness/fixtures ok; I18n for `:app` ok; instrumented scope ok/n.a.

## Exceptions & Overrides
- Breaking these rules requires explicit approval and a referenced architecture/spec change.

---

This style guide is authoritative for Supernova. Review changes against these rules before committing.
