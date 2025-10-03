# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-ui-shell-core-routes/spec.md

## Technical Requirements

- Use Compose Navigation with a single-activity architecture; define routes exactly as in Architecture §4.3 and ensure route parameters remain `String`.
- Home/Movies/Series screens consume `StateFlow` from view models, render hero banner (1920×480) with blurred backdrop, CTA buttons, and rails spaced 16dp vertically, 24dp horizontally, using `TvLazyRow` with focus scaling 1.06×.
- Search screen uses `TvLazyColumn` containing a search bar and `LazyVerticalGrid` 180×270dp cards, with FTS queries executed via `SearchDao`, results limited to 30, and empty state fallback copy.
- Provide `AppError` overlay composable that listens to view model state and shows offline/config prompts with Retry CTA (wired to quick-auth retry) for each destination.
- Persist navigation state and maintain focus restoration using `rememberSaveable` for selected tab and `FocusRequester` to restore last focused item when returning to a route.
- Tests employ Compose UI testing harness verifying navigation between routes, focus restoration, and hero/rail layout tokens; snapshot or semantics assertions ensure accessibility labels exist.

