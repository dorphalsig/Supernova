# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-rail-materializer-ordering/spec.md

## Technical Requirements

- Implement `RailMaterializer` in `:sync` reading catalog data and writing to `RailEntry` using transactions that wipe old entries per scope before inserting new ones to uphold uniqueness.
- Define canonical rails (e.g., `trending_movies`, `continue_watching`, `editorial_spotlight`) in config and persist to `Rail` table during setup.
- For first two screenfuls (~6 rails), order entries by descending `PopularityCache.score`; subsequent rails follow static category order defined in Architecture §6.
- Each rail entry includes `contentType`, `contentId`, `position`, optional `score`; ensure `position` increments by 1 starting at 0 for stable ordering.
- On completion, call `RailEntryDao` to confirm counts, and notify UI via reactive stream/Flow.
- Tests use fixtures to assert ordering logic, ensure uniqueness constraint enforcement, and verify fallback when popularity data missing (default ordering maintained).

