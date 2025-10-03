# Spec Requirements Document

> Spec: rail-materializer-ordering
> Created: 2025-10-03

## Overview

Implement the rail materializer that composes Home/Movies/Series rails in Room’s `RailEntry` table using popularity ordering for the first two screenfuls and stable category ordering thereafter, as defined in the architecture.

## User Stories

### Rails load instantly with deterministic order

As a viewer, I want rails to appear immediately when opening Home so that I can browse without waiting for network calls.

The materializer must precompute rail entries during sync, storing `RailEntry` rows ordered by `position`, and ensure UI queries return results in deterministic order.

### Popular content appears first

As a product owner, I want the most popular movies and shows to fill the first two screenfuls so that engagement increases.

The materializer should integrate `PopularityCache` scores to rank rails and entries for initial sections, falling back to category order afterward.

## Spec Scope

1. **Rail Definitions** - Maintain canonical rail list (`Rail` table) with IDs, titles, and scopes (Home/Movies/Series) matching architecture strategy.
2. **Materialization Pipeline** - Implement `RailMaterializer` service that reads domain models, selects items per rail rules, and writes ordered `RailEntry` rows with unique (`rail_id`, `profile_id`, `position`).
3. **Popularity Integration** - Use `PopularityCache` to determine ordering for first two screenfuls; store `score` values for analytics but rely on `position` for UI queries.
4. **Profile Awareness** - Support optional `profile_id` scoping (null = global) to allow future personalization while keeping MVP hero logic intact.
5. **Testing** - Provide unit/integration tests verifying ordering logic, uniqueness constraints, and fallback behavior when popularity data is missing.

## Out of Scope

- Hero selection logic (covered by hero spec).
- UI rendering of rails (handled by UI shell spec).
- Ingestion of catalog data (handled by ingestion spec).

## Expected Deliverable

1. Rail materializer implementation and tests ensuring deterministic `position` ordering, popularity integration, and data freshness triggers post-ingest.
2. Documentation or fixtures validating that first two screenfuls reflect popularity while subsequent rails follow stable category sequences.

