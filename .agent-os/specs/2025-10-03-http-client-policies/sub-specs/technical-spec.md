# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-http-client-policies/spec.md

## Technical Requirements

- Build shared OkHttp builder module applying timeouts (connect 2s, read/write 3s, call 10s) and enabling gzip.
- Implement interceptor/backoff layer that inspects responses; on 429/5xx schedule retry with exponential backoff + jitter (base 250ms, factor 2, max 8s) and respect `Retry-After`.
- Integrate TMDB token-bucket limiter using coroutine-based semaphore: 10 tokens/sec, burst 20; reduce bucket capacity by half for 60s after 429.
- Configure dispatcher: TMDB `maxRequests=16`, `maxRequestsPerHost=8`; XC `maxRequests=4`, `maxRequestsPerHost=2`.
- Provide 50 MB cache for TMDB client via `Cache` object; disable cache for XC.
- Tests simulate 429/5xx responses verifying retry scheduling, ensure limiter restricts throughput, and confirm caching works for TMDB requests.

