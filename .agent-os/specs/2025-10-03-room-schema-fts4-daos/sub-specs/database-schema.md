# Database Schema

This is the database schema implementation for the spec detailed in @.agent-os/specs/2025-10-03-room-schema-fts4-daos/spec.md

## Changes

- Introduce Room entities mirroring Architecture §7.1 tables with Room annotations for primary keys, indices, and foreign keys (e.g., `Episode.series_id` → `Series.id`).
- Add the `SearchFts` virtual table configured with `FTS4` external content referencing a consolidated `ContentIndex` view/table for titles, cast, and keywords.
- Define migrations from an empty database to version 1 that create all tables, constraints, and triggers atomically.

## Specifications

- Use `@Entity(tableName = "stream", primaryKeys = ["id"])` style declarations with `@Index` annotations matching each listed index name (`idx_stream_title`, `idx_vod_tmdb`, etc.).
- Implement `@Fts4(contentEntity = ContentIndex::class, tokenizer = "unicode61", tokenizerArgs = ["remove_diacritics=2"])` for the search table and create external triggers to sync on insert/update/delete.
- Write SQL migration scripts (or `Migration` objects) that create uniqueness constraints via `UNIQUE` indexes (`uniq_rail_pos`, `idx_pop_content`) and ensure foreign keys enforce cascade deletes where required by architecture (e.g., `Program.epg_channel_id`).

## Rationale

- Aligns Room schema with the normative Data Model so ingestion, rails, and search features share a consistent storage layer.
- FTS4 external content keeps write amplification low while supporting the mandated ranking multipliers for responsive search.
- Atomic migrations guarantee deterministic schema setup for TestGate SQL/FTS audits and prevent partial table creation during app upgrades.

