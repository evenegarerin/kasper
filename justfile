# Kasper monorepo task runner. Run `just` to list recipes.

set shell := ["bash", "-euo", "pipefail", "-c"]

# List available recipes
default:
    @just --list --unsorted

# --- Infrastructure ---

# Start Postgres and Mailpit in Docker (waits until healthy)
up:
    docker compose up -d --wait

# Stop Docker services (keeps data volumes)
down:
    docker compose down

# Follow logs of the Docker services
logs:
    docker compose logs -f --tail=100

[doc("Set Mailpit's SMTP chaos triggers: just mail-chaos off|reject-recipient|tempfail|reject-auth")]
mail-chaos MODE:
    #!/usr/bin/env bash
    set -euo pipefail
    mode={{ quote(MODE) }}
    trigger() { printf '{"ErrorCode":%s,"Probability":%s}' "$1" "$2"; }
    sender="$(trigger 451 0)" recipient="$(trigger 451 0)" authentication="$(trigger 535 0)"
    case "$mode" in
        off) ;;
        reject-recipient) recipient="$(trigger 550 100)" ;;
        tempfail) recipient="$(trigger 451 100)" ;;
        reject-auth) authentication="$(trigger 535 100)" ;;
        *) echo "mail-chaos: unknown mode '$mode'; valid modes: off, reject-recipient, tempfail, reject-auth" >&2; exit 1 ;;
    esac
    body="$(printf '{"Sender":%s,"Recipient":%s,"Authentication":%s}' "$sender" "$recipient" "$authentication")"
    curl -fsS -X PUT -H 'Content-Type: application/json' --data "$body" http://localhost:8025/api/v1/chaos

[doc("Delete all messages in the dev Mailpit")]
mail-clear:
    curl -fsS -X DELETE http://localhost:8025/api/v1/messages >/dev/null

# --- Dev ---

# Start Postgres + Mailpit, then backend (:8080, profile dev: seeds the demo user) and frontend (:5173); Ctrl+C stops both
dev: up
    #!/usr/bin/env bash
    set -euo pipefail
    : "${DATABASE_URL:?env from .envrc is missing; run 'direnv allow' in the repo root}"
    root={{ quote(justfile_directory()) }}
    [ -d "$root/frontend/node_modules" ] || (cd "$root/frontend" && npm ci)
    pgids=()
    # Each app runs in its own session/process group so the whole tree can be stopped at once.
    start() {
        local name="$1" dir="$2"; shift 2
        setsid bash -c 'cd "$1" && shift && "$@" 2>&1 | sed -u "s/^/[$0] /"' "$name" "$dir" "$@" &
        pgids+=("$!")
    }
    stop() {
        trap - EXIT INT TERM
        for pgid in "${pgids[@]}"; do kill -TERM -- "-$pgid" 2>/dev/null || true; done
        wait 2>/dev/null || true
    }
    trap stop EXIT INT TERM
    # The dev profile seeds the demo account from DEMO_* in .envrc (only here, not in backend-run).
    start backend "$root/backend" env SPRING_PROFILES_ACTIVE=dev ./gradlew bootRun
    start frontend "$root/frontend" npm run dev
    echo "dev: backend http://localhost:8080 | frontend http://localhost:5173 | mailpit http://localhost:8025" >&2
    if [ -n "${DEMO_USER_EMAIL:-}" ]; then
        echo "dev: demo login ${DEMO_USER_EMAIL} / ${DEMO_USER_PASSWORD:-} | hook token: git config kasper.token \"\$DEMO_API_TOKEN\"" >&2
    else
        echo "dev: DEMO_USER_* not set, no demo account is seeded (see .envrc)" >&2
    fi
    # If either app exits, stop the other too.
    wait -n

# --- Backend (Kotlin / Spring Boot) ---

# Run the backend on :8080
[working-directory("backend")]
backend-run:
    ./gradlew bootRun

# Run backend tests
[working-directory("backend")]
backend-test:
    ./gradlew test

