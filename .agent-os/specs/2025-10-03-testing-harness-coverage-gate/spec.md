# Spec Requirements Document

> Spec: testing-harness-coverage-gate
> Created: 2025-10-03

## Overview

Integrate the shared testing harness across modules and enforce the ≥70% coverage gate via TestGate reports, ensuring required test conventions are followed.

## User Stories

### Consistent tests across modules

As a developer, I want reusable test utilities so that writing reliable tests is easy and consistent.

The harness should provide Room builders, fixture loaders, MockWebServer helpers, and coroutine utilities per architecture definitions.

### Coverage gate enforced in CI

As an engineering manager, I want CI to fail when coverage drops below 70% so that quality remains high.

TestGate must parse results, produce `build/TestGate.json`, and the build should surface failures with actionable details.

## Spec Scope

1. **Harness Publication** - Package `:testing-harness` utilities (Room, fixtures, MockWebServer, coroutine helpers) and ensure modules consume them.
2. **Instrumented Toolkit** - Provide `FtsTestKit` and `SecureStorageTestKit` for instrumented tests, limiting usage to FTS and secure storage specs.
3. **Test Conventions** - Document naming, fixture size limits, and banned frameworks; enforce via lint or review checklist.
4. **Coverage Enforcement** - Configure Gradle/TestGate integration to fail build when coverage <70% and publish summary JSON.
5. **Testing** - Add meta-tests verifying harness components (e.g., sample DAO test) and coverage gate behavior via CI simulation.

## Out of Scope

- Writing tests for individual features (handled by respective specs).
- Integrating third-party analytics for test metrics.

## Expected Deliverable

1. Testing harness modules with documentation and sample usage across unit/instrumented tests.
2. Coverage gate integrated into CI scripts with proof (screenshots/logs) that failing coverage halts the build.

