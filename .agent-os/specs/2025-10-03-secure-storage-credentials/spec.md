# Spec Requirements Document

> Spec: secure-storage-credentials
> Created: 2025-10-03

## Overview

Implement secure storage of XC credentials and TMDB token using Android Keystore AES-GCM per architecture security guidance, exposing the `SecureStorage` interface to other modules.

## User Stories

### Credentials are protected at rest

As a subscriber, I want my IPTV credentials to be stored securely so that unauthorized apps cannot read or reuse them.

The secure storage implementation must encrypt username/password blobs with per-install keys, never log secrets, and provide read/write/delete operations.

### TMDB token overrides are safe

As a developer, I want to override the TMDB token at runtime without risking leakage so that I can test partner tokens.

The storage must allow writing `tmdb.token` overrides, ensure `BuildConfig.TMDB_TOKEN` is the fallback, and prevent token exposure in logs or analytics.

## Spec Scope

1. **SecureStorage Implementation** - Provide Android Keystore-backed implementation of the `SecureStorage` interface using AES-GCM, with per-install keys and authenticated encryption.
2. **Credential Persistence** - Store XC credentials (`username`, `password`) under provider-specific keys, integrate with quick-auth flow, and wipe entries on domain changes.
3. **TMDB Token Handling** - Support storing optional TMDB token override, prefer secure value over build config when available, and expose change listeners for sync modules.
4. **Testing** - Supply instrumented tests leveraging `SecureStorageTestKit` to validate encryption/decryption, key rotation, and wipe behavior.

## Out of Scope

- UI for entering credentials (covered by Config flow spec).
- Sync logic triggered after credentials saved (handled by ingestion spec).
- Any analytics or logging beyond success/error counts.

## Expected Deliverable

1. Secure storage module integrated into the app providing encrypted read/write/remove for credentials and tokens with automated tests.
2. Domain/service wiring that wipes secure entries when the provider domain changes, ensuring no stale secrets remain.

