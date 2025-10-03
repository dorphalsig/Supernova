# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-player-overlay-controls/spec.md

## Technical Requirements

- API: `PlayerController` interfaces (play, pause, seekBy, audioTracks, subtitleTracks, selectAudioTrack, selectSubtitleTrack) per Architecture §12.1.
- Overlay behavior: Controls row per §5.5; scrub bar; Info opens EPG (Live) or details (VOD).
- Remote keys: Map global keys per §12.2 via MediaSession and key handling in player view.
- State: Track selection persisted per session by type; no cross-session persistence.
- UI: Compose components sized for TV; accessible contentDescription; I18n via stringResource.

