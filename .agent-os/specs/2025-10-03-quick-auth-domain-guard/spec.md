# Spec Requirements Document

> Spec: quick-auth-domain-guard
> Created: 2025-10-03

## Overview

Implement the splash quick-auth probe that pings the XC `/player_api.php` endpoint without an action to validate credentials and ensure provider domain changes trigger the mandated data wipe before continuing into the app shell.

## User Stories

### Returning subscriber completes splash quickly
As an authenticated IPTV subscriber, I want the splash screen to confirm my credentials and network reachability in under a second so that I can enter the Home experience without re-entering my login details.

The splash screen streams a quick-auth request using the stored username and password, reads only the `auth.status` field, and transitions when the response is handled as defined below while displaying inline status text.

### Provider domain guard prevents stale catalogs
As a subscriber who switches providers, I want Supernova to detect that the domain has changed so that stale channel catalogs and watch data are cleared before the new initial sync begins.

When the quick-auth ping succeeds but the resolved domain differs from the previously persisted `Provider.domain`, the app must wipe catalog tables, secure items tied to the previous provider, and enqueue a fresh initial sync before allowing progression to Home.

### Splash Auth, Domain Integrity & Profile Gate
As an IPTV subscriber, I want the app to validate my credentials quickly, honor provider-domain safety rules, and surface any profile requirements before entering Home, so that I get a reliable startup flow without stale data or missed profile actions.

When multiple profiles exist and any of them require attention, the app must rou

## Out of Scope

- Implementing the Config flow UI beyond invoking it on invalid credentials.
- Any ingestion or sync routines beyond queuing the required initial sync action when the domain changes.
- Persisting or encrypting credentials (covered by secure storage specification).

## Expected Deliverable

1. **Launch Splash → Quick-auth probe**
   - Call `XC /player_api.php` (no action) with stored credentials; read `auth.status`.

2. **When `auth.status == OK`:**
   1) **Provider Domain Guard**
      - If resolved provider domain **matches** stored domain: retain catalog and continue.
      - If resolved provider domain **differs**: wipe catalog DB + provider-scoped secure items, enqueue **Initial Sync**, and wait for fresh metadata before evaluating profiles.
   2) **Profile Gate (multi-profile aware)**
      - Evaluate all accessible profiles for required actions (e.g., PIN reset, ToS acceptance, parental confirmation, missing profile metadata).
      - **If any profile requires attention:** route to **Profile selection**, block Home, and resume gating after each completion until **no profiles** remain with outstanding requirements.
      - **If no profiles require attention:** proceed to **Home**.
   - **Hand-off to Home occurs only after** (a) domain guard is satisfied (including any post-sync), and (b) **all profile requirements are resolved**.

3. **When `auth.status == INVALID` or credentials missing:** route to **Config** (reauthentication).

4. **When quick-auth error/timeout/unreachable:** show **Offline** surface with **Retry** (keeps user on Splash).

