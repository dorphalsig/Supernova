# Spec Requirements Document

> Spec: epg-overlay-navigation
> Created: 2025-10-03

## Overview

Deliver the live EPG overlay that surfaces Now/Next information, supports channel and day navigation, and integrates with player remote mappings per the architecture.

## User Stories

### Check what's playing now and next

As a live TV viewer, I want to press the Info button and see the current and upcoming programs for my channel so that I know whether to keep watching or switch.

The overlay must display Now/Next cards using local EPG data, falling back to channel numbers and titles when guide data is missing.

### Browse other channels without leaving playback

As a viewer, I want to browse programs on other channels and days from the overlay so that I can schedule my viewing without exiting the stream.

The overlay must allow Left/Right to change channels, Up/Down to shift days, and OK to tune to the highlighted program, respecting focus and remote mappings.

## Spec Scope

1. **Overlay Layout** - Compose overlay with current program summary, upcoming list, and channel/day navigation affordances as described in §5.6.
2. **Remote Integration** - Bind Info key to open overlay, D-pad to navigate channels/days, and OK to tune, using `PlayerController`/live playback hooks from §12.3.
3. **Data Binding** - Query `ProgramDao.nowNext()` for active channel and load additional schedule slices by day, caching results for offline browsing.
4. **Fallback Handling** - When EPG data missing, show channel number/name from `Stream` entity and disable day navigation gracefully.
5. **Testing** - Provide tests verifying Info key toggles overlay, navigation updates selection, and tuning calls into playback controller.

## Out of Scope

- Recording or reminders; overlay only tunes live playback.
- UI theming beyond reuse of existing player overlay tokens.
- Program metadata enrichment (covered by metadata spec).

## Expected Deliverable

1. Live EPG overlay integrated with player that supports Info-triggered Now/Next display, channel/day navigation, and tuning actions with automated tests.
2. Verified accessibility semantics ensuring overlay announcements include program titles and times for TalkBack users.