# --- Frontend (Vite / React) ---

# Start the Vite dev server on :5173 (proxies /api and /hook to :8080)
[working-directory("frontend")]
frontend-dev:
    npm run dev

# Build the frontend for production
[working-directory("frontend")]
frontend-build:
    npm run build

# Run frontend tests
[working-directory("frontend")]
frontend-test:
    npm test

# --- Hook ---

# Run the hook script tests (hook/test/cases) with the host's bash and awk
hook-test:
    hook/test/run.sh

# Run the hook tests under bash 3.2 with busybox awk and mawk (Docker image bash:3.2.57)
hook-test-portable:
    #!/usr/bin/env bash
    set -euo pipefail
    root={{ quote(justfile_directory()) }}
    image="kasper-hook-portability:bash-3.2.57"
    printf 'FROM bash:3.2.57\nRUN apk add --no-cache git mawk\n' | docker build -q -t "$image" - >/dev/null
    docker run --rm -u "$(id -u):$(id -g)" -v "$root/hook:/hook:ro" "$image" \
        bash -c 'bash /hook/test/run.sh && KASPER_TEST_AWK=mawk bash /hook/test/run.sh'

# Lint the hook scripts with shellcheck (Docker image koalaman/shellcheck:v0.10.0)
hook-lint:
    docker run --rm -v {{ quote(justfile_directory()) }}:/mnt:ro -w /mnt koalaman/shellcheck:v0.10.0 hook/v1/script.sh hook/release.sh hook/test/run.sh hook/e2e/run.sh

# E2E: check the hook's scans of pinned real repos (hook/e2e/corpus.tsv) against npm, Go, Python, conda, Maven, Gradle, Cargo, Composer, Bundler, MSBuild/NuGet, SwiftPM, pub, GitHub Actions and Docker tooling; needs network and Docker, not part of `test`; FILTER = repo id or npm|yarn|pnpm|bun|gomod|requirements|python|pipenv|conda|maven|gradle|cargo|composer|bundler|nuget|swift|pub|actions|container|runtime
hook-e2e FILTER="":
    hook/e2e/run.sh {{ quote(FILTER) }}

# Sample test: run the hook on N random popular GitHub repos and compare with Syft and osv-scanner; informational, writes hook/sample/reports/; needs network and Docker; GITHUB_TOKEN speeds up sampling
hook-sample N="50" SEED="":
    hook/sample/run.sh {{ quote(N) }} {{ quote(SEED) }}

# Copy hook/VERSION/script.sh to dist/hook/VERSION/ and print the snippet hash
hook-release VERSION="v1":
    hook/release.sh {{ quote(VERSION) }}

# Print the pre-push snippet hash of dist/hook/<VERSION>/script.sh
hook-hash VERSION="v1":
    #!/usr/bin/env bash
    set -euo pipefail
    version={{ quote(VERSION) }}
    file="dist/hook/$version/script.sh"
    [ -f "$file" ] || { echo "missing $file; run 'just hook-release $version' first" >&2; exit 1; }
    # Same as the snippet: command substitution strips trailing newlines before hashing.
    printf '%s' "$(cat "$file")" | sha256sum | cut -d' ' -f1

# --- Production (Docker) ---

# Build kasper-backend:TAG and kasper-frontend:TAG (the hook URL and hash come from the backend at runtime)
docker-build TAG="local":
    #!/usr/bin/env bash
    set -euo pipefail
    tag={{ quote(TAG) }}
    docker build -f backend/Dockerfile -t "kasper-backend:$tag" .
    docker build -t "kasper-frontend:$tag" frontend

# Start the production stack with images tagged TAG (env from the deploy shell, waits until healthy)
prod-up TAG="local":
    TAG={{ quote(TAG) }} docker compose -f docker-compose.prod.yml up -d --wait --pull never

# Stop the production stack (keeps the pgdata-prod volume)
prod-down:
    docker compose -f docker-compose.prod.yml down

