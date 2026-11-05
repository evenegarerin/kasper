---
name: backend-test-gotchas
description: Non-obvious behaviours of the Kasper backend test setup (MockMvc, security firewall, context cache, JsonPath in Kotlin)
metadata:
  type: project
---

- Spring Security's StrictHttpFirewall answers encoded traversal (`%2f`, `%2e`, `%5c`, `/../`) with **400, empty body** before any controller runs. A 404 would need a `RequestRejectedHandler` bean (security/ is owned by others; report rather than add).
- Spring Security adds `Cache-Control: no-cache...` to every response, so "header absent" assertions on Cache-Control fail; assert content instead.
- `@DynamicPropertySource` forks a second Spring context (and a second Postgres container); `@RecordApplicationEvents` does not.
- MockMvc Kotlin DSL: `jsonPath("$.x[*].y") { value(listOf(...)) }` yields "was null" on indefinite paths; use hamcrest `contains(...)`. Mixing a Matcher and a raw value in `containsInAnyOrder` from Kotlin needs `equalTo(...)` for the raw value.
- Technology rows are global across tests: use unique package names per test when asserting `newTechnologyIds` or findings counts.

**Why:** each of these cost a test iteration in the ingest/repo/hook task (2026-11-05).
**How to apply:** check here before writing integration tests in `backend/src/test`.
