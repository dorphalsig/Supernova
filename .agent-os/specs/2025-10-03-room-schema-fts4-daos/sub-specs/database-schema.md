# Database Schema

This is the database schema implementation for the spec detailed in @.agent-os/specs/2025-10-03-room-schema-fts4-daos/spec.md

## Changes

- Create core tables: Provider, Profile, Stream, VodItem, Series, Episode, Program, TmdbMetadata, Rail, RailEntry, PopularityCache, SyncState, HeroImpression, SecureItem.
- Create `SearchFts` virtual table: `FTS4` (`unicode61`, `remove_diacritics=2`) with `content="ContentIndex"`.
- Indexes and uniqueness per Architecture §7.

## Specifications

- Enforce unique constraints: RailEntry (`rail_id`, `profile_id` NULLS FIRST, `position`); PopularityCache (`content_type`, `content_id`).
- Indexes: title/category/tmdb_id where specified; program channel+start composite.
- Foreign keys: Episode→Series.id; RailEntry→Rail.id; RailEntry→Profile.id; referential integrity enforced.
- FTS triggers: external-content triggers to mirror changes into `SearchFts`.

## Rationale

- Schema mirrors normative Architecture for deterministic rails, efficient lookups, and robust search.
- FTS boosts ensure relevant ranking; constraints protect data integrity.

