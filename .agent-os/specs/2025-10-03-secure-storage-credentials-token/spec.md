# Spec Requirements Document

> Spec: secure-storage-credentials-token
> Created: 2025-10-03

## Overview

Implement secure storage for XC credentials and an optional TMDB token override using Android Keystore (AES-GCM) with the `SecureStorage` interface defined in §15 of the Architecture Design Document.

## User Stories

### Secure Credentials & Token
As a user, I want my provider username/password and TMDB token stored securely so that the app can authenticate and enrich metadata without exposing secrets.

Detailed workflow: On config, store creds via `SecureStorage.put`; on startup, read creds; for TMDB, use `BuildConfig.TMDB_TOKEN` unless an override is present in `SecureStorage["tmdb.token"]`.

## Spec Scope

1. **Interface** - `SecureStorage { fun put(key: String, value: ByteArray); fun get(key: String): ByteArray?; fun remove(key: String) }` (no listeners or extra helpers).
2. **Keystore** - AES-GCM keys per install; no plaintext at rest; avoid logging.
3. **Integration** - XC quick-auth and TMDB clients consume values; Instrumented tests via `SecureStorageTestKit`.

## Out of Scope

- Syncing secrets to cloud; cross-device secret migration.

## Expected Deliverable

1. Secrets stored/retrieved/removed through the AES-GCM backed `SecureStorage`; survive process death without exposing plaintext.
2. Domain changes detected by quick-auth trigger the mandated catalog wipe with SecureStorage state refreshed to match the new provider domain.
3. TMDB token override honored when present; never logged.
4. Instrumented tests validate AES-GCM round-trip, persistence, and domain-change wipe behavior.

