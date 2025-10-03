# Spec Requirements Document

> Spec: room-schema-fts4-daos
> Created: 2025-10-03

## Overview

Establish the canonical Room database for Supernova, implementing the mandated entities, indexes, and FTS4 virtual table so domain modules can query live streams, VOD, series, rails, popularity, and hero history exactly as defined by the architecture contracts.

## User Stories

### Domain layer loads canonical data

As a domain developer, I want deterministic Room entities and DAO contracts so that the domain module can expose streams, rails, search hits, and hero impressions without leaking data-layer concerns.

DAO implementations must match the domain interfaces, rely on simple indexed queries, and back the TV UI use cases described in the architecture document.

### Search returns results instantly

As a viewer using the search route, I want relevant results to appear immediately so that I can jump to live channels or on-demand content without delays.

The Room schema must include the `SearchFts` virtual table with FTS4 `unicode61` tokenizer, external content triggers, and ranking boosts to guarantee ≤30 matches sorted per bm25 weights.

## Spec Scope

1. **Room Entities & Indices** - Define `Provider`, `Profile`, `Stream`, `VodItem`, `Series`, `Episode`, `Program`, `TmdbMetadata`, `Rail`, `RailEntry`, `PopularityCache`, `SyncState`, `HeroImpression`, and `SecureItem` with exact columns and uniqueness constraints.
2. **FTS4 Search Table** - Implement the `SearchFts` external-content virtual table with required triggers and ranking multipliers (`title_norm×2.0`, `keywords×1.2`, `cast×1.0`).
3. **DAO Implementations** - Provide Room DAO classes that satisfy `RailEntryDao`, `StreamDao`, `VodDao`, `SeriesDao`, `ProgramDao`, and `SearchDao` signatures with simple indexed queries.
4. **Schema Tests** - Supply migration/DAO tests validating table creation, unique constraints, FTS triggers, and DAO method behavior using the testing harness utilities.

## Out of Scope

- Network ingestion or synchronization workflows that populate the tables.
- ViewModel or UI wiring that consumes the DAOs.
- Secure storage keystore implementation (handled separately).

## Expected Deliverable

1. Room database module exposing the full schema, DAOs, and migrations with automated tests covering entity creation, FTS maintenance, and DAO query correctness.
2. Verified schema dump or migration test ensuring constraints (unique rail positions, popularity uniqueness, provider domain PK) align with the architecture definitions.

