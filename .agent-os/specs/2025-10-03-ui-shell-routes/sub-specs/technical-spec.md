# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-ui-shell-routes/spec.md

## Technical Requirements

- Navigation: Implement route schema with String params; use Compose Navigation or app router; routes: Home, Movies, Series, Search, MovieDetail/{id}, SeriesDetail/{id}, Player/{type}/{id}, Profile, Settings.
- Composition Root: `Providers.kt` binds :domain interfaces to concrete implementations; no DI framework.
- UI Components: Focusable primitives with focus ring, scale 1.06×, elevation 8dp; sizes: Poster 180×270dp; Landscape 320×180dp; Rail gap 16dp; H spacing 24dp; left inset 90dp; TopAppBanner 88dp.
- I18n: All user-visible text via `stringResource(R.string.*)`; lint rules `HardcodedText` and `SetTextI18n` enforced; TestGate audits I18n.
- Performance: Preload hero + first 3 rails on screen enter; subsequent rails preload on focus-enter; Coil with crossfade and default caches.

