# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-quick-auth-domain-guard/spec.md

## Technical Requirements

- Splash ViewModel issues a streaming GET to `/player_api.php` with stored username/password and no `action`, reads only `auth.status`, and times out at 5s per networking policy.
- Map `auth.status` to routes: `OK` ⇒ emit `Navigate.Home`, `INVALID` ⇒ emit `Navigate.Config`, `ERROR` or non-200 ⇒ emit `ShowOffline` with retry action per architecture error model.
- Resolve provider domain from the splash request URL; when it differs from persisted `Provider.domain`, wipe catalog tables (`Stream`, `VodItem`, `Series`, `Episode`, `Program`, `RailEntry`, `PopularityCache`) and secure items scoped to the provider, then enqueue the sync engine `runInitial()` job before navigation.
- Expose state as `StateFlow` that includes status text updates (`Checking credentials…`, `Invalid credentials`, `Provider unavailable`) aligned with wireframe messaging while remaining testable.
- Unit tests cover: happy path navigation to Home, invalid credential path, network timeout path invoking retry, and domain-change purge behavior (ensuring no purge on same-domain updates).

