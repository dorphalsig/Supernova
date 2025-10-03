# Spec Requirements Document

> Spec: config-about-screens
> Created: 2025-10-03

## Overview

Create Config and About screens that display TMDB attribution, privacy notice, and allow re-opening privacy modal per architecture legal requirements.

## User Stories

### Manage provider settings

As a subscriber, I want a Config screen to update provider credentials and access About information so that I can manage my account.

Config should link to credential entry, show current provider status, and include navigation to About.

### Review TMDB attribution and privacy

As a user, I want to view attribution and privacy details so that I understand data usage.

About screen must show TMDB attribution text and logo, privacy notice, and allow re-opening from Config.

## Spec Scope

1. **Config Screen Layout** - Compose screen with provider status, credential management entry point, quick-auth status indicator, and button to open About.
2. **About Screen Content** - Display TMDB attribution (“This product uses the TMDB API but is not endorsed by TMDB.”) with logo, privacy notice modal, and legal links if needed.
3. **Privacy Modal** - Implement modal accessible on first run and from About, detailing local telemetry policy per architecture.
4. **Navigation Integration** - Wire Config and About routes into navigation graph (`Settings` route) and ensure focusable actions follow TV guidelines.
5. **Testing** - Provide UI tests verifying layout, accessibility labels, and presence of legal text.

## Out of Scope

- Actual credential editing forms (covered by other specs).
- Analytics tracking for settings interactions.
- Localization of legal copy beyond marking strings translatable.

## Expected Deliverable

1. Config and About screens meeting legal/privacy requirements with Compose implementations and tests.
2. Documentation of strings/assets used for TMDB attribution and privacy notice.

