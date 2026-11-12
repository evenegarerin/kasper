# Kasper

Kasper watches your repositories for vulnerable and end-of-life technologies.

Developers add a small, hash-pinned snippet to their git `pre-push` hook. On every push it downloads
the Kasper hook script, a single readable bash file that builds a graph of the pushed commit's
technologies (packages and runtimes) and sends it to the Kasper backend as a CycloneDX BOM. The
backend stores the graph and sends no email for the push itself. Once a day it checks every stored technology for new
vulnerabilities (OSV) and end-of-life dates (endoflife.date) and sends each affected user one
warning email about whatever newly affects them. A dependency that is already vulnerable when it is
pushed doesn't trigger an email; the dashboard shows the current vulnerable and end-of-life status
per repository, branch and dependency. Users switch the daily warnings on or off globally and per
repository.

## Prerequisites

- [Docker](https://docs.docker.com/get-docker/) with the Compose v2 plugin
- [just](https://just.systems/)
- [direnv](https://direnv.net/)
- JDK 21+
- Node.js 22+ (with npm)
- bash, git, curl and a POSIX awk for the hook tests (`just hook-test`)

## Quick start

```sh
direnv allow          # load dev environment variables from .envrc
just dev              # everything below in one terminal; Ctrl+C stops the apps

# or step by step:
just up               # start Postgres (:5731) and Mailpit (:1025 SMTP, :8025 UI)
just backend-run      # backend on http://localhost:8080
just frontend-dev     # frontend on http://localhost:5173 (proxies /api and /hook to :8080)
```

Open http://localhost:8025 to see the emails Kasper sends in development.

`just dev` starts the backend with the Spring profile `dev`, which seeds a demo account so the dashboard
is populated right away: log in at http://localhost:5173 as `demo@kasper.dev` / `correct horse battery`
and you'll see the repository `kasper-demo/shop` (branches `main` and `feature/upgrade-deps`) with findings.
The account also gets the API token `demo` (`git config kasper.token "$DEMO_API_TOKEN"` to use it with the
pre-push hook). Values come from the fake `DEMO_*` variables in `.envrc`. Seeding is idempotent (it only adds
what's missing) and runs only with the `dev` profile, so `just backend-run` and production never seed it.

Other useful recipes (run `just` for the full list):

```sh
just test             # backend, frontend and hook tests
just hook-test        # hook script tests (hook/test/cases) with the host's bash and awk
just hook-test-portable  # the same under bash 3.2 with busybox awk and mawk (Docker)
just hook-lint        # shellcheck the hook scripts (Docker)
just hook-e2e         # end-to-end: hook scans of pinned real repos vs. npm/yarn/pnpm/bun/Go/pip/Maven/Gradle/Cargo/Composer/Bundler/NuGet/SwiftPM/pub/GitHub Actions/Docker tooling (network + Docker, slow)
just hook-release     # copy hook/v1/script.sh to dist/hook/v1/script.sh, print the snippet hash
just hook-hash        # print the snippet hash of dist/hook/v1/script.sh
just down             # stop Docker services (data is kept)
```

## Testing mail in dev

Mailpit catches every mail the dev backend sends. Open http://localhost:8025 and pick a message: the
**HTML Check** tab rates the HTML against mail client support, the **Link Check** tab requests every link
in the mail and reports broken ones. Messages are stored in the `mailpit-data` volume, so they survive
`just down` / `just up`; `just mail-clear` deletes them all.

The backend writes each mail to the `notification` table (an outbox), tries to send it right after the
commit and retries due rows every minute. To exercise its failure handling, let Mailpit fail on purpose:

| Command | Mailpit does | Backend reaction |
|---|---|---|
| `just mail-chaos reject-recipient` | answers `RCPT TO` with 550 | permanent failure: `failed_at` is set on the first attempt, no retry |
| `just mail-chaos tempfail` | answers `RCPT TO` with 451 | transient failure: retried with backoff |
| `just mail-chaos reject-auth` | answers `AUTH` with 535 | server unavailable: retried with backoff, the rest of that send run is postponed without contacting the server |
| `docker compose stop mailpit` | is down (connection refused) | server unavailable, like `reject-auth`; `just up` brings it back |
| `just mail-chaos off` | accepts everything again | pending rows are sent at their next attempt |

`reject-auth` works in dev because `.envrc` sets fake `SMTP_USERNAME` / `SMTP_PASSWORD`, and Jakarta Mail
authenticates whenever both are set, even with `SMTP_AUTH=false`. Chaos settings live only in memory: a
restart of Mailpit turns them off. The Chaos tab in the settings of the Mailpit UI shows the current triggers.

Trigger a mail (for example register a new address at http://localhost:5173/register), then look at its row:

```sh
docker compose exec postgres psql -U kasper kasper \
  -c "select id, kind, attempts, next_attempt_at, failed_at, sent_at from notification order by id desc limit 5"
```

- `attempts` counts failed delivery attempts.
- `next_attempt_at` is when the next retry is due: 1, 5, 30 and then every 120 minutes after the
  1st, 2nd, 3rd and later failures.
- `failed_at` is set when the backend gives up: immediately for permanent failures, otherwise only once
  the mail has failed 5 times and is at least 2 days old.
- `sent_at` is set when delivery succeeded.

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
| `APP_BASE_URL` | `http://localhost:5173` | backend (links in emails, hook URL in `GET /api/hook`) |
| `KASPER_HOOK_DIR` | `<repo>/dist/hook` | backend (serves released hook artifacts) |
| `KASPER_HOOK_VERSION` | unset (`v1`) | backend (current hook version offered by `GET /api/hook`) |
| `KASPER_HOOK_SHA256` | unset (computed from the file) | backend (expected snippet hash, verified at startup) |
| `KASPER_URL` | `http://localhost:8080` | pre-push snippet and hook script |

## Layout

```
backend/    Kotlin / Spring Boot API (Gradle)
frontend/   Vite + React + MUI web app (npm)
hook/       Pre-push hook script per version (hook/v1/script.sh), release.sh, tests (hook/test/) and e2e test (hook/e2e/)
ops/backup/ Backup, restore and restore-verification scripts for the database and dist/hook/
dist/       Release output (git-ignored): dist/hook/<version>/script.sh; dist/e2e-cache/ for the e2e test
```

The hook uploads a CycloneDX 1.6 JSON BOM following the Kasper profile in
[hook/INTERFACE.md](hook/INTERFACE.md), the contract between the hook script and the backend. The
backend also accepts CycloneDX BOMs from other tools, see
[Uploading SBOMs from other tools](#uploading-sboms-from-other-tools).

## How the hook works

`hook/v1/script.sh` is the whole client: one bash file, no binaries, no second download. The
pre-push snippet downloads it, checks its pinned SHA-256 and runs it as
`bash <(printf '%s' "$script") <remote-name> <remote-url>`, the script fed through process
substitution and git's pre-push input on stdin, so the script's size is not limited by the maximum
length of a command-line argument.

1. **Pushed commits.** One scan per pushed branch: every ref whose remote side is `refs/heads/*`,
   whatever the local side is (`git push origin HEAD:feature` counts). Tags, other remote refs and
   deletions are skipped; a push with nothing to scan exits 0 without contacting the server. A
   commit pushed to several branches is scanned once and uploaded once per branch.
2. **Project types.** Files are read from the pushed commit with `git ls-tree` and one
   `git cat-file --batch` per commit (only the selected manifests, so a partial clone fetches just
   those, plus the `package.json` files npm v1 and yarn lockfiles need, the `Pipfile` beside a
   `Pipfile.lock`, the `composer.json` beside a `composer.lock` and the `Package.swift` beside a `Package.resolved`), never from the working tree. A `package.json` is read for its runtime only when
   a JavaScript lockfile is beside it. A `package.json`, `composer.json`, `Cargo.toml`, `Gemfile`, `*.gemspec` or `pubspec.yaml` is read for its declared
   dependencies only when no lockfile of its ecosystem is in its directory or any directory above it; otherwise the lockfile is authoritative. Manifests in subdirectories count (monorepos); files under
   `node_modules`, `bower_components`, `jspm_packages`, `vendor`, `third_party`, `Pods`, `Carthage`, `.yarn`, `.venv`, `venv`, `site-packages`, `__pycache__`, `.build`, `.dart_tool`, `.pub-cache`, `.git`, `testdata`, `__fixtures__`, `test/fixtures`, `tests/fixtures` and `spec/fixtures` directories are ignored (and .NET files under `bin` and `obj` build output), and
   files that look like secrets (`.env*`, `.npmrc`, `.pypirc`, `.netrc`, `.git-credentials`, `.dockercfg`, `.htpasswd`, `credentials*`, `secret`/`secrets` with any extension, `*.pem`, `*.key`, `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `*.kdbx`; matched on the file name, ignoring case) are never read.
3. **Dependencies.** Each manifest is parsed by a small awk program; files that can't be parsed are
   skipped with a warning. All `pom.xml` files of the commit go to one awk run, so parents,
   properties, `dependencyManagement` and BOM imports resolve across the repo's modules; all Gradle
   files go to one awk run too, so `gradle.properties`, `ext` properties and version catalogs
   resolve across projects, and so do all Python project files, so a `poetry.lock` or `pdm.lock`
   learns its direct dependencies from the `pyproject.toml` beside it, and all .NET project files,
   so `Directory.Build.props`, `Directory.Packages.props` and `Directory.Build.targets` apply to the
   projects below them. Build scripts (Gradle
   scripts, `setup.py`, MSBuild projects, `Package.swift`) are read as text and never run; Dockerfiles, compose files and GitHub Actions workflows are read as
   text too, nothing is built or pulled, and compose `.env` files are never read.
4. **Graph.** Every technology and dependency edge is appended to a graph as it is found; identical
   technologies from several files are merged into one component, and a Maven, PyPI, NuGet, npm, Packagist,
   crates.io, RubyGems, SwiftURL, Pub or GitHub Actions package or a container image found without a version is dropped when the same package is also found with one. A component's `bom-ref` depends only on the
   technology, so consecutive scans can be compared component by component: the purl for packages
   (`pkg:npm/express@4.18.2`), `runtime:<name>@<version>` for runtimes, and
   `<kind>:<ecosystem>:<name>@<version>` (percent-escaped) when a purl does not identify the component
   on its own, e.g. an npm name with capitals (`package:npm:JSONStream@1.3.5`), since npm purls are
   lowercased. Direct dependencies are listed under the repository's own dependency entry
   (`kasper:repository`). Components and `dependsOn` lists are sorted by `bom-ref`, so documents
   diff cleanly; the exact layout is in [hook/INTERFACE.md](hook/INTERFACE.md).
5. **Upload.** The graph is POSTed as a CycloneDX 1.6 BOM (`application/vnd.cyclonedx+json`) to
   `$KASPER_URL/api/v1/scans` with `Authorization: Bearer <token>`. The remote URL is sent without any `user:password@` part,
   and bytes that are not valid UTF-8 are sent as U+FFFD. A scan larger than 5 MB (the server's
   limit) is not sent, and a `413` answer is not an error either: both print a warning and let the
   push go ahead.

Supported project types:

| Ecosystem | File | What is reported |
|---|---|---|
| npm | `package-lock.json`, `npm-shrinkwrap.json` (lockfile v1 with the `package.json` beside it, v2, v3) | all installed packages, direct vs. transitive, `dependsOn` edges resolved through nested `node_modules` |
| yarn | `yarn.lock` (classic v1, berry v2+) | all locked packages, direct when the root or a workspace `package.json` declares them, `dependsOn` edges to the locked entry each range resolves to |
| pnpm | `pnpm-lock.yaml` (lockfile v5.x, v6, v9) | all locked packages, direct from the importers, `dependsOn` edges including peer-resolved variants |
| bun | `bun.lock` (text lockfile) | all locked packages, direct from the workspaces, `dependsOn` edges resolved through the install paths |
| npm | `package.json` without a JavaScript lockfile in its directory or above (a binary `bun.lockb` is not read and does not count) | `dependencies`, `devDependencies`, `optionalDependencies` and `peerDependencies` as direct packages, `npm:` aliases as the package they name, a version only for an exact pin (`1.2.3`, `=1.2.3`, `v1.2.3`); ranges and tags without a version; `workspace:`, `file:`, `link:`, git, URL and path specifiers are skipped |
| Go | `go.mod` | required modules (`// indirect` = transitive, Go's own rule), `replace` directives applied (a local-path replacement keeps the module without a version), and runtime `go` from the `toolchain` line, else the `go` directive |
| Python | requirements files: `requirements*.txt`, `*-requirements.txt`, `*_requirements.txt`, `requirements/*.txt`, and the same names ending in `.in` | every requirement line, with a version only for an exact pin (`name==version`); ranges and bare names give the package without a version; `--hash` continuations; pip-compile and uv `# via` comments give `dependsOn` edges and direct vs. transitive (a pin required by a requirements file, a project or a `-e`/`file:` local project of the same file is direct) |
| Python | `poetry.lock`, `uv.lock` (workspaces included), `pdm.lock`, `Pipfile.lock` | all locked packages with their exact versions and `dependsOn` edges; direct when the `pyproject.toml` beside the lock (or for uv the root and workspace members, for `Pipfile.lock` the `Pipfile` beside it) declares them, unknown without it; projects, workspace members and path, git and URL packages are not reported |
| Python | `pyproject.toml`, `Pipfile`, `setup.cfg`, `setup.py` | declared dependencies as direct packages: `[project]` dependencies and optional dependencies, `[dependency-groups]`, Poetry's dependencies, dev-dependencies and groups, `[tool.pdm.dev-dependencies]`, `[tool.uv] dev-dependencies`, every Pipfile package section, `setup.cfg` `install_requires`/`extras_require`, and `setup.py` `install_requires`/`extras_require` when they are literal lists of strings (the file is never run); a version only for an exact pin (PEP 440 `==`/`===`, Poetry's bare version or `=`), a range as the package without a version; the project itself and local, path and git dependencies are skipped |
| Python | `pylock.toml`, `pylock.<name>.toml` (PEP 751) | every package with a name and version and `dependsOn` edges from `dependencies`; direct when the `pyproject.toml` beside it declares it; `vcs`, `directory` and `archive` packages are not reported |
| Python | Conda `environment.yml`, `environment.yaml` | the `pip:` entries as direct PyPI packages (a version only for `==`) and runtime `python` from `python=3.11`, `python==3.11.4` or `python 3.11.4`; conda packages are not PyPI packages and are not reported |
| Python | `pyproject.toml`, `Pipfile`, `.python-version`, `runtime.txt` | runtime `python` from an exact `requires-python` or Poetry `python` constraint, Pipfile `[requires]`, `.python-version` and `runtime.txt` (`python-3.11.4`) |
| Maven | `pom.xml` (all POMs of the commit together) | direct dependencies of every POM, profiles included, with parent POMs, `${...}` properties, `dependencyManagement` and imported BOMs resolved across the repo's POMs; a parent or BOM from outside the repo (e.g. `spring-boot-starter-parent`) as a package with its version, and dependencies it manages without a version; the Java version as runtime `java` and `kotlin.version` as runtime `kotlin` |
| Gradle | `*.gradle`, `*.gradle.kts`, `gradle.properties`, `gradle/*.versions.toml`, `gradle.lockfile` (and `buildscript-`/`settings-gradle.lockfile`, `gradle/dependency-locks/*.lockfile`), `gradle/wrapper/gradle-wrapper.properties` | dependencies declared in `dependencies` blocks of Groovy and Kotlin DSL scripts (string, map and `kotlin()` notation, `platform`/`enforcedPlatform`, `classpath`) and every version-catalog library, as direct Maven packages; versions from string templates, local variables, `ext`/`extra` properties, `gradle.properties` and catalog versions (rich versions use the first exact `strictly`/`require`/`prefer`), left out when they stay unknown (ranges, `+`, `latest.*`, expressions); locked packages, direct only when declared somewhere in the commit; the Spring Boot plugin as `org.springframework.boot:spring-boot-gradle-plugin`, Kotlin plugins as runtime `kotlin`, toolchains and `source`/`targetCompatibility` as runtime `java`, the wrapper's distribution as runtime `gradle` |
| Rust | `Cargo.lock` (lockfile v1 to v4) | all registry packages (`crates.io`) with their exact versions and `dependsOn` edges; direct when a workspace member or path package of the lock depends on them; workspace members, path and git packages are not reported |
| Rust | `Cargo.toml` without a `Cargo.lock` in its directory or above | dependencies, dev- and build-dependencies (target-specific too) as direct packages, renamed ones under their `package` name, `workspace = true` from the workspace root; a version only for `=1.2.3`; path, git and other-registry dependencies are skipped |
| PHP | `composer.lock` (with the `composer.json` beside it) | all packages and dev packages (`Packagist`, lowercase `vendor/name`, a leading `v` dropped) with `dependsOn` edges from `require`, resolved through `replace` and `provide`; direct when the `composer.json` requires them (unknown without it); path and artifact packages and `dev-*`/`*-dev` branch versions are not reported; runtime `php` from an exact `platform-overrides`, `config.platform` or `platform` version |
| PHP | `composer.json` without a `composer.lock` in its directory or above | `require` and `require-dev` as direct packages (platform requirements skipped), a version only for an exact constraint (`1.2.3`, `v1.2.3`, `=1.2.3`), runtime `php` from an exact `config.platform.php` |
| Ruby | `Gemfile.lock`, `gems.locked` (Bundler 1 and 2) | every gem of a `GEM` section from rubygems.org (`RubyGems`, the platform suffix of `1.16.0-x86_64-linux` removed, one package for all platforms) with `dependsOn` edges from the spec dependency lines; direct when `DEPENDENCIES` lists it; runtime `ruby` from `RUBY VERSION` | gems from `GIT` and `PATH` sections (their registry dependencies stay as transitive packages) and from `GEM` sections of other gem servers (private servers), `BUNDLED WITH`, a JRuby `RUBY VERSION` |
| Ruby | `Gemfile`, `gems.rb`, `*.gemspec` without a `Gemfile.lock`/`gems.locked` in their directory or above (read as text, never run) | `gem` lines and gemspec `add_*dependency` calls with literal names as direct packages, a version only for one exact requirement (`'1.2.3'`, `'= 1.2.3'`), runtime `ruby` from an exact `ruby` line; git, github, path and private-server gems are skipped |
| .NET | `packages.lock.json` (also `packages.<project>.lock.json`); `*.csproj`, `*.fsproj`, `*.vbproj` with `Directory.Build.props`, `Directory.Packages.props` and `Directory.Build.targets`; `packages.config`; `global.json` | lockfile: every package of every target framework (`NuGet`, the id as written) with its resolved version and `dependsOn` edges, `Direct` = direct, `Transitive`/`CentralTransitive` = transitive; projects without a lockfile beside them: `PackageReference` items (`Include`/`Update`/`Remove`, `Version` attribute or element) as direct packages, evaluated like MSBuild for every target framework (`$(Property)` values, simple conditions, the `Directory.*` files found walking up and imported from each other, Central Package Management with `PackageVersion`, `VersionOverride` and `GlobalPackageReference`); `packages.config` packages; a version only when exact (`1.2.3`, NuGet's minimum and the usual pin, or `[1.2.3]`); runtime `dotnet` from `net5.0`+/`netcoreapp*` target frameworks (`net8.0` as `8.0`) and `global.json` `sdk.version`; runtime `dotnetfx` from .NET Framework target frameworks (`net48` as `4.8`, `net472` as `4.7.2`) and an old-style `TargetFrameworkVersion` (`v4.7.2`) | `Project` lockfile entries; ranges, floating versions and unresolved properties as versions (the package is reported without one); transitive packages without a lockfile; other imported `.props`/`.targets` files and property functions; `netstandard*` target frameworks as runtimes |
| Swift | `Package.resolved` (versions 1 to 3, also inside `*.xcodeproj/project.xcworkspace` and `*.xcworkspace`) | every remote source-control pin as a `SwiftURL` package named by its repository URL (`github.com/apple/swift-nio`: scheme, user, port and `.git` dropped, host lowercase) with its version; direct when the `Package.swift` beside it declares the URL in a literal `.package(url: "...")` call (the file is never run), transitive when it declares every dependency that way, unknown otherwise; pins on a branch or revision without a version; local and registry pins are not reported |
| Dart | `pubspec.lock` | every hosted package from pub.dev (`Pub`) with its exact version, direct for `direct main`, `direct dev` and `direct overridden`, transitive for `transitive`; `sdk`, `git` and `path` packages and packages from other package servers are not reported |
| Dart | `pubspec.yaml` without a `pubspec.lock` in its directory or above | `dependencies`, `dev_dependencies` and `dependency_overrides` as direct packages, a version only for an exact `1.2.3` (`^`, ranges and `any` without one); `sdk`, `git`, `path` and other-server dependencies are skipped |
| GitHub Actions | `.github/workflows/*.yml` and `*.yaml` (the workflows directory at the root, not its subdirectories), `action.yml`/`action.yaml` anywhere | every `uses:` of `jobs.<id>.steps`, of reusable workflow calls (`jobs.<id>.uses`) and of composite actions (`runs.steps`) as a direct `GitHub Actions` package named `owner/repo` in lowercase (`actions/checkout`, purl `pkg:githubactions/actions/checkout@4.1.2`; a sub-path or workflow path is dropped), with a version only for a full version tag (`@v4.1.2`, `v` dropped) or a commit sha with a version comment on the same line (`@<sha> # v4.1.2`, also `# 4.1.2`, `# tag=v4.1.2`, `# pin@v4.1.2`, `# ratchet:owner/repo@v4.1.2`); moving tags (`@v4`, `@v4.1`), branches and bare shas without one; `docker://` images and the `runs.image` of docker actions as container images; local `./` actions and workflows and `${{ }}` expressions are skipped |
| Docker | `Dockerfile`, `Containerfile`, `Dockerfile.*`, `Containerfile.*`, `*.Dockerfile`; compose files `compose.yaml`, `docker-compose.yml`, `compose.*.yaml`, `docker-compose.*.yml` (`.yml`/`.yaml`) | container images as direct technologies (ecosystem `docker`): every `FROM` and `COPY --from=<image>` (stages and `scratch` skipped, `ARG` defaults before the first `FROM` substituted) and every compose `services.*.image` (also through anchors and `<<` merges, `${VAR:-default}` substituted); names normalised like Docker does (lowercase, `docker.io/` and `library/` dropped, other registries and ports kept), the tag as the version, `latest` for an untagged image, no version for a digest-only reference or a tag that needs an unknown variable |
| Runtimes | `.nvmrc`, `.node-version`, `.ruby-version`, `.java-version`, `.go-version`, `.terraform-version`, `.tool-versions`, `mise.toml`/`.mise.toml`, `.sdkmanrc`, `rust-toolchain`, `rust-toolchain.toml`, `package.json` beside a JavaScript lockfile | runtimes named after their endoflife.date product (`nodejs`, `ruby`, `java`, `go`, `terraform`, `rust`, `python`, `deno`, `bun`, `elixir`, `erlang`, `php`, `kotlin`, `dotnet`, `gradle`, `apache-maven`) when the file pins one exact version (`20.11.1`, `v20`); `package.json` `engines.node` and `volta.node` |

The contract every hook version must keep (modes, configuration, output, exit codes) is in
[hook/INTERFACE.md](hook/INTERFACE.md). See [coverage.md](coverage.md) for the limits of each type, what isn't supported yet, and an
estimate of the share of projects the script covers.

Configuration: the token comes from `git config kasper.token`, else `KASPER_TOKEN`; the author email
from `git config user.email` (it must be verified on the token's Kasper account); the server from
`KASPER_URL` (default `https://kasper.progeek.de`). A missing token or email, a git error, an
unreachable server (20 s timeout) or a non-2xx response other than `413` makes the script exit
non-zero, which blocks the push.

Requirements on developer machines: bash 3.2 or newer, git, curl and a POSIX awk (BWK awk, mawk,
busybox or gawk) plus standard tools (`sed`, `sort`, `tr`, `mktemp`). That covers Linux, macOS and
Git Bash on Windows; `sha256sum` is needed by the snippet.

### Check what the script does

Run the script by hand in user mode to see exactly what the hook would report, without sending
anything:

```sh
curl -fsSL https://kasper.progeek.de/hook/v1/script.sh | bash -s -- --user-mode [<rev>]
```

It scans `<rev>` (default `HEAD`) of the repository you are in with the same code as the hook and
prints the CycloneDX BOM the hook would upload on stdout; a one-line summary and any warnings go to
stderr. User mode never runs curl, does not read stdin and needs no token; in a partial clone
git fetches missing objects on demand, as it does in the hook. The branch is the current branch when
`<rev>` is `HEAD` (else `<rev>` as given), the remote URL is `origin`'s without credentials, and
without an `origin` or `user.email` the `vcs` reference or the `authors` entry is left out. Exit status: 0 on success, 1 if the commit can't
be scanned, 2 on a usage error. Pipe the output into `python3 -m json.tool` or `jq` to read it.

Adding an ecosystem means adding two functions to the script, `<name>_detect` (prints the file paths
it handles, matched by file name) and `<name>_scan <path> <file>` (prints graph records), and adding
`<name>` to `ECOSYSTEMS`. Two optional hooks exist: `<name>_inputs` selects extra files a scan
needs (yarn and npm v1 read `package.json` files, Pipfile.lock its `Pipfile`, composer.lock its `composer.json`, Package.resolved its `Package.swift`); they are read in the
same batch and passed via `collect_selected_inputs`. `<name>_scan_all <list> <skipped>` replaces the
per-file `<name>_scan` with one call for all of the ecosystem's files (Maven, Gradle and Python
resolve across files this way); it writes `path<TAB>message` lines to `<skipped>` for files it
could not parse, which the script turns into warnings (.NET uses it to evaluate projects with their
`Directory.*` files).
The project rule `.claude/rules/hook-script.md` applies: the script has a
single header comment and no other comments.

**End-to-end test.** `just hook-e2e [<repo id | npm | yarn | pnpm | bun | gomod | requirements | python | pipenv | conda | maven | gradle | cargo | composer | bundler | nuget | swift | pub | actions | container | runtime>]` runs user mode
on real open-source repositories pinned to fixed commits in `hook/e2e/corpus.tsv` and compares the
result with each ecosystem's own tooling in pinned Docker images: npm's arborist, `@yarnpkg/lockfile` and `@yarnpkg/parsers` for yarn, `js-yaml` for pnpm,
`jsonc-parser` for bun, `go mod edit -json`,
pip's requirements parser, Python's `tomllib`, `json`, `configparser`, `ast` and `packaging` for Python project files and
lockfiles, Maven's model builder (parents and BOMs resolved among the repo's own POMs) and, for Gradle,
Python's `tomllib` for version catalogs plus line parsers for lockfiles and the wrapper, BuildKit's Dockerfile parser,
`distribution/reference` and `yaml.v3` for container images, `tomllib` and `json` for runtime version files, `tomllib` with
Cargo's lockfile lookup rules for `Cargo.lock`, and Composer's own package loader (`ArrayLoader`, `isDev`, platform-package and
local-path checks from the pinned `composer` image) for `composer.lock`, Bundler's `LockfileParser` (pinned `ruby` image)
for `Gemfile.lock`, npm's `npm-package-arg` and `semver` for `package.json` without a lockfile, conda's environment loader and
`MatchSpec` (pinned `condaforge/miniforge3` image) for `environment.yml`, `tomllib` per PEP 751 for `pylock.toml`, `tomllib` with Cargo's
rules for `Cargo.toml`, Composer's `VersionParser` for `composer.json`, Bundler's `Dsl` for `Gemfile` and Ruby's Prism parser for
gemspec literals (run without network), and for .NET MSBuild's own evaluation (`Microsoft.Build`, missing imports ignored, every target framework)
plus NuGet's `PackagesLockFileFormat`, `PackagesConfigReader`, `VersionRange` and `NuGetFramework` from a pinned
`mcr.microsoft.com/dotnet/sdk` image, for `Package.resolved` a decoder of SwiftPM's pin-store formats with direct dependencies
from `swift package dump-package` (pinned `swift` image), and for Dart `package:yaml` with pub's lockfile rules and
`pubspec_parse`/`pub_semver` for `pubspec.yaml` (pinned `dart` image), and PyYAML's composer (with the source line of each
`uses:` value for its version comment) for GitHub Actions workflows and `action.yml` files, all run without network. Gradle build scripts are programs
that cannot be evaluated offline, so their expected records are hand-reviewed lists in `hook/e2e/gradle-reviewed/<id>.tsv`
(oracle record lines; `unreviewed<TAB><path>` lines name scripts whose records were recorded from the hook without a
line-by-line review). It also checks that the JSON is
valid with canonical purls, that two runs are byte-identical, the run time, and that bash 3.2 with
busybox awk and mawk print the same bytes. Deliberate differences are listed with a reason in
`hook/e2e/allowlist.tsv`; anything else fails. It needs network access (first run) and Docker,
caches clones under `dist/e2e-cache/` and is not part of `just test`. See `hook/e2e/run.sh` for details.

**Sample test.** `just hook-sample [N] [SEED]` measures how applicable the script is to real-world
projects, without the e2e corpus's selection bias: it draws `N` (default 50) repositories uniformly
from GitHub repositories with at least 500 stars pushed within the last year, runs user mode on a
shallow clone of each and compares the result with Syft and osv-scanner (pinned Docker images, run
offline). The Markdown report in `hook/sample/reports/` gives applicability, recall per ecosystem,
the files the scanners parsed that the script doesn't, and the script's runtime. The seed is printed;
the same seed on the same day picks the same repositories. It is informational (results never fail
it), needs network access and Docker, and is faster with `GITHUB_TOKEN` set. See
`hook/sample/README.md`.

## Pre-push snippet

Add this to `.git/hooks/pre-push` (start a new file with `#!/usr/bin/env bash`, the snippet uses
bash's process substitution, and make the file executable). Replace `v1` with the released hook
version and `expected_hash` with the output of `just hook-hash <version>` for that release.

```bash
(
  url="${KASPER_URL:-https://kasper.progeek.de}/hook/v1/script.sh"
  expected_hash="<from just hook-hash>"

  # 1. Load the script
  if ! script=$(curl -fsSL "$url") || [ -z "$script" ]; then
    echo "kasper-hook: could not load script from: $url" >&2
    exit 1
  fi

  # 2. Verify the hash
  actual_hash=$(printf '%s' "$script" | sha256sum | cut -d' ' -f1)
  if [ "$actual_hash" != "$expected_hash" ]; then
    echo "kasper-hook: hash mismatch for script from: $url" >&2
    echo "  expected: $expected_hash" >&2
    echo "  actual:   $actual_hash" >&2
    exit 1
  fi

  # 3. Run the script
  bash <(printf '%s' "$script") "$@"
  status=$?
  if [ "$status" -ne 0 ]; then
    echo "kasper-hook: script from $url failed with exit code $status" >&2
    exit "$status"
  fi
)
```

The hash is computed over the script with trailing newlines stripped (shell command substitution
does that), which is exactly what `just hook-hash` does.

The push is blocked if the script can't be loaded (or is empty), its hash doesn't match, or it exits
non-zero; each case prints a `kasper-hook:` message to stderr, and a failing script's exit code is
passed through.

### Hook info endpoint

The backend is the single source of truth for the snippet's URL and hash. The landing page reads
them at runtime from the public endpoint `GET /api/hook` (no login, `Cache-Control: no-cache`):

```json
{"version":"v1","url":"https://kasper.example.com/hook/v1/script.sh","sha256":"<64 lowercase hex>"}
```

- `version` is `KASPER_HOOK_VERSION` (default `v1`), `url` is `APP_BASE_URL` + `/hook/<version>/script.sh`.
- `sha256` is computed by the server from `<KASPER_HOOK_DIR>/<version>/script.sh` with the same semantics
  as `just hook-hash`. It is cached and recomputed when the file changes, so `just hook-release`
  is picked up without restarting the backend.
- If `KASPER_HOOK_SHA256` is set (production), the backend **refuses to start** when the script is
  missing or its hash differs, and the error names the version, both hashes, the file and the fix
  (`just hook-hash <version>`). If the file stops matching later, the endpoint answers 503 and the
  backend logs an error; it never publishes a hash that doesn't match the served file.
- Without `KASPER_HOOK_SHA256` (development) a missing script only logs a warning at startup, and
  the endpoint answers 503 `{"error":"hook_unavailable",...}` until `just hook-release` has run.

## Uploading SBOMs from other tools

`POST /api/v1/scans` takes any CycloneDX JSON BOM of spec version 1.4, 1.5 or 1.6, not only the
hook's, so BOMs from syft, cdxgen, Trivy or the CycloneDX Maven and npm plugins can be uploaded
directly. Send it with `Authorization: Bearer <token>` and the content type
`application/vnd.cyclonedx+json` or `application/json` (anything else gets `415`). Each spec version
is validated against its official schema (`format` keywords are not enforced, so `git@host:path`
URLs are fine); the size limits are the ones in [hook/INTERFACE.md](hook/INTERFACE.md), answered
with `413`.

Repository, branch and commit are read from the BOM (`metadata.component`'s `vcs` external
reference, the `metadata.properties` `kasper:git:branch` and `kasper:git:commit`). Other tools usually
don't write them, so pass what's missing as the query parameters `repository`, `branch` and `commit`; all
three are required, and a query value that differs from the BOM's is a `400`. An author email
(`metadata.authors[].email`) is optional; when present it must be a verified email of the token's
account (`403` otherwise).

syft and cyclonedx-npm default to CycloneDX 1.7 by now, so pin 1.6. `--url-query` (curl 7.87 or newer)
URL-encodes each value and keeps the BOM as the POST body; the `sed` drops credentials from an
HTTPS remote URL:

```sh
repository=$(git remote get-url origin | sed -E 's#^([A-Za-z][A-Za-z0-9+.-]*://)[^/@]*@#\1#')

syft dir:. -o cyclonedx-json@1.6 |
  curl --fail -H "Authorization: Bearer $KASPER_TOKEN" \
    -H 'Content-Type: application/vnd.cyclonedx+json' --data-binary @- \
    --url-query "repository=$repository" \
    --url-query "branch=$(git branch --show-current)" \
    --url-query "commit=$(git rev-parse HEAD)" \
    "$KASPER_URL/api/v1/scans"

npx --yes @cyclonedx/cyclonedx-npm --spec-version 1.6 --package-lock-only |
  curl --fail -H "Authorization: Bearer $KASPER_TOKEN" \
    -H 'Content-Type: application/vnd.cyclonedx+json' --data-binary @- \
    --url-query "repository=$repository" \
    --url-query "branch=$(git branch --show-current)" \
    --url-query "commit=$(git rev-parse HEAD)" \
    "$KASPER_URL/api/v1/scans"
```

What is matched:

- The ecosystem comes from the purl type: `npm`, `maven` (Maven), `pypi` (PyPI), `golang` (Go),
  `cargo` (crates.io), `composer` (Packagist), `gem` (RubyGems), `nuget` (NuGet), `swift`
  (SwiftURL), `pub` (Pub), `githubactions` and `github` (GitHub Actions), `docker` and `oci`
  (docker); any other purl type is stored under its own name. Components without a purl are
  runtimes (`platform`), docker images (`container`) or `unknown`.
- Vulnerabilities are matched only for the OSV ecosystems above; end-of-life dates for runtimes,
  docker images and known frameworks.
- A component is direct when the dependency entry of `metadata.component`'s `bom-ref` lists it.
  Tools that don't write that entry (syft, for example) give no direct dependencies.
- `evidence.occurrences[0].location` is shown as "Found in".
- Components of type `file`, `data`, `device`, `device-driver`, `firmware`,
  `machine-learning-model` and `cryptographic-asset` are skipped.

The account export (`GET /api/me/export`) contains every branch as a CycloneDX 1.6 BOM
(`bom`), with the repository, branch, last commit and direct dependencies as in the hook profile.

## Deployment & production mail

Production runs as a container stack defined in `docker-compose.prod.yml` (compose project
`kasper-prod`, separate from the dev stack): Postgres, the backend and the frontend (nginx).
There is no Mailpit; the backend sends through a real SMTP relay.

### Build and run

```sh
just hook-release                                  # dist/hook/v1/script.sh (once per hook version)
just docker-build "$(git rev-parse --short HEAD)"
just prod-up "$(git rev-parse --short HEAD)"       # waits until all services are healthy
just prod-logs                                     # follow logs
just prod-down                                     # stop (the pgdata-prod volume is kept)
```

- `just docker-build <tag>` builds `kasper-backend:<tag>` (context: repo root) and
  `kasper-frontend:<tag>` (context: `frontend/`). Neither image contains the hook URL or hash:
  the landing page reads them from `GET /api/hook` at runtime (see "Hook info endpoint").
- `just prod-up` reads all settings from the environment of the deploy shell (see the
  "Production" block in `.envrc`) and never pulls images; build or load them first. `TAG`
  defaults to `local`.
- `just prod-smoke <tag>` starts a throwaway copy of the stack (project `kasper-prod-smoke`,
  port `127.0.0.1:5781`) with `docker-compose.prod.mailpit.yml` and fake secrets, checks
  `/healthz`, `/api/csrf` and the hash of `/hook/v1/script.sh`, registers a fresh
  `smoke-<random>@example.com`, waits up to 30 s for the verification mail in Mailpit, confirms the
  link from that mail via `POST /api/auth/verify`, then removes the stack again. Use it before
  deploying a new tag.

**Hook releases are mounted, not baked in.** `dist/hook/` is mounted read-only at `/app/hook` in
the backend. Released hook versions are immutable and pinned by hash in every developer's
pre-push snippet, so they must survive image rebuilds and rollbacks unchanged. Keep `dist/hook/`
on the server (or back it up) and only ever add new versions to it. Set `KASPER_HOOK_SHA256` to
the hash published with the release (`just hook-hash v1`), so a missing or mismatched file stops
the backend at startup instead of silently breaking every new user's push.

**TLS terminates upstream.** Only the frontend publishes a port, and only on loopback
(`127.0.0.1:${KASPER_HTTP_PORT:-5780}`). Put a reverse proxy or ingress in front of it that
terminates HTTPS for the public hostname and forwards to that port. Postgres and the backend have
no host ports; nginx proxies `/api/` and `/hook/` to the backend. Session cookies are `Secure` by
default in this stack, so the site must be served over HTTPS.

**Forwarded headers are trusted only from `TRUSTED_PROXY_CIDR`.** nginx takes the client IP from
`X-Forwarded-For` and the original scheme from `X-Forwarded-Proto` (which drives HSTS and what the
backend is told) only when the request's direct peer is inside `TRUSTED_PROXY_CIDR`. It then sends
the backend a single, overwritten `X-Forwarded-For`, which the login and ingest rate limiters key
on. The default `127.0.0.1/32` trusts no upstream: every request is attributed to the address
nginx sees. Set it to the TLS terminator's address or range as seen from inside the frontend
container (for a reverse proxy on the same host, usually the compose network's gateway, e.g.
`172.18.0.1/32`; check with `docker network inspect kasper-prod_default`). Never set it wider than
necessary: anyone inside that range can choose the client IP the backend sees.

**Backend memory.** The backend has `mem_limit: 1g`; the JVM sizes its heap at 75% of the
container limit (`-XX:MaxRAMPercentage=75`), i.e. about 768 MB. Raise the limit in
`docker-compose.prod.yml` to give it more heap. `stop_grace_period` is 30 s, above the backend's
20 s graceful-shutdown phase, so in-flight requests finish on `prod-down`.

Containers run as non-root users (Postgres uid 70, backend uid 10001, nginx uid 101) with
read-only root filesystems, all capabilities dropped and `no-new-privileges`; writable paths are
the Postgres data volume and tmpfs mounts (`/tmp` and `/var/run/postgresql` in Postgres; `/tmp` in
the backend; `/tmp`, `/var/cache/nginx`, `/var/run` and `/etc/nginx/conf.d` in the frontend, where
nginx renders its config from templates at startup).

### Environment variables

`DATABASE_URL` is fixed by the compose file (`jdbc:postgresql://postgres:5432/kasper`).

| Variable | Required | Notes |
|---|---|---|
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | yes | Also used to initialise the Postgres container |
| `SMTP_HOST` / `SMTP_PORT` | yes | Your SMTP relay |
| `MAIL_FROM` | yes | Sender address, on a domain you control (see deliverability) |
| `APP_BASE_URL` | yes | Public HTTPS URL, used for links in emails and the hook URL in `GET /api/hook` |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | no | Credentials for the relay |
| `SMTP_AUTH` | no | `true` to authenticate (default `false`) |
| `SMTP_STARTTLS` / `SMTP_SSL` | one of them | `true` for STARTTLS (typically port 587) or implicit TLS (typically port 465); the `prod` profile refuses to start unless one is `true`, see [SMTP](#smtp) |
| `SMTP_ALLOW_PLAINTEXT` | no | `true` lets the `prod` profile start with unencrypted SMTP; only for throwaway test stacks such as `just prod-smoke` |
| `MAIL_REPLY_TO` | no | Reply-To address for warning emails |
| `SESSION_COOKIE_SECURE` | no | Defaults to `true` in the prod stack |
| `TAG` | no | Image tag for `prod-up` (default `local`) |
| `KASPER_HTTP_PORT` | no | Loopback port of the frontend (default `5780`) |
| `TRUSTED_PROXY_CIDR` | no | Address or range of the TLS terminator, the only peer allowed to set `X-Forwarded-For`/`-Proto` (default `127.0.0.1/32`: trust no upstream) |
| `KASPER_HOOK_VERSION` | no | Current hook version offered by `GET /api/hook` (default `v1`) |
| `KASPER_HOOK_SHA256` | no, recommended | Expected snippet hash of that version (`just hook-hash v1`); startup fails if the mounted script is missing or differs |

### SMTP

Any provider or self-hosted relay works. Use one of the two standard setups:

```sh
# Submission with STARTTLS
SMTP_HOST=smtp.mail-provider.example SMTP_PORT=587 SMTP_AUTH=true SMTP_STARTTLS=true

# Implicit TLS (SMTPS)
SMTP_HOST=smtp.mail-provider.example SMTP_PORT=465 SMTP_AUTH=true SMTP_SSL=true
```

Do not set both `SMTP_STARTTLS` and `SMTP_SSL`.

Encryption is mandatory in production: the backend refuses to start under the `prod` profile unless
`SMTP_STARTTLS=true` or `SMTP_SSL=true`. With STARTTLS the upgrade is also required
(`mail.smtp.starttls.required`), so a relay that does not offer it fails instead of falling back to
plaintext, and the server certificate's host name is checked. `SMTP_ALLOW_PLAINTEXT=true` turns
the startup check off; it exists only for throwaway test stacks that talk to a local Mailpit, such
as `just prod-smoke`, and must never be set on a real deployment.

### Rate limits

Kasper limits the endpoints that send mail or check a password. A blocked request gets
`429 {"error":"rate_limited","message":"..."}` with a `Retry-After` header (seconds). Each limit
counts requests in a sliding window:

| Setting (`kasper.rate-limit.*`) | Default | Applies to |
|---|---|---|
| `mail-per-address` | 5 per 1h | Mails to one address from register, password reset and add-email. Over the limit the request still gets its normal answer (201/204) and no mail is sent, so the response never shows whether the address exists |
| `mail-per-client` | 20 per 1h | Register, password reset and add-email per client IP (429); add-email also per account |
| `login-per-account-and-client` | 10 per 15m | Failed logins for one email from one IP; a successful login resets it |
| `login-per-account` | 50 per 1h | Failed logins for one email from any IP |
| `password-per-client` | 100 per 1h | Failed logins and failed account-deletion passwords per client IP |
| `password-confirm-per-user` | 10 per 15m | Wrong passwords on `DELETE /api/me` per account, so a stolen session cannot guess the password |
| `unsubscribe-per-client` | 60 per 1h | `POST /api/unsubscribe` (429) and `POST /api/unsubscribe/one-click` per client IP; one-click always answers 200 and silently ignores requests over the limit |

The scan upload keeps its own limit, `kasper.ingest.rate-limit-per-minute` (30 per API token).
Override a setting with an environment variable such as `KASPER_RATELIMIT_MAILPERADDRESS_MAX=10`
or `KASPER_RATELIMIT_LOGINPERACCOUNT_WINDOW=30m`; in the prod stack the variable also has to be
added to the backend's `environment` in `docker-compose.prod.yml`. The client IP is the address
Spring resolves from the trusted proxy (`TRUSTED_PROXY_CIDR`). The counters live in the backend's
memory: they reset on restart and are per instance, which is fine for the single-instance setup.

### Scan ingest, API tokens and retention

| Setting | Default | Meaning |
|---|---|---|
| `kasper.ingest.max-concurrent` | 6 | Scan uploads processed at the same time (bulkhead) |
| `kasper.ingest.bulkhead-wait` | 5s | How long an upload waits for a free slot before it gets `429 rate_limited` |
| `kasper.ingest.bulkhead-retry-after` | 10s | `Retry-After` sent with that 429 |
| `kasper.api-tokens.max-per-user` | 50 | API tokens per account; creating one more answers `409 conflict` |
| `kasper.retention.event-publications` | 7d | How long completed post-ingest event publications are kept before the retention job deletes them |

### Feed retries

Calls to OSV and endoflife.date retry timeouts, connection errors and HTTP 429/502/503/504 with
exponential backoff and jitter. A feed that keeps failing is skipped for a while (circuit):

| Setting (`kasper.feed-retry.*`) | Default | Meaning |
|---|---|---|
| `max-retries` | 3 | Retries per call after the first attempt (0 to 10) |
| `initial-delay` | 2s | Delay before the first retry |
| `multiplier` | 3.0 | Factor applied to the delay after each retry |
| `max-delay` | 30s | Upper bound for one delay |
| `jitter` | 500ms | Random spread added to each delay (at most `initial-delay`) |
| `max-retry-after` | 60s | Longest `Retry-After` the client waits for; a longer one is not retried |
| `timeout` | 2m | Total time one call may spend retrying |
| `circuit-open-after` | 3 | Consecutive calls that failed after all retries before the feed is skipped |
| `circuit-open-for` | 1h | How long the feed is skipped |

### Deliverability checklist

- Send from a dedicated subdomain (e.g. `MAIL_FROM=kasper@mail.example.com`), so Kasper's
  reputation is separate from your main domain's mail.
- **SPF:** a TXT record on that domain that authorises your relay.
- **DKIM:** sign with your relay and publish its public key as instructed by the provider.
- **DMARC:** a `_dmarc` TXT record (start with `p=none` and reports, then tighten to
  `quarantine`/`reject`).
- **Bounces:** route bounces and complaints to a monitored mailbox or your provider's webhook, and
  stop mailing addresses that hard-bounce.
- `List-Unsubscribe` headers are added to warning emails automatically.

### Secrets in OpenBao

Production values live in OpenBao (KV mount `secret`) and reach the stack only as environment
variables of the deploy shell; nothing secret is committed.

| Path | Fields |
|---|---|
| `kasper/database` | `username`, `password` |
| `kasper/smtp` | `host`, `port`, `username`, `password`, `from` |
| `kasper/app` | `base_url` |

The commented "Production" block in `.envrc` shows the `bao kv get` commands.

## Backups

Two things must be backed up, and both are equally critical:

- **The Postgres database**: users, API tokens, stored dependency graphs and notification state.
- **`dist/hook/`**: the released hook scripts. Every developer's pre-push snippet pins the hash of
  one of these files, so losing or changing one breaks every push that pins it. The directory is
  git-ignored and exists only on the server; it cannot be rebuilt from git byte for byte.

The scripts live in `ops/backup/` and run the Postgres tools in `postgres:17.11-alpine`
(the server's version); nothing is installed on the host. Backups go to `backups/` (git-ignored,
files are `0600`) unless you pass a target directory. Copy them off the host.

```sh
just backup                                  # DB dump + test restore + hook archive, into backups/
just db-backup [dir]                         # backups/db/kasper-<db>-<UTC time>.dump (pg_dump -Fc)
just db-backup-verify backups/db/<file>.dump # restore into a throwaway container and check it
just hook-backup [dir]                       # backups/hook/kasper-hook-<UTC time>.tar.gz (+ .sha256)
just prod-db-backup [dir]                    # dump the kasper-prod compose DB over its network
```

**Connection.** `db-backup` and `db-restore` read `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER` and
`PGPASSWORD`, falling back to `DATABASE_URL` (host, port and database of the JDBC URL),
`DATABASE_USERNAME` and `DATABASE_PASSWORD`, and then to the dev DB (`127.0.0.1:5731/kasper`, user
`kasper`). The password is only read from the environment. For a local host the client container
uses the host network; otherwise set `KASPER_PG_DOCKER_NETWORK` (`prod-db-backup` uses
`kasper-prod_default` and `PGHOST=postgres`). `KASPER_BACKUP_KEEP=N` keeps only the newest N dumps
(or hook archives) in the target directory. Every script exits non-zero on failure and never
leaves a partial file behind.

**Verification.** `db-backup-verify` restores the dump into a fresh Postgres container without
network access, checks that `flyway_schema_history` exists and has only successful migrations, that
every table in the dump was restored and that every table can be counted, prints the row counts and
removes the container. `just backup` runs it on every new dump. `hook-backup` writes a
`SHA256SUMS` manifest of every file into the archive and checks it against both `dist/hook/` and
the finished archive.

**Restore.**

```sh
just db-restore backups/db/<file>.dump [target-db] [--force]
just hook-restore backups/hook/<file>.tar.gz [target-dir] [--force]
```

- `db-restore` restores into `target-db` (default: the connection's database) and creates it if
  missing. It refuses a database that already has tables unless `--force` is given, and asks for
  confirmation unless `--force` is given. With `--force` it drops and recreates the objects in the
  dump, in a single transaction. Stop the backend first when restoring over the live database.
- `hook-restore` checks the archive against its `.sha256` file (if present) and every file against
  the manifest before writing anything. Identical files are left alone, missing ones are restored,
  and if any existing file's hash differs, it refuses and restores nothing unless `--force` is given.
  Files not in the archive are kept. The default target is `dist/hook/`.

**Kubernetes.** The k8s deployment will run the same scripts as a CronJob: a `postgres:17.11-alpine`
container with `ops/backup/` mounted, `KASPER_PG_CLIENT=local` (use the container's own `pg_dump`
instead of starting Docker), the `PG*` variables from a Secret and a persistent volume as the target
directory, e.g. `db-backup.sh /backups && db-backup-verify.sh <dump>`. With `KASPER_PG_CLIENT=local`,
`db-backup-verify` starts its throwaway server with `initdb` in a temporary directory, so it must
run as a non-root user (the image's `postgres` user). The hook archive needs the volume that holds
`dist/hook/` mounted into the same job.
