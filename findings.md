# Kasper review findings

Review date: 2026-11-10, at commit `59e1bff`. No code was changed for this review.

Updated 2026-11-11: status notes added for findings fixed or made obsolete since the review (outbox backoff, the single daily job, Flyway ordering, comment removal, email squatting, rate limits). Backend line numbers were replaced by function names because the comment removal shifted every line.

Updated 2026-11-12: status notes added for the frontend hardening (`a16fdb3`), mail failure classification and account mails through the outbox (`8db65d4`), scan payload limits, ingest bulkhead, token cap and the event publication registry (`c865bfc`), ending sessions on password reset (`4af2755`), and feed retries with array-bound id lists (`476678d`).

Updated 2026-11-12: upload and storage moved to CycloneDX. The hook sends a CycloneDX 1.6 BOM (`3e47ed3`), the `technology` tables became `component`, `branch_component`, `branch_dependency`, `component_advisory` and `component_eol` (`V210`, `5a67b00`), and the backend accepts CycloneDX 1.4 to 1.6 BOMs while `schema/` and scan-v1 were removed (`0adb308`). Findings below that name the old schema or tables say so in their status.

Paths are relative to the repo root. Backend paths below `backend/src/main/kotlin/de/progeek/kasper/` are shortened to `kasper/...`.

**What was run:**
- `hook/test/run.sh`: 78/78 pass.
- Frontend lint, typecheck and tests: 67 tests, all clean.
- `npm audit --omit=dev`: 0 vulnerabilities.
- Backend tests were not run.

Severity: **H** = fix soon, **M** = should fix, **L** = improvement.

---

## Top priorities

