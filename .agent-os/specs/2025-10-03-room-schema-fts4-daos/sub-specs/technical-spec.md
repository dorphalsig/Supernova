# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-room-schema-fts4-daos/spec.md

## Technical Requirements

- Create a Room database module in `:data` exposing DAOs bound to domain interfaces; annotate entities with exact fields, nullability, and indices listed in Architecture §7.1.
- Enforce uniqueness constraints: `Provider.domain` primary key, `RailEntry` composite unique (`rail_id`, `profile_id` NULLS FIRST, `position`), `PopularityCache` unique (`content_type`, `content_id`).
- Implement `SearchFts` as an `FTS4` external content table referencing a content table `ContentIndex` (per DDS) with triggers to maintain inserts/updates/deletes and configure the tokenizer `unicode61` with `remove_diacritics=2`.
- DAO queries must remain simple: PK lookups, `ORDER BY position`, `nowNext` limited to 2 results, and `MATCH` queries limited to 30, matching Architecture §7.3 contracts.
- Provide instrumented tests when necessary for FTS parity plus JUnit 5 tests verifying migrations, indices, triggers, and DAO behaviors using `RoomTestDbBuilder` and `FtsTestKit` harness utilities.

