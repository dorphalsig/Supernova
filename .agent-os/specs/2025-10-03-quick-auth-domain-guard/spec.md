# Spec Requirements Document

> Spec: quick-auth-domain-guard
> Created: 2025-10-03

## Overview

Implement quick-auth ping and provider domain guard to determine app entry flow and protect local catalog integrity when provider identity changes.

## User Stories

### Splash Auth & Domain Integrity
As an IPTV subscriber, I want the app to validate my credentials quickly and decide whether to keep or reset my local catalog based on provider domain, so that I get a reliable startup flow and avoid stale or mixed data.

Detailed workflow: On launch, perform XC quick-auth (no action) using stored creds; if OK and domain unchanged → proceed to Home/Profile; if domain changed → wipe catalog and force initial sync; if INVALID → goto Config; if ERROR/timeout → Offline with Retry.

## Spec Scope

1. **Quick-auth ping** - Call XC `/player_api.php` without action to read `auth.status` and map to `AuthStatus`.
2. **Provider domain guard** - Compare current provider domain with stored domain; same → keep data; different → wipe DB and re-sync.
3. **Splash UI states** - Show status text and Retry on failure; route to Profile/Home/Config/Offline per result.
4. **SecureStorage integration** - Read creds and store domain; no logging of secrets.

## Out of Scope

- Multi-provider merge; full login UI beyond quick-config; DVR or EPG grid.

## Expected Deliverable

1. Splash performs quick-auth and applies domain guard decisions deterministically.
2. Catalog wipe and forced initial sync occur only when domain changes.
3. Offline and invalid-credentials states render with Retry and correct routing.

