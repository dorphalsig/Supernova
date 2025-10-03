# Spec Requirements Document

> Spec: player-overlay-controls
> Created: 2025-10-03

## Overview

Implement the player overlay for live and on-demand playback with seek ±10s controls, track selection panels, and remote key mappings defined in the architecture.

## User Stories

### Seek without leaving the stream

As a viewer watching a movie, I want to jump forward or backward 10 seconds using the remote so that I can replay or skip small segments without leaving playback.

The overlay must surface Seek −10/+10 buttons, respond to hardware fast-forward/rewind keys by calling `PlayerController.seekBy(±10_000)` milliseconds, and update the scrub bar accordingly.

### Choose audio and subtitle tracks

As an international viewer, I want to switch audio or subtitle tracks while watching so that I can enjoy content in my preferred language.

Pressing the Menu (⋮) key or selecting Audio/Subtitles from the overlay opens a side panel listing track labels from `PlayerController.audioTracks()`/`subtitleTracks()` and applies the selection immediately.

## Spec Scope

1. **Overlay Layout** - Compose UI for bottom control row (Back, Play/Pause, Seek −10/+10, Next/Prev for series, Audio, Subtitles, Settings) and optional top info bar as described in §5.5.
2. **Remote Key Mapping** - Map Play/Pause, Fast-forward, Rewind, Info, Menu, Channel ±, and Back keys per §12.2 using `MediaSession` callbacks.
3. **PlayerController Integration** - Bind overlay actions to `PlayerController` API, ensuring track selections persist for the session by media type.
4. **State & Visibility** - Show overlay on OK/Menu press, auto-hide after inactivity, and ensure Back dismisses overlay before exiting playback.
5. **Testing** - Provide unit/UI tests simulating key events to verify overlay visibility, seek operations, and track selection behavior.

## Out of Scope

- EPG overlay contents (handled by EPG spec).
- Playback engine implementation (ExoPlayer wiring) beyond overlay interactions.
- Skip intro/outro functionality (explicitly deferred).

## Expected Deliverable

1. Player overlay component integrated with the playback screen supporting seek, track selection, and remote mappings with automated coverage for key behaviors.
2. Accessibility and focus tests ensuring overlay controls are reachable via D-pad and expose content descriptions.

