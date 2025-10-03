# Spec Requirements Document

> Spec: rail-materializer-ordering
> Created: 2025-10-03

## Overview

Implement rail materialization that precomputes membership and order into `RailEntry` so UI can render rails instantly and strictly order by `position`.

## User Stories

### Instant, Stable Rails
As a viewer, I want rails to appear immediately in a stable order so that browsing feels fast and predictable.

Detailed workflow: Materializer builds `RailEntry` rows for each rail (global or per-profile), assigns `position`, and writes to DB. UI retrieves via `RailEntryDao.list(railId, profileId)` and renders without additional sorting.

## Spec Scope

1. **Materializer** - `RailMaterializer.rebuildAll` and `.rebuildRails(railIds, profileId)` implement selection and ordering.
2. **Ordering** - UI orders strictly by `position`; no secondary sorts.
3. **Profile scope** - Support `profile_id` NULLS FIRST uniqueness; per-profile rails when applicable.
4. **Integration** - Run after popularity recompute; expose minimal fields for UI cards.

## Out of Scope

- Dynamic per-focus recomputation; speculative rail categories.

## Expected Deliverable

1. Rails render instantly with deterministic order from `RailEntry`.
2. Materializer can rebuild all or specific rails efficiently.
3. Uniqueness (`rail_id`, `profile_id` NULLS FIRST, `position`) enforced.

