# Spec Requirements Document

> Spec: room-schema-fts4-daos
> Created: 2025-10-03

## Overview

Implement the Room database schema and FTS4 virtual table with DAO interfaces exactly as defined in the Architecture document to enable local-first operation and fast search.

## User Stories

### Stable Local Catalog & Search
As a developer and user, I want a well-defined local schema and FTS search so that UI screens load instantly and search results are relevant and fast.

Detailed workflow: Define entities (Provider, Profile, Stream, VodItem, Series, Episode, Program, TmdbMetadata, Rail, RailEntry, PopularityCache, SyncState, HeroImpression, SecureItem) and FTS4 `SearchFts`. Implement DAO interfaces with simple PK, FTS MATCH, and `ORDER BY position` queries.

## Spec Scope

1. **Entities & tables** - Create all tables and indexes per §7 of Architecture.
2. **FTS4 virtual table** - Implement `SearchFts(content="ContentIndex", title_norm, cast, keywords)` with ranking boosts.
3. **DAO interfaces** - Provide DAO contracts under `:domain` and implementations in `:data`.
4. **Triggers** - External-content triggers to maintain FTS parity.

## Out of Scope

- New tables not in Architecture; advanced queries; migration paths beyond initial.

## Expected Deliverable

1. Room compiles with schema matching the spec; indexes and constraints enforced.
2. DAOs return correct results and ordering; FTS ranking follows boosts.
3. Tests validate FTS parity and DAO behavior using harness utilities.