1. **H: Re-releasing hook v1 blocks every developer's push.** Fix: immutable release ids, old releases kept online. See [Hook 1](#hook-client).
2. **Resolved: An SMTP outage permanently drops queued notifications.** Failures are classified; an unreachable server or a transient error keeps the backoff and is given up only after 5 attempts and 2 days, and given-up rows are marked `failed_at` (`8db65d4`). See [Backend 1](#backend).
3. **Resolved: Email squatting.** Unverified addresses no longer block anyone (`ffbd28c`). See [Backend 2](#backend).
4. **Resolved: No rate limit on mail-sending endpoints.** Mail-sending, login, account deletion and unsubscribe are limited per address and per IP (`ffbd28c`). See [Backend 3](#backend).
5. **H: Kasper downtime blocks all `git push`.** This includes tags and branch deletions. The snippet download has no timeout and no local cache. See [Hook 2, 3](#hook-client).
6. **M → L: Scan payloads are unbounded.** Partly fixed: every string and array is capped (first in the scan-v1 schema, now as the CycloneDX upload's size limits, `0adb308`), id lists bind one array parameter, ingest runs in a bulkhead and tokens are capped per user (`c865bfc`, `476678d`). Still open: the scan rate limit is per token, and post-ingest matching has no concurrency limit. See [Backend 10](#backend).
7. **M: No CI pipeline.** None of the tests run automatically. See [Repo 1](#repository-tooling-and-process).
8. **M: The project's comment rules conflict.** `comments.md` contradicts `hook-script.md`. The frontend and backend comments are gone; the hook header and the migrations remain. See [Repo 2](#repository-tooling-and-process).

---

## Repository, tooling and process

**1. M: No CI.**
- **What's wrong:** There is no `.gitlab-ci.yml` or other pipeline. `just test`, `hook-lint`, `hook-test-portable`, frontend lint and typecheck, and the Docker builds only run when someone remembers to run them.
- **Fix:** Add a pipeline that calls the existing `just` recipes (`test`, `hook-lint`, `hook-test-portable`, `frontend-build`, `docker-build` + `prod-smoke`).

**2. M: The comment rules conflict.**
- **What's wrong:** `.claude/rules/comments.md` says "Dont write any commends any where!".
  - `hook-script.md` *requires* a header comment block in the hook script.
  - The codebase has hundreds of comment lines: about 427 in backend Kotlin, about 337 in the frontend, plus the SQL migrations, Dockerfiles, nginx configs, `justfile`, compose files and `.envrc`.
  - The file is also uncommitted and has typos.
- **Status:** Partly done. All comments were removed from the frontend (`b147312`) and the backend, except the Flyway migrations (checksummed, so they must stay byte-identical) and the Dockerfile `# syntax=` directive. The hook header conflict, the rule's scope and the comments in compose files, nginx configs, `justfile` and `.envrc` are still open.
- **Fix:**
  - Decide the scope (code only? config? the hook header?) and write it into the rule, with an exception for the hook header.
  - Either remove existing comments in one dedicated change, or state that the rule applies to new code only.
  - Rationale worth keeping (CSP choices, hardening in compose, Flyway notes) should move to README/docs before comments are removed.

**3. M: No lint or format gate for the backend, and `just test` skips lint.**
- **What's wrong:** There is no ktlint/detekt, and `just test` runs no frontend `lint`/`typecheck` (`frontend-build` does typecheck).
- **Fix:** Add a `just lint` recipe (eslint, tsc, ktlint/detekt, shellcheck) and run it in CI.

**4. M: The working tree is dirty.**
- **What's wrong:** Several things are uncommitted or untracked:
  - modified `.claude/agent-memory/implementer/*`
  - untracked new memory files
  - untracked `frontend/.claude/`
  - untracked `hook/external.sh`
  - untracked `.claude/rules/comments.md`
- **Fix:** Commit what belongs in the repo and delete or ignore the rest. `hook/external.sh` should not be committed; see [Hook 9](#hook-client).

**5. M: Hook releases live only in git-ignored `dist/`.**
- **What's wrong:** Production mounts `./dist/hook` and "released hook versions must outlive image rebuilds", but nothing records them.
  - A lost or rebuilt server directory, or a release made from a dirty tree, cannot be reproduced.
  - Every pinned snippet then breaks.
- **Fix:** See [Hook 8](#hook-client). Also back up `dist/hook` with the deployment.

**6. M: Production has no database backup or restore story.**
- **What's wrong:** `docker-compose.prod.yml` keeps everything in the `pgdata-prod` volume, and there is no backup recipe or documentation.
- **Fix:** Add a `just prod-backup` (`pg_dump`) recipe or document the host-level backup, and test a restore.

**7. L: Images are built on the deploy host only.**
- **What's wrong:** `docker-build` + `prod-up --pull never` uses no registry and no image signing or scanning.
- **Fix:** Fine for a single host. Once CI exists, build there, push to a registry, deploy by digest, and add a Trivy/Grype scan.

**8. L: `prod-smoke` hardcodes `v1`.**
- **What's wrong:** `justfile` `prod-smoke` uses `dist/hook/v1`, `hook-hash v1` and `/hook/v1/script.sh`.
- **Fix:** Take a `VERSION` parameter like `hook-release` does.

**9. L: The README is about 400 lines, and the supported-types table has single rows over 1,000 characters.**
- **What's wrong:** It is hard to read and to keep in sync with `coverage.md` and `INTERFACE.md`.
- **Fix:** Move the per-ecosystem detail to `docs/ecosystems.md` (or merge it into `coverage.md`) and keep the README to setup, architecture and the snippet.

**10. L: The pre-push snippet is copied in four places.**
- **Where:** README, the `hook/release.sh` heredoc, `frontend/src/config.ts`, and `hook/test/run.sh`.
- **Fix:** Generate the copies from one source, or add a test that they are identical.

**11. L: Commit message footer.**
- **What's wrong:** Commits carry both a `Co-Authored-By` trailer and an "authored by claude" line after it, so the trailer is no longer the last paragraph and git tooling may not parse it as a trailer.
- **Fix:** Optional: make "authored by claude" part of the trailer block, or accept the format.

---

## Backend

### High

**1. Outbox gives up too fast and hides failures.**
- **Where:** `kasper/notification/OutboxMailer.kt` (`deliver`).
- **What's wrong:** `mail-cron` runs every minute and `MAX_ATTEMPTS = 5` has no backoff, so a roughly 5-minute SMTP outage marks every queued mail as `sent_at`. They are lost, and they can't be told apart from delivered mail.
- **Fix:** Add a `next_attempt_at` column with exponential backoff, plus a separate `failed_at` column. Distinguish "SMTP unreachable" from "this message is bad". The existing test locks in the current behaviour.
- **Status:** Resolved (`8db65d4`). Failures are classified: permanent rejections (5xx about the recipient or message, malformed addresses) are marked `failed_at` at once; transient errors (4xx, unknown) and server-side ones (unreachable server, timeouts, SMTP auth, rejected sender, 421) keep the backoff from `V204` and are given up, as `failed_at` (`V206`), only after 5 attempts and 2 days. After a server-side failure the rest of an outbox run is postponed without contacting the server, so an SMTP outage of hours no longer loses mail. `MailFailureTest` and `OutboxMailerIntegrationTest` cover it.

**2. Email squatting.**
- **Where:** `kasper/user/UserEmailService.kt` (`addEmail`), `kasper/user/UserService.kt` (`registerOrRefreshUnverified`), `V1__init.sql` (`user_email.email` UNIQUE).
- **What's wrong:** An attacker adds `ceo@victim.com` as an unverified extra address. The real owner's registration then silently does nothing.
- **Fix:** Unverified extras must not reserve the address. Use a partial unique index or expire them, and resolve uniqueness when the address is verified.
- **Status:** Resolved (`ffbd28c`). `V207` makes addresses unique per user and globally only among verified rows; verifying removes every other unverified claim (pending accounts included), a verified address can't be claimed or verified again, and retention drops unverified extras after 7 days.

**3. Unauthenticated mail sending is unthrottled.**
- **Where:** `kasper/auth/AuthController.kt` (register, password-reset/request) and `kasper/user/MeController.kt` (add email).
- **What's wrong:** These endpoints can be used to flood a victim's inbox, which also damages the sender domain's reputation.
- **Fix:** Limit per target address and per IP, with the limiter state stored in the database.
- **Status:** Resolved (`ffbd28c`). Register, reset and add-email are limited per IP (429 `rate_limited` + `Retry-After`) and per target address (mail silently skipped, same response); limits under `kasper.rate-limit`. The state is in memory, not the database; see Backend 8.

### Medium

**4. Timing reveals whether an account exists.**
- **Where:** `kasper/auth/AuthService.kt` (`register`), `kasper/auth/PasswordResetService.kt`.
- **What's wrong:** Mail is sent synchronously over SMTP, but only on some branches.
- **Fix:** Enqueue these mails through the outbox so every branch does the same work.
- **Status:** Mostly fixed (`8db65d4`). Registration, password-reset and add-email verification mails are enqueued in the notification outbox (kinds `email_verification`, `password_reset`) and delivered right after the request on the application task executor, so no auth endpoint waits for SMTP; tokens are created at delivery time. Still open: the branches still differ by a few milliseconds of database work (the outbox insert).

**5. `409 email_taken` on add-email lets anyone check whether an address is registered.**
- **Where:** `kasper/user/UserEmailService.kt` (`addEmail`).
- **Fix:** Answer uniformly.
- **Status:** Resolved (`ffbd28c`). Add-email always answers 201 `verified: false` for addresses that aren't the caller's own verified ones; an address verified elsewhere gets no mail. The timing difference of the skipped mail remains part of Backend 4.

**6. A password reset doesn't end existing sessions.**
- **Where:** `kasper/auth/PasswordResetService.kt`.
- **Fix:** Add a credential version on the user and reject older sessions, or use Spring Session JDBC and delete the user's sessions.
- **Status:** Resolved (`4af2755`). `V209` adds `users.credential_version`, which every password hash change bumps. Sessions keep the version from login, and `CredentialVersionFilter` invalidates sessions whose version is stale, so they get the usual 401. `PasswordResetSessionIntegrationTest` covers it.

**7. The login limiter is keyed by `email|ip` only.**
- **What's wrong:** Password spraying and distributed guessing are not limited.
- **Fix:** Also limit per account and per IP.
- **Status:** Resolved (`ffbd28c`). Failed logins are limited per email and IP, per email and per IP; wrong passwords on `DELETE /api/me` count per account and towards the same per-IP limit.

**8. Running more than one instance is unsafe.**
- **What's wrong:** Sessions live in Tomcat memory, and both rate limiters are per instance. Restarts log everyone out.
- **Fix:** Use `spring-session-jdbc` and DB-backed limits, or document that only one instance is supported.
- **Status:** Still open. All rate limits now share one in-memory `common/RateLimiter` (`InMemoryRateLimiter`): counters are per instance and reset on restart. Production starts single-instance; for more instances, swap the implementation for a database- or Redis-backed one behind the same interface.

**9. Post-ingest events are lost on a crash.**
- **Where:** `@ApplicationModuleListener` in `kasper/matching/ScanIngestedListener.kt`.
- **What's wrong:** There is no event publication registry (`spring-modulith-starter-jdbc`). A crash or deploy right after ingest loses matching.
- **Fix:** Add `spring-modulith-starter-jdbc` with republish on restart.
- **Status:** Resolved (`c865bfc`). `spring-modulith-starter-jdbc` adds the event publication registry (table from `V208`); incomplete publications are republished on restart, and the retention job deletes completed ones after `kasper.retention.event-publications` (7 days).

**10. Payloads are unbounded.**
- **Where:** `schema/scan-v1.json` (removed; the limits now live in `kasper/ingest/CycloneDxScanMapper.kt`), `kasper/matching/MatchingRepository.kt`, `kasper/matching/ScanIngestedListener.kt`.
- **What's wrong:**
  - The schema has no `maxItems`/`maxLength`.
  - `IN (:ids)` lists can exceed 65,535 bind parameters.
  - A name longer than about 2.7 KB breaks the unique btree index and returns a 500.
  - Any user can fill the global `technology` table (now `component`, `V210`) and drive OSV traffic.
  - Ingest has no concurrency bound.
- **Fix:**
  - Add schema limits.
  - Chunk the lists or use `= ANY(?::bigint[])`.
  - Cap tokens per user.
  - Add a per-user ingest limit and a bulkhead.
- **Status:** Partly fixed (`c865bfc`). `scan-v1` capped every string and array (now CycloneDX, `0adb308`: the upload keeps the same limits on its fields), and the parser answers violations with 413 `payload_too_large` naming the field and rejects NUL characters with 400, so long names no longer reach the unique index. Payload-sized id lists in matching and ingest bind one array parameter (`= ANY` / `<> ALL`). Ingest runs inside a bulkhead (`kasper.ingest.max-concurrent`, 429 `rate_limited` with `Retry-After` when full), and API tokens are capped at 50 per user (409 `conflict`). Still open: the rate limit is per token, so 50 tokens allow 1,500 scans a minute per user, and post-ingest matching has no concurrency limit.

**11. Scheduled jobs can overlap.**
- **Where:** `kasper/config/SchedulingConfig.kt`.
- **What's wrong:** ShedLock's default `lockAtMostFor` of 30 minutes is shorter than the worst-case run of the OSV feed or outbox jobs, so a second instance can start the same job and send duplicate mails.
- **Fix:** Set the limit per job and bound the work done per run; consider `FOR UPDATE SKIP LOCKED` for the outbox.
- **Status:** Partly fixed. The OSV feed now runs inside `DailyCheckJob` (lock `daily-check`, `lockAtMostFor = PT6H`). The outbox (`mail-outbox`) and the hook-update notice job still use the 30-minute default.

**12. Data grows without limit.**
- **What's wrong:**
  - There is no retention for `scan`, sent `notification`, expired tokens or orphaned `technology` rows (now `component`).
  - `HookUpdateNoticeRepository.findLatestScannerVersionPerUser` runs `DISTINCT ON` over all scans every day.
- **Fix:** Add a retention job and store the latest scanner version on `branch`/`users` at ingest time.
- **Status:** Partly fixed. The retention job exists; ingest locks the component rows it reuses (`FOR KEY SHARE`), so deleting orphaned components can no longer break a running ingest (`9be4c7c`). The scanner-version query is unchanged.

### Low

**13. Three jobs share `kasper.jobs.eol-cron`.**
- **Status:** Obsolete. `eol-cron` no longer exists. One `kasper.jobs.daily-cron` drives `DailyCheckJob`, which runs OSV, then EOL, then sends one combined warning mail, and `HookVersionService`. There are no separate OSV recheck or EOL refresh schedules left to disable by accident.

**14. The scan-report fingerprint check can race.**
- **Status:** Obsolete. Kasper no longer sends a report on push, only one daily warning email about newly found vulnerabilities and end-of-life dates.

**15. Re-registering an unverified primary address overwrites the pending account's password and verification links.**
- **Impact:** Griefing.
- **Status:** Resolved (`ffbd28c`). Each registration creates its own pending account; the one that is verified first wins and the others are removed.

**16. The global `technology.purl` is set by the first uploader.**
- **Where:** `kasper/ingest/IngestRepository.kt`. Since `V210` the column is `component.purl`; the insert still keeps the first uploader's value (`ON CONFLICT ... DO NOTHING`).
- **What's wrong:** It is shown to every other user, which is mild cross-tenant data injection.
- **Fix:** Derive the purl on the server.

**17. Migration numbering is out of creation order.**
- **Status:** Resolved. The mail language migration was renamed from V2 to `V202`, and `spring.flyway.out-of-order` was removed. The migrations are now V1, V200 to V204, in creation order. The V1 header still mentions a "V100+" range; it stays because editing an applied migration changes its checksum.

**18. The ingest rate limit is checked after `authenticate`, which writes `last_used_at`.**
- **Where:** `kasper/ingest/ScanController.kt`.
- **Impact:** Rejected requests still cost a DB write.

**19. Some lookups run one query per item (N+1).**
- **Where:** `NotificationSettingsService.effectiveMode` (called per user and repository from `AlertService`), `MatchingRepository.linkAdvisory` (per advisory from `MatchingService`), `MatchingRepository.upsertEol` (per component from `EolService`).
- **Fix:** Batch with `unnest` like `IngestRepository`.

**20. No retry or backoff in `OsvClient`/`EolClient`.**
- **What's wrong:** One transient 5xx aborts a whole feed run. The feed now runs once a day in `DailyCheckJob`, so a failed run delays warnings by a full day.
- **Status:** Resolved (`476678d`). OSV and endoflife.date calls retry timeouts, connection errors and HTTP 429/502/503/504 with exponential backoff and jitter (`kasper.feed-retry.*`), honouring `Retry-After` up to a cap. A per-feed circuit skips a feed after repeated exhausted failures. The OSV feed job skips advisories that still fail and keeps its cursor before them; the recheck leaves failing chunks stale for the next run. The same commit binds the id lists in `FindingsRepository` and `NotificationRepository` as one array parameter.

**21. Test gaps.**
- No test that the session ID changes after login (session fixation).
- No ShedLock or event-loss tests.

**Checked and fine:**
- Token hashing (256-bit tokens, SHA-256)
- Single-use atomic token consumption
- Dummy-hash login timing
- SPA CSRF with only ingest exempt
- Actuator exposes only health
- Ownership checks
- Credential stripping of remote URLs
- Non-root image
- Parameterised SQL
- No secrets in config

---

## Frontend

### Medium

**1. A new token's secret can be lost.**
- **Where:** `frontend/src/features/settings/TokensSection.tsx:50-66`.
- **What's wrong:** A backdrop click or Escape while the create request is running closes the dialog and calls `create.reset()`. The server creates the token, but the user never sees the secret.
- **Fix:** Block `onClose` while the request is pending, and clear the state in `TransitionProps.onExited`.
- **Status:** Resolved (`a16fdb3`). The dialog ignores close requests while the create request is pending and clears its state in the transition's `onExited`.

**2. The page stays blank until the backend answers.**
- **Where:** `frontend/src/main.tsx` (`await refreshCsrf()` before render, no timeout).
- **What's wrong:** Even the landing page is blank when the backend is slow or down.
- **Fix:** Don't await it; `send()` already fetches a token on demand.
- **Status:** Resolved (`a16fdb3`). `main.tsx` renders without waiting for the CSRF fetch.

**3. Raw English backend messages appear in the German UI.**
- **Where:** `frontend/src/components/errors.ts:9`, `frontend/src/features/app/RouteError.tsx:12`.
- **Fix:** Map `err.code` to i18n keys and fall back to a generic translated message.
- **Status:** Resolved (`a16fdb3`). `errors.ts` and `RouteError.tsx` translate the backend's `error` code via `common.errors.codes` (English and German) instead of showing the raw message; for `bad_request`, `conflict` and `forbidden` a caller's context-specific message takes precedence, and unknown codes fall back to a generic translated message. Every code the backend sends to the browser has a translation in both languages.

**4. A 401 from a write doesn't send the user to login.**
- **Where:** `frontend/src/queryClient.ts`.
- **What's wrong:** Only the `QueryCache` handles 401, so an expired session during a save shows a generic error.
- **Fix:** Add a `MutationCache` `onError` that refreshes `me`.
- **Status:** Resolved (`a16fdb3`). A `MutationCache` `onError` refreshes the session on 401, except for `invalid_credentials` from the login form.

**5. The CSRF retry fires on any 403.**
- **Where:** `frontend/src/api/client.ts:93-99`.
- **What's wrong:** Non-idempotent requests are sent twice on genuine permission errors.
- **Fix:** Retry only on `invalid_csrf_token`.
- **Status:** Resolved (`a16fdb3`). Non-GET requests are retried only on a 403 with `invalid_csrf_token`, which is what `JsonSecurityErrorHandler` sends for a `CsrfException`.

### Low

**6. The "opens in new tab" label is never announced.**
- **Where:** `frontend/src/features/repos/NodeDetailsDrawer.tsx:97`.
- **What's wrong:** `aria-label` on `OpenInNewIcon` is hidden, because `SvgIcon` sets `aria-hidden`.
- **Fix:** Use `titleAccess` or a visually hidden span.

**7. The technology search re-filters on every keystroke.**
- **Where:** `TechnologyTable.tsx`, `RepoDetailPage.tsx`.
- **What's wrong:** Each keystroke writes `?q=` to the URL, re-renders the whole page and re-filters without memoization.
- **Fix:** Use `useDeferredValue` or debounce, plus `useMemo`.

**8. The notification form keeps stale data.**
- **Where:** `NotificationsSection.tsx`.
- **What's wrong:** The draft is copied once and never re-synced. Overrides for deleted repos are sent back on save.
- **Fix:** Reset the form when the saved data changes, and filter overrides to current repos.

**9. Tab ARIA wiring is incomplete.**
- **Where:** `RepoDetailPage.tsx:341-359`.
- **What's wrong:** `aria-controls` points at a panel that isn't rendered, and the ids are hardcoded.
- **Fix:** Render both panels with `hidden`, or drop `aria-controls` on the inactive tab.

**10. First-time visitors always get English.**
- **Where:** `frontend/src/i18n/index.ts`.
- **Fix:** Fall back to `navigator.languages`.

**11. Advisory and hook URLs are used as `href` without a scheme allowlist.**
- **Impact:** Low; React 19 and the CSP already block `javascript:` links.
- **Fix:** Allow only http and https.
- **Status:** Resolved (`a16fdb3`). `components/safeUrl.ts` allows only absolute http(s) URLs; `NodeDetailsDrawer` and `SetupSection` use it.

**12. Signed-in users opening `/login` or `/register` still see the form.**
- **Note:** There is no open redirect; `safeRedirect` is correct.

**13. A stale lazy chunk after a deploy shows the crash page.**
- **Fix:** Reload once on dynamic-import errors.

**14. Lint and compiler settings are lenient.**
- **What's wrong:** ESLint is not type-aware (no `recommendedTypeChecked`), has no `jsx-a11y`, and `noUncheckedIndexedAccess` is off.

**15. Hardcoded `rgb(...)` gradients bypass the theme.**
- **Where:** `frontend/src/features/auth/AuthLayout.tsx`.
- **Fix:** Move them into theme tokens.

**16. Test gaps.**
- No tests for:
  - the 401 → `/login` redirect
  - `VerifyPage`
  - the reset pages
  - `EmailsSection`
  - `NotificationsSection`
  - `DashboardPage`
  - the `queryClient` rules
  - `errors.ts`

**Checked and fine:**
- MSW cannot ship: guarded by a DEV check, the build plugin and a Dockerfile assertion.
- Strict CSP and nginx headers.
- Non-root nginx image.
- All dependencies pinned with 0 prod vulnerabilities; TypeScript is one major behind (6 → 7).
- The en/de key parity test.

---

## Hook client

### High

**1. Re-releasing v1 blocks every push.**
- **Where:** `hook/release.sh` (`--force`), `HOOK_SCANNER_VERSION="hook-v1"`.
- **What's wrong:** "v1" is both the interface version and the only release id. Any fix changes the hash, and every pinned snippet then fails with "hash mismatch" until each developer re-copies the snippet. Scans also don't say which build produced them.
- **Fix:** Use immutable release ids (`v1.3` or a content hash in the path), keep serving old releases, put the release id in `scanner.version`, and drop `--force`.

**2. A Kasper outage blocks all pushes.**
- **Where:** The snippet in README, `release.sh` and `frontend/src/config.ts`.
- **What's wrong:** The snippet downloads the script before anything can decide that nothing is selected. Tag pushes and branch deletions also fail when the server is down, despite the INTERFACE promise "Nothing selected: exit 0, no network".
- **Fix:**
  - Cache the verified script by hash (`~/.cache/kasper/<hash>.sh`).
  - Consider fail-open on 5xx or unreachable.
  - Document `git push --no-verify` and a `KASPER_SKIP=1` switch.

### Medium

**3. The snippet's `curl` has no timeout.**
- **What's wrong:** A hanging server makes `git push` hang indefinitely.
- **Fix:** Add `--connect-timeout 10 --max-time 30`.

**4. The snippet requires `sha256sum`.**
- **What's wrong:** Stock macOS has `shasum -a 256`, although the README claims macOS support. `release.sh` already has the fallback.

**5. The token can be sent over plain HTTP.**
- **Where:** `hook/v1/script.sh` `server_base_url`.
- **What's wrong:** A `KASPER_URL=http://…` value sends the Bearer token in cleartext.
- **Fix:** Refuse non-https URLs except localhost.

**6. awk programs are passed as one argv string each.**
- **Where:** `run_graph_awk`.
- **What's wrong:** Linux limits a single argument to 128 KB. The Gradle program is already 63 KB, Python 53 KB and NuGet 39 KB. This is the same failure class as the earlier whole-script size problem.
- **Fix:** Use `awk -f` with temp files, or add a per-program size test.

**7. 7,000 lines in one file with about 25 embedded awk programs, no comments and no awk lint.**
- **Fix:** Keep the single-file deliverable, but build it from `hook/v1/src/*.sh` and `*.awk` in `release.sh`.

**8. Releases are not reproducible.**
- **What's wrong:** `release.sh` copies the working tree with no clean-tree check, and the released hash is recorded nowhere in git.
- **Fix:** Require a clean tree, and track `<version> <sha256> <commit>` in `hook/releases.tsv`.

**9. `hook/external.sh` (untracked, 1,036 lines) is an older alternate implementation.**
- **What's wrong:** Nothing references it, and it fails 73 of the 78 contract cases (partly because it calls curl differently from what the test harness expects). It is also full of comments.
- **Fix:** Delete it or keep it outside the repo.

**10. The schema and INTERFACE.md disagree, although INTERFACE says they must match.**
- No `additionalProperties: false` at the top level.
- `kind` and `ecosystem` are free strings.
- Stale Go-scanner wording: "scanner binary", "GOOS/GOARCH".
- "Declared or resolved" versions versus INTERFACE's exact-only rule.
- In user mode a missing email prints `""`, which fails `format: email`.
- **Status:** Obsolete (now CycloneDX, `0adb308`). `schema/scan-v1.json` was removed; the backend validates uploads against the official CycloneDX schemas, and INTERFACE.md describes the hook's CycloneDX profile.

### Low

**11. The upload `--max-time 20` covers the whole transfer.**
- **What's wrong:** A scan near 5 MB on a slow link times out and blocks the push.

**12. Redirects and server errors are reported poorly.**
- **What's wrong:** 3xx answers are not followed and give a misleading "HTTP 301". The response body is discarded, so 4xx/5xx details are lost.
- **Fix:** Add a hint for 3xx and print a sanitised first line of the body.

**13. `git config kasper.token` wins over `KASPER_TOKEN`.**
- **What's wrong:** The env var can't override the config, which is the opposite of the usual convention. Changing it needs an INTERFACE change.

**14. Credential stripping ignores query-string tokens.**
- **Example:** `?private_token=…` in a remote URL is sent.

**15. `collect_selected_inputs` is O(lockfiles × inputs) in a bash loop.**
- **Fix:** Build a directory map in one awk pass.

**16. No skip for unchanged manifest sets, and partial clones may fetch blobs one at a time (unverified).**

**17. Test gaps in `hook/test/cases/`.**
- No cases for:
  - a hook-mode usage error (exit 2)
  - INT/TERM (exit 130/143)
  - 3xx and 5xx answers
  - an http `KASPER_URL`
  - snippet failure paths
  - per-awk-program size

**18. The `hook/e2e/run.sh` header lists oracles only up to Gradle.**
- **What's missing:** cargo, composer, bundler, nuget, container and runtime.

**Checked and fine:**
- The token is never in argv (0600 header file, `curl --disable`, and tests assert this).
- File names are never eval'd, and paths with control characters are skipped.
- Commit SHAs are validated.
- Secret-named files are never read.
- bash 3.2 empty-array guards are in place.
- Exactly one header comment.
