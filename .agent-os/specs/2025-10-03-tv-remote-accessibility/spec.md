# Spec Requirements Document

> Spec: tv-remote-accessibility
> Created: 2025-10-03

## Overview

Ensure TV remote key mappings across the app adhere to architecture contracts and enforce accessibility/I18n requirements.

## User Stories

### Remote controls the app intuitively

As a TV viewer, I want the remote’s standard keys to perform expected actions so that navigation feels natural.

Global mapping from §12.2 must be implemented across the UI, including player overlays, EPG, and navigation.

### Accessible for all users

As an accessibility auditor, I want all focusable elements to have proper content descriptions and translations so that TalkBack users can navigate effectively.

All screens must comply with accessibility guidelines and mark strings translatable per §18 and §21.

## Spec Scope

1. **Remote Key Mapping Audit** - Implement and document key handling for D-pad, Back, Play/Pause, Fast-forward, Rewind, Info, Menu, Channel ±, number keys where applicable.
2. **Global Navigation Behavior** - Ensure Back navigates per route stack, Info toggles EPG overlay, Menu opens track panel in player, and Play/Pause interacts with MediaSession.
3. **Accessibility Baseline** - Verify all focusables have content descriptions, focus ring tokens, and TalkBack announcements (card title + ordinal) per §18.
4. **I18n Enforcement** - Ensure all user-facing strings are translatable and default to English, with fallback to `en` for TMDB language.
5. **Testing** - Provide automated tests (UI or instrumentation) verifying key events and accessibility semantics.

## Out of Scope

- Implementation of player overlay controls (covered separately) beyond verifying key bindings.
- Advanced accessibility semantics beyond baseline (deferred).

## Expected Deliverable

1. Remote mapping implementation and documentation validated through tests showing keys trigger expected actions.
2. Accessibility and I18n checks integrated into CI (lint/TestGate) confirming compliance.

