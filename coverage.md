# Coverage

What the pre-push hook script (`hook/v1/script.sh`) can scan today, what it can't, and a rough
estimate of how many projects that covers.

## Supported project types

Manifests are found anywhere in the pushed commit, so monorepos work, except under
`node_modules`, `bower_components`, `jspm_packages`, `vendor`, `third_party`, `Pods`, `Carthage`, `.yarn`, `.venv`, `venv`, `site-packages`, `__pycache__`, `.git`, `testdata`, `__fixtures__`, `test/fixtures`, `tests/fixtures` and `spec/fixtures` directories. Independent of any manifest pattern,
files that look like secrets (`.env*`, `.npmrc`, `.pypirc`, `.netrc`, `.git-credentials`, `.dockercfg`, `.htpasswd`, `credentials*`, `secret`/`secrets` with any extension, `*.pem`, `*.key`, `*.p12`, `*.pfx`, `*.jks`, `*.keystore`, `*.kdbx`; matched on the file name, ignoring case) are never read.

| Ecosystem | File (matched by name) | Reported | Not reported |
|---|---|---|---|
| npm | `package-lock.json`, `npm-shrinkwrap.json`, lockfile v1/v2/v3 | every installed package, direct vs. transitive, dependency edges, workspaces | for lockfile v1 without a `package.json` beside it, direct vs. transitive is left out |
| yarn | `yarn.lock`, classic (v1) and berry (v2+) | every locked package, direct vs. transitive from the root and workspace `package.json` files (`workspaces` globs), dependency edges; `patch:` entries count as the package they patch | `workspace:`, `link:`, `portal:`, `file:` and `exec:` entries (projects, not packages); without a root `package.json`, direct vs. transitive |
| pnpm | `pnpm-lock.yaml`, lockfile v5.x, v6, v9 | every locked package, direct vs. transitive from the importers, dependency edges including peer-resolved variants | `link:` and local `file:` entries (projects, not packages) |
| bun | `bun.lock` (text, JSONC) | every locked package, direct vs. transitive from the workspaces, dependency edges | `peerDependencies`; the binary `bun.lockb` |
| Go | `go.mod` | all required modules (`// indirect` = transitive), `replace` directives, the `go` directive as runtime `go` | dependency edges (`go.mod` has none) |
| Python | requirements files: `requirements*.txt`, `*-requirements.txt`, `*_requirements.txt`, `requirements/*.txt` and the same names ending in `.in` | lines pinned exactly as `name==version` (with `--hash` continuations), names normalised per PEP 503; pip-compile and uv `# via` comments as dependency edges and direct vs. transitive (required by a requirements file, a project or an `-e`/`file:` local project of the same file = direct; no annotation = direct) | ranges (`>=`, `~=`), unpinned names, `-r` includes (not followed), VCS/URL and editable requirements |
| Python | `poetry.lock` (v1 and v2), `uv.lock` (workspaces included), `pdm.lock`, `Pipfile.lock` | every locked registry package with its exact version and dependency edges (uv: to the version the entry names); direct when declared by the `pyproject.toml`, `setup.cfg` or `setup.py` beside the lock, by uv's root and workspace members (editable, virtual and directory entries) or by the `Pipfile` beside a `Pipfile.lock`, else transitive | projects and workspace members themselves, path, git, URL and file packages; direct vs. transitive for a `poetry.lock`/`pdm.lock` without a `pyproject.toml` beside it and a `Pipfile.lock` without a `Pipfile`; Pipfile.lock edges (the format has none) |
| Python | `pyproject.toml`, `Pipfile`, `setup.cfg`, `setup.py` (never run) | declared dependencies as direct packages: `[project]` `dependencies` and `optional-dependencies`, `[dependency-groups]`, `[tool.poetry]` `dependencies`, `dev-dependencies` and `group.*.dependencies`, `[tool.pdm.dev-dependencies]`, `[tool.uv] dev-dependencies`, every Pipfile package section, `setup.cfg` `install_requires` and `extras_require`, `setup.py` `install_requires`/`extras_require` keyword arguments or assignments that are literal lists of strings; a version only for an exact pin (PEP 508/440: exactly one `==` clause without wildcard or `===`; Poetry: a bare version, `=` or `==`; Pipfile: one `==`/`===`), ranges as packages without version (dropped when the same package is also found with a version) | the project's own name, path/git/URL/workspace dependencies (`[tool.uv.sources]` included), `setup.py` values computed by code (variables, concatenation, file reads), Hatch/Flit/setuptools dynamic dependencies, `[build-system] requires` |
| Python | `pyproject.toml`, `Pipfile`, `.python-version`, `runtime.txt` | runtime `python` from `requires-python` and Poetry's `python` when they pin one exact version, Pipfile `[requires]` (`python_full_version`, else `python_version`), the first line of `.python-version`, `runtime.txt` (`python-3.11.4`) | Python ranges (`>=3.9`), names such as `pypy3.10` or `system` in `.python-version` |
| Maven | `pom.xml`, all POMs of the commit resolved together | direct dependencies of every POM (all scopes, profiles included), with inheritance from parent POMs in the repo (`relativePath`, else `groupId:artifactId`), `${...}` resolution through the parent chain, versions from `dependencyManagement` and from BOMs in the repo imported with `<scope>import</scope>`; a parent POM or imported BOM from outside the repo as a package with its version (e.g. `spring-boot-starter-parent`); a dependency whose version is managed outside the repo, a range, `LATEST`/`RELEASE` or an unresolvable `${...}` as a package without version (dropped when the same package is also found with a version); Java from `maven.compiler.release`, `java.version`, `maven.compiler.source` or `maven.compiler.target` (`1.8` as `8`) as runtime `java`, `kotlin.version` as runtime `kotlin` | transitive dependencies, the versions an external parent or BOM manages (it isn't downloaded), plugins and extensions, the repo's own modules as dependencies; a POM whose parents form a cycle is skipped with a warning, and the children of an unparseable POM lose what they would inherit from it |
| Gradle | `*.gradle`, `*.gradle.kts` (projects, settings, `buildSrc`, included builds), `gradle.properties`, `gradle/*.versions.toml`, `gradle.lockfile`, `buildscript-gradle.lockfile`, `settings-gradle.lockfile`, `gradle/dependency-locks/*.lockfile`, `gradle/wrapper/gradle-wrapper.properties`, all resolved together and read as text (never run) | dependencies declared at the start of a statement in a `dependencies` block (any configuration name, also Kotlin `"name"(...)`; string notation, map notation `group:/name:/version:`, several notations in one call, `platform`/`enforcedPlatform`/`testFixtures`, `kotlin("x"[, "v"])`, `classpath` in `buildscript`, `mavenBom` imports) as direct Maven packages; versions from string templates, local `val`/`var`/`def` variables, `ext`/`extra` properties (also `by extra`, `ext {}` blocks, `rootProject.ext`), `gradle.properties` up to the build root, `property("x")`/`findProperty`/`providers.gradleProperty`, catalog versions (`libs.versions.x`), `"a!!b"` and rich versions (first exact `strictly`/`require`/`prefer`); every catalog library as a direct package; every locked package, direct when declared somewhere in the commit, else transitive; the Spring Boot plugin (`plugins {}`, catalog or `classpath`) as `org.springframework.boot:spring-boot-gradle-plugin`; Kotlin plugins, `kotlin-gradle-plugin` and the catalog version `kotlin` as runtime `kotlin`; `JavaLanguageVersion.of`, `jvmToolchain` and `source`/`targetCompatibility` (`1.8` as `8`) as runtime `java`; the wrapper's distribution as runtime `gradle` | dependency edges (lockfiles have none); versions managed by a BOM, the Spring dependency-management plugin or a convention plugin (reported without version, dropped when the same package is also found with one); ranges, `+`, `latest.*` and versions computed by code (`if`, method calls, a variable assigned two different values); dependencies through accessors other than version catalogs, e.g. `externalDependency.x` maps in `ext`; `constraints {}` blocks; convention plugins written in Kotlin or Groovy source under `buildSrc/src` or `build-logic`; plugins other than Spring Boot and Kotlin; a script, catalog, lockfile or wrapper that can't be parsed is skipped with a warning |

## Not supported yet

- **JavaScript:** `package.json` without a lockfile, and bun's binary `bun.lockb` (bun ≤ 1.1).
- **Python:** Conda `environment.yml`, `pylock.toml` (PEP 751), Hatch and Flit specific tables, `setup.py` values computed by code, ranges in requirements files.
- **JVM:** sbt; Gradle convention plugins written as Kotlin or Groovy source, and dependency maps in `ext` used through accessors.
- **Other languages:** .NET (`*.csproj`, `packages.lock.json`), PHP (`composer.lock`), Ruby (`Gemfile.lock`), Rust (`Cargo.lock`), Swift, Dart/Flutter, Elixir, and C/C++ (Conan, vcpkg).
- **Containers and runtimes:** `Dockerfile` `FROM` images, `.nvmrc`, `.node-version`, `.tool-versions`, the `engines` field.

## Estimated share of projects

**Roughly 65–70% of projects** that declare dependencies at all would get a useful scan, meaning
at least one manifest is recognised. Complete coverage of every dependency is lower, around
**35–40%**, because of the gaps listed above (Maven and Gradle transitive dependencies without a
lockfile, versions managed by an external parent, BOM or plugin, Python projects with declared
ranges but no lockfile, Docker images and runtimes).

This is an estimate, not a measurement. The language shares and tool-adoption rates below are
rounded from public surveys such as GitHub Octoverse, the JetBrains Developer Ecosystem survey and
State of JS, combined with judgement. Treat each number as ±10 points.

| Ecosystem | Share of projects with dependencies | Part the script handles | Contribution |
|---|---|---|---|
| JavaScript / TypeScript | ~38% | ~90% have an npm, yarn, pnpm or bun lockfile; the rest have no lockfile or only `bun.lockb` | ~34% |
| Python | ~22% | ~85–90%: a lockfile (Poetry, uv, PDM, Pipenv), pinned or pip-compiled requirements files, or at least declared dependencies in `pyproject.toml`, `Pipfile`, `setup.cfg` or a literal `setup.py`; projects with only ranges get packages without versions, Conda-only and fully dynamic `setup.py` projects get nothing | ~19% |
| Java / Kotlin | ~12% | ~90%: ~45% use Maven (every declared dependency, inherited ones too, with the parent and BOM versions; versions managed by an external parent or BOM are left out) and ~45% Gradle, Android included (declared dependencies, catalogs and lockfiles; versions managed by BOMs or plugins are left out, and builds that hide their dependencies in convention plugins or `ext` maps give thin scans); sbt and others are not supported | ~11% |
| Go | ~5% | ~95% use modules | ~5% |
| Everything else (.NET, PHP, Ruby, Rust, C/C++, Swift, Dart, …) | ~23% | 0% | 0% |
| **Total** | | | **~69%** |

Adding these would raise coverage most per unit of work:

1. `composer.lock`, `Gemfile.lock`, `Cargo.lock` and NuGet, about 3–6 points each.
2. `Dockerfile` `FROM` lines and runtime version files (`.nvmrc`, `.tool-versions`), which add
   depth across every ecosystem.
3. `package.json` without a lockfile (declared ranges only) and `bun.lockb`, about 2 points.
4. Conda `environment.yml` and `pylock.toml`, about 1 point.
5. Versions managed by well-known external Maven parents and BOMs (Spring Boot, Spring Cloud,
   Jackson, …), which would fill in the Maven and Gradle packages now reported without a version;
   no new projects, but more complete scans of most Spring projects.
6. Gradle dependency maps in `ext` used through accessors and convention plugins in
   `buildSrc`/`build-logic` source, which would deepen the scans of large Gradle builds.
