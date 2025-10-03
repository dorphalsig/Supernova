# Spec Requirements Document

> Spec: quick-auth-domain-guard
> Created: 2025-10-03

## Overview

Implement the splash quick-auth probe that pings the XC `/player_api.php` endpoint without an action to validate credentials and ensure provider domain changes trigger the mandated data wipe before continuing into the app shell.

## User Stories

### Returning subscriber completes splash quickly

As an authenticated IPTV subscriber, I want the splash screen to confirm my credentials and network reachability in under a second so that I can enter the Home experience without re-entering my login details.

The splash screen streams a quick-auth request using the stored username and password, reads only the `auth.status` field, and transitions to Home when the response is `OK` while displaying inline status text.

### Provider domain guard prevents stale catalogs

As a subscriber who switches providers, I want Supernova to detect that the domain has changed so that stale channel catalogs and watch data are cleared before the new initial sync begins.

When the quick-auth ping succeeds but the resolved domain differs from the previously persisted `Provider.domain`, the app must wipe catalog tables, secure items tied to the previous provider, and enqueue a fresh initial sync before allowing navigation to Home.

## Spec Scope

1. **Quick-auth Splash Probe** - Stream a credential check against `/player_api.php` without buffering, surface statuses (`OK`, `INVALID`, `ERROR`), and display appropriate splash messaging in alignment with the architecture flow.
2. **Provider Domain Guard** - Compare the resolved host from the splash ping against stored provider identity and trigger catalog purge plus initial sync when the domain changes.
3. **Error Routing** - Route `INVALID` statuses to the Config flow, map network timeouts/5xx to the offline error surface, and expose retry affordance per splash contract.

## Out of Scope

- Implementing the Config flow UI beyond invoking it on invalid credentials.
- Any ingestion or sync routines beyond queuing the required initial sync action when the domain changes.
- Persisting or encrypting credentials (covered by secure storage specification).

## Expected Deliverable

1. Splash quick-auth logic that transitions to Home, Config, or Offline screens exactly as defined in the architecture document with automated coverage for status handling and domain guard flows.
2. Unit tests that verify domain comparison, catalog wipe triggers, and retry error surfaces for timeouts and server failures.

