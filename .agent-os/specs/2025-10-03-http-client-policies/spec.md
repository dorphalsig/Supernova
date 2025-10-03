# Spec Requirements Document

> Spec: http-client-policies
> Created: 2025-10-03

## Overview

Configure HTTP client policies for XC and TMDB clients including timeouts, exponential backoff with jitter, rate limits, and caching per architecture guidelines.

## User Stories

### Reliable network behavior

As a developer, I want consistent network policies so that clients behave predictably across modules.

The HTTP layer must enforce shared timeouts, retry/backoff strategies, and dispatcher limits defined in the architecture.

### Respect provider limits

As a provider operator, I want the app to respect API rate limits so that we avoid throttling.

XC client should limit concurrent requests (maxRequestsPerHost=2), while TMDB uses token-bucket 10 rps with caching.

## Spec Scope

1. **Timeout Configuration** - Set OkHttp timeouts: connect 2s, read 3s, write 3s, call 10s across clients.
2. **Backoff Strategy** - Implement exponential backoff with full jitter (base 250ms, factor 2, max 8s) for 429/5xx responses; honor `Retry-After` header.
3. **Rate Limiting** - Configure dispatcher per service: XC maxRequestsPerHost=2, maxRequests=4; TMDB maxRequestsPerHost=8, maxRequests=16, plus token-bucket limiter (10 rps, burst 20, halved for 60s after 429).
4. **Caching** - Provide 50 MB disk cache for TMDB responses, no cache for XC, enabling gzip.
5. **Testing** - Supply unit/integration tests verifying timeout enforcement, backoff scheduling, and rate limiter behavior.

## Out of Scope

- API request/response parsing (covered by network and ingestion specs).
- Authentication token storage (handled by secure storage spec).
- WorkManager scheduling.

## Expected Deliverable

1. Shared HTTP client configuration module with tests demonstrating compliance with timeout/backoff/rate policies.
2. Documentation or code comments describing rate limiter behavior and integration points.