# Follow logs of the production stack
prod-logs:
    docker compose -f docker-compose.prod.yml logs -f --tail=100

# Smoke-test images tagged TAG in a throwaway prod stack with Mailpit and fake secrets
prod-smoke TAG="local":
    #!/usr/bin/env bash
    set -euo pipefail
    [ -f dist/hook/v1/script.sh ] || { echo "prod-smoke: dist/hook/v1/script.sh is missing; run 'just hook-release' first" >&2; exit 1; }
    port="${KASPER_SMOKE_PORT:-5781}"
    base="http://127.0.0.1:$port"
    # Own project name, so a real kasper-prod stack on this host is never touched.
    compose=(docker compose -p kasper-prod-smoke -f docker-compose.prod.yml -f docker-compose.prod.mailpit.yml)
    # Obviously fake values; SMTP_* are overridden by the Mailpit file but must still be set.
    export TAG={{ quote(TAG) }}
    export KASPER_HTTP_PORT="$port"
    export DATABASE_USERNAME="kasper"
    export DATABASE_PASSWORD="smoke-fake-db-password"
    export SMTP_HOST="mailpit" SMTP_PORT="1025"
    export MAIL_FROM="kasper-smoke@example.com"
    export APP_BASE_URL="$base"
    export SESSION_COOKIE_SECURE="false"
    # Exercises the backend's startup integrity check against the mounted dist/hook/v1/script.sh.
    export KASPER_HOOK_SHA256="$(just hook-hash v1)"
    unset KASPER_HOOK_VERSION
    unset SMTP_USERNAME SMTP_PASSWORD SMTP_SSL MAIL_REPLY_TO
    # The smoke project's volume is throwaway, so removing it on teardown is safe.
    cleanup() { "${compose[@]}" down --volumes --remove-orphans >/dev/null 2>&1 || true; }
    trap cleanup EXIT
    if ! "${compose[@]}" up -d --wait --pull never; then
        "${compose[@]}" logs --tail=100 >&2 || true
        echo "prod-smoke: stack did not become healthy" >&2
        exit 1
    fi
    echo "prod-smoke: GET /healthz" >&2
    curl -fsS -o /dev/null "$base/healthz"
    echo "prod-smoke: GET /api/csrf" >&2
    curl -fsS -o /dev/null "$base/api/csrf"
    echo "prod-smoke: GET /hook/v1/script.sh (hash check)" >&2
    # Same semantics as hook-hash and the pre-push snippet: hash with trailing newlines stripped.
    actual="$(printf '%s' "$(curl -fsS "$base/hook/v1/script.sh")" | sha256sum | cut -d' ' -f1)"
    expected="$(just hook-hash v1)"
    if [ "$actual" != "$expected" ]; then
        echo "prod-smoke: /hook/v1/script.sh hash mismatch (got $actual, expected $expected)" >&2
        exit 1
    fi
    echo "prod-smoke: GET /api/hook (sha256 check)" >&2
    hook_json="$(curl -fsS "$base/api/hook")"
    if command -v jq >/dev/null 2>&1; then
        api_sha256="$(printf '%s' "$hook_json" | jq -r '.sha256')"
    else
        api_sha256="$(printf '%s' "$hook_json" | sed -n 's/.*"sha256"[[:space:]]*:[[:space:]]*"\([0-9a-f]*\)".*/\1/p')"
    fi
    if [ "$api_sha256" != "$expected" ]; then
        echo "prod-smoke: /api/hook sha256 mismatch (got ${api_sha256:-none}, expected $expected)" >&2
        exit 1
    fi
    jar="$(mktemp)"
    response="$(mktemp)"
    smoke_repo="$(mktemp -d)"
    trap 'rm -f "$jar" "$response"; rm -rf "$smoke_repo"; cleanup' EXIT
    smoke_email="smoke-$(od -An -N6 -tx1 /dev/urandom | tr -d ' \n')@example.com"
    smoke_password="smoke-fake-password-$RANDOM$RANDOM"
    echo "prod-smoke: POST /api/auth/register ($smoke_email)" >&2
    curl -fsS -c "$jar" -o /dev/null "$base/api/csrf"
    csrf_token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar")"
    if [ -z "$csrf_token" ]; then
        echo "prod-smoke: GET /api/csrf did not set the XSRF-TOKEN cookie" >&2
        exit 1
    fi
    status="$(curl -sS -b "$jar" -c "$jar" -o "$response" -w '%{http_code}' \
        -H "X-XSRF-TOKEN: $csrf_token" -H 'Content-Type: application/json' \
        --data "{\"email\":\"$smoke_email\",\"password\":\"$smoke_password\"}" \
        "$base/api/auth/register")"
    if [ "$status" != "201" ]; then
        echo "prod-smoke: register returned HTTP $status, expected 201: $(head -c 500 "$response")" >&2
        exit 1
    fi
    echo "prod-smoke: waiting for the verification mail in Mailpit" >&2
    message_id=""
    deadline=$((SECONDS + 30))
    while [ -z "$message_id" ] && [ "$SECONDS" -lt "$deadline" ]; do
        search_json="$("${compose[@]}" exec -T mailpit wget -qO- "http://localhost:8025/api/v1/search?query=to:$smoke_email" 2>/dev/null || true)"
        message_id="$(printf '%s' "$search_json" | grep -o '"ID":"[^"]*"' | head -n 1 | cut -d'"' -f4 || true)"
        [ -n "$message_id" ] || sleep 1
    done
    if [ -z "$message_id" ]; then
        "${compose[@]}" logs --tail=50 backend mailpit >&2 || true
        echo "prod-smoke: no mail to $smoke_email arrived in Mailpit within 30 s" >&2
        exit 1
    fi
    if ! message_json="$("${compose[@]}" exec -T mailpit wget -qO- "http://localhost:8025/api/v1/message/$message_id")"; then
        echo "prod-smoke: could not fetch mail $message_id from Mailpit" >&2
        exit 1
    fi
    verify_link="$(printf '%s' "$message_json" | grep -o 'https\?://[^"<>[:space:]\\]*/verify?token=[A-Za-z0-9_.~%-]*' | head -n 1 || true)"
    case "$verify_link" in
        "$base/verify?token="?*) ;;
        *)
            echo "prod-smoke: mail $message_id has no verification link starting with $base/verify?token= (found '${verify_link:-none}')" >&2
            exit 1
            ;;
    esac
    encoded_token="${verify_link#"$base/verify?token="}"
    verify_token="$(printf '%b' "${encoded_token//%/\\x}")"
    echo "prod-smoke: POST /api/auth/verify (token from the mail link)" >&2
    csrf_token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar")"
    status="$(curl -sS -b "$jar" -c "$jar" -o "$response" -w '%{http_code}' \
        -H "X-XSRF-TOKEN: $csrf_token" -H 'Content-Type: application/json' \
        --data "{\"token\":\"$verify_token\"}" \
        "$base/api/auth/verify")"
    if [ "$status" != "204" ]; then
        echo "prod-smoke: verify returned HTTP $status, expected 204: $(head -c 500 "$response")" >&2
        exit 1
    fi
    if ! command -v jq >/dev/null 2>&1; then
        echo "prod-smoke: jq is required for the scan upload check" >&2
        exit 1
    fi
    echo "prod-smoke: POST /api/auth/login ($smoke_email)" >&2
    csrf_token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar")"
    status="$(curl -sS -b "$jar" -c "$jar" -o "$response" -w '%{http_code}' \
        -H "X-XSRF-TOKEN: $csrf_token" -H 'Content-Type: application/json' \
        --data "{\"email\":\"$smoke_email\",\"password\":\"$smoke_password\"}" \
        "$base/api/auth/login")"
    if [ "$status" != "200" ]; then
        echo "prod-smoke: login returned HTTP $status, expected 200: $(head -c 500 "$response")" >&2
        exit 1
    fi
    echo "prod-smoke: POST /api/tokens" >&2
    curl -fsS -b "$jar" -c "$jar" -o /dev/null "$base/api/csrf"
    csrf_token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar")"
    status="$(curl -sS -b "$jar" -c "$jar" -o "$response" -w '%{http_code}' \
        -H "X-XSRF-TOKEN: $csrf_token" -H 'Content-Type: application/json' \
        --data '{"name":"prod-smoke"}' \
        "$base/api/tokens")"
    if [ "$status" != "201" ]; then
        echo "prod-smoke: token creation returned HTTP $status, expected 201: $(head -c 500 "$response")" >&2
        exit 1
    fi
    api_token="$(jq -r '.token // empty' "$response")"
    if [ -z "$api_token" ]; then
        echo "prod-smoke: token creation response has no token" >&2
        exit 1
    fi
    echo "prod-smoke: hook/v1/script.sh --user-mode on a temporary git repository" >&2
    smoke_remote="https://git.example.com/smoke/kasper-smoke.git"
    smoke_git() { GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 git -C "$smoke_repo/work" "$@"; }
    mkdir "$smoke_repo/work"
    printf '%s\n' \
        '{"name":"kasper-smoke","version":"1.0.0","lockfileVersion":3,"requires":true,"packages":{' \
        '"":{"name":"kasper-smoke","version":"1.0.0","dependencies":{"express":"4.18.2"}},' \
        '"node_modules/express":{"version":"4.18.2","dependencies":{"ms":"2.0.0"}},' \
        '"node_modules/ms":{"version":"2.0.0"}}}' > "$smoke_repo/work/package-lock.json"
    printf '20.11.1\n' > "$smoke_repo/work/.nvmrc"
    smoke_git -c init.defaultBranch=main init -q
    smoke_git config user.email "$smoke_email"
    smoke_git config user.name "Kasper Smoke"
    smoke_git remote add origin "$smoke_remote"
    smoke_git add package-lock.json .nvmrc
    smoke_git -c commit.gpgsign=false commit -q -m "prod-smoke"
    if ! (cd "$smoke_repo/work" && GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 bash "{{ justfile_directory() }}/hook/v1/script.sh" --user-mode) > "$smoke_repo/bom.json"; then
        echo "prod-smoke: hook/v1/script.sh --user-mode failed" >&2
        exit 1
    fi
    echo "prod-smoke: POST /api/v1/scans (CycloneDX BOM from the hook)" >&2
    status="$(curl -sS -o "$response" -w '%{http_code}' \
        -H "Authorization: Bearer $api_token" -H 'Content-Type: application/vnd.cyclonedx+json' \
        --data-binary "@$smoke_repo/bom.json" \
        "$base/api/v1/scans")"
    if [ "$status" != "202" ]; then
        echo "prod-smoke: scan upload returned HTTP $status, expected 202: $(head -c 500 "$response")" >&2
        exit 1
    fi
    echo "prod-smoke: waiting for the scan to show up in GET /api/repos" >&2
    repo_id=""
    deadline=$((SECONDS + 30))
    while [ -z "$repo_id" ] && [ "$SECONDS" -lt "$deadline" ]; do
        repos_json="$(curl -fsS -b "$jar" "$base/api/repos" 2>/dev/null || true)"
        repo_id="$(printf '%s' "$repos_json" | jq -r --arg url "$smoke_remote" 'first(.[]? | select(.remoteUrl == $url) | .id) // empty' 2>/dev/null || true)"
        [ -n "$repo_id" ] || sleep 1
    done
    if [ -z "$repo_id" ]; then
        "${compose[@]}" logs --tail=50 backend >&2 || true
        echo "prod-smoke: repository $smoke_remote did not appear in GET /api/repos within 30 s (last: $(printf '%s' "${repos_json:-}" | head -c 500))" >&2
        exit 1
    fi
    if ! repo_json="$(curl -fsS -b "$jar" "$base/api/repos/$repo_id")"; then
        echo "prod-smoke: GET /api/repos/$repo_id failed" >&2
        exit 1
    fi
    branch_id="$(printf '%s' "$repo_json" | jq -r 'first(.branches[]? | select(.name == "main") | .id) // empty')"
    if [ -z "$branch_id" ]; then
        echo "prod-smoke: repository $repo_id has no branch main: $(printf '%s' "$repo_json" | head -c 500)" >&2
        exit 1
    fi
    echo "prod-smoke: GET /api/repos/$repo_id/branches/$branch_id/components" >&2
    if ! components_json="$(curl -fsS -b "$jar" "$base/api/repos/$repo_id/branches/$branch_id/components")"; then
        echo "prod-smoke: GET /api/repos/$repo_id/branches/$branch_id/components failed" >&2
        exit 1
    fi
    if ! printf '%s' "$components_json" | jq -e '
        (.components | length) == 3
        and ([.components[].fullName] | sort) == ["express", "ms", "nodejs"]
        and (.components[] | select(.fullName == "express") | .purl == "pkg:npm/express@4.18.2" and .direct == true and .ecosystem == "npm")
        and (.components[] | select(.fullName == "nodejs") | .type == "platform" and .version == "20.11.1")
        and (.dependencies | type) == "array"
        and (.dependencies | length) == 1
        and .dependencies[0].ref == (.components[] | select(.fullName == "express") | .id)
        and .dependencies[0].dependsOn == [.components[] | select(.fullName == "ms") | .id]
    ' >/dev/null; then
        echo "prod-smoke: unexpected components for branch main: $(printf '%s' "$components_json" | head -c 1000)" >&2
        exit 1
    fi
    echo "prod-smoke: OK" >&2

# --- Backups ---

# Dump the database (pg_dump -Fc in postgres:17.11-alpine) to TARGET_DIR (default backups/db); connection from PG* or DATABASE_* env, defaults to the dev DB; KASPER_BACKUP_KEEP=N keeps the newest N
db-backup TARGET_DIR="":
    ops/backup/db-backup.sh {{ quote(TARGET_DIR) }}

# Dump the kasper-prod compose database over its network (credentials from DATABASE_USERNAME/DATABASE_PASSWORD in the deploy shell)
prod-db-backup TARGET_DIR="":
    PGHOST=postgres PGPORT=5432 PGDATABASE=kasper KASPER_PG_DOCKER_NETWORK=kasper-prod_default ops/backup/db-backup.sh {{ quote(TARGET_DIR) }}

# Test-restore a dump into a throwaway Postgres container, check flyway_schema_history and row counts, then remove the container
db-backup-verify FILE:
    ops/backup/db-backup-verify.sh {{ quote(FILE) }}

# Restore a dump: just db-restore FILE [TARGET_DB] [--force]; refuses a non-empty DB and asks for confirmation unless --force
[positional-arguments]
db-restore FILE *ARGS:
    ops/backup/db-restore.sh "$@"

# Archive dist/hook/ with a SHA-256 manifest to TARGET_DIR (default backups/hook) and verify the archive against it
hook-backup TARGET_DIR="":
    ops/backup/hook-backup.sh {{ quote(TARGET_DIR) }}

# Restore hook files: just hook-restore ARCHIVE [TARGET_DIR] [--force]; checks the manifest first, refuses files whose hash differs unless --force
[positional-arguments]
hook-restore ARCHIVE *ARGS:
    ops/backup/hook-restore.sh "$@"

# Back up the database (and test-restore the dump) and the hook files into TARGET_DIR (default backups/)
backup TARGET_DIR="":
    #!/usr/bin/env bash
    set -euo pipefail
    root={{ quote(TARGET_DIR) }}
    dump="$(ops/backup/db-backup.sh "${root:+$root/db}")"
    ops/backup/db-backup-verify.sh "$dump"
    ops/backup/hook-backup.sh "${root:+$root/hook}" >/dev/null

# --- Aggregate ---

# Run all tests (backend, frontend, hook)
test: backend-test frontend-test hook-test
