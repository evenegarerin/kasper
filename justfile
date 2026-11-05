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

# --- Scanner (Go) ---

# Run scanner tests (uses host go, else the pinned golang Docker image)
scanner-test:
    #!/usr/bin/env bash
    set -euo pipefail
    root={{ quote(justfile_directory()) }}
    if command -v go >/dev/null 2>&1; then
        cd "$root/scanner" && go test ./...
    else
        echo "scanner-test: go not found, using Docker image golang:1.23.12-bookworm" >&2
        mkdir -p "$root/dist/.go"
        docker run --rm -u "$(id -u):$(id -g)" \
            -v "$root:$root" -w "$root/scanner" \
            -e HOME="$root/dist/.go" -e GOCACHE="$root/dist/.go/cache" \
            -e GOMODCACHE="$root/dist/.go/mod" -e GOFLAGS=-modcacherw \
            golang:1.23.12-bookworm go test ./...
    fi

# --- Hook ---

# Build hook script and scanner binaries into dist/hook/ and print the snippet hash
hook-release VERSION="v1":
    hook/release.sh {{ quote(VERSION) }}

# Print the pre-push snippet hash of dist/hook/<VERSION>.sh
hook-hash VERSION="v1":
    #!/usr/bin/env bash
    set -euo pipefail
    version={{ quote(VERSION) }}
    file="dist/hook/$version.sh"
    [ -f "$file" ] || { echo "missing $file; run 'just hook-release $version' first" >&2; exit 1; }
    # Same as the snippet: command substitution strips trailing newlines before hashing.
    printf '%s' "$(cat "$file")" | sha256sum | cut -d' ' -f1

# --- Aggregate ---

# Run all tests (backend, frontend, scanner)
test: backend-test frontend-test scanner-test
