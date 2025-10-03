# Spec Requirements Document

> Spec: quick-auth-domain-guard
> Created: 2025-10-03

## Overview

Implement quick-auth ping and provider domain guard to determine app entry flow and protect local catalog integrity when provider identity changes.

## User Stories

### Splash Auth, Domain Integrity & Profile Gate
As an IPTV subscriber, I want the app to validate my credentials quickly, honor provider-domain safety rules, and surface any profile requirements before entering Home, so that I get a reliable startup flow without stale data or missed profile actions.

Detailed workflow (aligns with Architecture §4.1 outcomes):

1. Launch splash → run XC quick-auth (no action) with stored credentials and evaluate `auth.status`.
2. When quick-auth is **OK**:
   - If the provider domain matches the stored domain, retain catalog data; otherwise wipe catalog, trigger an initial sync, and re-evaluate profiles once fresh metadata is available.
   - Check all accessible profiles for required actions. When any profile (including multi-profile households) needs attention, route to Profile selection, block Home, and resume gating until the requirement is satisfied. Only after all profile actions are resolved may Splash hand off to Home.
   - When no profile requires attention, proceed directly to Home.
3. When quick-auth is **Invalid/Missing credentials**, route to Config for reauthentication.
4. When quick-auth encounters **Error/timeout/unreachable**, surface Offline with Retry.

## Spec Scope

1. **Quick-auth ping** - Call XC `/player_api.php` without action to read `auth.status` and map to `AuthStatus`.
2. **Provider domain guard** - Compare current provider domain with stored domain; same → keep data; different → wipe DB and re-sync.
3. **Splash UI states & profile gate** - Show status text and Retry on failure; on OK enforce Profile selection whenever any profile has outstanding requirements (including after a domain-triggered re-sync) and only unlock Home after completion; otherwise route to Config/Offline per result.
4. **SecureStorage integration** - Read creds and store domain; no logging of secrets.

## Out of Scope

- Multi-provider merge; full login UI beyond quick-config; DVR or EPG grid.

## Expected Deliverable

1. Splash performs quick-auth, applies domain guard decisions, and routes through Profile selection whenever outstanding profile actions exist before unlocking Home.
2. Catalog wipe and forced initial sync occur only when the provider domain changes, after which Profile selection is re-run before Home once new metadata is synced.
3. Offline and invalid-credentials states render with Retry and correct routing across Config, Offline, Profile, and Home outcomes, mirroring Architecture §4.1.

## Spec Review Checklist (Re-run)

- [x] Splash covers OK → Profile selection when profile actions are required.
- [x] Splash covers OK → Home only after profile requirements are satisfied.
- [x] Splash covers Invalid/Missing credentials → Config.
- [x] Splash covers network/timeout errors → Offline with Retry.
- [x] Domain change forces catalog wipe + initial sync before returning to Profile/Home.

