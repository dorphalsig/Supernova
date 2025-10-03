# Spec Requirements Document

> Spec: ui-shell-routes
> Created: 2025-10-03

## Overview

Build the Compose UI shell with navigation and top-level routes per Architecture, ensuring TV-focused sizing, focus behavior, and stringResource usage.

## User Stories

### Navigable TV UI
As a viewer, I want clear sections (Home, Movies, Series, Search, Profile, Settings) and detail/player routes so that I can navigate effortlessly on a TV remote.

Detailed workflow: Define routes and composables; use Providers for composition root; implement banners, rails, and focusable cards; enforce I18n stringResource usage.

## Spec Scope

1. **Routes** - Implement route schema: Home, Movies, Series, Search, MovieDetail/{id}, SeriesDetail/{id}, Player/{type}/{id}, Profile, Settings.
2. **Composition root** - Providers.kt binds interfaces from :domain to implementations.
3. **Focusable UI** - Components with focus ring, scale 1.06×, elevation 8dp; sizes per spec.
4. **I18n** - Use `stringResource(R.string.*)`; no hardcoded UI strings.

## Out of Scope

- Compose UI tests; custom DI frameworks.

## Expected Deliverable

1. Navigation and screens compile; routes accept String params.
2. Focus behavior and sizes match TV tokens; lint checks pass for I18n.
3. Providers wire implementations cleanly without frameworks.

