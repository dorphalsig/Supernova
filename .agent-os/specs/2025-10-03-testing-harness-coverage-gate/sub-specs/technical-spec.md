# Technical Specification

This is the technical specification for the spec detailed in @.agent-os/specs/2025-10-03-testing-harness-coverage-gate/spec.md

## Technical Requirements

- Publish `:testing-harness` module exporting utilities defined in Architecture §10.3; ensure Kotlin Multiplatform? (no) — standard JVM library.
- Provide Gradle plugin or script wiring TestGate into `:app:ciAllTests`, parsing reports and writing `build/TestGate.json`; fail build if coverage <70%.
- Add documentation and sample tests demonstrating harness usage (Room DAO test, MockWebServer usage, coroutine testing with `MainDispatcherRule`).
- For instrumented tests, set up `:testing-instrumented` with `FtsTestKit` and `SecureStorageTestKit`, and configure instrumentation runner to include them.
- Create validation tests verifying harness functions (e.g., `JsonFixtureLoader` loads fixture, `MockWebServerExtensions` enqueues data) and coverage gating by simulating low coverage scenario.

