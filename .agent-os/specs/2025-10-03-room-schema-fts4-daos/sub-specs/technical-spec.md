# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-room-schema-fts4-daos/spec.md

## Technical Requirements

- Entities: Implement all tables with types, indexes, FKs, uniqueness per Architecture §7.
- FTS: `FTS4` with `unicode61`, `remove_diacritics=2`; columns: `title_norm`, `cast`, `keywords`; ranking bm25 boosts: `title_norm×2.0`, `keywords×1.2`, `cast×1.0`.
- DAO contracts: `RailEntryDao.list`, `StreamDao.byId`, `VodDao.byId`, `SeriesDao.byId/episodes`, `ProgramDao.nowNext`, `SearchDao.search` under `com.supernova.domain.data`.
- Triggers: Maintain `SearchFts` via external-content triggers tied to `ContentIndex`.
- Performance: Avoid complex queries; use PK lookups and `ORDER BY position`.

