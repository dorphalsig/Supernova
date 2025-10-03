# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-hero-selection-seven-day/spec.md

## Technical Requirements

- Implement hero resolver service pulling candidate lists from personalized use case (Home) or TMDB trending caches (Movies/Series); filter by `HeroImpression` where `shown_at` ≥ now−7 days.
- When no candidates remain, allow fallback to editorial default defined in configuration while resetting exclusion window.
- Log selected hero via `HeroImpressionDao.insert(profileId, contentId, shownAt)` and expose reactive Flow to UI for updates.
- Provide unit tests covering filtering, fallback selection, and ensuring new impressions recorded only when hero changes.

