# Spec Requirements Document

> Spec: player-overlay-controls
> Created: 2025-10-03

## Overview

Implement VOD and Live player overlay with controls and track management consistent with TV remote mappings and MediaSession.

## User Stories

### Control Playback Easily
As a viewer, I want clear controls for play/pause, seek, audio/subtitles, and next/prev (series), so that I can manage playback smoothly with a TV remote.

Detailed workflow: Overlay shows scrub bar + controls; audio/subtitles panels list tracks; selections apply immediately; Info opens details or EPG.

## Spec Scope

1. **Overlay controls** - Back, Play/Pause, Seek −10/+10, Next/Prev (series), Audio, Subtitles, Settings.
2. **Track panels** - Audio/Subtitles selectable with immediate application; subtitle disable via null.
3. **Remote mappings** - Use MediaSession transport for play/pause; map FF/RW to ±10s; Info shows EPG/details.
4. **State** - Track selection persists per session by type.

## Out of Scope

- Skip intro/outro; ad tech; multi-profile playback history.

## Expected Deliverable

1. Overlay and controls function via remote keys; MediaSession integrated.
2. Audio/subtitle track selection panels work and persist for session.
3. Info opens EPG in Live and details in VOD.

