# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-epg-overlay-navigation/spec.md

## Technical Requirements

- Overlay opens via Info key using `Modifier.onPreviewKeyEvent` and integrates with the player overlay state machine so Info toggles this panel while Menu toggles track selection.
- Layout renders Now and Next cards with program title, start/end times, and progress indicator; fetches data from `ProgramDao.nowNext(epgChannelId, nowEpoch)` and caches additional schedule data grouped by day.
- Channel navigation cycles through available streams using `Stream` data; pressing Left/Right updates `epgChannelId` and fetches new Now/Next asynchronously.
- Day navigation loads schedule offsets (±1 day) by reusing XMLTV data; disable controls when no data, and display fallback message.
- OK key triggers playback change via `PlayerController.play(MediaRef(MediaType.LIVE, streamId))`; Back or Info closes overlay.
- Tests simulate key events, verifying state transitions, fallback messaging when no EPG entries exist, and ensuring TalkBack strings include channel name + program time window.

