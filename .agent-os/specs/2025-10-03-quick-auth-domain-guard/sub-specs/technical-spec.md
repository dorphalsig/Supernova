# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-quick-auth-domain-guard/spec.md

## Technical Requirements

- Network: Use `XcClient.quickAuth(creds)` mapped from SecureStorage creds; OkHttp timeouts 2s/3s/3s; call timeout 10s; backoff with jitter on 5xx/429 per policy.
- Domain guard: Persist `Provider(domain, username, display_name?)`; compare current domain to stored. If different domain → clear content tables and derived caches (FTS, PopularityCache, RailEntry) and enqueue `SyncEngine.runInitial()`.
- UI/UX: Splash shows status (auth/network), Retry button on failure; routes: OK→Profile/Home, INVALID→Config, ERROR→Offline.
- Integration: Reads/writes via `SecureStorage` (AES-GCM); no secrets in logs; uses WorkManager to enqueue initial sync after domain change.
- Performance: Single quick-auth request on startup; DB wipe executed off main thread; route updates via `StateFlow<UiState>`.

