# Spec Requirements Document

> Spec: live-epg-overlay
> Created: 2025-10-03

## Overview

Implement a Live EPG overlay that displays Now/Next info and supports channel and day navigation using local `Program` data.

## User Stories

### See What's On Now/Next
As a viewer, I want to see the current and next programs for the tuned channel and shift channels/days quickly, so I can decide what to watch without leaving playback.

Detailed workflow: Overlay shows Now/Next with fallback to channel number + title if EPG missing; use D-pad to navigate channels and days; OK tunes.

## Spec Scope

1. **Now/Next info** - Query `ProgramDao.nowNext(epgChannelId, nowEpoch)` (≤2 items) and render.
2. **Navigation** - Up/Down days; Left/Right channels; OK tunes current focus.
3. **Fallbacks** - When EPG missing, show channel number and title.
4. **Integration** - Works with Player overlay; consistent remote keys.

## Out of Scope

- Full grid EPG; DVR; recording.

## Expected Deliverable

1. Overlay displays Now/Next reliably with fast queries.
2. Remote navigation behaves as specified; OK tunes correctly.
3. Fallbacks are graceful when EPG data is absent.
