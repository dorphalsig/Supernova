# Spec Requirements Document

> Spec: ui-shell-core-routes
> Created: 2025-10-03

## Overview

Deliver the Jetpack Compose TV shell that hosts Home, Movies, Series, and Search routes with deterministic navigation, hero layout, and focus behavior defined by the architecture wireframes.

## User Stories

### Browse core destinations with remote

As an IPTV viewer, I want to navigate between Home, Movies, Series, and Search using the TV remote so that I can quickly reach curated rails or search without confusion.

The shell must expose the fixed route schema, render the top app chrome (logo/status), and keep focus states stable when switching tabs.

### Search is always available

As a user looking for a specific title, I want the Search route to remain responsive and remember my results while I inspect details so that returning to Search feels instant.

The Search destination must load the search field, show FTS results grid per wireframe, and preserve scroll/focus state across route changes.

## Spec Scope

1. **Navigation Graph** - Implement Compose Navigation graph with routes `Home`, `Movies`, `Series`, and `Search`, plus transitions to detail/player destinations via route contracts.
2. **Home Layout** - Render hero (1920×480) with 7-day no-repeat placeholder integration, vertical rails with spacing per §5.2, and highlight focus scaling (1.06×) and elevation.
3. **Movies/Series Layouts** - Reuse Home composition filtered to relevant content types while maintaining identical spacing and focus rules.
4. **Search Route** - Provide search field at top, results grid using 180×270dp cards, empty state messaging, and connect to `SearchDao` results limited to 30 items.
5. **State & Error Surfaces** - Each destination consumes domain view models, surfaces `AppError` overlays, and integrates offline state messaging as defined in §4.4.

## Out of Scope

- Player overlays, EPG overlays, or detail screens (covered by separate specs).
- Config/Profile/Settings navigation beyond placeholders or stubs.
- Hero selection logic (handled by hero spec) beyond placeholder binding hooks.

## Expected Deliverable

1. Compose-based app shell with four working routes, focus handling, and navigation between them verified via unit/UI tests using harness utilities.
2. Snapshot or screenshot-based golden tests (where applicable) ensuring layout spacing, hero dimensions, and focus scaling match the architecture wireframes.

