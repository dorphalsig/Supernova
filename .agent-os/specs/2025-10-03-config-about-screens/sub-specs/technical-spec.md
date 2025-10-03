# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-config-about-screens/spec.md

## Technical Requirements

- Implement Config screen composables using focusable buttons/cards adhering to TV component sizes; display provider domain, credential last verified timestamp, and quick-auth status indicator.
- About screen shows TMDB attribution text and logo asset (provided via resources), plus privacy notice copy; include button to open modal describing local telemetry policy.
- Hook Config route into navigation under `Settings`, ensuring Back navigation returns to previous screen and focus order logical.
- Strings marked translatable; use `stringResource` with placeholders for dynamic content.
- Tests verify presence of attribution text, privacy modal accessibility, and focus traversal using Compose UI tests.

