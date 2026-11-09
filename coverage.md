# Coverage

What the pre-push hook script (`hook/v1/script.sh`) can scan today, what it can't, and a rough
estimate of how many projects that covers.

## Supported project types

Manifests are found anywhere in the pushed commit, so monorepos work, except under
`node_modules`, `bower_components`, `jspm_packages`, `vendor`, `third_party`, `Pods`, `Carthage`, `.yarn`, `.venv`, `venv`, `site-packages`, `__pycache__`, `.git`, `testdata`, `__fixtures__`, `test/fixtures`, `tests/fixtures` and `spec/fixtures` directories. Independent of any manifest pattern,
files that look like secrets (`.env*`, `.npmrc`, `.pypirc`, `.netrc`, `.git-credentials`, `.dockercfg`, `.htpasswd`, `credentials*`, `secret`/`secrets` with any extension, `*.pem`, `*.key`, `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `*.kdbx`; matched on the file name, ignoring case) are never read.

| Ecosystem | File (matched by name) | Reported | Not reported |
|---|---|---|---|
| npm | `package-lock.json`, lockfile v2/v3 (npm 7+) | every installed package, direct vs. transitive, dependency edges, workspaces | lockfile v1 (npm ≤ 6) is skipped with a warning |
| Go | `go.mod` | all required modules (`// indirect` = transitive), `replace` directives, the `go` directive as runtime `go` | dependency edges (`go.mod` has none) |
| Python | `requirements*.txt` | lines pinned exactly as `name==version`, names normalised per PEP 503 | ranges (`>=`, `~=`), unpinned names, `-r` includes, VCS/URL requirements |
| Maven | `pom.xml` | direct dependencies with an explicit version, `${property}` resolution, Java version from `maven.compiler.release` or `java.version` as runtime `java` | transitive dependencies, and dependencies whose version comes from a parent POM or BOM (`dependencyManagement`), e.g. most Spring Boot starters |

## Not supported yet

- **JavaScript:** `yarn.lock`, `pnpm-lock.yaml`, `bun.lock`, and `package.json` without a lockfile.
- **Python:** `pyproject.toml` (Poetry, PDM, uv, Hatch), `poetry.lock`, `uv.lock`, `Pipfile.lock`, `setup.py`/`setup.cfg`.
- **JVM:** Gradle (`build.gradle(.kts)`, `gradle.lockfile`, version catalogs), sbt.
- **Other languages:** .NET (`*.csproj`, `packages.lock.json`), PHP (`composer.lock`), Ruby (`Gemfile.lock`), Rust (`Cargo.lock`), Swift, Dart/Flutter, Elixir, and C/C++ (Conan, vcpkg).
- **Containers and runtimes:** `Dockerfile` `FROM` images, `.nvmrc`, `.node-version`, `.python-version`, `.tool-versions`, the `engines` field.

## Estimated share of projects

**Roughly 35–40% of projects** that declare dependencies at all would get a useful scan, meaning
at least one manifest is recognised. Complete coverage of every dependency is lower, around
**20–25%**, because of the gaps listed above (Maven transitive and BOM-managed versions, Python
ranges, Docker images and runtimes).

This is an estimate, not a measurement. The language shares and tool-adoption rates below are
rounded from public surveys such as GitHub Octoverse, the JetBrains Developer Ecosystem survey and
State of JS, combined with judgement. Treat each number as ±10 points.

| Ecosystem | Share of projects with dependencies | Part the script handles | Contribution |
|---|---|---|---|
| JavaScript / TypeScript | ~38% | ~50% use npm with a v2/v3 lockfile; the rest use yarn, pnpm or bun, or have no lockfile | ~19% |
| Python | ~22% | ~40% have a `requirements*.txt` with exact pins; many use ranges or `pyproject.toml` | ~9% |
| Java / Kotlin | ~12% | ~45% use Maven; Gradle, which includes all of Android, is not supported | ~5% |
| Go | ~5% | ~95% use modules | ~5% |
| Everything else (.NET, PHP, Ruby, Rust, C/C++, Swift, Dart, …) | ~23% | 0% | 0% |
| **Total** | | | **~38%** |

Adding these would raise coverage most per unit of work:

1. `yarn.lock` and `pnpm-lock.yaml`, worth about 15 points.
2. Gradle, worth about 6 points.
3. `pyproject.toml`, `poetry.lock` and `uv.lock`, worth about 5 points.
4. `Dockerfile` `FROM` lines and runtime version files, which add depth across every ecosystem.
5. `composer.lock`, `Gemfile.lock`, `Cargo.lock` and NuGet, about 3–6 points each.
