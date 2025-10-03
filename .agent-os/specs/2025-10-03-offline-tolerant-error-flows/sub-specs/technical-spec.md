# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-offline-tolerant-error-flows/spec.md

## Technical Requirements

- Implement connectivity observer feeding into view models; when offline, show cached data and disable network actions.
- Define shared error mapper translating `AppError` to copy/icon CTA; ensure localization by using string resources with placeholders.
- Compose offline banners and overlays per route, hooking Retry to quick-auth or sync triggers with exponential backoff respect.
- Tests cover offline detection (mock connectivity), error mapping output, and UI behavior when toggling between online/offline states.

