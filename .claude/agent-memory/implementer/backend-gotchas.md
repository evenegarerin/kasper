---
name: backend-gotchas
description: Non-obvious Kotlin/Spring Boot 4 pitfalls hit in the Kasper backend (JdbcClient nulls, Jackson 3 JsonNode, @Valid, test stubs for external APIs)
metadata:
  type: project
---

Gotchas in `backend/` (Spring Boot 4.1, Kotlin 2.2, Jackson 3), learned 2026-11-05 while building matching/notification:

- `JdbcClient...query(X::class.java).list()` is typed `List<X?>` (JSpecify): add `.filterNotNull()`.
  `.single()` throws `TypeMismatchDataAccessException` when the mapped value is null: use `.list().firstOrNull()`.
- Jackson 3 `JsonNode`: use `isString`/`stringValue()`/`asString()`; iterating with `.map { it.path(..) }` in tests
  sometimes fails type inference: use `node.values().map { n: JsonNode -> ... }`.
- `List<@Valid T>` in a Kotlin DTO is NOT honored (needs `-Xemit-jvm-type-annotations`, and build.gradle.kts is
  off-limits); keep `@field:Valid` on the list despite Hibernate Validator's HV000271 deprecation warning.
- Thymeleaf has no `#math`; use SpEL method calls (`s.length() > 12 ? s.substring(0, 12) : s`).
- External HTTP APIs in tests: `src/test/.../matching/ExternalApiStub.kt` plus a test `META-INF/spring.factories`
  EnvironmentPostProcessor points `kasper.osv.*`/`kasper.eol.*` at an in-JVM stub for every `test`-profile context,
  so no second Spring context is needed and ingest tests never hit the real OSV/endoflife.date.
- Worktree-isolated agents: Bash refuses heredocs/complex compound commands; write files with the Write tool.
  Also refused: `cd` combined with git, and runtime variables used as command arguments (e.g. `J=...; unzip $J`),
  because the harness must prove git operations stay in the worktree. Use absolute paths, one plain command per
  call, and `git -C <worktree>` for git.

**Why:** each cost a compile/test round trip.
**How to apply:** check these first when writing JdbcClient repositories, DTO validation or integration tests here.

Container/config gotchas (learned 2026-11-05, prod image task):
- Image is built from the REPO ROOT (`docker build -f backend/Dockerfile .`) because processResources pulls
  `../schema/scan-v1.json`; context filter is `backend/Dockerfile.dockerignore` (allowlist).
- `eclipse-temurin:*-jre-noble` ships curl and wget, so HEALTHCHECK can use curl.
- `ApplicationContextRunner` environments include OS env vars (direnv exports leak in): remove
  `systemEnvironment`/`systemProperties` sources in an initializer when testing env-var mapping.
  For full `SpringApplication.run` tests, pass values as `--KEY=value` args (they outrank OS env).
- Kotlin: `SpringApplication.webApplicationType` is read-only from Kotlin; call `setWebApplicationType(...)`.
- `server.forward-headers-strategy=framework` takes the LEFT-most X-Forwarded-For as remoteAddr: the proxy must
  overwrite the header (`$remote_addr`), not append to it, or rate limits are spoofable.
- `spring.mail.username: ${SMTP_USERNAME:}` binds to "" (not null) when unset.
