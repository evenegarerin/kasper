# Kasper

Kasper watches your repositories for vulnerable and end-of-life technologies.

Developers add a small, hash-pinned snippet to their git `pre-push` hook. On every push it downloads
the Kasper scanner, which builds a graph of the repository's technologies (packages, container base
images, runtimes) and sends it to the Kasper backend. The backend stores the graph, emails a
vulnerability report to the author, and keeps checking for new vulnerabilities and end-of-life
versions after the push.

## Prerequisites

- [Docker](https://docs.docker.com/get-docker/) with the Compose v2 plugin
- [just](https://just.systems/)
- [direnv](https://direnv.net/)
- JDK 21+
- Node.js 22+ (with npm)
- Go 1.23+

## Quick start

```sh
direnv allow          # load dev environment variables from .envrc
just up               # start Postgres (:5731) and Mailpit (:1025 SMTP, :8025 UI)
just backend-run      # backend on http://localhost:8080
just frontend-dev     # frontend on http://localhost:5173 (proxies /api and /hook to :8080)
```

Open http://localhost:8025 to see the emails Kasper sends in development.

Other useful recipes (run `just` for the full list):

```sh
just test             # backend, frontend and scanner tests
just hook-release     # build dist/hook/v1.sh and scanner binaries, print the snippet hash
just hook-hash        # print the snippet hash of dist/hook/v1.sh
just down             # stop Docker services (data is kept)
```

## Configuration and secrets

All configuration is passed through environment variables, loaded by direnv from `.envrc`.
In development `.envrc` contains obviously fake values. Real secrets live in OpenBao; `.envrc`
shows (commented out) how they are fetched. Application code never talks to OpenBao.

| Variable | Dev value | Used by |
|---|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5731/kasper` | backend |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | `kasper` / fake | backend, Postgres container |
| `SMTP_HOST` / `SMTP_PORT` | `localhost` / `1025` (Mailpit) | backend |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | fake | backend |
| `MAIL_FROM` | `kasper-dev@example.com` | backend |
| `APP_BASE_URL` | `http://localhost:5173` | backend (links in emails) |
| `KASPER_HOOK_DIR` | `<repo>/dist/hook` | backend (serves released hook artifacts) |
| `KASPER_URL` | `http://localhost:8080` | pre-push snippet and scanner |

## Layout

```
backend/    Kotlin / Spring Boot API (Gradle)
frontend/   Vite + React + MUI web app (npm)
scanner/    Go scanner that builds the technology graph
hook/       Bash loader run by the pre-push snippet, plus release.sh
schema/     JSON Schema of the scan payload (scan-v1.json) and examples
dist/       Release output (git-ignored), e.g. dist/hook/v1.sh and dist/hook/v1/kasper-scanner-*
```

`schema/scan-v1.json` is the contract between the scanner and the backend.

## Pre-push snippet

Add this to `.git/hooks/pre-push` (make the file executable). Replace `v1` with the released hook
version and `expected_hash` with the output of `just hook-hash <version>` for that release.

```sh
(
  url="${KASPER_URL:-https://kasper.progeek.de}/hook/v1.sh"
  expected_hash="<from just hook-hash>"
  script=$(curl -fsSL "$url")
  actual_hash=$(printf '%s' "$script" | sha256sum | cut -d' ' -f1)
  if [ "$actual_hash" = "$expected_hash" ]; then
    bash -c "$script" kasper-hook "$@"
  else
    echo "failed to run script from: $url, script either didn't load or failed hash check" >&2
    exit 1
  fi
)
```

The hash is computed over the script with trailing newlines stripped (shell command substitution
does that), which is exactly what `just hook-hash` does.
