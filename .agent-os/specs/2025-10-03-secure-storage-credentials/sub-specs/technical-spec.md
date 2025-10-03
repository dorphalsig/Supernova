# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-secure-storage-credentials/spec.md

## Technical Requirements

- Implement `SecureStorage` using Android Keystore `KeyGenParameterSpec` with AES-GCM keys stored per install; wrap data in versioned envelopes with IV + ciphertext + auth tag.
- Provide methods `put`, `get`, `remove` accessible from Kotlin coroutines; run encryption on `Dispatchers.IO` to avoid blocking main thread.
- Keys namespaced by provider domain for credentials (`cred.<domain>.username`, `cred.<domain>.password`) and generic `tmdb.token` for override; domain guard triggers `remove` on old keys.
- Ensure no secrets logged; integrate with Crashlytics or logging by redacting values.
- Instrumented tests use `SecureStorageTestKit` verifying round-trip encryption, tamper detection (invalid auth tag fails), and domain change wiping.

