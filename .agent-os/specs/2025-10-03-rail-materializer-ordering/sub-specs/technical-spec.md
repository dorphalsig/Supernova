# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-rail-materializer-ordering/spec.md

## Technical Requirements

- API: `RailMaterializer` with `rebuildAll(profileId)` and `rebuildRails(railIds, profileId)` per Architecture §8.3.
- Selection: Build membership from content sources (e.g., popularity, editorial lists) according to scope; first two screenfuls influenced by popularity; beyond stable category order.
- Ordering: Write `RailEntry(rail_id, profile_id?, content_type, content_id, position, score?)` and enforce uniqueness.
- Performance: Run after popularity recompute; batch writes; use transactions.
- UI: `RailEntryDao.list` returns refs for cards; UI orders by `position` only.

