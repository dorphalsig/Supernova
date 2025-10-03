# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-live-epg-overlay/spec.md

## Technical Requirements

- DAO: Implement `ProgramDao.nowNext(epgChannelId, nowEpoch)` returning ≤2 items ordered by start.
- Overlay: Compose panel rendering Now/Next and fallback (channel number + title) when EPG missing.
- Remote keys: Up/Down days; Left/Right channels; OK tunes; Back closes overlay.
- Performance: Query by composite index `idx_prog_channel_start`; use device timezone for rendering.
- I18n & Accessibility: stringResource usage; contentDescription for focusables.

