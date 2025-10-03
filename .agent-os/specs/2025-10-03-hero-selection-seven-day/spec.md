# Spec Requirements Document

> Spec: hero-selection-seven-day
> Created: 2025-10-03

## Overview

Implement hero selection logic for Home, Movies, and Series sections with a 7-day no-repeat guarantee per profile, prioritizing personalized then editorial content per architecture rules.

## User Stories

### Fresh hero each day

As a returning viewer, I want the hero banner to highlight new or relevant content each day so that the experience feels fresh.

Hero selection must log impressions, avoid repeating the same item for 7 days per profile, and fall back to editorial defaults when personalized options exhausted.

### Consistent hero per section

As a product owner, I want each section’s hero to follow its defined strategy so that users see the right content.

Home hero prioritizes personalized recommendations, Movies uses top trending movie, and Series uses top trending series; all follow the no-repeat guard.

## Spec Scope

1. **Selection Pipeline** - Implement hero resolver that checks `HeroImpression` history, filters out entries seen within 7 days, and chooses next candidate from prioritized sources.
2. **Source Priorities** - For Home: personalized list → editorial fallback. Movies: TMDB trending movies. Series: TMDB trending TV. Ensure fallbacks exist when lists empty.
3. **Impression Logging** - Record hero impressions (`HeroImpression` table) with profile ID, content ID, timestamp when hero displayed.
4. **Integration Hooks** - Expose hero selection to UI shell, allowing hero refresh triggers post-sync or when user changes profile.
5. **Testing** - Provide tests verifying 7-day exclusion, fallback order, and logging behavior.

## Out of Scope

- Hero CTA actions beyond launching detail/player screens.
- Generating personalized lists (assume provided by domain use case).
- Visual presentation of hero (covered by UI shell spec).

## Expected Deliverable

1. Hero selection service with no-repeat guard and tests covering selection paths and logging.
2. Data wiring ensuring hero updates propagate to UI and respect profile switching.

