# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-player-overlay-controls/spec.md

## Technical Requirements

- Build overlay composables using Compose Material3 TV components; align layout with §5.5 (bottom row, top info bar optional) and ensure focus order flows left→right, top→bottom.
- Hook remote key events via `MediaSession` callbacks and `Modifier.onPreviewKeyEvent` to map Play/Pause, FF, RW, Menu, Info, Back, and Channel ± keys per §12.2.
- Implement track panels as modal side sheets listing `TrackInfo` entries; selecting a track calls `PlayerController.selectAudioTrack()` or `selectSubtitleTrack()` (null disables subtitles) and updates local state.
- Seek operations call `PlayerController.seekBy(±10_000)` for both overlay buttons and hardware FF/RW keys; display scrub bar progress using player position flow.
- Overlay visibility uses coroutine timers to auto-hide after 5 seconds of inactivity; Back key toggles overlay before closing playback screen.
- Tests simulate key events and verify interactions via fake `PlayerController`; Compose UI tests ensure focus traversal and TalkBack content descriptions exist for each control.

