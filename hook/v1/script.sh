#!/usr/bin/env bash
# Kasper pre-push hook script, version 1.
#
# Kasper (https://kasper.progeek.de) watches repositories for vulnerable and
# end-of-life dependencies. This script builds a graph of the technologies a
# pushed commit uses and sends it to the Kasper server. It downloads nothing
# and runs nothing from the repository.
#
# Invocation: the pre-push snippet in .git/hooks/pre-push runs
#     bash <(printf '%s' "$script") <remote-name> <remote-url>
# with this script fed through process substitution and git's pre-push
# input on stdin, one line per pushed ref:
#     <local ref> <local sha> <remote ref> <remote sha>
#
# What it reads: for every pushed ref whose remote side is a branch
# (refs/heads/*, whatever the local side is; tags, other remote refs and
# deletions are skipped) it reads the files of the pushed commit itself
# through `git ls-tree` and one `git cat-file --batch` per commit, never the
# working tree, so uncommitted changes are ignored. Only the selected
# manifests are read (a partial clone fetches just those), plus the
# package.json files beside npm lockfiles and below yarn.lock files, the
# Pipfile beside a Pipfile.lock, the composer.json beside a composer.lock and
# the Package.swift beside a Package.resolved, which tell direct dependencies
# apart where the lockfile does not. Where a lockfile covers a manifest
# (package.json, composer.json, Cargo.toml, Gemfile, *.gemspec,
# pubspec.yaml), the lockfile is authoritative and the manifest is read only
# for that. A commit pushed to several branches is scanned once. Manifests in
# subdirectories are found too; files under node_modules, bower_components,
# jspm_packages, vendor, third_party, Pods, Carthage, .yarn, .venv, venv,
# site-packages, __pycache__, .build, .dart_tool, .pub-cache, .git, testdata,
# __fixtures__, test/fixtures, tests/fixtures and spec/fixtures directories
# are not. Files whose name looks like a secret
# (.env*, .npmrc, .pypirc, .netrc, .git-credentials, .dockercfg, .htpasswd,
# credentials*, secret or secrets with any extension, *.pem, *.key, *.p12,
# *.pfx, *.jks, *.keystore, *.kdbx; any case) are never read.
#
# Project types it recognises:
#     npm      package-lock.json and npm-shrinkwrap.json (lockfile v1 with the
#              package.json beside it, v2, v3), yarn.lock (yarn classic v1
#              with the package.json files of its workspaces, yarn berry
#              v2+), pnpm-lock.yaml (lockfile v5 to v9) and bun.lock: every
#              installed package with its exact version, direct or
#              transitive, and its dependencies (local workspace, link and
#              file packages are not reported); a package.json with none of
#              these lockfiles in its directory or any directory above it
#              (bun's binary bun.lockb is not read and does not count):
#              dependencies, devDependencies, optionalDependencies and
#              peerDependencies as direct packages, an npm: alias as the
#              package it names, with a version only for an exact pin
#              (1.2.3, =1.2.3, v1.2.3); ranges and tags give the package
#              without a version, workspace:, file:, link:, git, URL and
#              path specifiers are not reported
#     Go       go.mod (modules, `// indirect`, replace directives, the
#              `toolchain` line as runtime go, else the `go` directive)
#     Python   requirements files (requirements*.txt, *-requirements.txt,
#              *_requirements.txt, requirements/*.txt and the same as .in):
#              every requirement line, with a version only when pinned
#              exactly (`name==version`, `name===version`), ranges, markers
#              and bare names as direct packages without a version, `--hash`
#              continuations, pip-compile and uv `# via` comments for edges
#              and direct vs. transitive; VCS, URL, editable and local
#              requirements and `-r`/`-c` includes are not reported or
#              followed; poetry.lock, uv.lock (workspaces included),
#              pdm.lock and Pipfile.lock: every locked package with its
#              exact version and its dependencies, direct when the project
#              (the pyproject.toml beside the lock, uv's workspace members,
#              the Pipfile) declares it; pyproject.toml ([project] and
#              optional dependencies, dependency groups, Poetry, PDM and uv
#              tables), Pipfile, setup.cfg and literal lists in setup.py as
#              direct packages, with a version only when pinned exactly;
#              projects, workspace members and path, git and URL
#              dependencies are not reported; pylock.toml and
#              pylock.<name>.toml (PEP 751, lock-version 1): every package
#              with a name and version and its dependencies, direct when the
#              pyproject.toml beside it declares it (vcs, directory and
#              archive packages are not reported); the Python version from
#              an exact requires-python or Poetry python constraint, Pipfile
#              [requires], .python-version and runtime.txt as runtime python;
#              conda environment.yml and environment.yaml: the pip entries
#              of dependencies as direct PyPI packages (a version only for
#              ==), python=3.11, python==3.11.4 or python 3.11.4 as runtime
#              python; other conda packages are not PyPI packages and are
#              not reported, channels are ignored
#     Maven    pom.xml, all of them together: the direct dependencies of
#              every POM (profiles included) with parent POMs of the
#              commit (relativePath, else groupId:artifactId), ${...}
#              properties, dependencyManagement and imported BOMs resolved
#              across them; a parent or imported BOM from outside the commit
#              as a package with its version; a version that stays unknown
#              (managed outside, a range, LATEST, RELEASE) is left out; the
#              Java version and kotlin.version as runtimes (the commit's own
#              modules, plugins and extensions are not reported)
#     Gradle   *.gradle and *.gradle.kts build scripts (settings, buildSrc
#              and included builds too), gradle.properties, version catalogs
#              (gradle/*.versions.toml), lockfiles (gradle.lockfile,
#              buildscript-/settings-gradle.lockfile and
#              gradle/dependency-locks/*.lockfile) and
#              gradle/wrapper/gradle-wrapper.properties, read as text, never
#              run: dependencies declared in dependencies blocks (string, map
#              and kotlin() notation, platform BOMs, classpath) and every
#              catalog library as direct Maven packages; versions from
#              string templates, local variables, ext/extra properties,
#              gradle.properties and catalog versions; a version that stays
#              unknown (a range, +, latest.*, an expression) is left out;
#              catalog accessors such as libs.x are covered by the catalog
#              itself, constraints blocks are ignored; locked packages are
#              direct only when declared somewhere in the commit; the Spring
#              Boot plugin as org.springframework.boot:spring-boot-gradle-plugin,
#              Kotlin plugins and the catalog's kotlin version as runtime
#              kotlin, toolchains and source/targetCompatibility as runtime
#              java, the wrapper's distribution as runtime gradle
#     Rust     Cargo.lock (lockfile versions 1 to 4): every package from a
#              registry (registry+ or sparse+ source) as a crates.io package
#              with its exact version and its dependencies, direct when a
#              workspace member or path package of the lockfile depends on
#              it; workspace members, path packages and git packages are not
#              reported; a Cargo.toml with no Cargo.lock in its directory or
#              any directory above it: dependencies, dev-dependencies and
#              build-dependencies (target-specific ones too) as direct
#              crates.io packages, renamed ones under their package name,
#              workspace = true resolved from [workspace.dependencies] of the
#              nearest Cargo.toml above with a [workspace] table; a version
#              only for =1.2.3 (a bare 1.2.3 means ^1.2.3); path, git and
#              other-registry dependencies are not reported (rust-version is
#              only a minimum and is not read)
#     PHP      composer.lock: every package in packages and packages-dev as
#              a Packagist package (lowercase vendor/name, a leading v of the
#              version dropped) with its dependencies from require, resolved
#              through replace and provide (php, ext-*, lib-* and
#              composer-*-api are platform requirements), direct when the
#              composer.json beside the lock requires it or a path package
#              of the lock does; path and artifact repository packages and
#              branch versions (dev-*, *-dev) are not reported; an exact php
#              version from platform-overrides, else config.platform of the
#              composer.json, else the lock's platform, as runtime php; a
#              composer.json with no composer.lock in its directory or any
#              directory above it: require and require-dev as direct
#              Packagist packages (platform requirements left out), a
#              version only for an exact constraint (1.2.3, v1.2.3, =1.2.3;
#              Composer reads a bare version as exact), and an exact
#              config.platform php as runtime php
#     Ruby     Gemfile.lock and gems.locked (Bundler 1 and 2): every gem of a
#              GEM section whose remotes include rubygems.org (or that has
#              no remote) as a RubyGems package with its exact version (a
#              platform suffix such as -x86_64-linux removed, one package
#              for all platforms) and its dependencies, direct when the
#              DEPENDENCIES section lists it; gems of GIT, PATH and plugin
#              sections and of GEM sections that only name other servers
#              (private gem servers) are not reported; RUBY VERSION as
#              runtime ruby (patch level removed, not for other engines
#              such as JRuby); a Gemfile, gems.rb or *.gemspec with no
#              Gemfile.lock or gems.locked in its directory or any directory
#              above it, read as text and never run: gem lines (groups and
#              platforms included) and add_dependency,
#              add_runtime_dependency and add_development_dependency calls
#              with literal strings as direct RubyGems packages, a version
#              only for one exact requirement ('1.2.3' or '= 1.2.3'); git,
#              github, path and other-server gems (source blocks and options,
#              or a Gemfile whose global sources leave out rubygems.org) are
#              not reported; an exact ruby '3.2.2' line as runtime ruby
#     .NET     packages.lock.json (and packages.<project>.lock.json): every
#              package of every target framework as a NuGet package with its
#              resolved version and its dependencies, direct for type Direct
#              (Project entries are not reported); projects (*.csproj,
#              *.fsproj, *.vbproj) without a lockfile beside them, read as
#              text and never built: PackageReference items (Include,
#              Update, Remove, Version as attribute or element) as direct
#              packages, with Directory.Build.props, Directory.Packages.props
#              and Directory.Build.targets found walking up from the project
#              (and imported from each other), $(Property) values, simple
#              conditions evaluated for every target framework (an unknown
#              condition keeps the item), Central Package Management
#              (PackageVersion, VersionOverride, GlobalPackageReference);
#              packages.config packages as direct packages. A version is
#              reported only when exact: a plain 1.2.3 (NuGet's minimum, the
#              usual pin) or [1.2.3]; ranges, floating versions and unknown
#              properties give the package without a version. Target
#              frameworks net5.0 and later and netcoreapp* as runtime dotnet
#              (net8.0 as 8.0; netstandard is not a runtime), global.json
#              sdk.version as runtime dotnet, and .NET Framework target
#              frameworks (net48 as 4.8, net472 as 4.7.2, net35 as 3.5) or
#              an old-style TargetFrameworkVersion (v4.7.2, unless
#              TargetFrameworkIdentifier names another framework) as runtime
#              dotnetfx, for released .NET Framework versions only. .NET
#              files below bin and obj directories are not read
#     Swift    Package.resolved (versions 1 to 3, also inside Xcode projects
#              and workspaces): every remote source-control pin as a
#              SwiftURL package named by its repository URL without scheme,
#              user, port and .git (host lowercase, git@host:path as
#              host/path), with its version (a pin on a branch or revision
#              has none); direct when the Package.swift beside it, read as
#              text and never run, declares the URL in a literal
#              .package(url: "...") call, transitive when that file
#              declares every dependency that way, else unknown; local and
#              registry pins are not reported
#     Dart     pubspec.lock: every hosted package from pub.dev (or
#              pub.dartlang.org) as a Pub package with its exact version,
#              direct for "direct main", "direct dev" and "direct
#              overridden", transitive for "transitive"; sdk, git and path
#              packages and packages from other package servers are not
#              reported; a pubspec.yaml with no pubspec.lock in its directory
#              or any directory above it: dependencies, dev_dependencies and
#              dependency_overrides as direct Pub packages, a version only
#              for an exact 1.2.3 (^, ranges and any give the package without
#              a version); sdk, git, path and other-server dependencies are
#              not reported (Dart and Flutter SDK versions are not runtimes)
#     GitHub Actions
#              workflows (.github/workflows/*.yml and *.yaml at the root of
#              the commit, not in subdirectories) and action.yml or
#              action.yaml files anywhere: every uses: of jobs.<id>.steps
#              and of reusable workflow calls jobs.<id>.uses, and of the
#              runs.steps of composite actions, as a direct GitHub Actions
#              package named owner/repo in lowercase (a sub-path or workflow
#              path after it dropped), with a version only when the ref is a
#              full version (v4.1.2, 4.1.2, pre-releases too, a leading v
#              dropped) or a 40-hex commit sha followed on the same line by
#              a version comment (# v4.1.2, # 4.1.2, # tag=v4.1.2,
#              # pin@v4.1.2, # ratchet:owner/repo@v4.1.2); moving tags such
#              as v4 or v4.1, branches, bare shas and other refs give the
#              package without a version; docker://image uses and the
#              runs.image of a docker action as container images (named as
#              below); local actions and workflows (./...) and uses: values
#              with ${{ }} expressions are not reported
#     Docker   Dockerfile, Containerfile, Dockerfile.*, *.Dockerfile and
#              *.dockerfile: the image of every FROM and COPY --from (build
#              stages named with AS, scratch and stage numbers are not
#              images), with ARG defaults declared before the first FROM
#              substituted, heredoc bodies and comments skipped; compose
#              files (docker-compose*.yml, compose*.yml, .yaml too): the
#              image of every service, also through YAML anchors and merge
#              keys, with ${VAR:-default} defaults (variables are never read
#              from .env files or the environment); other YAML files
#              (Kubernetes manifests, Helm charts, CI files other than the
#              GitHub Actions files above) are not read. Each image is a
#              direct container image named without docker.io/ and library/
#              (other registries and ports are kept, lowercase) with its
#              tag as version, latest without a tag, no
#              version for a digest only or a tag from an unknown variable;
#              a name from an unknown variable is left out
#     Runtimes .nvmrc and .node-version (nodejs), .ruby-version,
#              .java-version, .go-version, .terraform-version,
#              .tool-versions (asdf), .sdkmanrc (SDKMAN!), mise.toml and
#              .mise.toml [tools], rust-toolchain and rust-toolchain.toml
#              (rust), and engines.node and volta.node of a package.json
#              beside a JavaScript lockfile: the runtime named after its
#              endoflife.date product (nodejs, python, ruby, go, java,
#              terraform, deno, bun, elixir, erlang, php, rust, kotlin,
#              dotnet, gradle, apache-maven) when the version is exact
#              (digits and dots, a leading v dropped; Java distribution
#              prefixes and build suffixes, ruby- and Elixir -otp-N are
#              removed); aliases such as lts/*, stable or system and ranges
#              are not reported, nor are later versions on a line
#
# What it sends: one CycloneDX 1.6 JSON BOM per pushed branch (the Kasper
# profile in hook/INTERFACE.md): the repository as metadata.component with the
# remote URL without any user:password@ part, branch and commit as properties,
# the author email, and the technology graph as components (packages as
# library, container images as container, runtimes as platform) with
# dependencies, whose first entry lists the direct components; a component's
# bom-ref is its purl, runtime:<name>@<version>, or
# <kind>:<ecosystem>:<name>@<version> when a purl does not identify it, and
# components are sorted by bom-ref. It is POSTed as
# application/vnd.cyclonedx+json to
#     $KASPER_URL/api/v1/scans
# with the token as a Bearer credential. Nothing else leaves the machine.
# A scan larger than the server's 5 MB limit is not sent; that only prints a
# warning.
#
# Configuration:
#     token       `git config kasper.token`, else the KASPER_TOKEN env var
#     email       `git config user.email`, must be verified in Kasper
#     KASPER_URL  server base URL, default https://kasper.progeek.de
#
# A missing token or email, a git error, an unreachable server or a rejected
# upload (any non-2xx status except 413) makes the script exit non-zero, which
# blocks the push. Files that cannot be parsed, and POMs whose parent POMs
# form a cycle, are skipped with a warning.
#
# User mode, to see exactly what the hook would report: run it by hand inside
# a repository (any directory of the work tree, or a bare repository) as
#     curl -fsSL https://kasper.progeek.de/hook/v1/script.sh | bash -s -- --user-mode [<rev>]
#     bash script.sh --user-mode [<rev>]
# It scans the commit <rev> (default HEAD) with the same code as the hook and
# prints the JSON document the hook would send to stdout, with a one-line
# summary on stderr. It sends nothing to Kasper: it never runs curl, does not
# read stdin and needs no token (in a partial clone git fetches missing objects
# on demand, exactly as in the hook). The branch is the current branch when
# <rev> is HEAD and HEAD is attached, else <rev> as given; the remote URL is
# the `origin` remote without credentials; a missing origin or user.email is
# left out of the document. Exit status: 0 on success, 1 when the commit
# cannot be scanned, 2 on a usage error.
set +x
set -eu
set -o pipefail
export LC_ALL=C

readonly HOOK_TOOL_NAME="kasper-hook"
readonly HOOK_TOOL_VERSION="v1"
readonly HOOK_USER_AGENT="kasper-hook/v1"
readonly DEFAULT_KASPER_URL="https://kasper.progeek.de"
readonly MAX_MANIFEST_BYTES=20971520
readonly MAX_PAYLOAD_BYTES=5242880
readonly UPLOAD_TIMEOUT_SECONDS=20
readonly TAB=$'\t'

ECOSYSTEMS="npm yarn pnpm bun gomod requirements pipenv python conda maven gradle cargo composer bundler nuget swift pub actions container runtime"

WORK_DIR=""
SELECTED_INPUT_FILES=()
AWK_GRAPH_LIBRARY=""
NPM_LOCKFILE_READER_PROGRAM=""
NPM_GRAPH_BUILDER_PROGRAM=""
NPM_MANIFEST_PROGRAM=""
PROJECT_MANIFEST_READER_PROGRAM=""
YARN_LOCKFILE_PROGRAM=""
PNPM_LOCKFILE_PROGRAM=""
BUN_LOCKFILE_PROGRAM=""
GOMOD_SCAN_PROGRAM=""
REQUIREMENTS_SCAN_PROGRAM=""
PYTHON_SCAN_PROGRAM=""
PIPENV_LOCKFILE_PROGRAM=""
CONDA_ENVIRONMENT_PROGRAM=""
MAVEN_SCAN_PROGRAM=""
GRADLE_SCAN_PROGRAM=""
CARGO_LOCKFILE_PROGRAM=""
CARGO_MANIFEST_PROGRAM=""
COMPOSER_LOCKFILE_PROGRAM=""
BUNDLER_LOCKFILE_PROGRAM=""
BUNDLER_MANIFEST_PROGRAM=""
NUGET_LOCKFILE_PROGRAM=""
NUGET_PROJECT_PROGRAM=""
SWIFT_RESOLVED_PROGRAM=""
PUB_PROGRAM=""
CONTAINER_SCAN_PROGRAM=""
ACTIONS_SCAN_PROGRAM=""
RUNTIME_SCAN_PROGRAM=""
RUNTIME_PACKAGE_JSON_PROGRAM=""

without_control_characters() {
    printf '%s' "$1" | tr -d '\001-\037\177'
}

fail() {
    printf 'kasper: %s\n' "$(without_control_characters "$*")" >&2
    exit 1
}

warn() {
    printf 'kasper: warning: %s\n' "$(without_control_characters "$*")" >&2
}

usage_error() {
    printf 'kasper: %s\n' "$(without_control_characters "$*")" >&2
    printf 'usage: kasper-hook <remote-name> <remote-url>   (reads git pre-push stdin, uploads the scan)\n' >&2
    printf '       kasper-hook --user-mode [<rev>]          (prints the scan of <rev>, default HEAD; sends nothing)\n' >&2
    exit 2
}

inform() {
    printf 'kasper: %s\n' "$(without_control_characters "$*")" >&2
}

first_line_of() {
    sed -n '1p' "$1"
}

trim_whitespace() {
    local text=$1
    text=${text#"${text%%[![:space:]]*}"}
    text=${text%"${text##*[![:space:]]}"}
    printf '%s' "$text"
}

is_all_zero_sha() {
    case $1 in
        *[!0]*) return 1 ;;
    esac
    return 0
}

is_hex_sha() {
    case $1 in
        '' | *[!0-9a-f]*) return 1 ;;
    esac
    return 0
}

select_pushed_branches() {
    local local_ref local_sha remote_ref remote_sha extra
    while read -r local_ref local_sha remote_ref remote_sha extra || [ -n "${local_ref:-}" ]; do
        if [ -z "${local_ref:-}" ]; then
            continue
        fi
        if [ -z "${remote_sha:-}" ] || [ -n "${extra:-}" ]; then
            fail "unexpected pre-push input line: $local_ref ${local_sha:-} ${remote_ref:-} ${remote_sha:-} ${extra:-}"
        fi
        if is_all_zero_sha "$local_sha"; then
            continue
        fi
        case $remote_ref in
            refs/heads/?*) ;;
            *) continue ;;
        esac
        is_hex_sha "$local_sha" || fail "unexpected commit id in pre-push input: $local_sha"
        printf '%s\t%s\n' "${remote_ref#refs/heads/}" "$local_sha"
    done
}

require_tools() {
    local tool
    for tool in "$@" git awk sed sort tr cut mktemp uname dd; do
        command -v "$tool" >/dev/null 2>&1 || fail "$tool is required but was not found on PATH"
    done
}

create_work_dir() {
    WORK_DIR=$(mktemp -d "${TMPDIR:-/tmp}/kasper-hook.XXXXXX") || fail "cannot create a temporary directory"
    trap 'rm -rf "$WORK_DIR"' EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM
}

read_git_config() {
    local value status=0
    value=$(git config --get "$1" </dev/null 2>"$WORK_DIR/git-config.err") || status=$?
    case $status in
        0) trim_whitespace "$value" ;;
        1) ;;
        *) fail "git config --get $1 failed: $(first_line_of "$WORK_DIR/git-config.err")" ;;
    esac
}

read_author_email() {
    local email
    email=$(read_git_config user.email) || exit 1
    [ -n "$email" ] || fail "git user.email is not set; run: git config --global user.email you@example.com"
    printf '%s' "$email"
}

read_kasper_token() {
    local token
    token=$(read_git_config kasper.token) || exit 1
    if [ -z "$token" ]; then
        token=$(trim_whitespace "${KASPER_TOKEN:-}")
    fi
    [ -n "$token" ] || fail "no Kasper token configured; run: git config --global kasper.token <token>  (or set KASPER_TOKEN)"
    case $token in
        *[[:cntrl:]]*) fail "the Kasper token contains control characters; check git config kasper.token or KASPER_TOKEN" ;;
    esac
    printf '%s' "$token"
}

remote_url_without_credentials() {
    local url=$1 scheme rest authority
    case $url in
        *://*) ;;
        *)
            printf '%s' "$url"
            return 0
            ;;
    esac
    scheme=${url%%://*}
    rest=${url#*://}
    authority=${rest%%/*}
    rest=${rest#"$authority"}
    authority=${authority##*@}
    printf '%s://%s%s' "$scheme" "$authority" "$rest"
}

server_base_url() {
    local url=${KASPER_URL:-$DEFAULT_KASPER_URL}
    while [ "${url%/}" != "$url" ]; do
        url=${url%/}
    done
    printf '%s' "$url"
}

normalized_os() {
    local name
    name=$(uname -s 2>/dev/null) || return 0
    case $name in
        Linux) printf 'linux' ;;
        Darwin) printf 'darwin' ;;
        MINGW* | MSYS* | CYGWIN*) printf 'windows' ;;
        *) printf '%s' "$name" | tr '[:upper:]' '[:lower:]' ;;
    esac
}

normalized_arch() {
    local machine
    machine=$(uname -m 2>/dev/null) || return 0
    case $machine in
        x86_64 | amd64) printf 'amd64' ;;
        arm64 | aarch64) printf 'arm64' ;;
        i386 | i486 | i586 | i686) printf '386' ;;
        *) printf '%s' "$machine" ;;
    esac
}

awk_graph_library() {
    cat <<'AWK'
BEGIN {
    for (byte = 1; byte < 256; byte++) BYTE_CODE[sprintf("%c", byte)] = byte
    CONTROL_CHARACTER_PATTERN = "[" sprintf("%c", 1) "-" sprintf("%c", 31) sprintf("%c", 127) "]"
    SCAN_SOURCE = ENVIRON["KASPER_SCAN_SOURCE"]
}
function fail(message) {
    if (!failed) printf "%s\n", message | "cat 1>&2"
    failed = 1
    exit 1
}
function trim(text) {
    sub(/^[ \t\r\n\f\v]+/, "", text)
    sub(/[ \t\r\n\f\v]+$/, "", text)
    return text
}
function tsv_safe(text) {
    gsub(/[\t\n\r]/, " ", text)
    return text
}
function node_key(kind, ecosystem, name, version) {
    return tsv_safe(kind) "\037" tsv_safe(ecosystem) "\037" tsv_safe(name) "\037" tsv_safe(version)
}
function emit_node(kind, ecosystem, name, version, purl_text, direct) {
    printf "node\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n", node_key(kind, ecosystem, name, version), tsv_safe(kind), tsv_safe(ecosystem), tsv_safe(name), tsv_safe(version), tsv_safe(purl_text), direct, tsv_safe(SCAN_SOURCE)
}
function emit_edge(parent_key, child_key) {
    printf "edge\t%s\t%s\n", parent_key, child_key
}
function hex_byte(code) {
    return substr("0123456789ABCDEF", int(code / 16) + 1, 1) substr("0123456789ABCDEF", code % 16 + 1, 1)
}
function purl_escape(text,   result, position, character) {
    if (text ~ /^[A-Za-z0-9._~-]*$/) return text
    result = ""
    for (position = 1; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (character ~ /^[A-Za-z0-9._~-]$/) result = result character
        else result = result "%" hex_byte(BYTE_CODE[character])
    }
    return result
}
function purl(type, name, version,   segments, segment_count, position, result) {
    segment_count = split(name, segments, "/")
    result = "pkg:" type "/"
    for (position = 1; position <= segment_count; position++) result = result (position > 1 ? "/" : "") purl_escape(segments[position])
    if (version != "") result = result "@" purl_escape(version)
    return result
}
function byte_char(code) {
    return sprintf("%c", code)
}
function utf8_char(code) {
    if (code < 1) return ""
    if (code < 128) return sprintf("%c", code)
    if (code < 2048) return byte_char(192 + int(code / 64)) byte_char(128 + code % 64)
    if (code < 65536) return byte_char(224 + int(code / 4096)) byte_char(128 + int(code / 64) % 64) byte_char(128 + code % 64)
    return byte_char(240 + int(code / 262144)) byte_char(128 + int(code / 4096) % 64) byte_char(128 + int(code / 64) % 64) byte_char(128 + code % 64)
}
function hex_value(text,   value, position) {
    value = 0
    for (position = 1; position <= length(text); position++) value = value * 16 + index("0123456789abcdef", tolower(substr(text, position, 1))) - 1
    return value
}
function is_hex4(text) {
    return text ~ /^[0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f]$/
}
function json_unescape(text,   result, at, escaped, code, low) {
    if (!index(text, "\\")) return text
    result = ""
    while ((at = index(text, "\\")) > 0) {
        result = result substr(text, 1, at - 1)
        escaped = substr(text, at + 1, 1)
        text = substr(text, at + 2)
        if (escaped == "n") result = result "\n"
        else if (escaped == "t") result = result "\t"
        else if (escaped == "r") result = result "\r"
        else if (escaped == "b") result = result "\b"
        else if (escaped == "f") result = result "\f"
        else if (escaped == "u" && is_hex4(substr(text, 1, 4))) {
            code = hex_value(substr(text, 1, 4))
            text = substr(text, 5)
            if (code >= 55296 && code < 57344) {
                low = (substr(text, 1, 2) == "\\u" && is_hex4(substr(text, 3, 4))) ? hex_value(substr(text, 3, 4)) : 0
                if (code < 56320 && low >= 56320 && low < 57344) {
                    code = 65536 + (code - 55296) * 1024 + (low - 56320)
                    text = substr(text, 7)
                } else code = 65533
            }
            result = result utf8_char(code)
        }
        else result = result escaped
    }
    return result text
}
function is_continuation_byte(code, lowest, highest) {
    return code >= lowest && code <= highest
}
function utf8_sequence_length(text, position, length_of_text,   lead, second, needed, offset) {
    lead = BYTE_CODE[substr(text, position, 1)]
    if (lead >= 194 && lead <= 223) needed = 1
    else if (lead >= 224 && lead <= 239) needed = 2
    else if (lead >= 240 && lead <= 244) needed = 3
    else return 0
    if (position + needed > length_of_text) return 0
    second = BYTE_CODE[substr(text, position + 1, 1)]
    if (lead == 224 && !is_continuation_byte(second, 160, 191)) return 0
    if (lead == 237 && !is_continuation_byte(second, 128, 159)) return 0
    if (lead == 240 && !is_continuation_byte(second, 144, 191)) return 0
    if (lead == 244 && !is_continuation_byte(second, 128, 143)) return 0
    for (offset = 1; offset <= needed; offset++) {
        if (!is_continuation_byte(BYTE_CODE[substr(text, position + offset, 1)], 128, 191)) return 0
    }
    return needed + 1
}
function json_string(text,   result, position, length_of_text, character, code, sequence_length) {
    if (text !~ /[^ -~]/ && !index(text, "\"") && !index(text, "\\")) return "\"" text "\""
    result = ""
    length_of_text = length(text)
    position = 1
    while (position <= length_of_text) {
        character = substr(text, position, 1)
        code = BYTE_CODE[character]
        if (code >= 128) {
            sequence_length = utf8_sequence_length(text, position, length_of_text)
            if (sequence_length) {
                result = result substr(text, position, sequence_length)
                position += sequence_length
            } else {
                result = result "\\ufffd"
                position++
            }
            continue
        }
        if (character == "\"") result = result "\\\""
        else if (character == "\\") result = result "\\\\"
        else if (character == "\n") result = result "\\n"
        else if (character == "\r") result = result "\\r"
        else if (character == "\t") result = result "\\t"
        else if (code < 32) result = result sprintf("\\u%04x", code)
        else result = result character
        position++
    }
    return "\"" result "\""
}
AWK
}

awk_yaml_block_scalar_library() {
    cat <<'AWK'
function yaml_is_block_scalar_header(value) {
    return value ~ /^[|>]([1-9][-+]?|[-+][1-9]?)?([ \t]+#.*)?$/
}
function yaml_begin_block_scalar(parent_indentation) {
    yaml_block_scalar_parent_indentation = parent_indentation
    yaml_inside_block_scalar = 1
}
function yaml_end_block_scalar() {
    yaml_inside_block_scalar = 0
}
function yaml_skips_block_scalar_line(line,   indentation) {
    if (!yaml_inside_block_scalar) return 0
    match(line, /^ */)
    indentation = RLENGTH
    if (line ~ /^[ \t]*$/ || indentation > yaml_block_scalar_parent_indentation) return 1
    yaml_end_block_scalar()
    return 0
}
AWK
}

awk_yaml_value_library() {
    cat <<'AWK'
function split_yaml_key(text,   closing) {
    yaml_key = ""
    yaml_value = ""
    if (substr(text, 1, 1) == "\"" || substr(text, 1, 1) == "\047") {
        closing = yaml_closing_quote(text, 2, substr(text, 1, 1))
        if (!closing || substr(text, closing + 1) !~ /^[ \t]*:([ \t]|$)/) return 0
        yaml_key = yaml_unquote(substr(text, 1, closing))
        yaml_value = substr(text, closing + 1)
        sub(/^[ \t]*:/, "", yaml_value)
    } else {
        if (index("[]{}&*!|>%@`?#,", substr(text, 1, 1))) return 0
        if (!match(text, /:([ \t]|$)/)) return 0
        yaml_key = trim(substr(text, 1, RSTART - 1))
        yaml_value = substr(text, RSTART + 1)
    }
    yaml_value = trim(yaml_value)
    return 1
}
function yaml_closing_quote(text, from, quote,   position, character) {
    for (position = from; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote == "\"" && character == "\\") position++
        else if (character == quote) {
            if (quote == "\047" && substr(text, position + 1, 1) == "\047") position++
            else return position
        }
    }
    return 0
}
function yaml_unquote(text,   inner) {
    inner = substr(text, 2, length(text) - 2)
    if (substr(text, 1, 1) == "\"") return json_unescape(inner)
    gsub(/\047\047/, "\047", inner)
    return inner
}
function yaml_flow_depth_change(text,   change, position, character, quote) {
    change = 0
    quote = ""
    for (position = 1; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote != "") {
            if (character == quote) quote = ""
            else if (character == "\\" && quote == "\"") position++
            continue
        }
        if (character == "#" && (position == 1 || substr(text, position - 1, 1) ~ /[ \t]/)) break
        if (character == "\"" || character == "\047") quote = character
        else if (character == "[" || character == "{") change++
        else if (character == "]" || character == "}") change--
    }
    return change
}
function read_yaml_value(text,   closing, first) {
    yaml_anchor = ""
    yaml_alias = ""
    yaml_scalar = ""
    yaml_flow_text = ""
    yaml_comment = ""
    while (1) {
        if (match(text, /^&[^ \t]+/)) {
            yaml_anchor = substr(text, 2, RLENGTH - 1)
            text = trim(substr(text, RLENGTH + 1))
        } else if (match(text, /^![^ \t]*/)) text = trim(substr(text, RLENGTH + 1))
        else break
    }
    first = substr(text, 1, 1)
    if (text == "" || first == "#") yaml_value_kind = "empty"
    else if (first == "*") {
        yaml_value_kind = "alias"
        match(text, /^\*[A-Za-z0-9_.-]+/)
        yaml_alias = substr(text, 2, RLENGTH - 1)
    } else if (yaml_is_block_scalar_header(text)) yaml_value_kind = "block"
    else if (first == "[" || first == "{") {
        yaml_flow_depth = yaml_flow_depth_change(text)
        yaml_value_kind = yaml_flow_depth > 0 ? "flow_open" : "flow"
        yaml_flow_text = text
        if (match(yaml_flow_text, /[ \t]+#/)) yaml_comment = substr(yaml_flow_text, RSTART + RLENGTH)
        sub(/[ \t]+#.*$/, "", yaml_flow_text)
    } else if (first == "\"" || first == "\047") {
        closing = yaml_closing_quote(text, 2, first)
        if (!closing) {
            yaml_value_kind = "quote_open"
            yaml_quote_character = first
        } else {
            yaml_value_kind = "scalar"
            yaml_scalar = yaml_unquote(substr(text, 1, closing))
            if (match(substr(text, closing + 1), /^[ \t]+#/)) yaml_comment = substr(text, closing + RLENGTH + 1)
        }
    } else {
        yaml_value_kind = "scalar"
        if (match(text, /[ \t]+#/)) yaml_comment = substr(text, RSTART + RLENGTH)
        sub(/[ \t]+#.*$/, "", text)
        yaml_scalar = trim(text)
        if (yaml_scalar == "~" || yaml_scalar == "null" || yaml_scalar == "Null" || yaml_scalar == "NULL") yaml_scalar = ""
    }
}
function split_yaml_flow_items(text, items,   count, position, character, depth, quote, start) {
    count = 0
    depth = 0
    quote = ""
    start = 1
    for (position = 1; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote != "") {
            if (character == quote) quote = ""
            else if (character == "\\" && quote == "\"") position++
            continue
        }
        if (character == "\"" || character == "\047") quote = character
        else if (character == "[" || character == "{") depth++
        else if (character == "]" || character == "}") depth--
        else if (character == "," && !depth) {
            items[++count] = substr(text, start, position - start)
            start = position + 1
        }
    }
    items[++count] = substr(text, start)
    return count
}
AWK
}

run_graph_awk() {
    local source_path=$1 program=$2
    shift 2
    KASPER_SCAN_SOURCE="$source_path" awk "$AWK_GRAPH_LIBRARY
$program" "$@"
}

paths_with_file_name_matching() {
    KASPER_FILE_NAME_PATTERN="$1" awk '
        {
            segment_count = split($0, segments, "/")
            if (segments[segment_count] ~ ENVIRON["KASPER_FILE_NAME_PATTERN"]) print
        }
    '
}

directory_prefix_of() {
    case $1 in
        */*) printf '%s/' "${1%/*}" ;;
    esac
}

package_json_paths_for_lockfiles() {
    KASPER_LOCKFILE_NAME_PATTERN="$1" KASPER_PACKAGE_JSON_SCOPE="$2" awk '
        {
            match($0, /[^\/]*$/)
            file_name = substr($0, RSTART)
            directory = substr($0, 1, RSTART - 1)
            if (file_name == "package.json") package_json_directory[++package_json_count] = directory
            else if (file_name ~ ENVIRON["KASPER_LOCKFILE_NAME_PATTERN"]) lockfile_directory[directory] = 1
        }
        END {
            for (position = 1; position <= package_json_count; position++) {
                directory = package_json_directory[position]
                path = directory "package.json"
                while (1) {
                    if (directory in lockfile_directory) {
                        print path
                        break
                    }
                    if (directory == "" || ENVIRON["KASPER_PACKAGE_JSON_SCOPE"] == "beside") break
                    sub(/[^\/]*\/$/, "", directory)
                }
            }
        }
    '
}

paths_beside_lockfiles() {
    KASPER_SIBLING_NAME="$1" KASPER_LOCKFILE_NAME="$2" awk '
        {
            match($0, /[^\/]*$/)
            file_name = substr($0, RSTART)
            directory = substr($0, 1, RSTART - 1)
            if (file_name == ENVIRON["KASPER_SIBLING_NAME"]) sibling_directory[++sibling_count] = directory
            else if (file_name == ENVIRON["KASPER_LOCKFILE_NAME"]) lockfile_directory[directory] = 1
        }
        END {
            for (position = 1; position <= sibling_count; position++) {
                if (sibling_directory[position] in lockfile_directory) print sibling_directory[position] ENVIRON["KASPER_SIBLING_NAME"]
            }
        }
    '
}

lockfiles_and_unlocked_manifests() {
    KASPER_LOCKFILE_NAME_PATTERN="$1" KASPER_MANIFEST_NAME_PATTERN="$2" KASPER_COVERING_NAME_PATTERN="$3" awk '
        {
            match($0, /[^\/]*$/)
            file_name = substr($0, RSTART)
            directory = substr($0, 1, RSTART - 1)
            if (ENVIRON["KASPER_LOCKFILE_NAME_PATTERN"] != "" && file_name ~ ENVIRON["KASPER_LOCKFILE_NAME_PATTERN"]) print
            if (file_name ~ ENVIRON["KASPER_COVERING_NAME_PATTERN"]) covered_directory[directory] = 1
            if (file_name ~ ENVIRON["KASPER_MANIFEST_NAME_PATTERN"]) {
                manifest_path[++manifest_count] = $0
                manifest_directory[manifest_count] = directory
            }
        }
        END {
            for (position = 1; position <= manifest_count; position++) {
                directory = manifest_directory[position]
                while (!(directory in covered_directory) && directory != "") sub(/[^\/]*\/$/, "", directory)
                if (!(directory in covered_directory)) print manifest_path[position]
            }
        }
    '
}

collect_selected_inputs() {
    local directory=$1 file_name=$2 input_path input_file
    SELECTED_INPUT_FILES=()
    : >"$WORK_DIR/selected-inputs"
    while IFS=$TAB read -r input_path input_file; do
        case $input_path in
            "$directory"*) ;;
            *) continue ;;
        esac
        if [ -n "$file_name" ] && [ "$input_path" != "$directory$file_name" ]; then
            continue
        fi
        SELECTED_INPUT_FILES[${#SELECTED_INPUT_FILES[@]}]=$input_file
        printf '%s\t%s\n' "$input_path" "$input_file" >>"$WORK_DIR/selected-inputs"
    done <"$WORK_DIR/inputs.index"
}

npm_package_library() {
    cat <<'AWK'
function npm_package_key(name, version) {
    return node_key("package", "npm", name, version)
}
function emit_npm_package(name, version, direct) {
    emit_node("package", "npm", name, version, purl("npm", tolower(name), version), direct)
}
function directory_prefix(path,   cut) {
    cut = last_slash_position(path)
    return cut ? substr(path, 1, cut) : ""
}
function last_slash_position(text,   found, offset) {
    found = 0
    while ((offset = index(substr(text, found + 1), "/")) > 0) found += offset
    return found
}
function package_name_length(specifier,   at) {
    at = index(substr(specifier, 2), "@")
    return at ? at : 0
}
function has_protocol(reference) {
    return reference ~ /^[A-Za-z][A-Za-z0-9+.-]*:/
}
function is_exact_npm_version(version) {
    return version != "" && !index(version, ":") && !index(version, "/") && version !~ /[ \t]/
}
function remember_lock_package(id, name, version) {
    if (id in lock_package_name) return
    lock_package_count++
    lock_package_id[lock_package_count] = id
    lock_package_name[id] = name
    lock_package_version[id] = version
}
function remember_lock_project(id) {
    lock_project[id] = 1
}
function remember_lock_dependency(from, to) {
    if (to == "" || from == to) return
    lock_dependency_count++
    lock_dependency_from[lock_dependency_count] = from
    lock_dependency_to[lock_dependency_count] = to
}
function emit_lock_graph(direct_is_known,   position, id, from, to, key, edge, direct) {
    for (position = 1; position <= lock_dependency_count; position++) {
        from = lock_dependency_from[position]
        to = lock_dependency_to[position]
        if (!(to in lock_package_name)) continue
        key = npm_package_key(lock_package_name[to], lock_package_version[to])
        if (from in lock_project) {
            lock_direct_key[key] = 1
            continue
        }
        if (!(from in lock_package_name)) continue
        edge = npm_package_key(lock_package_name[from], lock_package_version[from]) "\t" key
        if (edge in lock_edge_emitted) continue
        lock_edge_emitted[edge] = 1
        printf "edge\t%s\n", edge
    }
    for (position = 1; position <= lock_package_count; position++) {
        id = lock_package_id[position]
        key = npm_package_key(lock_package_name[id], lock_package_version[id])
        if (key in lock_node_emitted) continue
        lock_node_emitted[key] = 1
        direct = ""
        if (direct_is_known) direct = (key in lock_direct_key) ? "true" : "false"
        emit_npm_package(lock_package_name[id], lock_package_version[id], direct)
    }
}
AWK
}

awk_json_reader_library() {
    cat <<'AWK'
BEGIN {
    RS = ","
}
FNR == 1 {
    if (NR > 1) finish_json_file(previous_json_chunk)
    begin_json_file(FILENAME)
}
FNR > 1 {
    tokenize_json_chunk(previous_json_chunk ",")
}
{
    previous_json_chunk = $0
}
END {
    if (failed) exit 1
    if (NR > 0) finish_json_file(previous_json_chunk)
    else {
        begin_json_file("")
        finish_json_file("")
    }
    if (failed) exit 1
    json_input_finished()
}
function begin_json_file(name) {
    depth = 0
    document_done = 0
    string_in_progress = 0
    comment_terminator = ""
    json_file_abandoned = 0
    json_file_started(name)
}
function finish_json_file(last_chunk) {
    tokenize_json_chunk(last_chunk)
    if (failed || json_file_abandoned) return
    if (string_in_progress || comment_terminator != "" || !document_done) {
        json_syntax_error("unexpected end of input")
        return
    }
    json_file_finished()
}
function json_syntax_error(message) {
    json_file_invalid("invalid JSON: " message)
}
function tokenize_json_chunk(text,   first_character, literal, quote_at) {
    if (json_file_abandoned) return
    if (comment_terminator != "") {
        text = text_after_comment(text)
        if (comment_terminator != "") return
    }
    if (string_in_progress) {
        quote_at = closing_quote_position(text, 1, unfinished_string_backslashes)
        if (!quote_at) {
            remember_string_piece(text)
            return
        }
        unfinished_string_parts[++unfinished_string_part_count] = substr(text, 1, quote_at - 1)
        string_in_progress = 0
        accept_token("string", json_unescape(joined_string_parts()))
        text = substr(text, quote_at + 1)
        if (failed || json_file_abandoned) return
    }
    while (text != "") {
        sub(/^[ \t\r\n]+/, "", text)
        if (text == "") return
        first_character = substr(text, 1, 1)
        if (first_character == "\"") {
            quote_at = closing_quote_position(text, 2, 0)
            if (!quote_at) {
                string_in_progress = 1
                unfinished_string_part_count = 0
                unfinished_string_backslashes = 0
                remember_string_piece(substr(text, 2))
                return
            }
            accept_token("string", json_unescape(substr(text, 2, quote_at - 2)))
            text = substr(text, quote_at + 1)
        } else if (index("{}[]:,", first_character)) {
            accept_token(first_character, first_character)
            text = substr(text, 2)
        } else if (match(text, /^[-+.0-9A-Za-z]+/)) {
            literal = substr(text, 1, RLENGTH)
            if (literal !~ /^(true|false|null|-?[0-9]+(\.[0-9]+)?([eE][-+]?[0-9]+)?)$/) {
                json_syntax_error("unexpected literal " literal)
                return
            }
            accept_token("literal", literal)
            text = substr(text, RLENGTH + 1)
        } else if (JSONC && (substr(text, 1, 2) == "//" || substr(text, 1, 2) == "/*")) {
            comment_terminator = (substr(text, 2, 1) == "/") ? "\n" : "*/"
            text = text_after_comment(substr(text, 3))
        } else {
            json_syntax_error("unexpected character")
            return
        }
        if (failed || json_file_abandoned) return
    }
}
function text_after_comment(text,   end_at) {
    end_at = index(text, comment_terminator)
    if (!end_at) return ""
    text = substr(text, end_at + length(comment_terminator))
    comment_terminator = ""
    return text
}
function closing_quote_position(text, content_start, backslashes_before_text,   search_from, offset, quote_at, backslashes, position) {
    search_from = content_start
    while (1) {
        offset = index(substr(text, search_from), "\"")
        if (!offset) return 0
        quote_at = search_from + offset - 1
        backslashes = 0
        for (position = quote_at - 1; position >= content_start && substr(text, position, 1) == "\\"; position--) backslashes++
        if (position < content_start) backslashes += backslashes_before_text
        if (backslashes % 2 == 0) return quote_at
        search_from = quote_at + 1
    }
}
function remember_string_piece(piece,   trailing) {
    unfinished_string_parts[++unfinished_string_part_count] = piece
    trailing = 0
    while (trailing < length(piece) && substr(piece, length(piece) - trailing, 1) == "\\") trailing++
    unfinished_string_backslashes = (trailing == length(piece)) ? unfinished_string_backslashes + trailing : trailing
}
function joined_string_parts(   count, part, merged) {
    count = unfinished_string_part_count
    while (count > 1) {
        merged = 0
        for (part = 1; part <= count; part += 2) {
            unfinished_string_parts[++merged] = unfinished_string_parts[part] (part < count ? unfinished_string_parts[part + 1] : "")
        }
        count = merged
    }
    return count ? unfinished_string_parts[1] : ""
}
function accept_token(type, value,   state) {
    if (depth == 0) {
        if (document_done) {
            json_syntax_error("data after the top-level value")
            return
        }
        if (type != "{") {
            json_syntax_error("the document is not an object")
            return
        }
        open_json_container("object", "root")
        return
    }
    state = container_state[depth]
    if (container_type[depth] == "object") {
        if (type == "}" && (state == "first_key" || state == "comma_or_end" || (JSONC && state == "key"))) {
            close_json_container()
            return
        }
        if (state == "first_key" || state == "key") {
            if (type != "string") {
                json_syntax_error("expected an object key")
                return
            }
            container_key[depth] = value
            json_key_read(container_role[depth], value)
            container_state[depth] = "colon"
            return
        }
        if (state == "colon") {
            if (type != ":") {
                json_syntax_error("expected a colon")
                return
            }
            container_state[depth] = "value"
            return
        }
        if (state == "comma_or_end") {
            if (type != ",") {
                json_syntax_error("expected a comma or the end of an object")
                return
            }
            container_state[depth] = "key"
            return
        }
        start_json_value(type, value)
        return
    }
    if (type == "]" && (state == "first_value" || state == "comma_or_end" || (JSONC && state == "value"))) {
        close_json_container()
        return
    }
    if (state == "comma_or_end") {
        if (type != ",") {
            json_syntax_error("expected a comma or the end of an array")
            return
        }
        container_state[depth] = "value"
        return
    }
    start_json_value(type, value)
}
function start_json_value(type, value,   parent) {
    parent = depth
    container_state[parent] = "comma_or_end"
    if (container_type[parent] == "array") container_element_count[parent]++
    if (type == "{") open_json_container("object", json_child_role(parent, "object"))
    else if (type == "[") open_json_container("array", json_child_role(parent, "array"))
    else if (type == "string" || type == "literal") json_scalar_read(parent, type, value)
    else json_syntax_error("unexpected " type)
}
function open_json_container(type, role) {
    depth++
    container_type[depth] = type
    container_role[depth] = role
    container_key[depth] = ""
    container_element_count[depth] = 0
    container_state[depth] = (type == "object") ? "first_key" : "first_value"
    if (role != "ignored") json_container_opened(role)
}
function close_json_container() {
    depth--
    if (depth == 0) document_done = 1
}
AWK
}

awk_toml_reader_library() {
    cat <<'AWK'
BEGIN {
    KEY_SEPARATOR = sprintf("%c", 29)
}
function toml_read(document, data_file,   line, status) {
    toml_token_count = 0
    toml_error = ""
    toml_line = 0
    toml_string_mode = ""
    while (toml_error == "" && (status = (getline line < data_file)) > 0) {
        toml_line++
        sub(/\r$/, "", line)
        tokenize_toml_line(line)
    }
    close(data_file)
    if (status < 0) return "cannot read the file"
    if (toml_error == "" && toml_string_mode != "") toml_error = "unterminated multi-line string starting on line " toml_string_start_line
    if (toml_error == "") parse_toml(document)
    return toml_error == "" ? "" : "invalid TOML: " toml_error
}
function toml_join(parent, key) {
    return parent == "" ? key : parent KEY_SEPARATOR key
}
function toml_fail(message) {
    if (toml_error == "") toml_error = message " on line " toml_line
}
function add_toml_token(type, text) {
    toml_token_count++
    toml_token_type[toml_token_count] = type
    toml_token_text[toml_token_count] = text
    toml_token_line[toml_token_count] = toml_line
}
function tokenize_toml_line(rest,   character, end_at) {
    if (toml_string_mode != "") {
        rest = rest_after_multiline_toml_string(rest)
        if (toml_string_mode != "") return
    }
    while (rest != "") {
        if (match(rest, /^[ \t]+/)) {
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        character = substr(rest, 1, 1)
        if (character == "#") break
        if (character == "\"" || character == "\047") {
            if (substr(rest, 1, 3) == character character character) {
                toml_string_mode = character
                toml_string_text = ""
                toml_string_start_line = toml_line
                toml_string_trims_whitespace = 0
                rest = substr(rest, 4)
                if (rest == "") return
                rest = rest_after_multiline_toml_string(rest)
                if (toml_string_mode != "") return
                continue
            }
            if (character == "\"") end_at = closing_toml_quote(rest)
            else end_at = index(substr(rest, 2), "\047") + 1
            if (end_at < 2) {
                toml_fail("unterminated string")
                return
            }
            add_toml_token("string", character == "\"" ? json_unescape(substr(rest, 2, end_at - 2)) : substr(rest, 2, end_at - 2))
            rest = substr(rest, end_at + 1)
        } else if (match(rest, /^[A-Za-z0-9_+:-]+/)) {
            add_toml_token("bare", substr(rest, 1, RLENGTH))
            rest = substr(rest, RLENGTH + 1)
        } else if (index("[]{}=,.", character)) {
            add_toml_token("symbol", character)
            rest = substr(rest, 2)
        } else {
            toml_fail("unexpected character")
            return
        }
    }
    add_toml_token("newline", "")
}
function rest_after_multiline_toml_string(rest,   end_at, quotes_in_content, text) {
    if (toml_string_trims_whitespace) {
        sub(/^[ \t]+/, "", rest)
        if (rest == "") return ""
        toml_string_trims_whitespace = 0
    }
    if (toml_string_mode == "\047") end_at = index(rest, "\047\047\047")
    else end_at = closing_multiline_toml_quote(rest)
    if (end_at < 0) {
        toml_string_text = toml_string_text substr(rest, 1, -end_at - 1)
        toml_string_trims_whitespace = 1
        return ""
    }
    if (!end_at) {
        toml_string_text = toml_string_text rest "\n"
        return ""
    }
    quotes_in_content = 0
    while (quotes_in_content < 2 && substr(rest, end_at + 3, 1) == toml_string_mode) {
        end_at++
        quotes_in_content++
    }
    text = toml_string_text substr(rest, 1, end_at - 1)
    add_toml_token("string", toml_string_mode == "\"" ? json_unescape(text) : text)
    toml_string_mode = ""
    return substr(rest, end_at + 3)
}
function closing_multiline_toml_quote(text,   position) {
    position = 1
    while (match(substr(text, position), /[\\"]/)) {
        position += RSTART - 1
        if (substr(text, position, 1) == "\"") {
            if (substr(text, position, 3) == "\"\"\"") return position
            position++
        } else if (substr(text, position + 1) ~ /^[ \t]*$/) return -position
        else position += 2
    }
    return 0
}
function closing_toml_quote(text,   position) {
    position = 2
    while (match(substr(text, position), /[\\"]/)) {
        position += RSTART - 1
        if (substr(text, position, 1) == "\"") return position
        position += 2
    }
    return 0
}
function toml_is(type) {
    return toml_position <= toml_token_count && toml_token_type[toml_position] == type
}
function toml_is_symbol(text) {
    return toml_is("symbol") && toml_token_text[toml_position] == text
}
function toml_parse_error(message) {
    if (toml_error == "") toml_error = message " on line " (toml_position <= toml_token_count ? toml_token_line[toml_position] : toml_line)
}
function skip_toml_newlines() {
    while (toml_is("newline")) toml_position++
}
function parse_toml(document,   table, key, segment_count, segments, position, parent, discarded) {
    toml_position = 1
    table = ""
    toml_table_discarded = 0
    toml_table_text = ""
    while (toml_error == "" && toml_position <= toml_token_count) {
        if (toml_is("newline")) {
            toml_position++
            continue
        }
        if (toml_is_symbol("[")) {
            table = parse_toml_table_header(document)
            if (toml_error != "") return
        } else {
            key = parse_toml_key()
            if (toml_error != "") return
            if (!toml_is_symbol("=")) {
                toml_parse_error("expected =")
                return
            }
            toml_position++
            segment_count = split(key, segments, KEY_SEPARATOR)
            discarded = toml_table_discarded || is_discarded_toml_path(toml_table_text, segments, segment_count)
            parent = table
            for (position = 1; position < segment_count && !discarded; position++) parent = descend_toml_dotted_key(document, parent, segments[position])
            if (toml_error != "") return
            parse_toml_value(document, parent, segments[segment_count], discarded)
            if (toml_error != "") return
        }
        if (toml_position <= toml_token_count && !toml_is("newline")) toml_parse_error("expected the end of the line")
    }
}
function is_discarded_toml_path(prefix, segments, segment_count,   position, path) {
    if (!TOML_DISCARD_COUNT) return 0
    path = prefix
    for (position = 1; position <= segment_count; position++) {
        path = (path == "" ? "" : path ".") segments[position]
        if (path in TOML_DISCARDED_PATHS) return 1
    }
    return 0
}
function parse_toml_table_header(document,   is_array, key, segments, segment_count, position, path, element) {
    toml_position++
    is_array = toml_is_symbol("[")
    if (is_array) toml_position++
    key = parse_toml_key()
    if (toml_error != "") return ""
    if (!toml_is_symbol("]") || (is_array && (toml_position >= toml_token_count || toml_token_type[toml_position + 1] != "symbol" || toml_token_text[toml_position + 1] != "]"))) {
        toml_parse_error(is_array ? "expected ]]" : "expected ]")
        return ""
    }
    toml_position += is_array ? 2 : 1
    segment_count = split(key, segments, KEY_SEPARATOR)
    toml_table_text = ""
    for (position = 1; position <= segment_count; position++) toml_table_text = toml_table_text (position > 1 ? "." : "") segments[position]
    toml_table_discarded = is_discarded_toml_path("", segments, segment_count)
    if (toml_table_discarded) return ""
    path = ""
    for (position = 1; position < segment_count && toml_error == ""; position++) path = descend_toml_table(document, path, segments[position])
    if (toml_error != "") return ""
    if (is_array) {
        if (!((document, toml_join(path, segments[segment_count])) in toml_type)) define_toml(document, path, segments[segment_count], "table_array", "", "header")
        path = toml_join(path, segments[segment_count])
        if (toml_type[document, path] != "table_array" || toml_origin[document, path] != "header") {
            toml_parse_error("array of tables conflicts with an earlier definition")
            return ""
        }
        element = toml_child_count[document, path] + 1
        define_toml(document, path, element, "table", "", "header")
        return toml_join(path, element)
    }
    key = segments[segment_count]
    if (!((document, toml_join(path, key)) in toml_type)) define_toml(document, path, key, "table", "", "header")
    else if (toml_type[document, toml_join(path, key)] == "table" && toml_origin[document, toml_join(path, key)] == "implicit") toml_origin[document, toml_join(path, key)] = "header"
    else {
        toml_parse_error("table defined twice")
        return ""
    }
    return toml_join(path, key)
}
function descend_toml_table(document, parent, key,   path, type) {
    path = toml_join(parent, key)
    if (!((document, path) in toml_type)) {
        define_toml(document, parent, key, "table", "", "implicit")
        return path
    }
    type = toml_type[document, path]
    if (type == "table_array" && toml_origin[document, path] == "header") return toml_join(path, toml_child_count[document, path])
    if (type == "table" && toml_origin[document, path] != "inline") return path
    toml_parse_error("table conflicts with an earlier value")
    return path
}
function descend_toml_dotted_key(document, parent, key,   path) {
    path = toml_join(parent, key)
    if (!((document, path) in toml_type)) {
        define_toml(document, parent, key, "table", "", "dotted")
        return path
    }
    if (toml_type[document, path] == "table" && (toml_origin[document, path] == "dotted" || toml_origin[document, path] == "implicit")) {
        toml_origin[document, path] = "dotted"
        return path
    }
    toml_parse_error("duplicate key")
    return path
}
function parse_toml_key(   key) {
    if (!toml_is("string") && !(toml_is("bare") && toml_token_text[toml_position] ~ /^[A-Za-z0-9_-]+$/)) {
        toml_parse_error("expected a key")
        return ""
    }
    key = toml_token_text[toml_position++]
    while (toml_is_symbol(".")) {
        toml_position++
        if (!toml_is("string") && !(toml_is("bare") && toml_token_text[toml_position] ~ /^[A-Za-z0-9_-]+$/)) {
            toml_parse_error("expected a key")
            return ""
        }
        key = key KEY_SEPARATOR toml_token_text[toml_position++]
    }
    return key
}
function parse_toml_value(document, parent, key, discarded,   path, element, inline_key, segments, segment_count, position, inline_parent, value) {
    path = toml_join(parent, key)
    if (!discarded && ((document, path) in toml_type)) {
        toml_parse_error("duplicate key")
        return
    }
    if (toml_is("string")) {
        if (!discarded) define_toml(document, parent, key, "string", toml_token_text[toml_position], "value")
        toml_position++
        return
    }
    if (toml_is("bare")) {
        value = toml_token_text[toml_position++]
        while (toml_is_symbol(".") && toml_position < toml_token_count && toml_token_type[toml_position + 1] == "bare") {
            value = value "." toml_token_text[toml_position + 1]
            toml_position += 2
        }
        if (!discarded) define_toml(document, parent, key, "other", value, "value")
        return
    }
    if (toml_is_symbol("[")) {
        if (!discarded) define_toml(document, parent, key, "array", "", "value")
        toml_position++
        element = 0
        while (toml_error == "") {
            skip_toml_newlines()
            if (toml_is_symbol("]")) break
            parse_toml_value(document, path, ++element, discarded)
            skip_toml_newlines()
            if (toml_is_symbol(",")) toml_position++
            else if (!toml_is_symbol("]")) toml_parse_error("expected , or ]")
        }
        toml_position++
        return
    }
    if (toml_is_symbol("{")) {
        if (!discarded) define_toml(document, parent, key, "table", "", "inline")
        toml_position++
        if (toml_is_symbol("}")) {
            toml_position++
            return
        }
        while (toml_error == "") {
            if (toml_is("newline")) {
                toml_parse_error("an inline table spans more than one line")
                return
            }
            inline_key = parse_toml_key()
            if (toml_error != "") return
            if (!toml_is_symbol("=")) {
                toml_parse_error("expected =")
                return
            }
            toml_position++
            segment_count = split(inline_key, segments, KEY_SEPARATOR)
            inline_parent = path
            for (position = 1; position < segment_count && !discarded; position++) inline_parent = descend_toml_dotted_key(document, inline_parent, segments[position])
            if (toml_error != "") return
            parse_toml_value(document, inline_parent, segments[segment_count], discarded)
            if (toml_error != "") return
            if (toml_is_symbol("}")) break
            if (toml_is_symbol(",")) toml_position++
            else if (toml_is("newline")) toml_parse_error("an inline table spans more than one line")
            else toml_parse_error("expected , or }")
        }
        toml_position++
        return
    }
    toml_parse_error("expected a value")
}
function define_toml(document, parent, key, type, value, origin,   path) {
    path = toml_join(parent, key)
    toml_type[document, path] = type
    toml_value[document, path] = value
    toml_origin[document, path] = origin
    toml_child[document, parent, ++toml_child_count[document, parent]] = key
    if (type == "string") toml_entry[document, ++toml_entry_count[document]] = path
}
function toml_string(document, path) {
    return toml_is_type(document, path, "string") ? toml_value[document, path] : ""
}
function toml_is_type(document, path, type) {
    return ((document, path) in toml_type) && toml_type[document, path] == type
}
AWK
}

python_package_library() {
    cat <<'AWK'
function pep503_normalize(name) {
    name = tolower(trim(name))
    gsub(/[-_.]+/, "-", name)
    return name
}
function pypi_package_key(name, version) {
    return node_key("package", "PyPI", name, version)
}
function emit_pypi_package(name, version, direct) {
    emit_node("package", "PyPI", name, version, purl("pypi", name, version), direct)
}
function emit_python_runtime(version) {
    if (is_runtime_version(version)) emit_node("runtime", "runtime", "python", version, "", "")
}
function is_runtime_version(version) {
    return version ~ /^[0-9]+(\.[0-9]+)*$/
}
function is_pep440_version(version) {
    return tolower(version) ~ /^v?([0-9]+!)?[0-9]+(\.[0-9]+)*([-_.]?(alpha|a|beta|b|preview|pre|c|rc)[-_.]?[0-9]*)?(-[0-9]+|[-_.]?(post|rev|r)[-_.]?[0-9]*)?([-_.]?dev[-_.]?[0-9]*)?(\+[a-z0-9]+([-_.][a-z0-9]+)*)?$/
}
function is_wildcard_version(version) {
    return substr(version, length(version) - 1) == ".*"
}
function read_version_specifier(specifier,   clauses, clause_count, position, clause, operator, version) {
    specifier_exact_version = ""
    specifier = trim(specifier)
    if (specifier == "") return 1
    clause_count = split(specifier, clauses, ",")
    for (position = 1; position <= clause_count; position++) {
        clause = trim(clauses[position])
        if (!match(clause, /^(===|~=|==|!=|<=|>=|<|>)/)) return 0
        operator = substr(clause, 1, RLENGTH)
        version = trim(substr(clause, RLENGTH + 1))
        if (operator == "===") {
            if (version == "" || version ~ /[ \t]/) return 0
        } else if ((operator == "==" || operator == "!=") && is_wildcard_version(version)) {
            if (!is_pep440_version(substr(version, 1, length(version) - 2))) return 0
        } else if (!is_pep440_version(version)) return 0
        if (clause_count == 1 && (operator == "===" || (operator == "==" && !is_wildcard_version(version)))) specifier_exact_version = version
    }
    return 1
}
function exact_runtime_version_of_specifier(specifier) {
    if (!read_version_specifier(specifier)) return ""
    return is_runtime_version(specifier_exact_version) ? specifier_exact_version : ""
}
function parse_python_requirement(text,   rest, specifier, close_at) {
    requirement_name = ""
    requirement_version = ""
    text = trim(text)
    if (!match(text, /^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?/)) return 0
    requirement_name = substr(text, 1, RLENGTH)
    rest = trim(substr(text, RLENGTH + 1))
    if (substr(rest, 1, 1) == "[") {
        close_at = index(rest, "]")
        if (!close_at || substr(rest, 2, close_at - 2) !~ /^[ \t]*([A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?[ \t]*(,[ \t]*[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?[ \t]*)*)?$/) return 0
        rest = trim(substr(rest, close_at + 1))
    }
    if (substr(rest, 1, 1) == "@") return 0
    if (substr(rest, 1, 1) == "(") {
        close_at = index(rest, ")")
        if (!close_at) return 0
        specifier = substr(rest, 2, close_at - 2)
        rest = trim(substr(rest, close_at + 1))
    } else {
        close_at = index(rest, ";")
        specifier = close_at ? substr(rest, 1, close_at - 1) : rest
        rest = close_at ? substr(rest, close_at) : ""
    }
    if (rest != "" && substr(rest, 1, 1) != ";") return 0
    if (!read_version_specifier(specifier)) return 0
    requirement_name = pep503_normalize(requirement_name)
    requirement_version = specifier_exact_version
    return 1
}
function poetry_exact_version(constraint) {
    constraint = trim(constraint)
    if (substr(constraint, 1, 2) == "==") constraint = substr(constraint, 3)
    else if (substr(constraint, 1, 1) == "=") constraint = substr(constraint, 2)
    constraint = trim(constraint)
    return is_pep440_version(constraint) ? constraint : ""
}
function pipfile_exact_version(specifier) {
    if (trim(specifier) == "*" || !read_version_specifier(specifier)) return ""
    return specifier_exact_version
}
AWK
}

pipfile_declarations_library() {
    cat <<'AWK'
function is_pipfile_category(key) {
    return key != "source" && key != "requires" && key != "pipenv" && key != "scripts"
}
function has_local_pipfile_source(document, path) {
    return ((document, path KEY_SEPARATOR "git") in toml_type) || ((document, path KEY_SEPARATOR "path") in toml_type) || ((document, path KEY_SEPARATOR "file") in toml_type) || ((document, path KEY_SEPARATOR "hg") in toml_type) || ((document, path KEY_SEPARATOR "svn") in toml_type) || ((document, path KEY_SEPARATOR "bzr") in toml_type)
}
function read_pipfile_declarations(document, emits,   category_position, category, category_path, entry_position, key, path, version) {
    for (category_position = 1; category_position <= toml_child_count[document, ""]; category_position++) {
        category = toml_child[document, "", category_position]
        if (!is_pipfile_category(category) || !toml_is_type(document, category, "table")) continue
        for (entry_position = 1; entry_position <= toml_child_count[document, category]; entry_position++) {
            key = toml_child[document, category, entry_position]
            path = toml_join(category, key)
            if (toml_is_type(document, path, "string")) version = pipfile_exact_version(toml_value[document, path])
            else if (toml_is_type(document, path, "table") && !has_local_pipfile_source(document, path)) version = pipfile_exact_version(toml_string(document, path KEY_SEPARATOR "version"))
            else continue
            pipfile_declared[pep503_normalize(key)] = 1
            if (emits) emit_pypi_package(pep503_normalize(key), version, "true")
        }
    }
}
AWK
}

project_manifest_reader_program() {
    cat <<'AWK'
function json_file_started(name) {
    current_manifest = name
}
function json_file_invalid(message) {
    printf "invalid\t%s\t%s\n", current_manifest, tsv_safe(message)
    json_file_abandoned = 1
}
function json_file_finished() {
}
function json_input_finished() {
}
function json_container_opened(role) {
}
function json_key_read(role, key) {
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (role == "root" && type == "object" && (key == "dependencies" || key == "devDependencies" || key == "optionalDependencies" || key == "peerDependencies")) return "declarations"
    if (role == "root" && key == "workspaces") return (type == "array") ? "workspace_patterns" : "workspaces"
    if (role == "workspaces" && key == "packages" && type == "array") return "workspace_patterns"
    return "ignored"
}
function json_scalar_read(parent, type, value,   role) {
    role = container_role[parent]
    if (type != "string") return
    if (role == "declarations" && container_key[parent] !~ /[\t\n]/) printf "declares\t%s\t%s\t%s\t%s\n", current_manifest, container_key[parent - 1], container_key[parent], tsv_safe(value)
    else if (role == "workspace_patterns") printf "workspace\t%s\t%s\n", current_manifest, tsv_safe(value)
}
AWK
}

npm_detect() {
    lockfiles_and_unlocked_manifests '^(package-lock|npm-shrinkwrap)\.json$' '^package\.json$' '^(package-lock\.json|npm-shrinkwrap\.json|yarn\.lock|pnpm-lock\.yaml|bun\.lock)$'
}

npm_manifest_program() {
    cat <<'AWK'
function json_file_started(name) {
}
function json_file_invalid(message) {
    fail(message)
}
function json_file_finished() {
}
function json_input_finished() {
}
function json_container_opened(role) {
}
function json_key_read(role, key) {
}
function json_child_role(parent, type,   key) {
    key = container_key[parent]
    if (container_role[parent] == "root" && type == "object" && (key == "dependencies" || key == "devDependencies" || key == "optionalDependencies" || key == "peerDependencies")) return "declarations"
    return "ignored"
}
function json_scalar_read(parent, type, value) {
    if (container_role[parent] == "declarations" && type == "string") declare_npm_dependency(container_key[parent], value)
}
function declare_npm_dependency(name, specifier,   aliased, name_length, version, key) {
    specifier = trim(specifier)
    if (tolower(substr(specifier, 1, 4)) == "npm:") {
        aliased = substr(specifier, 5)
        name_length = package_name_length(aliased)
        name = name_length ? substr(aliased, 1, name_length) : aliased
        specifier = name_length ? trim(substr(aliased, name_length + 2)) : ""
    }
    if (name == "" || name ~ /[ \t\n]/ || is_local_npm_specifier(specifier)) return
    version = exact_npm_specifier_version(specifier)
    key = npm_package_key(name, version)
    if (key in declared_npm_package) return
    declared_npm_package[key] = 1
    emit_npm_package(name, version, "true")
}
function is_local_npm_specifier(specifier) {
    return has_protocol(specifier) || index(specifier, "/") || index(specifier, "\\") || substr(specifier, 1, 1) == "." || substr(specifier, 1, 2) == "~/" || tolower(specifier) ~ /\.(tgz|tar\.gz|tar)$/
}
function without_leading_zeros(number) {
    sub(/^0+/, "", number)
    return number == "" ? "0" : number
}
function exact_npm_specifier_version(specifier,   core, rest, numbers, identifiers, identifier_count, position, version) {
    sub(/^[v= \t]+/, "", specifier)
    if (length(specifier) > 256 || !match(specifier, /^[0-9]+\.[0-9]+\.[0-9]+/)) return ""
    core = substr(specifier, 1, RLENGTH)
    rest = substr(specifier, RLENGTH + 1)
    sub(/\+[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*$/, "", rest)
    if (substr(rest, 1, 1) == "-" && length(rest) > 1) rest = substr(rest, 2)
    if (rest != "" && rest !~ /^[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*$/) return ""
    split(core, numbers, ".")
    for (position = 1; position <= 3; position++) {
        if (length(without_leading_zeros(numbers[position])) > 15) return ""
    }
    version = without_leading_zeros(numbers[1]) "." without_leading_zeros(numbers[2]) "." without_leading_zeros(numbers[3])
    if (rest == "") return version
    identifier_count = split(rest, identifiers, ".")
    for (position = 1; position <= identifier_count; position++) {
        if (identifiers[position] ~ /^[0-9]+$/) identifiers[position] = without_leading_zeros(identifiers[position])
        version = version (position == 1 ? "-" : ".") identifiers[position]
    }
    return version
}
AWK
}

npm_inputs() {
    package_json_paths_for_lockfiles '^(package-lock|npm-shrinkwrap)\.json$' beside
}

npm_lockfile_reader_program() {
    cat <<'AWK'
function json_file_started(name) {
}
function json_file_invalid(message) {
    fail(message)
}
function json_file_finished() {
}
function json_input_finished(   package_path) {
    if (packages_found) {
        for (package_path in package_seen) {
            if (package_path ~ /[\t\n]/) continue
            printf "package\t%s\t%s\t%s\t%d\n", package_path, tsv_safe(package_name[package_path]), tsv_safe(package_version[package_path]), package_link[package_path]
            print_dependency_lines(package_path, package_dependencies[package_path], 0)
            print_dependency_lines(package_path, package_dev_dependencies[package_path], 1)
        }
        return
    }
    if (lockfile_version != "1") fail("unsupported lockfileVersion " (lockfile_version == "" ? 0 : lockfile_version) " (no \"packages\" map)")
    print "lockfile\tlegacy"
    for (package_path in legacy_seen) {
        if (package_path ~ /[\t\n]/) continue
        printf "package\t%s\t%s\t%s\t%d\n", package_path, tsv_safe(legacy_name[package_path]), tsv_safe(legacy_version[package_path]), legacy_link[package_path]
        print_dependency_lines(package_path, legacy_requires[package_path], 0)
    }
}
function print_dependency_lines(package_path, joined_names, dev,   names, name_count, position) {
    name_count = split(joined_names, names, "\n")
    for (position = 1; position <= name_count; position++) {
        if (names[position] != "") printf "dependency\t%s\t%s\t%d\n", package_path, names[position], dev
    }
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (type != "object" || container_type[parent] != "object") return "ignored"
    if (role == "root" && key == "packages") return "packages"
    if (role == "packages") return "package"
    if (role == "package" && (key == "dependencies" || key == "optionalDependencies" || key == "peerDependencies")) return "dependency_names"
    if (role == "package" && key == "devDependencies") return "dev_dependency_names"
    if (role == "root" && key == "dependencies" && !packages_found && lockfile_version == "1") return "legacy_dependencies"
    if (role == "legacy_dependencies") return "legacy_package"
    if (role == "legacy_package" && key == "requires") return "legacy_requires"
    if (role == "legacy_package" && key == "dependencies") return "legacy_dependencies"
    return "ignored"
}
function json_container_opened(role,   parent_path) {
    if (role == "packages") packages_found = 1
    else if (role == "package") begin_package(container_key[depth - 1])
    else if (role == "legacy_dependencies") legacy_path[depth] = (depth > 2) ? legacy_path[depth - 1] : ""
    else if (role == "legacy_requires") legacy_path[depth] = legacy_path[depth - 1]
    else if (role == "legacy_package") {
        parent_path = legacy_path[depth - 1]
        legacy_path[depth] = (parent_path == "" ? "" : parent_path "/") "node_modules/" container_key[depth - 1]
        begin_legacy_package(legacy_path[depth], container_key[depth - 1])
    }
}
function begin_package(package_path) {
    current_package = package_path
    package_seen[package_path] = 1
    package_name[package_path] = ""
    package_version[package_path] = ""
    package_link[package_path] = 0
    package_dependencies[package_path] = ""
    package_dev_dependencies[package_path] = ""
}
function begin_legacy_package(package_path, name) {
    legacy_seen[package_path] = 1
    legacy_name[package_path] = name
    legacy_version[package_path] = ""
    legacy_link[package_path] = 0
    legacy_requires[package_path] = ""
}
function json_key_read(role, key,   package_path) {
    if (key ~ /[\t\n]/ || key == "") return
    if (role == "dependency_names") package_dependencies[current_package] = package_dependencies[current_package] "\n" key
    else if (role == "dev_dependency_names") package_dev_dependencies[current_package] = package_dev_dependencies[current_package] "\n" key
    else if (role == "legacy_requires") {
        package_path = legacy_path[depth]
        legacy_requires[package_path] = legacy_requires[package_path] "\n" key
    }
}
function json_scalar_read(parent, type, value,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (role == "root" && key == "lockfileVersion") lockfile_version = value
    else if (role == "package") {
        if (key == "name" && type == "string") package_name[current_package] = value
        else if (key == "version" && type == "string") package_version[current_package] = value
        else if (key == "link") package_link[current_package] = (value == "true")
    } else if (role == "legacy_package" && key == "version" && type == "string") take_legacy_version(legacy_path[parent], value)
}
function take_legacy_version(package_path, version,   alias, name_length) {
    if (substr(version, 1, 4) == "npm:") {
        alias = substr(version, 5)
        name_length = package_name_length(alias)
        if (name_length) {
            legacy_name[package_path] = substr(alias, 1, name_length)
            version = substr(alias, name_length + 2)
        }
    } else if (version ~ /^(file|link):/) legacy_link[package_path] = 1
    legacy_version[package_path] = version
}
AWK
}

npm_graph_builder_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    NODE_MODULES = "node_modules/"
}
$1 == "package" {
    package_count++
    package_path[package_count] = $2
    package_index[$2] = package_count
    package_name[package_count] = $3
    package_version[package_count] = $4
    package_link[package_count] = $5
}
$1 == "dependency" {
    remember_dependency($2, $3, $4)
}
$1 == "declares" {
    remember_dependency("", $4, 0)
}
$1 == "invalid" {
    fail(ENVIRON["KASPER_PROJECT_MANIFEST"] ": " $3)
}
$1 == "direct" && $2 == "unknown" {
    direct_is_unknown = 1
}
END {
    if (failed) exit 1
    for (position = 1; position <= package_count; position++) {
        path = package_path[position]
        if (!is_installed(path) || package_link[position] == 1 || package_version[position] == "") continue
        name = package_name[position]
        if (name == "") name = substr(path, last_index(path, NODE_MODULES) + length(NODE_MODULES))
        node_name[position] = name
        node_direct[position] = direct_is_unknown ? "" : "false"
    }
    for (position = 1; position <= dependency_count; position++) {
        from_path = dependency_from[position]
        from = package_index[from_path]
        if (package_link[from] == 1) continue
        if (!is_installed(from_path)) {
            target = resolve(from_path, dependency_name[position])
            if (target) node_direct[target] = "true"
            continue
        }
        if (dependency_dev[position] == 1 || !(from in node_name)) continue
        target = resolve(from_path, dependency_name[position])
        if (target) {
            edge_count++
            edge_from[edge_count] = from
            edge_to[edge_count] = target
        }
    }
    for (position = 1; position <= package_count; position++) {
        if (position in node_name) emit_npm_package(node_name[position], package_version[position], node_direct[position])
    }
    for (position = 1; position <= edge_count; position++) {
        emit_edge(npm_node_key(edge_from[position]), npm_node_key(edge_to[position]))
    }
}
function remember_dependency(from_path, name, dev) {
    dependency_count++
    dependency_from[dependency_count] = from_path
    dependency_name[dependency_count] = name
    dependency_dev[dependency_count] = dev
}
function npm_node_key(position) {
    return npm_package_key(node_name[position], package_version[position])
}
function is_installed(path) {
    return substr(path, 1, length(NODE_MODULES)) == NODE_MODULES || index(path, "/" NODE_MODULES) > 0
}
function last_index(text, needle,   found, offset) {
    found = 0
    while ((offset = index(substr(text, found + 1), needle)) > 0) found += offset
    return found
}
function resolve(from_path, dependency,   directory, candidate, cut) {
    directory = from_path
    while (1) {
        candidate = (directory == "" ? "" : directory "/") NODE_MODULES dependency
        if (candidate in package_index) {
            if (package_link[package_index[candidate]] == 1) return 0
            return (package_index[candidate] in node_name) ? package_index[candidate] : 0
        }
        if (directory == "") return 0
        cut = last_index(directory, NODE_MODULES)
        if (cut == 0) {
            directory = ""
            continue
        }
        directory = substr(directory, 1, cut - 1)
        sub(/\/$/, "", directory)
    }
}
AWK
}

npm_scan() {
    local records="$WORK_DIR/npm-records" first_record="" package_json
    case $1 in
        package.json | */package.json)
            run_graph_awk "$1" "$NPM_MANIFEST_PROGRAM" "$2"
            return
            ;;
    esac
    run_graph_awk "$1" "$NPM_LOCKFILE_READER_PROGRAM" "$2" >"$records" || return 1
    IFS= read -r first_record <"$records" || true
    if [ "$first_record" = "lockfile${TAB}legacy" ]; then
        package_json="$(directory_prefix_of "$1")package.json"
        collect_selected_inputs "$(directory_prefix_of "$1")" package.json
        if [ "${#SELECTED_INPUT_FILES[@]}" -gt 0 ]; then
            run_graph_awk "$1" "$PROJECT_MANIFEST_READER_PROGRAM" "${SELECTED_INPUT_FILES[@]}" >>"$records" || return 1
        else
            printf 'direct\tunknown\n' >>"$records"
        fi
        KASPER_PROJECT_MANIFEST="$package_json" run_graph_awk "$1" "$NPM_GRAPH_BUILDER_PROGRAM" "$records"
        return
    fi
    sort "$records" | run_graph_awk "$1" "$NPM_GRAPH_BUILDER_PROGRAM"
}

yarn_detect() {
    paths_with_file_name_matching '^yarn\.lock$'
}

yarn_inputs() {
    package_json_paths_for_lockfiles '^yarn\.lock$' below
}

yarn_lockfile_program() {
    cat <<'AWK'
BEGIN {
    LOCKFILE_DIRECTORY = directory_prefix(ENVIRON["KASPER_SCAN_SOURCE"])
}
FILENAME == ARGV[1] {
    split($0, selected_input, "\t")
    manifest_count++
    manifest_file[manifest_count] = selected_input[2]
    manifest_path_of[selected_input[2]] = substr(selected_input[1], length(LOCKFILE_DIRECTORY) + 1)
    next
}
FILENAME == ARGV[2] {
    remember_manifest_record($0)
    next
}
{
    read_lockfile_line($0)
}
END {
    if (failed) exit 1
    for (entry = 1; entry <= entry_count; entry++) classify_entry(entry)
    for (entry = 1; entry <= entry_count; entry++) {
        if (entry_kind[entry] == "patch") continue
        for (position = 1; position <= entry_dependency_count[entry]; position++) {
            remember_lock_dependency(entry, resolve_descriptor(entry_dependency_name[entry, position], entry_dependency_range[entry, position]))
        }
    }
    direct_is_known = is_berry ? 1 : remember_classic_manifests()
    if (failed) exit 1
    emit_lock_graph(direct_is_known)
}
function remember_manifest_record(record,   fields) {
    split(record, fields, "\t")
    if (fields[1] == "invalid") manifest_problem[fields[2]] = fields[3]
    else if (fields[1] == "workspace") {
        workspace_pattern_count[fields[2]]++
        workspace_pattern[fields[2], workspace_pattern_count[fields[2]]] = fields[3]
    } else if (fields[1] == "declares" && fields[3] != "peerDependencies") {
        declaration_count[fields[2]]++
        declaration_name[fields[2], declaration_count[fields[2]]] = fields[4]
        declaration_range[fields[2], declaration_count[fields[2]]] = fields[5]
    }
}
function read_lockfile_line(line,   indentation, content) {
    line_number++
    sub(/\r$/, "", line)
    if (line ~ /^ *(#.*)?$/) return
    match(line, /^ */)
    indentation = RLENGTH
    content = substr(line, indentation + 1)
    if (substr(content, 1, 1) == "\t") fail("line " line_number ": tab indentation")
    if (indentation == 0) start_entry(content)
    else if (!in_entry) fail("line " line_number ": indented line outside an entry")
    else if (indentation == 2) read_entry_field(content)
    else if (indentation == 4) read_section_item(content)
    else if (indentation % 2 == 0 && section == "ignored") return
    else fail("line " line_number ": unexpected indentation")
}
function start_entry(content,   key_text, rest, item, separator) {
    if (substr(content, length(content)) != ":") fail("line " line_number ": expected an entry key ending in a colon")
    key_text = substr(content, 1, length(content) - 1)
    in_entry = 1
    section = ""
    if (key_text == "__metadata") {
        is_berry = 1
        current_entry = 0
        return
    }
    entry_count++
    current_entry = entry_count
    entry_label[current_entry] = key_text
    rest = key_text
    while (rest != "") {
        sub(/^ +/, "", rest)
        if (substr(rest, 1, 1) == "\"") {
            separator = quoted_text_end(rest)
            item = json_unescape(substr(rest, 2, separator - 2))
            rest = substr(rest, separator + 1)
            sub(/^ +/, "", rest)
            if (rest != "" && substr(rest, 1, 1) != ",") fail("line " line_number ": unexpected text after a quoted key")
        } else {
            separator = index(rest, ",")
            item = separator ? substr(rest, 1, separator - 1) : rest
            rest = separator ? substr(rest, separator) : ""
        }
        remember_descriptors(item)
        if (substr(rest, 1, 1) == ",") rest = substr(rest, 2)
    }
    if (entry_descriptor_count[current_entry] == 0) fail("line " line_number ": entry without a package descriptor")
}
function remember_descriptors(text,   descriptors, descriptor_count, position, descriptor) {
    descriptor_count = split(text, descriptors, ",")
    for (position = 1; position <= descriptor_count; position++) {
        descriptor = trim(descriptors[position])
        if (descriptor == "") continue
        if (!package_name_length(descriptor)) fail("line " line_number ": not a package descriptor: " descriptor)
        if (!(descriptor in descriptor_entry)) descriptor_entry[descriptor] = current_entry
        entry_descriptor_count[current_entry]++
        if (entry_descriptor_count[current_entry] == 1) entry_first_descriptor[current_entry] = descriptor
    }
}
function quoted_text_end(text,   position, character) {
    for (position = 2; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (character == "\\") position++
        else if (character == "\"") return position
    }
    fail("line " line_number ": unterminated string")
}
function parse_key_and_value(content,   key_end, rest) {
    if (substr(content, 1, 1) == "\"") {
        key_end = quoted_text_end(content)
        parsed_key = json_unescape(substr(content, 2, key_end - 2))
        rest = substr(content, key_end + 1)
    } else {
        if (!match(content, /^[^ :]+/)) fail("line " line_number ": expected a key")
        parsed_key = substr(content, 1, RLENGTH)
        rest = substr(content, RLENGTH + 1)
    }
    if (substr(rest, 1, 1) == ":") rest = substr(rest, 2)
    else if (rest != "" && substr(rest, 1, 1) != " ") fail("line " line_number ": expected a space or a colon after the key")
    rest = trim(rest)
    if (substr(rest, 1, 1) == "\"") {
        key_end = quoted_text_end(rest)
        if (key_end != length(rest)) fail("line " line_number ": unexpected text after a quoted value")
        rest = json_unescape(substr(rest, 2, key_end - 2))
        parsed_value_is_empty = 0
    } else parsed_value_is_empty = (rest == "")
    parsed_value = rest
}
function read_entry_field(content) {
    parse_key_and_value(content)
    section = ""
    if (!current_entry) return
    if (parsed_value_is_empty) {
        section = (parsed_key == "dependencies" || parsed_key == "optionalDependencies") ? "dependencies" : "ignored"
        return
    }
    if (parsed_key == "version") entry_version[current_entry] = parsed_value
    else if (parsed_key == "resolution") entry_resolution[current_entry] = parsed_value
}
function read_section_item(content,   count) {
    if (section == "") fail("line " line_number ": unexpected indentation")
    if (section != "dependencies") return
    parse_key_and_value(content)
    count = ++entry_dependency_count[current_entry]
    entry_dependency_name[current_entry, count] = parsed_key
    entry_dependency_range[current_entry, count] = parsed_value
}
function reference_protocol(reference) {
    return has_protocol(reference) ? substr(reference, 1, index(reference, ":") - 1) : ""
}
function classify_entry(entry,   locator, name_length, reference, protocol, alias) {
    if (is_berry) {
        locator = entry_resolution[entry]
        name_length = package_name_length(locator)
        if (!name_length) fail("entry " entry_label[entry] " has no resolution")
        resolution_entry[locator] = entry
        entry_name[entry] = substr(locator, 1, name_length)
        reference = substr(locator, name_length + 2)
    } else {
        name_length = package_name_length(entry_first_descriptor[entry])
        entry_name[entry] = substr(entry_first_descriptor[entry], 1, name_length)
        reference = substr(entry_first_descriptor[entry], name_length + 2)
        if (substr(reference, 1, 4) == "npm:") {
            alias = substr(reference, 5)
            if (package_name_length(alias)) entry_name[entry] = substr(alias, 1, package_name_length(alias))
            reference = ""
        }
    }
    protocol = reference_protocol(reference)
    if (protocol == "patch") entry_kind[entry] = "patch"
    else if (protocol ~ /^(workspace|link|portal|file|exec)$/) {
        entry_kind[entry] = "project"
        remember_lock_project(entry)
    } else if (is_exact_npm_version(entry_version[entry])) {
        entry_kind[entry] = "package"
        remember_lock_package(entry, entry_name[entry], entry_version[entry])
    }
}
function resolve_descriptor(name, range,   target) {
    target = descriptor_target(name "@" range)
    if (!target && is_berry && !has_protocol(range)) target = descriptor_target(name "@npm:" range)
    return target
}
function descriptor_target(descriptor,   entry, reference, hash_at) {
    if (!(descriptor in descriptor_entry)) return ""
    entry = descriptor_entry[descriptor]
    if (entry_kind[entry] != "patch") return entry
    reference = entry_resolution[entry]
    reference = substr(reference, index(reference, "@patch:") + 7)
    hash_at = index(reference, "#")
    if (hash_at) reference = substr(reference, 1, hash_at - 1)
    reference = percent_decoded(reference)
    return (reference in resolution_entry) ? resolution_entry[reference] : ""
}
function percent_decoded(text,   result, at) {
    result = ""
    while ((at = index(text, "%")) > 0 && is_hex2(substr(text, at + 1, 2))) {
        result = result substr(text, 1, at - 1) sprintf("%c", hex_value(substr(text, at + 1, 2)))
        text = substr(text, at + 3)
    }
    return result text
}
function is_hex2(text) {
    return text ~ /^[0-9A-Fa-f][0-9A-Fa-f]$/
}
function remember_classic_manifests(   position, file, root_file, directory) {
    for (position = 1; position <= manifest_count; position++) {
        if (manifest_path_of[manifest_file[position]] == "package.json") root_file = manifest_file[position]
    }
    if (root_file == "") return 0
    if (root_file in manifest_problem) fail(LOCKFILE_DIRECTORY "package.json: " manifest_problem[root_file])
    remember_manifest_declarations(root_file)
    for (position = 1; position <= manifest_count; position++) {
        file = manifest_file[position]
        if (file == root_file) continue
        directory = manifest_path_of[file]
        directory = substr(directory, 1, length(directory) - length("/package.json"))
        if (!is_workspace_directory(root_file, directory)) continue
        if (file in manifest_problem) fail(LOCKFILE_DIRECTORY manifest_path_of[file] ": " manifest_problem[file])
        remember_manifest_declarations(file)
    }
    return 1
}
function remember_manifest_declarations(file,   position, project) {
    project = "manifest:" manifest_path_of[file]
    remember_lock_project(project)
    for (position = 1; position <= declaration_count[file]; position++) {
        remember_lock_dependency(project, resolve_descriptor(declaration_name[file, position], declaration_range[file, position]))
    }
}
function is_workspace_directory(root_file, directory,   position, pattern, included, negated) {
    included = 0
    for (position = 1; position <= workspace_pattern_count[root_file]; position++) {
        pattern = workspace_pattern[root_file, position]
        negated = (substr(pattern, 1, 1) == "!")
        if (negated) pattern = substr(pattern, 2)
        if (directory !~ glob_regex(pattern)) continue
        if (negated) return 0
        included = 1
    }
    return included
}
function glob_regex(pattern,   result, position, character) {
    sub(/^(\.\/)+/, "", pattern)
    sub(/\/+$/, "", pattern)
    result = ""
    for (position = 1; position <= length(pattern); position++) {
        character = substr(pattern, position, 1)
        if (substr(pattern, position, 3) == "**/") {
            result = result "(.*/)?"
            position += 2
        } else if (substr(pattern, position, 2) == "**") {
            result = result ".*"
            position++
        } else if (character == "*") result = result "[^/]*"
        else if (character == "?") result = result "[^/]"
        else if (character ~ /[A-Za-z0-9_\/-]/) result = result character
        else if (character == "\\" || character == "^") result = result "\\" character
        else result = result "[" character "]"
    }
    return "^" result "$"
}
AWK
}

yarn_scan() {
    local declarations="$WORK_DIR/yarn-project-manifests"
    collect_selected_inputs "$(directory_prefix_of "$1")" ''
    : >"$declarations"
    if [ "${#SELECTED_INPUT_FILES[@]}" -gt 0 ]; then
        run_graph_awk "$1" "$PROJECT_MANIFEST_READER_PROGRAM" "${SELECTED_INPUT_FILES[@]}" >"$declarations" || return 1
    fi
    run_graph_awk "$1" "$YARN_LOCKFILE_PROGRAM" "$WORK_DIR/selected-inputs" "$declarations" "$2"
}

pnpm_detect() {
    paths_with_file_name_matching '^pnpm-lock\.yaml$'
}

pnpm_lockfile_program() {
    cat <<'AWK'
{
    read_lockfile_line($0)
}
END {
    if (failed) exit 1
    if (lockfile_version == "") fail("no lockfileVersion")
    lockfile_major = lockfile_version + 0
    if (lockfile_version !~ /^[0-9]+(\.[0-9]+)?$/ || lockfile_major < 5 || lockfile_major > 9) fail("unsupported lockfileVersion " lockfile_version)
    for (position = 1; position <= record_count; position++) classify_record(record_key[position])
    for (position = 1; position <= record_dependency_count; position++) {
        remember_lock_dependency(record_dependency_from[position], resolve_dependency(record_dependency_name[position], record_dependency_value[position]))
    }
    emit_lock_graph(1)
}
function read_lockfile_line(line,   indentation, content, level) {
    line_number++
    sub(/\r$/, "", line)
    if (yaml_skips_block_scalar_line(line)) return
    if (line == "---") {
        if (document_started) start_next_document()
        return
    }
    if (line ~ /^ *(#.*)?$/ || line == "...") return
    match(line, /^ */)
    indentation = RLENGTH
    content = substr(line, indentation + 1)
    if (substr(content, 1, 1) == "\t") fail("line " line_number ": tab indentation")
    if (indentation % 2) fail("line " line_number ": unexpected indentation")
    level = indentation / 2
    document_started = 1
    if (content == "-" || substr(content, 1, 2) == "- ") {
        if (level == 0) fail("line " line_number ": unexpected sequence item")
        return
    }
    parse_key_and_value(content)
    if (yaml_is_block_scalar_header(parsed_value)) {
        yaml_begin_block_scalar(indentation)
        parsed_value = ""
    }
    if (level == 0) read_top_level_key()
    else if (level == 1) read_section_entry()
    else if (level == 2) read_entry_field()
    else if (level == 3) read_entry_item()
    else if (level == 4) read_entry_item_field()
}
function start_next_document(   position) {
    for (position = 1; position <= record_count; position++) delete record_index[record_key[position]]
    split("", record_name_field)
    split("", record_version_field)
    split("", record_is_local)
    record_count = 0
    record_dependency_count = 0
    lock_dependency_count = 0
    lock_package_count = 0
    split("", lock_package_name)
    split("", lock_package_version)
    split("", lock_project)
    lockfile_version = ""
    document_started = 0
    top_level_key = ""
}
function quoted_text_end(text,   quote, position, character) {
    quote = substr(text, 1, 1)
    for (position = 2; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote == "\"" && character == "\\") position++
        else if (character == quote) {
            if (quote == "\047" && substr(text, position + 1, 1) == "\047") position++
            else return position
        }
    }
    fail("line " line_number ": unterminated string")
}
function unquoted(text, quote_end,   inner) {
    inner = substr(text, 2, quote_end - 2)
    if (substr(text, 1, 1) == "\"") return json_unescape(inner)
    gsub(/\047\047/, "\047", inner)
    return inner
}
function parse_key_and_value(content,   key_end, separator, rest) {
    if (substr(content, 1, 1) == "\"" || substr(content, 1, 1) == "\047") {
        key_end = quoted_text_end(content)
        parsed_key = unquoted(content, key_end)
        rest = substr(content, key_end + 1)
        if (substr(rest, 1, 1) != ":") fail("line " line_number ": expected a colon after the key")
        rest = substr(rest, 2)
    } else {
        separator = index(content, ": ")
        if (separator) {
            parsed_key = substr(content, 1, separator - 1)
            rest = substr(content, separator + 2)
        } else if (substr(content, length(content)) == ":") {
            parsed_key = substr(content, 1, length(content) - 1)
            rest = ""
        } else fail("line " line_number ": expected a key and a colon")
    }
    rest = trim(rest)
    if (substr(rest, 1, 1) == "\"" || substr(rest, 1, 1) == "\047") {
        key_end = quoted_text_end(rest)
        if (key_end != length(rest)) fail("line " line_number ": unexpected text after a quoted value")
        rest = unquoted(rest, key_end)
    }
    parsed_value = rest
}
function is_dependency_section(key) {
    return key == "dependencies" || key == "devDependencies" || key == "optionalDependencies"
}
function read_top_level_key() {
    top_level_key = parsed_key
    entry_key = ""
    entry_section = ""
    pending_dependency = ""
    if (parsed_key == "lockfileVersion") lockfile_version = parsed_value
    else if (is_dependency_section(parsed_key)) {
        entry_key = "importer:."
        remember_lock_project(entry_key)
        entry_section = "dependencies"
    }
}
function read_section_entry() {
    pending_dependency = ""
    if (top_level_key == "importers") {
        entry_key = "importer:" parsed_key
        remember_lock_project(entry_key)
        entry_section = ""
    } else if (top_level_key == "packages" || top_level_key == "snapshots") {
        entry_key = parsed_key
        remember_record(entry_key)
        entry_section = ""
    } else if (is_dependency_section(top_level_key)) read_dependency(parsed_key, parsed_value)
}
function read_entry_field() {
    if (top_level_key == "importers") {
        entry_section = is_dependency_section(parsed_key) ? "dependencies" : ""
        pending_dependency = ""
    } else if (top_level_key == "packages" || top_level_key == "snapshots") {
        entry_section = ""
        if (parsed_key == "dependencies" || parsed_key == "optionalDependencies") entry_section = "dependencies"
        else if (parsed_key == "resolution") {
            entry_section = "resolution"
            if (parsed_value ~ /^\{/ && parsed_value ~ /[{ ,]directory:/) record_is_local[entry_key] = 1
        }
        else if (parsed_key == "name") record_name_field[entry_key] = parsed_value
        else if (parsed_key == "version") record_version_field[entry_key] = parsed_value
    } else if (is_dependency_section(top_level_key) && parsed_key == "version" && pending_dependency != "") {
        remember_record_dependency(entry_key, pending_dependency, parsed_value)
        pending_dependency = ""
    }
}
function read_entry_item() {
    if (top_level_key == "importers") {
        if (entry_section == "dependencies") read_dependency(parsed_key, parsed_value)
    } else if (top_level_key == "packages" || top_level_key == "snapshots") {
        if (entry_section == "dependencies") remember_record_dependency(entry_key, parsed_key, parsed_value)
        else if (entry_section == "resolution" && parsed_key == "directory") record_is_local[entry_key] = 1
    }
}
function read_entry_item_field() {
    if (top_level_key == "importers" && parsed_key == "version" && pending_dependency != "") {
        remember_record_dependency(entry_key, pending_dependency, parsed_value)
        pending_dependency = ""
    }
}
function read_dependency(name, value) {
    if (value == "") pending_dependency = name
    else {
        remember_record_dependency(entry_key, name, value)
        pending_dependency = ""
    }
}
function remember_record(key) {
    if (key in record_index) return
    record_count++
    record_key[record_count] = key
    record_index[key] = record_count
}
function remember_record_dependency(from, name, value) {
    record_dependency_count++
    record_dependency_from[record_dependency_count] = from
    record_dependency_name[record_dependency_count] = name
    record_dependency_value[record_dependency_count] = value
}
function without_peer_suffix(key,   parenthesis) {
    parenthesis = index(key, "(")
    return parenthesis ? substr(key, 1, parenthesis - 1) : key
}
function record_field(fields, key,   base) {
    if (key in fields) return fields[key]
    base = without_peer_suffix(key)
    return (base in fields) ? fields[base] : ""
}
function classify_record(key,   base, name, version, segments, segment_count, name_segments, name_length) {
    base = without_peer_suffix(key)
    name = record_field(record_name_field, key)
    version = record_field(record_version_field, key)
    if (record_is_local[key] || record_is_local[base] || base ~ /(^|@)(file|link):/) {
        remember_lock_project(key)
        return
    }
    if (substr(base, 1, 1) == "/") base = substr(base, 2)
    else if (lockfile_major < 6 && name == "") return
    if (lockfile_major < 6) {
        segment_count = split(base, segments, "/")
        name_segments = (substr(base, 1, 1) == "@") ? 2 : 1
        if (name == "") name = segments[1] (name_segments == 2 ? "/" segments[2] : "")
        if (version == "") {
            version = segments[name_segments + 1]
            sub(/_.*$/, "", version)
        }
    } else {
        name_length = package_name_length(base)
        if (name_length) {
            if (name == "") name = substr(base, 1, name_length)
            if (version == "") version = substr(base, name_length + 2)
        }
    }
    if (name == "" || !is_exact_npm_version(version)) return
    remember_lock_package(key, name, version)
}
function resolve_dependency(name, value,   candidates, candidate_count, position) {
    if (substr(value, 1, 5) == "link:") return ""
    candidate_count = split(name "@" value "\n/" name "@" value "\n/" name "/" value "\n" value "\n/" value, candidates, "\n")
    for (position = 1; position <= candidate_count; position++) {
        if (candidates[position] in record_index) return candidates[position]
    }
    return ""
}
AWK
}

pnpm_scan() {
    run_graph_awk "$1" "$PNPM_LOCKFILE_PROGRAM" "$2"
}

bun_detect() {
    paths_with_file_name_matching '^bun\.lock$'
}

bun_lockfile_program() {
    cat <<'AWK'
BEGIN {
    JSONC = 1
}
function json_file_started(name) {
}
function json_file_invalid(message) {
    fail(message)
}
function json_file_finished() {
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (container_type[parent] == "array") return (role == "package" && type == "object" && !(current_package in package_info_seen)) ? "package_info" : "ignored"
    if (role == "root" && key == "workspaces" && type == "object") return "workspaces"
    if (role == "root" && key == "packages" && type == "object") return "packages"
    if (role == "workspaces" && type == "object") return "workspace"
    if (role == "workspace" && type == "object" && (key == "dependencies" || key == "devDependencies" || key == "optionalDependencies")) return "workspace_dependencies"
    if (role == "packages") {
        if (type != "array") json_file_invalid("packages entry " key " is not an array")
        return "package"
    }
    if (role == "package_info" && type == "object" && (key == "dependencies" || key == "optionalDependencies")) return "package_dependencies"
    return "ignored"
}
function json_container_opened(role) {
    if (role == "workspace") {
        current_workspace = container_key[depth - 1]
        workspace_count++
        workspace_path[workspace_count] = current_workspace
    } else if (role == "package") {
        current_package = container_key[depth - 1]
        if (!(current_package in package_ident)) {
            package_count++
            package_key[package_count] = current_package
        }
        package_ident[current_package] = ""
    } else if (role == "package_info") package_info_seen[current_package] = 1
}
function json_key_read(role, key) {
    if (role == "workspace_dependencies") {
        workspace_dependency_count[current_workspace]++
        workspace_dependency[current_workspace, workspace_dependency_count[current_workspace]] = key
    } else if (role == "package_dependencies") {
        package_dependency_count[current_package]++
        package_dependency[current_package, package_dependency_count[current_package]] = key
    }
}
function json_scalar_read(parent, type, value,   role) {
    role = container_role[parent]
    if (role == "root" && container_key[parent] == "lockfileVersion") lockfile_version = value
    else if (role == "workspace" && container_key[parent] == "name" && type == "string") workspace_name[current_workspace] = value
    else if (role == "package" && container_element_count[parent] == 1 && type == "string") package_ident[current_package] = value
}
function json_input_finished(   position, key, workspace, name_length, version, project, dependency) {
    if (lockfile_version == "") fail("no lockfileVersion")
    if (lockfile_version !~ /^[0-3]$/) fail("unsupported lockfileVersion " lockfile_version)
    for (position = 1; position <= package_count; position++) {
        key = package_key[position]
        name_length = package_name_length(package_ident[key])
        if (!name_length) fail("packages entry " key " has no name@version")
        version = substr(package_ident[key], name_length + 2)
        if (version ~ /^(workspace|link|file|portal|root):/) remember_lock_project(key)
        else if (is_exact_npm_version(version)) remember_lock_package(key, substr(package_ident[key], 1, name_length), version)
        for (dependency = 1; dependency <= package_dependency_count[key]; dependency++) {
            remember_lock_dependency(key, resolved_package_key(key, package_dependency[key, dependency]))
        }
    }
    for (position = 1; position <= workspace_count; position++) {
        workspace = workspace_path[position]
        project = "workspace:" workspace
        remember_lock_project(project)
        for (dependency = 1; dependency <= workspace_dependency_count[workspace]; dependency++) {
            remember_lock_dependency(project, resolved_package_key(workspace == "" ? "" : workspace_name[workspace], workspace_dependency[workspace, dependency]))
        }
    }
    emit_lock_graph(1)
}
function resolved_package_key(from_key, dependency,   prefix) {
    prefix = from_key
    while (prefix != "") {
        if ((prefix "/" dependency) in package_ident) return prefix "/" dependency
        prefix = parent_install_path(prefix)
    }
    return (dependency in package_ident) ? dependency : ""
}
function parent_install_path(key,   segments, segment_count, last_name_start) {
    segment_count = split(key, segments, "/")
    last_name_start = segment_count
    if (segment_count > 1 && substr(segments[segment_count - 1], 1, 1) == "@") last_name_start = segment_count - 1
    if (last_name_start == 1) return ""
    return substr(key, 1, length(key) - length(segments[segment_count]) - (last_name_start < segment_count ? length(segments[last_name_start]) + 1 : 0) - 1)
}
AWK
}

bun_scan() {
    run_graph_awk "$1" "$BUN_LOCKFILE_PROGRAM" "$2"
}

gomod_detect() {
    paths_with_file_name_matching '^go\.mod$'
}

gomod_scan_program() {
    cat <<'AWK'
{
    sub(/\r$/, "")
    line = $0
    comment = ""
    comment_start = index(line, "//")
    if (comment_start > 0) {
        comment = trim(substr(line, comment_start + 2))
        line = substr(line, 1, comment_start - 1)
    }
    field_count = split(line, fields, " ")
    if (current_block != "") {
        if (field_count == 1 && fields[1] == ")") current_block = ""
        else if (current_block == "require") remember_requirement(1, field_count, comment)
        else if (current_block == "replace") remember_replacement(1, field_count)
        next
    }
    if (field_count == 0) next
    if (fields[1] == "go" && field_count == 2) go_directive_version = fields[2]
    else if (fields[1] == "toolchain" && field_count == 2 && fields[2] ~ /^go[0-9]+(\.[0-9]+)*$/) toolchain_version = substr(fields[2], 3)
    else if (fields[1] == "require" || fields[1] == "replace") {
        if (field_count == 2 && fields[2] == "(") current_block = fields[1]
        else if (fields[1] == "require") remember_requirement(2, field_count, comment)
        else remember_replacement(2, field_count)
    }
}
END {
    if (toolchain_version != "") emit_node("runtime", "runtime", "go", toolchain_version, "", "")
    else if (go_directive_version != "") emit_node("runtime", "runtime", "go", go_directive_version, "", "")
    for (position = 1; position <= technology_count; position++) {
        emit_resolved_module(technology_module[position], technology_version[position], technology_direct[position])
    }
}
function go_unquote(text,   inner, result, at) {
    if (length(text) >= 2 && substr(text, 1, 1) == "`" && substr(text, length(text), 1) == "`") return substr(text, 2, length(text) - 2)
    if (length(text) < 2 || substr(text, 1, 1) != "\"" || substr(text, length(text), 1) != "\"") return text
    inner = substr(text, 2, length(text) - 2)
    result = ""
    while ((at = index(inner, "\\")) > 0) {
        result = result substr(inner, 1, at - 1) substr(inner, at + 1, 1)
        inner = substr(inner, at + 2)
    }
    return result inner
}
function is_indirect(comment) {
    return comment == "indirect" || substr(comment, 1, 9) == "indirect;"
}
function remember_requirement(first, last, comment,   module_path, version) {
    if (last - first != 1) return
    module_path = go_unquote(fields[first])
    version = go_unquote(fields[last])
    if (module_path == "" || version == "") return
    technology_count++
    technology_module[technology_count] = module_path
    technology_version[technology_count] = version
    technology_direct[technology_count] = is_indirect(comment) ? "false" : "true"
}
function remember_replacement(first, last,   arrow, old_key, new_count) {
    for (arrow = first; arrow <= last && fields[arrow] != "=>"; arrow++) {}
    if (arrow > last) return
    if (arrow - first == 1) old_key = go_unquote(fields[first])
    else if (arrow - first == 2) old_key = go_unquote(fields[first]) "@" go_unquote(fields[first + 1])
    else return
    new_count = last - arrow
    if (new_count == 1) {
        replacement_module[old_key] = ""
        replacement_version[old_key] = ""
    } else if (new_count == 2) {
        replacement_module[old_key] = go_unquote(fields[arrow + 1])
        replacement_version[old_key] = go_unquote(fields[arrow + 2])
    }
}
function emit_resolved_module(module_path, version, direct,   key) {
    key = module_path "@" version
    if (!(key in replacement_module)) key = module_path
    if (key in replacement_module) {
        if (replacement_module[key] == "") {
            emit_node("package", "Go", module_path, "", purl("golang", module_path, ""), direct)
            return
        }
        module_path = replacement_module[key]
        version = replacement_version[key]
    }
    emit_node("package", "Go", module_path, version, purl("golang", module_path, version), direct)
}
AWK
}

gomod_scan() {
    run_graph_awk "$1" "$GOMOD_SCAN_PROGRAM" "$2"
}

requirements_detect() {
    awk '
        {
            segment_count = split($0, segments, "/")
            name = segments[segment_count]
            parent = segment_count > 1 ? segments[segment_count - 1] : ""
            if (name ~ /^requirements.*\.(txt|in)$/ || name ~ /.[-_]requirements\.(txt|in)$/ || (parent == "requirements" && name ~ /.\.(txt|in)$/)) print
        }
    '
}

requirements_scan_program() {
    cat <<'AWK'
{
    sub(/\r$/, "")
    if (continued_line == "" && $0 ~ /^[ \t]*#/) {
        read_comment_line($0)
        next
    }
    via_block_open = 0
    if ($0 ~ /\\$/) {
        continued_line = continued_line substr($0, 1, length($0) - 1) " "
        next
    }
    handle_requirement_line(continued_line $0)
    continued_line = ""
}
END {
    if (continued_line != "") handle_requirement_line(continued_line)
    emit_requirements()
}
function skip_spaces(text) {
    sub(/^[ \t\r\n\f]+/, "", text)
    return text
}
function read_comment_line(line,   text) {
    text = line
    sub(/^[ \t]*#/, "", text)
    if (text ~ /^[ \t]*via([ \t]|$)/) {
        sub(/^[ \t]*via/, "", text)
        via_block_open = (trim(text) == "")
        read_via_items(text)
        return
    }
    if (via_block_open && text ~ /^[ \t][ \t]+[^ \t]/) {
        read_via_items(text)
        return
    }
    via_block_open = 0
}
function read_via_items(text,   items, item_count, position, item) {
    if (!last_requirement) return
    item_count = split(text, items, ",")
    for (position = 1; position <= item_count; position++) {
        item = trim(items[position])
        if (item == "") continue
        requirement_has_via[last_requirement] = 1
        if (item ~ /^(-r|--requirement)([ \t=]|$)/ || (index(item, " (") && item ~ /\)$/)) requirement_via_project[last_requirement] = 1
        else if (item ~ /^-/) continue
        else if (match(item, /^[A-Za-z0-9][A-Za-z0-9._-]*/)) requirement_parent[last_requirement, ++requirement_parent_count[last_requirement]] = pep503_normalize(substr(item, 1, RLENGTH))
    }
}
function handle_requirement_line(line,   hash_at, comment, requirement_text, name, rest, bracket_end) {
    last_requirement = 0
    comment = ""
    hash_at = index(line, "#")
    if (hash_at == 1 || (hash_at > 1 && substr(line, hash_at - 1, 1) ~ /[ \t]/)) {
        comment = substr(line, hash_at + 1)
        line = substr(line, 1, hash_at - 1)
    }
    line = trim(line)
    if (line ~ /^(-e|--editable)([ \t=]|$)/) {
        if (match(line, /#egg=[A-Za-z0-9][A-Za-z0-9._-]*/)) local_project[pep503_normalize(substr(line, RSTART + 5, RLENGTH - 5))] = 1
        return
    }
    if (line == "" || substr(line, 1, 1) == "-") return
    requirement_text = trim(text_before_requirement_options(line))
    if (!match(requirement_text, /^[A-Za-z0-9][A-Za-z0-9._-]*/)) return
    name = substr(requirement_text, 1, RLENGTH)
    if (is_archive_file_name(name)) return
    rest = skip_spaces(substr(requirement_text, RLENGTH + 1))
    if (substr(rest, 1, 1) == "[") {
        bracket_end = index(rest, "]")
        if (!bracket_end) return
        rest = skip_spaces(substr(rest, bracket_end + 1))
    }
    if (substr(rest, 1, 1) == "@") {
        if (skip_spaces(substr(rest, 2)) ~ /^file:/) local_project[pep503_normalize(name)] = 1
        return
    }
    if (!parse_python_requirement(requirement_text)) return
    requirement_count++
    pin_name[requirement_count] = requirement_name
    pin_version[requirement_count] = requirement_version
    if (requirement_version == "") return
    pinned_version[requirement_name] = requirement_version
    last_requirement = requirement_count
    if (trim(comment) ~ /^via[ \t]/) {
        comment = trim(comment)
        read_via_items(substr(comment, 4))
    }
}
function text_before_requirement_options(line,   tokens, token_count, position, text) {
    token_count = split(line, tokens, "[ ]")
    text = ""
    for (position = 1; position <= token_count; position++) {
        if (substr(tokens[position], 1, 1) == "-") break
        text = text (position > 1 ? " " : "") tokens[position]
    }
    return text
}
function is_archive_file_name(name) {
    return tolower(name) ~ /\.(zip|whl|tar|tgz|tbz|txz|tlz|tar\.gz|tar\.bz2|tar\.xz|tar\.lz|tar\.lzma)$/
}
function requirement_is_direct(requirement,   position) {
    if (!(requirement in requirement_has_via) || (requirement in requirement_via_project)) return 1
    for (position = 1; position <= requirement_parent_count[requirement]; position++) {
        if (requirement_parent[requirement, position] in local_project) return 1
    }
    return 0
}
function emit_requirements(   requirement, position, parent) {
    for (requirement = 1; requirement <= requirement_count; requirement++) {
        if (pin_version[requirement] == "" && (pin_name[requirement] in local_project)) continue
        emit_pypi_package(pin_name[requirement], pin_version[requirement], requirement_is_direct(requirement) ? "true" : "false")
        for (position = 1; position <= requirement_parent_count[requirement]; position++) {
            parent = requirement_parent[requirement, position]
            if (parent in pinned_version) emit_edge(pypi_package_key(parent, pinned_version[parent]), pypi_package_key(pin_name[requirement], pin_version[requirement]))
        }
    }
}
AWK
}

requirements_scan() {
    run_graph_awk "$1" "$REQUIREMENTS_SCAN_PROGRAM" "$2"
}

python_detect() {
    paths_with_file_name_matching '^(pyproject\.toml|poetry\.lock|uv\.lock|pdm\.lock|pylock\.([^.]+\.)?toml|Pipfile|setup\.cfg|setup\.py|\.python-version|runtime\.txt)$'
}

python_scan_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
}
{
    file_count++
    file_path[file_count] = $1
    file_data[file_count] = $2
}
END {
    if (failed) exit 1
    for (file = 1; file <= file_count; file++) {
        file_name = file_path[file]
        sub(/.*\//, "", file_name)
        file_kind[file] = file_name
        file_directory[file] = substr(file_path[file], 1, length(file_path[file]) - length(file_name))
    }
    for (file = 1; file <= file_count; file++) {
        SCAN_SOURCE = file_path[file]
        if (file_kind[file] == "pyproject.toml") read_pyproject(file)
        else if (file_kind[file] == "Pipfile") read_pipfile(file)
        else if (file_kind[file] == "setup.cfg") read_setup_cfg(file)
        else if (file_kind[file] == "setup.py") read_setup_py(file)
        else if (file_kind[file] == ".python-version") read_python_version_file(file)
        else if (file_kind[file] == "runtime.txt") read_runtime_txt(file)
    }
    TOML_DISCARD_COUNT = split("package.files package.wheels package.sdist package.metadata metadata.files packages.wheels packages.sdist packages.attestation-identities packages.tool tool", discarded_paths, " ")
    for (position in discarded_paths) TOML_DISCARDED_PATHS[discarded_paths[position]] = 1
    for (file = 1; file <= file_count; file++) {
        SCAN_SOURCE = file_path[file]
        if (file_kind[file] ~ /^((poetry|uv|pdm)\.lock|pylock\.([^.]+\.)?toml)$/) read_python_lockfile(file)
    }
}
function skip_file(file, message) {
    print tsv_safe(file_path[file]) "\t" tsv_safe(message) > SKIPPED_FILES
}
function read_toml_file(file,   problem) {
    problem = toml_read(file, file_data[file])
    if (problem == "") return 1
    skip_file(file, problem)
    return 0
}
function declare_python_package(file, name, version) {
    if (name == "" || name == project_name[file] || ((file, name) in local_source)) return
    declared_in_directory[file_directory[file], name] = 1
    emit_pypi_package(name, version, "true")
}
function declare_requirement(file, text) {
    if (parse_python_requirement(text)) declare_python_package(file, requirement_name, requirement_version)
}
function declare_requirement_array(file, path,   position) {
    if (!toml_is_type(file, path, "array")) return
    for (position = 1; position <= toml_child_count[file, path]; position++) {
        if (toml_is_type(file, toml_join(path, position), "string")) declare_requirement(file, toml_value[file, toml_join(path, position)])
    }
}
function declare_requirement_arrays_in_table(file, path,   position) {
    if (!toml_is_type(file, path, "table")) return
    for (position = 1; position <= toml_child_count[file, path]; position++) declare_requirement_array(file, toml_join(path, toml_child[file, path, position]))
}
function read_pyproject(file,   poetry, groups, position) {
    if (!read_toml_file(file)) return
    pyproject_in_directory[file_directory[file]] = 1
    project_name[file] = pep503_normalize(toml_string(file, "project" KEY_SEPARATOR "name"))
    poetry = "tool" KEY_SEPARATOR "poetry"
    if (project_name[file] == "") project_name[file] = pep503_normalize(toml_string(file, poetry KEY_SEPARATOR "name"))
    remember_local_uv_sources(file, "tool" KEY_SEPARATOR "uv" KEY_SEPARATOR "sources")
    declare_requirement_array(file, "project" KEY_SEPARATOR "dependencies")
    declare_requirement_arrays_in_table(file, "project" KEY_SEPARATOR "optional-dependencies")
    declare_requirement_arrays_in_table(file, "dependency-groups")
    declare_requirement_array(file, "tool" KEY_SEPARATOR "uv" KEY_SEPARATOR "dev-dependencies")
    declare_requirement_arrays_in_table(file, "tool" KEY_SEPARATOR "pdm" KEY_SEPARATOR "dev-dependencies")
    declare_poetry_table(file, poetry KEY_SEPARATOR "dependencies")
    declare_poetry_table(file, poetry KEY_SEPARATOR "dev-dependencies")
    groups = poetry KEY_SEPARATOR "group"
    if (toml_is_type(file, groups, "table")) {
        for (position = 1; position <= toml_child_count[file, groups]; position++) declare_poetry_table(file, toml_join(groups, toml_child[file, groups, position]) KEY_SEPARATOR "dependencies")
    }
    emit_python_runtime(exact_runtime_version_of_specifier(toml_string(file, "project" KEY_SEPARATOR "requires-python")))
}
function remember_local_uv_sources(file, path,   position, key, entry, element) {
    if (!toml_is_type(file, path, "table")) return
    for (position = 1; position <= toml_child_count[file, path]; position++) {
        key = toml_child[file, path, position]
        entry = toml_join(path, key)
        if (is_local_uv_source(file, entry)) local_source[file, pep503_normalize(key)] = 1
        else if (toml_is_type(file, entry, "array")) {
            for (element = 1; element <= toml_child_count[file, entry]; element++) {
                if (is_local_uv_source(file, toml_join(entry, element))) local_source[file, pep503_normalize(key)] = 1
            }
        }
    }
}
function is_local_uv_source(file, path) {
    return ((file, path KEY_SEPARATOR "workspace") in toml_type) || ((file, path KEY_SEPARATOR "path") in toml_type) || ((file, path KEY_SEPARATOR "git") in toml_type) || ((file, path KEY_SEPARATOR "url") in toml_type)
}
function is_local_poetry_dependency(file, path) {
    return ((file, path KEY_SEPARATOR "git") in toml_type) || ((file, path KEY_SEPARATOR "path") in toml_type) || ((file, path KEY_SEPARATOR "url") in toml_type) || ((file, path KEY_SEPARATOR "file") in toml_type)
}
function declare_poetry_table(file, path,   position, key, entry, element, registry_elements) {
    if (!toml_is_type(file, path, "table")) return
    for (position = 1; position <= toml_child_count[file, path]; position++) {
        key = toml_child[file, path, position]
        entry = toml_join(path, key)
        if (tolower(key) == "python") {
            if (toml_is_type(file, entry, "string")) emit_python_runtime(poetry_exact_version(toml_value[file, entry]))
            continue
        }
        if (toml_is_type(file, entry, "string")) declare_python_package(file, pep503_normalize(key), poetry_exact_version(toml_value[file, entry]))
        else if (toml_is_type(file, entry, "table") && !is_local_poetry_dependency(file, entry)) declare_python_package(file, pep503_normalize(key), poetry_exact_version(toml_string(file, entry KEY_SEPARATOR "version")))
        else if (toml_is_type(file, entry, "array")) {
            registry_elements = 0
            for (element = 1; element <= toml_child_count[file, entry]; element++) {
                if (!is_local_poetry_dependency(file, toml_join(entry, element))) registry_elements++
            }
            if (registry_elements) declare_python_package(file, pep503_normalize(key), "")
        }
    }
}
function read_pipfile(file,   requires) {
    if (!read_toml_file(file)) return
    read_pipfile_declarations(file, 1)
    requires = "requires"
    if (toml_is_type(file, requires KEY_SEPARATOR "python_full_version", "string")) emit_python_runtime(toml_value[file, requires KEY_SEPARATOR "python_full_version"])
    else emit_python_runtime(toml_string(file, requires KEY_SEPARATOR "python_version"))
}
function read_python_version_file(file,   line, status) {
    while ((status = (getline line < file_data[file])) > 0) {
        line = trim(line)
        if (line == "" || substr(line, 1, 1) == "#") continue
        emit_python_runtime(line)
        break
    }
    close(file_data[file])
    if (status < 0) skip_file(file, "cannot read the file")
}
function read_runtime_txt(file,   line, status) {
    status = (getline line < file_data[file])
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return
    }
    line = trim(line)
    if (substr(line, 1, 7) == "python-") emit_python_runtime(substr(line, 8))
}
function read_setup_cfg(file,   line, status, line_number, stripped, indentation, section, option, option_key, key_indentation, separator_at, problem, closing_at) {
    section = ""
    option_key = ""
    problem = ""
    line_number = 0
    while (problem == "" && (status = (getline line < file_data[file])) > 0) {
        line_number++
        sub(/\r$/, "", line)
        stripped = trim(line)
        if (substr(stripped, 1, 1) == "#" || substr(stripped, 1, 1) == ";") continue
        if (stripped == "") {
            if (option_key != "") cfg_value[option_key] = cfg_value[option_key] "\n"
            continue
        }
        match(line, /^[ \t]*/)
        indentation = RLENGTH
        if (option_key != "" && indentation > key_indentation) {
            cfg_value[option_key] = cfg_value[option_key] "\n" stripped
            continue
        }
        key_indentation = indentation
        closing_at = last_index_of(stripped, "]")
        if (substr(stripped, 1, 1) == "[" && closing_at > 2) {
            section = substr(stripped, 2, closing_at - 2)
            if ((file, section) in cfg_section) problem = "section [" section "] defined twice on line " line_number
            cfg_section[file, section] = 1
            option_key = ""
            continue
        }
        if (!((file, section) in cfg_section)) {
            problem = "line " line_number " is outside a section"
            continue
        }
        separator_at = match(stripped, /[=:]/)
        option = trim(substr(stripped, 1, separator_at - 1))
        if (!separator_at || option == "") {
            problem = "line " line_number " is not a key = value line"
            continue
        }
        option_key = file KEY_SEPARATOR section KEY_SEPARATOR option
        if (option_key in cfg_value) problem = "option " option " defined twice in section [" section "] on line " line_number
        cfg_value[option_key] = trim(substr(stripped, separator_at + 1))
        cfg_option[file, section, ++cfg_option_count[file, section]] = option
    }
    close(file_data[file])
    if (status < 0) problem = "cannot read the file"
    if (problem != "") {
        skip_file(file, problem)
        return
    }
    declare_cfg_requirements(file, "options", "install_requires")
    for (option = 1; option <= cfg_option_count[file, "options.extras_require"]; option++) declare_cfg_requirements(file, "options.extras_require", cfg_option[file, "options.extras_require", option])
}
function last_index_of(text, character,   found, offset) {
    found = 0
    while ((offset = index(substr(text, found + 1), character)) > 0) found += offset
    return found
}
function declare_cfg_requirements(file, section, wanted_option,   position, option, value, items, item_count, item) {
    for (position = 1; position <= cfg_option_count[file, section]; position++) {
        option = cfg_option[file, section, position]
        if (section == "options" && setuptools_option_name(option) != wanted_option) continue
        if (section != "options" && option != wanted_option) continue
        value = cfg_value[file KEY_SEPARATOR section KEY_SEPARATOR option]
        sub(/\n+$/, "", value)
        item_count = split(value, items, index(value, "\n") ? "\n" : ";")
        for (item = 1; item <= item_count; item++) {
            if (trim(items[item]) != "" && substr(trim(items[item]), 1, 1) != "#") declare_requirement(file, items[item])
        }
    }
}
function setuptools_option_name(option) {
    option = tolower(option)
    gsub(/-/, "_", option)
    return option
}
function read_setup_py(file,   line, status, position) {
    py_token_count = 0
    py_string_mode = ""
    py_error = ""
    py_line = 0
    py_depth = 0
    while (py_error == "" && (status = (getline line < file_data[file])) > 0) {
        py_line++
        sub(/\r$/, "", line)
        tokenize_python_line(line)
    }
    close(file_data[file])
    if (status < 0) py_error = "cannot read the file"
    else if (py_error == "" && py_string_mode != "") py_error = "unterminated string starting on line " py_string_start_line
    if (py_error != "") {
        skip_file(file, py_error)
        return
    }
    add_python_token("newline", "", "")
    for (position = 1; position < py_token_count; position++) {
        if (py_token_type[position] != "name" || !is_python_op(position + 1, "=")) continue
        if (position > 1 && is_python_op(position - 1, ".")) continue
        if (py_token_text[position] == "install_requires") declare_literal_list(file, position + 2)
        else if (py_token_text[position] == "extras_require") declare_literal_extras(file, position + 2)
    }
}
function add_python_token(type, text, kind) {
    py_token_count++
    py_token_type[py_token_count] = type
    py_token_text[py_token_count] = text
    py_token_kind[py_token_count] = kind
}
function is_python_op(position, text) {
    return position <= py_token_count && py_token_type[position] == "op" && py_token_text[position] == text
}
function tokenize_python_line(rest,   word, character, continued) {
    continued = 0
    if (py_string_mode != "") {
        rest = rest_after_python_string(rest)
        if (py_string_mode != "") return
    }
    while (rest != "") {
        if (match(rest, /^[ \t\f]+/)) {
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        character = substr(rest, 1, 1)
        if (character == "#") break
        if (rest == "\\") {
            continued = 1
            break
        }
        if (match(rest, /^[A-Za-z_][A-Za-z0-9_]*/)) {
            word = substr(rest, 1, RLENGTH)
            character = substr(rest, RLENGTH + 1, 1)
            if ((character == "\"" || character == "\047") && tolower(word) ~ /^(r|u|b|f|br|rb|fr|rf)$/) {
                rest = start_python_string(tolower(word), substr(rest, RLENGTH + 1))
                if (py_string_mode != "" || py_error != "") return
                continue
            }
            add_python_token("name", word, "")
            rest = substr(rest, length(word) + 1)
        } else if (character == "\"" || character == "\047") {
            rest = start_python_string("", rest)
            if (py_string_mode != "" || py_error != "") return
        } else if (match(rest, /^[0-9][0-9A-Za-z_.]*/)) {
            add_python_token("number", substr(rest, 1, RLENGTH), "")
            rest = substr(rest, RLENGTH + 1)
        } else if (match(rest, /^(\*\*=|\/\/=|>>=|<<=|==|!=|<=|>=|\*\*|\/\/|->|:=|\+=|-=|\*=|\/=|%=|&=|\|=|\^=|@=|>>|<<)/)) {
            add_python_token("op", substr(rest, 1, RLENGTH), "")
            rest = substr(rest, RLENGTH + 1)
        } else {
            if (index("([{", character)) py_depth++
            else if (index(")]}", character)) py_depth--
            add_python_token("op", character, "")
            rest = substr(rest, 2)
        }
    }
    if (!continued && py_depth <= 0 && py_token_count && py_token_type[py_token_count] != "newline") add_python_token("newline", "", "")
}
function start_python_string(prefix, rest,   quote) {
    quote = substr(rest, 1, 1)
    if (substr(rest, 1, 3) == quote quote quote) quote = quote quote quote
    py_string_mode = quote
    py_string_raw = index(prefix, "r") > 0
    py_string_kind = index(prefix, "b") ? "bytes" : (index(prefix, "f") ? "format" : "string")
    py_string_text = ""
    py_string_start_line = py_line
    return rest_after_python_string(substr(rest, length(quote) + 1))
}
function rest_after_python_string(rest,   position, character, text) {
    position = 1
    while (match(substr(rest, position), /[\\"\047]/)) {
        position += RSTART - 1
        character = substr(rest, position, 1)
        if (character == "\\") {
            if (position == length(rest)) {
                py_string_text = py_string_text substr(rest, 1, position - 1) (py_string_raw ? "\\\n" : "")
                return ""
            }
            position += 2
            continue
        }
        if (substr(rest, position, length(py_string_mode)) == py_string_mode) {
            text = py_string_text substr(rest, 1, position - 1)
            add_python_token("string", py_string_raw ? text : json_unescape(text), py_string_kind)
            rest = substr(rest, position + length(py_string_mode))
            py_string_mode = ""
            return rest
        }
        position++
    }
    if (length(py_string_mode) == 1) {
        py_error = "unterminated string on line " py_line
        py_string_mode = ""
        return ""
    }
    py_string_text = py_string_text rest "\n"
    return ""
}
function read_literal_string_list(position,   closing, item, has_item, has_comma) {
    literal_item_count = 0
    if (!is_python_op(position, "[") && !is_python_op(position, "(")) return 0
    closing = py_token_text[position] == "[" ? "]" : ")"
    position++
    item = ""
    has_item = 0
    has_comma = 0
    while (position <= py_token_count) {
        if (py_token_type[position] == "string") {
            if (py_token_kind[position] != "string") return 0
            item = item py_token_text[position]
            has_item = 1
        } else if (is_python_op(position, ",")) {
            if (!has_item) return 0
            literal_items[++literal_item_count] = item
            item = ""
            has_item = 0
            has_comma = 1
        } else if (is_python_op(position, closing)) {
            if (has_item) literal_items[++literal_item_count] = item
            if (closing == ")" && literal_item_count && !has_comma) return 0
            return position + 1
        } else if (py_token_type[position] != "newline") return 0
        position++
    }
    return 0
}
function ends_python_expression(position) {
    return position > py_token_count || py_token_type[position] == "newline" || is_python_op(position, ",") || is_python_op(position, ")") || is_python_op(position, "}") || is_python_op(position, ";")
}
function declare_literal_list(file, position,   end_at, item) {
    end_at = read_literal_string_list(position)
    if (!end_at || !ends_python_expression(end_at)) return
    for (item = 1; item <= literal_item_count; item++) declare_requirement(file, literal_items[item])
}
function closing_python_bracket(position,   depth) {
    depth = 0
    for (; position <= py_token_count; position++) {
        if (py_token_type[position] != "op") continue
        if (index("([{", py_token_text[position])) depth++
        else if (index(")]}", py_token_text[position]) && --depth == 0) return position
    }
    return 0
}
function declare_literal_extras(file, position,   closing_at, end_at, item, key_is_literal) {
    if (!is_python_op(position, "{")) return
    closing_at = closing_python_bracket(position)
    if (!closing_at || !ends_python_expression(closing_at + 1)) return
    position++
    while (position < closing_at) {
        while (py_token_type[position] == "newline") position++
        key_is_literal = 0
        while (py_token_type[position] == "string" && py_token_kind[position] == "string") {
            key_is_literal = 1
            position++
        }
        if (key_is_literal && is_python_op(position, ":")) {
            end_at = read_literal_string_list(position + 1)
            if (end_at && (end_at == closing_at || is_python_op(end_at, ","))) {
                for (item = 1; item <= literal_item_count; item++) declare_requirement(file, literal_items[item])
                position = end_at + 1
                continue
            }
        }
        while (position < closing_at && !is_python_op(position, ",")) {
            if (py_token_type[position] == "op" && index("([{", py_token_text[position])) position = closing_python_bracket(position)
            position++
        }
        position++
    }
}
function read_python_lockfile(file,   kind, direct_is_known) {
    if (!read_toml_file(file)) return
    lock_entry_count = 0
    split("", lock_direct_name)
    split("", lock_entries_named)
    kind = file_kind[file]
    if (kind == "poetry.lock") read_poetry_lock_entries(file)
    else if (kind == "pdm.lock") read_pdm_lock_entries(file)
    else if (kind == "uv.lock") read_uv_lock_entries(file)
    else if (!read_pylock_entries(file)) return
    direct_is_known = (kind == "uv.lock") || (file_directory[file] in pyproject_in_directory)
    emit_python_lock_graph(file, direct_is_known)
}
function add_lock_entry(name, version, role) {
    lock_entry_count++
    lock_entry_name[lock_entry_count] = pep503_normalize(name)
    lock_entry_version[lock_entry_count] = version
    lock_entry_role[lock_entry_count] = (role == "package" && (name == "" || version == "")) ? "other" : role
    lock_entry_dependency_count[lock_entry_count] = 0
}
function add_lock_dependency(name, version,   count) {
    if (name == "") return
    count = ++lock_entry_dependency_count[lock_entry_count]
    lock_entry_dependency_name[lock_entry_count, count] = pep503_normalize(name)
    lock_entry_dependency_version[lock_entry_count, count] = version
}
function read_poetry_lock_entries(file,   element, base, source_type, role, dependencies, position) {
    for (element = 1; element <= toml_child_count[file, "package"]; element++) {
        base = toml_join("package", element)
        source_type = toml_string(file, base KEY_SEPARATOR "source" KEY_SEPARATOR "type")
        role = "package"
        if (source_type == "directory") role = "project"
        else if (source_type == "file" || source_type == "git" || source_type == "url") role = "other"
        add_lock_entry(toml_string(file, base KEY_SEPARATOR "name"), toml_string(file, base KEY_SEPARATOR "version"), role)
        dependencies = base KEY_SEPARATOR "dependencies"
        if (!toml_is_type(file, dependencies, "table")) continue
        for (position = 1; position <= toml_child_count[file, dependencies]; position++) add_lock_dependency(toml_child[file, dependencies, position], "")
    }
}
function read_pdm_lock_entries(file,   element, base, role, dependencies, position) {
    for (element = 1; element <= toml_child_count[file, "package"]; element++) {
        base = toml_join("package", element)
        role = "package"
        if (((file, base KEY_SEPARATOR "path") in toml_type) || ((file, base KEY_SEPARATOR "editable") in toml_type)) role = "project"
        else if (((file, base KEY_SEPARATOR "git") in toml_type) || ((file, base KEY_SEPARATOR "url") in toml_type)) role = "other"
        add_lock_entry(toml_string(file, base KEY_SEPARATOR "name"), toml_string(file, base KEY_SEPARATOR "version"), role)
        dependencies = base KEY_SEPARATOR "dependencies"
        if (!toml_is_type(file, dependencies, "array")) continue
        for (position = 1; position <= toml_child_count[file, dependencies]; position++) {
            if (toml_is_type(file, toml_join(dependencies, position), "string") && match(trim(toml_value[file, toml_join(dependencies, position)]), /^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?/)) add_lock_dependency(substr(trim(toml_value[file, toml_join(dependencies, position)]), RSTART, RLENGTH), "")
        }
    }
}
function read_pylock_entries(file,   lock_version, element, base, role, dependencies, position, dependency) {
    lock_version = toml_string(file, "lock-version")
    if (lock_version !~ /^1(\.[0-9]+)?$/) {
        skip_file(file, lock_version == "" ? "no lock-version" : "unsupported lock-version " lock_version)
        return 0
    }
    if (!toml_is_type(file, "packages", "table_array")) return 1
    for (element = 1; element <= toml_child_count[file, "packages"]; element++) {
        base = toml_join("packages", element)
        role = "package"
        if (((file, base KEY_SEPARATOR "vcs") in toml_type) || ((file, base KEY_SEPARATOR "directory") in toml_type) || ((file, base KEY_SEPARATOR "archive") in toml_type)) role = "other"
        add_lock_entry(toml_string(file, base KEY_SEPARATOR "name"), toml_string(file, base KEY_SEPARATOR "version"), role)
        dependencies = base KEY_SEPARATOR "dependencies"
        if (!toml_is_type(file, dependencies, "array")) continue
        for (position = 1; position <= toml_child_count[file, dependencies]; position++) {
            dependency = toml_join(dependencies, position)
            if (toml_is_type(file, dependency, "table")) add_lock_dependency(toml_string(file, dependency KEY_SEPARATOR "name"), toml_string(file, dependency KEY_SEPARATOR "version"))
        }
    }
    return 1
}
function read_uv_lock_entries(file,   element, base, source, role, position, table) {
    for (element = 1; element <= toml_child_count[file, "package"]; element++) {
        base = toml_join("package", element)
        source = base KEY_SEPARATOR "source"
        role = "package"
        if (((file, source KEY_SEPARATOR "editable") in toml_type) || ((file, source KEY_SEPARATOR "virtual") in toml_type) || ((file, source KEY_SEPARATOR "directory") in toml_type)) role = "project"
        else if (((file, source KEY_SEPARATOR "git") in toml_type) || ((file, source KEY_SEPARATOR "url") in toml_type) || ((file, source KEY_SEPARATOR "path") in toml_type)) role = "other"
        add_lock_entry(toml_string(file, base KEY_SEPARATOR "name"), toml_string(file, base KEY_SEPARATOR "version"), role)
        add_uv_dependencies(file, base KEY_SEPARATOR "dependencies")
        table = base KEY_SEPARATOR "optional-dependencies"
        if (toml_is_type(file, table, "table")) {
            for (position = 1; position <= toml_child_count[file, table]; position++) add_uv_dependencies(file, toml_join(table, toml_child[file, table, position]))
        }
        table = base KEY_SEPARATOR "dev-dependencies"
        if (role == "project" && toml_is_type(file, table, "table")) {
            for (position = 1; position <= toml_child_count[file, table]; position++) add_uv_dependencies(file, toml_join(table, toml_child[file, table, position]))
        }
    }
    add_lock_entry("", "", "project")
    add_uv_dependencies(file, "manifest" KEY_SEPARATOR "requirements")
    table = "manifest" KEY_SEPARATOR "dependency-groups"
    if (toml_is_type(file, table, "table")) {
        for (position = 1; position <= toml_child_count[file, table]; position++) add_uv_dependencies(file, toml_join(table, toml_child[file, table, position]))
    }
}
function add_uv_dependencies(file, path,   position, element) {
    if (!toml_is_type(file, path, "array")) return
    for (position = 1; position <= toml_child_count[file, path]; position++) {
        element = toml_join(path, position)
        if (toml_is_type(file, element, "table")) add_lock_dependency(toml_string(file, element KEY_SEPARATOR "name"), toml_string(file, element KEY_SEPARATOR "version"))
    }
}
function emit_python_lock_graph(file, direct_is_known,   entry, position, name, targets, target_count, target, direct, edge) {
    for (entry = 1; entry <= lock_entry_count; entry++) {
        if (lock_entry_role[entry] == "package") lock_entries_named[lock_entry_name[entry]] = lock_entries_named[lock_entry_name[entry]] " " entry
        if (lock_entry_role[entry] != "project") continue
        for (position = 1; position <= lock_entry_dependency_count[entry]; position++) lock_direct_name[lock_entry_dependency_name[entry, position]] = 1
    }
    for (entry = 1; entry <= lock_entry_count; entry++) {
        if (lock_entry_role[entry] != "package") continue
        name = lock_entry_name[entry]
        direct = ""
        if (direct_is_known) direct = ((name in lock_direct_name) || ((file_directory[file], name) in declared_in_directory)) ? "true" : "false"
        emit_pypi_package(name, lock_entry_version[entry], direct)
        for (position = 1; position <= lock_entry_dependency_count[entry]; position++) {
            target_count = split(lock_entries_named[lock_entry_dependency_name[entry, position]], targets, " ")
            for (target = 1; target <= target_count; target++) {
                if (lock_entry_dependency_version[entry, position] != "" && lock_entry_version[targets[target]] != lock_entry_dependency_version[entry, position]) continue
                edge = pypi_package_key(name, lock_entry_version[entry]) "\t" pypi_package_key(lock_entry_name[targets[target]], lock_entry_version[targets[target]])
                if (edge in lock_edge_emitted) continue
                lock_edge_emitted[edge] = 1
                printf "edge\t%s\n", edge
            }
        }
    }
}
AWK
}

python_scan_all() {
    KASPER_SKIPPED_FILES="$2" run_graph_awk "" "$PYTHON_SCAN_PROGRAM" "$1"
}

conda_detect() {
    paths_with_file_name_matching '^environment\.ya?ml$'
}

conda_environment_program() {
    cat <<'AWK'
BEGIN {
    section = ""
    dependency_indentation = -1
    pip_indentation = -1
}
{
    sub(/\r$/, "")
    line = $0
    if (yaml_skips_block_scalar_line(line)) next
    if (line ~ /^[ \t]*(#|$)/ || line ~ /^(---|\.\.\.)[ \t]*$/) next
    sub(/[ \t]+#.*$/, "", line)
    match(line, /^ */)
    indentation = RLENGTH
    text = substr(line, indentation + 1)
    begin_block_scalar_value(indentation, text)
    if (indentation == 0 && substr(text, 1, 1) != "-") {
        section = ""
        pip_indentation = -1
        dependency_indentation = -1
        if (match(text, /^["\047]?dependencies["\047]?[ \t]*:/)) {
            section = "dependencies"
            read_flow_sequence(trim(substr(text, RLENGTH + 1)), "conda")
        }
        next
    }
    if (section != "dependencies" || substr(text, 1, 1) != "-" || (length(text) > 1 && substr(text, 2, 1) !~ /[ \t]/)) next
    item = trim(substr(text, 2))
    if (pip_indentation >= 0 && indentation > pip_indentation) {
        declare_pip_requirement(item)
        next
    }
    if (dependency_indentation < 0) dependency_indentation = indentation
    if (indentation != dependency_indentation) next
    pip_indentation = -1
    if (match(item, /^["\047]?pip["\047]?[ \t]*:/)) {
        pip_indentation = indentation
        read_flow_sequence(trim(substr(item, RLENGTH + 1)), "pip")
    } else read_conda_specification(item)
}
function begin_block_scalar_value(indentation, text,   key_indentation) {
    key_indentation = indentation
    if (match(text, /^(-[ \t]+)+/)) {
        key_indentation += RLENGTH
        text = substr(text, RLENGTH + 1)
    }
    if (match(text, /:[ \t]+[|>]/) && yaml_is_block_scalar_header(substr(text, RSTART + RLENGTH - 1))) yaml_begin_block_scalar(key_indentation)
}
function unquoted(text) {
    text = trim(text)
    if (length(text) >= 2 && (substr(text, 1, 1) == "\"" || substr(text, 1, 1) == "\047") && substr(text, length(text), 1) == substr(text, 1, 1)) return substr(text, 2, length(text) - 2)
    return text
}
function read_flow_sequence(text, kind,   items, item_count, position) {
    if (substr(text, 1, 1) != "[" || substr(text, length(text), 1) != "]") return
    item_count = split(substr(text, 2, length(text) - 2), items, ",")
    for (position = 1; position <= item_count; position++) {
        if (kind == "pip") declare_pip_requirement(items[position])
        else read_conda_specification(items[position])
    }
}
function declare_pip_requirement(text) {
    text = unquoted(text)
    if (substr(text, 1, 1) == "-") return
    if (parse_python_requirement(text)) emit_pypi_package(requirement_name, requirement_version, "true")
}
function read_conda_specification(text,   version) {
    text = unquoted(text)
    sub(/^[^ \t=<>!~\[]*::/, "", text)
    if (!match(text, /^python([ \t]+|==?)/)) return
    version = substr(text, RLENGTH + 1)
    sub(/([ \t]+|=)[^ \t=]+$/, "", version)
    sub(/\.\*$/, "", version)
    emit_python_runtime(version)
}
AWK
}

conda_scan() {
    run_graph_awk "$1" "$CONDA_ENVIRONMENT_PROGRAM" "$2"
}

pipenv_detect() {
    paths_with_file_name_matching '^Pipfile\.lock$'
}

pipenv_inputs() {
    paths_beside_lockfiles Pipfile Pipfile.lock
}

pipenv_lockfile_program() {
    cat <<'AWK'
function json_file_started(name) {
}
function json_file_invalid(message) {
    fail(message)
}
function json_file_finished() {
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (type != "object" || container_type[parent] != "object") return "ignored"
    if (role == "root" && key != "_meta") return "category"
    if (role == "category") return "package"
    return "ignored"
}
function json_container_opened(role) {
    if (role != "package") return
    lock_package_count++
    lock_package_name[lock_package_count] = pep503_normalize(container_key[depth - 1])
    lock_package_version[lock_package_count] = ""
    lock_package_is_local[lock_package_count] = 0
}
function json_key_read(role, key) {
    if (role == "package" && (key == "git" || key == "path" || key == "file" || key == "hg" || key == "svn" || key == "bzr" || key == "editable")) lock_package_is_local[lock_package_count] = 1
}
function json_scalar_read(parent, type, value) {
    if (container_role[parent] == "package" && container_key[parent] == "version" && type == "string") lock_package_version[lock_package_count] = value
}
function json_input_finished(   pipfile, direct_is_known, position, version, direct, key) {
    pipfile = ENVIRON["KASPER_PIPFILE_DATA"]
    RS = "\n"
    direct_is_known = (pipfile != "" && toml_read("Pipfile", pipfile) == "")
    if (direct_is_known) read_pipfile_declarations("Pipfile", 0)
    for (position = 1; position <= lock_package_count; position++) {
        version = lock_package_version[position]
        if (lock_package_is_local[position]) continue
        if (substr(version, 1, 3) == "===") version = substr(version, 4)
        else if (substr(version, 1, 2) == "==") version = substr(version, 3)
        else continue
        if (version == "") continue
        key = lock_package_name[position] "\037" version
        if (key in package_emitted) continue
        package_emitted[key] = 1
        direct = direct_is_known ? ((lock_package_name[position] in pipfile_declared) ? "true" : "false") : ""
        emit_pypi_package(lock_package_name[position], version, direct)
    }
}
AWK
}

pipenv_scan() {
    collect_selected_inputs "$(directory_prefix_of "$1")" Pipfile
    KASPER_PIPFILE_DATA="${SELECTED_INPUT_FILES[0]-}" run_graph_awk "$1" "$PIPENV_LOCKFILE_PROGRAM" "$2"
}

awk_xml_reader_library() {
    cat <<'AWK'
function read_xml_file(file,   line, status) {
    depth = 0
    document_done = 0
    unread_xml = ""
    xml_error = ""
    status = 1
    while (xml_error == "" && !document_done && (status = (getline line < file)) > 0) {
        sub(/\r$/, "", line)
        parse_xml_line(line)
    }
    close(file)
    if (status < 0) reject_xml("cannot read the file")
    if (xml_error == "" && !document_done) reject_xml("XML syntax error: unexpected end of file")
    return xml_error
}
function reject_xml(message) {
    if (xml_error == "") xml_error = message
}
function parse_xml_line(line,   piece_count, pieces_after_less_than, piece) {
    piece_count = split(line "\n", pieces_after_less_than, "<")
    for (piece = 1; piece <= piece_count && !document_done && xml_error == ""; piece++) {
        unread_xml = unread_xml (piece > 1 ? "<" : "") pieces_after_less_than[piece]
        consume_xml()
    }
}
function consume_xml(   less_than, end_at, tag) {
    while (unread_xml != "" && !document_done && xml_error == "") {
        less_than = index(unread_xml, "<")
        if (less_than == 0) {
            add_text(unread_xml)
            unread_xml = ""
            return
        }
        if (less_than > 1) {
            add_text(substr(unread_xml, 1, less_than - 1))
            unread_xml = substr(unread_xml, less_than)
        }
        if (substr(unread_xml, 1, 4) == "<!--") {
            end_at = index(unread_xml, "-->")
            if (!end_at) return
            unread_xml = substr(unread_xml, end_at + 3)
        } else if (substr(unread_xml, 1, 9) == "<![CDATA[") {
            end_at = index(unread_xml, "]]>")
            if (!end_at) return
            add_raw_text(substr(unread_xml, 10, end_at - 10))
            unread_xml = substr(unread_xml, end_at + 3)
        } else if (substr(unread_xml, 1, 2) == "<?") {
            end_at = index(unread_xml, "?>")
            if (!end_at) return
            unread_xml = substr(unread_xml, end_at + 2)
        } else if (substr(unread_xml, 1, 2) == "<!") {
            end_at = index(unread_xml, ">")
            if (!end_at) return
            unread_xml = substr(unread_xml, end_at + 1)
        } else {
            end_at = tag_end(unread_xml)
            if (!end_at) return
            tag = substr(unread_xml, 2, end_at - 2)
            unread_xml = substr(unread_xml, end_at + 1)
            handle_tag(tag)
        }
    }
}
function tag_end(text,   position, character, quote) {
    quote = ""
    for (position = 2; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote != "") {
            if (character == quote) quote = ""
        } else if (character == "\"" || character == "\047") quote = character
        else if (character == ">") return position
    }
    return 0
}
function local_name(name,   colon) {
    colon = index(name, ":")
    return colon ? substr(name, colon + 1) : name
}
function handle_tag(tag,   name, self_closing) {
    if (substr(tag, 1, 1) == "/") {
        name = local_name(trim(substr(tag, 2)))
        if (depth == 0 || name != element_name[depth]) {
            reject_xml("XML syntax error: unexpected end element </" name ">")
            return
        }
        end_element(element_path[depth], element_text[depth])
        depth--
        if (depth == 0) document_done = 1
        return
    }
    self_closing = (substr(tag, length(tag), 1) == "/")
    if (self_closing) tag = substr(tag, 1, length(tag) - 1)
    if (!match(tag, /^[^ \t\r\n\/>]+/)) {
        reject_xml("XML syntax error: invalid start element")
        return
    }
    name = local_name(substr(tag, 1, RLENGTH))
    depth++
    element_attributes[depth] = substr(tag, RLENGTH + 1)
    element_name[depth] = name
    element_text[depth] = ""
    element_path[depth] = (depth == 1) ? "" : element_path[depth - 1] "/" name
    start_element(element_path[depth])
    if (self_closing) {
        end_element(element_path[depth], "")
        depth--
        if (depth == 0) document_done = 1
    }
}
function xml_attribute(attributes, wanted,   name, quote, end_at) {
    xml_attribute_found = 0
    wanted = tolower(wanted)
    while (match(attributes, /^[ \t\r\n]*[^ \t\r\n=]+[ \t\r\n]*=[ \t\r\n]*["\047]/)) {
        name = substr(attributes, 1, RLENGTH - 1)
        quote = substr(attributes, RLENGTH, 1)
        attributes = substr(attributes, RLENGTH + 1)
        sub(/[ \t\r\n]*=[ \t\r\n]*$/, "", name)
        name = local_name(trim(name))
        end_at = index(attributes, quote)
        if (!end_at) return ""
        if (tolower(name) == wanted) {
            xml_attribute_found = 1
            return decode_entities(substr(attributes, 1, end_at - 1))
        }
        attributes = substr(attributes, end_at + 1)
    }
    return ""
}
function add_text(text) {
    if (depth > 0) element_text[depth] = element_text[depth] decode_entities(text)
}
function add_raw_text(text) {
    if (depth > 0) element_text[depth] = element_text[depth] text
}
function decode_entities(text,   result, at, semicolon, entity) {
    if (!index(text, "&")) return text
    result = ""
    while ((at = index(text, "&")) > 0) {
        result = result substr(text, 1, at - 1)
        text = substr(text, at)
        semicolon = index(text, ";")
        entity = semicolon ? substr(text, 2, semicolon - 2) : ""
        if (entity == "lt") result = result "<"
        else if (entity == "gt") result = result ">"
        else if (entity == "amp") result = result "&"
        else if (entity == "quot") result = result "\""
        else if (entity == "apos") result = result "\047"
        else if (entity ~ /^#[0-9]+$/) result = result utf8_char(substr(entity, 2) + 0)
        else if (entity ~ /^#x[0-9A-Fa-f]+$/) result = result utf8_char(hex_value(substr(entity, 3)))
        else {
            result = result "&"
            text = substr(text, 2)
            continue
        }
        text = substr(text, semicolon + 1)
    }
    return result text
}
AWK
}

maven_detect() {
    paths_with_file_name_matching '^pom\.xml$'
}

maven_scan_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    MAX_PROPERTY_EXPANSION_LENGTH = 4096
    MAX_PROPERTY_EXPANSION_ROUNDS = 10
    MAX_PARENT_DEPTH = 64
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
    JAVA_VERSION_PROPERTY_COUNT = split("maven.compiler.release java.version maven.compiler.source maven.compiler.target", JAVA_VERSION_PROPERTIES, " ")
}
{
    read_pom($1, $2)
}
END {
    if (failed) exit 1
    index_pom_coordinates()
    link_parents()
    find_parent_chains()
    collect_module_coordinates()
    for (pom = 1; pom <= pom_count; pom++) {
        if (is_usable(pom)) report_pom(pom)
    }
}
function read_pom(path, file) {
    pom_count++
    pom_path[pom_count] = path
    pom_with_path[path] = pom_count
    pom_first_entry[pom_count] = entry_count + 1
    pom_error = read_xml_file(file)
    if (pom_error != "") {
        pom_broken[pom_count] = 1
        entry_count = pom_first_entry[pom_count] - 1
        print tsv_safe(path) "\t" tsv_safe(pom_error) > SKIPPED_FILES
    }
    pom_last_entry[pom_count] = entry_count
}
function dependency_list_kind(path) {
    if (path == "/dependencies/dependency" || path == "/profiles/profile/dependencies/dependency") return "dependency"
    if (path == "/dependencyManagement/dependencies/dependency" || path == "/profiles/profile/dependencyManagement/dependencies/dependency") return "managed"
    return ""
}
function start_element(path) {
    if (path == "/parent") pom_has_parent[pom_count] = 1
    else if (path == "/parent/relativePath") pom_has_relative_path[pom_count] = 1
    else if (dependency_list_kind(path) != "") split("", dependency_field)
}
function end_element(path, text,   kind, field_at) {
    text = trim(text)
    if (path == "/groupId") pom_group[pom_count] = text
    else if (path == "/artifactId") pom_artifact[pom_count] = text
    else if (path == "/version") pom_version[pom_count] = text
    else if (path == "/parent/groupId") pom_parent_group[pom_count] = text
    else if (path == "/parent/artifactId") pom_parent_artifact[pom_count] = text
    else if (path == "/parent/version") pom_parent_version[pom_count] = text
    else if (path == "/parent/relativePath") pom_relative_path[pom_count] = text
    else if (path ~ /^\/properties\/[^\/]+$/) pom_property[pom_count, substr(path, length("/properties/") + 1)] = text
    else if ((kind = dependency_list_kind(path)) != "") add_entry(kind, substr(path, 1, 10) == "/profiles/")
    else if ((field_at = match(path, /\/[^\/]+$/)) && dependency_list_kind(substr(path, 1, field_at - 1)) != "") dependency_field[substr(path, field_at + 1)] = text
}
function add_entry(kind, in_profile) {
    entry_count++
    entry_pom[entry_count] = pom_count
    entry_kind[entry_count] = kind
    entry_in_profile[entry_count] = in_profile
    entry_group[entry_count] = dependency_field["groupId"]
    entry_artifact[entry_count] = dependency_field["artifactId"]
    entry_version[entry_count] = dependency_field["version"]
    entry_type[entry_count] = dependency_field["type"]
    entry_classifier[entry_count] = dependency_field["classifier"]
    entry_scope[entry_count] = dependency_field["scope"]
}
function is_usable(pom) {
    return !pom_broken[pom] && !pom_in_broken_chain[pom]
}
function declared_group(pom) {
    return pom_group[pom] != "" ? pom_group[pom] : pom_parent_group[pom]
}
function index_pom_coordinates(   pom, coordinates) {
    for (pom = 1; pom <= pom_count; pom++) {
        if (pom_broken[pom]) continue
        coordinates = declared_group(pom) ":" pom_artifact[pom]
        if (!(coordinates in pom_with_coordinates)) pom_with_coordinates[coordinates] = pom
    }
}
function link_parents(   pom, coordinates, candidate) {
    for (pom = 1; pom <= pom_count; pom++) {
        if (pom_broken[pom] || !pom_has_parent[pom]) continue
        coordinates = pom_parent_group[pom] ":" pom_parent_artifact[pom]
        candidate = relative_parent_pom(pom)
        if (candidate && pom_broken[candidate]) continue
        if (candidate && candidate != pom && declared_group(candidate) ":" pom_artifact[candidate] == coordinates) parent_of[pom] = candidate
        else if ((coordinates in pom_with_coordinates) && pom_with_coordinates[coordinates] != pom) parent_of[pom] = pom_with_coordinates[coordinates]
        else pom_has_external_parent[pom] = 1
    }
}
function relative_parent_pom(pom,   relative_path, target, parent_file) {
    if (pom_has_relative_path[pom] && pom_relative_path[pom] == "") return 0
    relative_path = pom_has_relative_path[pom] ? pom_relative_path[pom] : "../pom.xml"
    target = normalized_path(directory_prefix(pom_path[pom]) relative_path)
    if (path_leaves_repository) return 0
    if (target != "" && (target in pom_with_path)) return pom_with_path[target]
    parent_file = (target == "" ? "" : target "/") "pom.xml"
    return (parent_file in pom_with_path) ? pom_with_path[parent_file] : 0
}
function directory_prefix(path) {
    sub(/[^\/]*$/, "", path)
    return path
}
function normalized_path(path,   segment_count, segments, position, kept_count, kept, result) {
    path_leaves_repository = 0
    segment_count = split(path, segments, "/")
    kept_count = 0
    for (position = 1; position <= segment_count; position++) {
        if (segments[position] == "" || segments[position] == ".") continue
        if (segments[position] == "..") {
            if (kept_count == 0) {
                path_leaves_repository = 1
                return ""
            }
            kept_count--
            continue
        }
        kept[++kept_count] = segments[position]
    }
    result = ""
    for (position = 1; position <= kept_count; position++) result = result (position > 1 ? "/" : "") kept[position]
    return result
}
function find_parent_chains(   pom, ancestor, length_of_chain, problem) {
    for (pom = 1; pom <= pom_count; pom++) {
        if (pom_broken[pom]) continue
        ancestor = pom
        length_of_chain = 1
        chain_member[pom, 1] = pom
        chain_visit[pom] = pom
        problem = ""
        while (ancestor in parent_of) {
            ancestor = parent_of[ancestor]
            if (chain_visit[ancestor] == pom) {
                problem = "its parent POMs form a cycle through " pom_path[ancestor]
                break
            }
            if (length_of_chain >= MAX_PARENT_DEPTH) {
                problem = "it has more than " MAX_PARENT_DEPTH " parent POMs"
                break
            }
            chain_visit[ancestor] = pom
            chain_member[pom, ++length_of_chain] = ancestor
        }
        chain_length[pom] = length_of_chain
        chain_top[pom] = ancestor
        if (problem != "") {
            pom_in_broken_chain[pom] = 1
            print tsv_safe(pom_path[pom]) "\t" tsv_safe(problem) > SKIPPED_FILES
        }
    }
}
function collect_module_coordinates(   coordinates, pom, group) {
    for (coordinates in pom_with_coordinates) module_coordinates[coordinates] = 1
    for (pom = 1; pom <= pom_count; pom++) {
        if (!is_usable(pom) || !resolve(pom, model_group(pom))) continue
        group = resolved_text
        if (resolve(pom, pom_artifact[pom])) module_coordinates[group ":" resolved_text] = 1
    }
}
function model_group(pom) {
    while (pom_group[pom] == "" && (pom in parent_of)) pom = parent_of[pom]
    return declared_group(pom)
}
function model_version(pom) {
    while (pom_version[pom] == "" && (pom in parent_of)) pom = parent_of[pom]
    return pom_version[pom] != "" ? pom_version[pom] : pom_parent_version[pom]
}
function model_value(pom, field) {
    if (field == "groupId") looked_up_value = model_group(pom)
    else if (field == "artifactId") looked_up_value = pom_artifact[pom]
    else if (field == "version") looked_up_value = model_version(pom)
    else if (field == "parent.groupId") looked_up_value = pom_parent_group[pom]
    else if (field == "parent.artifactId") looked_up_value = pom_parent_artifact[pom]
    else if (field == "parent.version") looked_up_value = pom_parent_version[pom]
    else return 0
    return looked_up_value != ""
}
function look_up(pom, name,   position, member) {
    if (name ~ /^(project|pom)\./ && model_value(pom, substr(name, index(name, ".") + 1))) return 1
    for (position = 1; position <= chain_length[pom]; position++) {
        member = chain_member[pom, position]
        if ((member, name) in pom_property) {
            looked_up_value = pom_property[member, name]
            return 1
        }
    }
    return model_value(pom, name)
}
function resolve(pom, text,   round, result, start, rest, close_at) {
    text = trim(text)
    for (round = 0; round < MAX_PROPERTY_EXPANSION_ROUNDS && index(text, "${"); round++) {
        result = ""
        while ((start = index(text, "${")) > 0) {
            rest = substr(text, start + 2)
            close_at = index(rest, "}")
            if (close_at < 2 || !look_up(pom, substr(rest, 1, close_at - 1))) return 0
            result = result substr(text, 1, start - 1) looked_up_value
            if (length(result) > MAX_PROPERTY_EXPANSION_LENGTH) return 0
            text = substr(rest, close_at + 1)
        }
        text = result text
        if (length(text) > MAX_PROPERTY_EXPANSION_LENGTH) return 0
    }
    resolved_text = text
    return !index(text, "${")
}
function resolved_or_given(pom, text) {
    return resolve(pom, text) ? resolved_text : trim(text)
}
function is_exact_version(version) {
    return version != "" && !index(version, "${") && !index(version, "[") && !index(version, "]") && !index(version, "(") && !index(version, ")") && !index(version, ",") && version != "LATEST" && version != "RELEASE"
}
function exact_version(pom, text) {
    return (resolve(pom, text) && is_exact_version(resolved_text)) ? resolved_text : ""
}
function resolve_entry(pom, entry,   type) {
    if (!resolve(pom, entry_group[entry]) || resolved_text == "") return 0
    entry_resolved_group = resolved_text
    if (!resolve(pom, entry_artifact[entry]) || resolved_text == "") return 0
    entry_resolved_artifact = resolved_text
    type = entry_type[entry] == "" ? "jar" : resolved_or_given(pom, entry_type[entry])
    entry_resolved_type = type
    entry_resolved_scope = resolved_or_given(pom, entry_scope[entry])
    entry_management_key = entry_resolved_group ":" entry_resolved_artifact ":" type ":" resolved_or_given(pom, entry_classifier[entry])
    return 1
}
function entry_is_bom_import() {
    return entry_resolved_scope == "import" && entry_resolved_type == "pom"
}
function manage(pom, key, version) {
    if ((pom, key) in managed_version) return
    managed_version[pom, key] = version
    managed_key[pom, ++managed_key_count[pom]] = key
}
function compute_managed_versions(pom,   position, member, in_profile, entry) {
    if (pom in managed_state) return
    managed_state[pom] = "computing"
    managed_key_count[pom] = 0
    external_bom_count[pom] = 0
    for (position = 1; position <= chain_length[pom]; position++) {
        member = chain_member[pom, position]
        for (in_profile = 1; in_profile >= 0; in_profile--) {
            for (entry = pom_last_entry[member]; entry >= pom_first_entry[member]; entry--) {
                if (entry_kind[entry] != "managed" || entry_in_profile[entry] != in_profile) continue
                if (resolve_entry(pom, entry) && !entry_is_bom_import()) manage(pom, entry_management_key, exact_version(pom, entry_version[entry]))
            }
        }
    }
    for (position = 1; position <= chain_length[pom]; position++) {
        member = chain_member[pom, position]
        for (in_profile = 0; in_profile <= 1; in_profile++) {
            for (entry = pom_first_entry[member]; entry <= pom_last_entry[member]; entry++) {
                if (entry_kind[entry] != "managed" || entry_in_profile[entry] != in_profile) continue
                if (resolve_entry(pom, entry) && entry_is_bom_import()) import_bom(pom, entry)
            }
        }
    }
    managed_state[pom] = "done"
}
function import_bom(pom, entry,   coordinates, bom, position) {
    coordinates = entry_resolved_group ":" entry_resolved_artifact
    if (!(coordinates in pom_with_coordinates)) {
        if (coordinates in module_coordinates) return
        external_bom_count[pom]++
        external_bom_name[pom, external_bom_count[pom]] = coordinates
        external_bom_source[pom, external_bom_count[pom]] = pom_path[entry_pom[entry]]
        external_bom_version[pom, external_bom_count[pom]] = exact_version(pom, entry_version[entry])
        return
    }
    bom = pom_with_coordinates[coordinates]
    if (bom == pom || !is_usable(bom)) return
    compute_managed_versions(bom)
    for (position = 1; position <= managed_key_count[bom]; position++) manage(pom, managed_key[bom, position], managed_version[bom, managed_key[bom, position]])
}
function emit_maven_package(coordinates, version,   colon) {
    colon = index(coordinates, ":")
    emit_node("package", "Maven", coordinates, version, purl("maven", substr(coordinates, 1, colon - 1) "/" substr(coordinates, colon + 1), version), "true")
}
function report_pom(pom,   top, position) {
    top = chain_top[pom]
    if (pom_has_external_parent[top]) report_external_parent(top)
    compute_managed_versions(pom)
    for (position = 1; position <= external_bom_count[pom]; position++) {
        SCAN_SOURCE = external_bom_source[pom, position]
        emit_maven_package(external_bom_name[pom, position], external_bom_version[pom, position])
    }
    report_dependencies(pom)
    report_runtimes(pom)
}
function report_external_parent(pom,   coordinates) {
    coordinates = pom_parent_group[pom] ":" pom_parent_artifact[pom]
    if (pom_parent_group[pom] == "" || pom_parent_artifact[pom] == "" || index(coordinates, "${") || (coordinates in module_coordinates)) return
    SCAN_SOURCE = pom_path[pom]
    emit_maven_package(coordinates, is_exact_version(pom_parent_version[pom]) ? pom_parent_version[pom] : "")
}
function report_dependencies(pom,   position, member, in_profile, entry, coordinates, version) {
    split("", reported_dependency)
    for (position = 1; position <= chain_length[pom]; position++) {
        member = chain_member[pom, position]
        for (in_profile = 1; in_profile >= 0; in_profile--) {
            for (entry = pom_last_entry[member]; entry >= pom_first_entry[member]; entry--) {
                if (entry_kind[entry] != "dependency" || entry_in_profile[entry] != in_profile || !resolve_entry(pom, entry)) continue
                if (entry_management_key in reported_dependency) continue
                reported_dependency[entry_management_key] = 1
                coordinates = entry_resolved_group ":" entry_resolved_artifact
                if (coordinates in module_coordinates) continue
                if (trim(entry_version[entry]) != "") version = exact_version(pom, entry_version[entry])
                else if ((pom, entry_management_key) in managed_version) version = managed_version[pom, entry_management_key]
                else version = ""
                SCAN_SOURCE = pom_path[member]
                emit_maven_package(coordinates, version)
            }
        }
    }
}
function property_owner(pom, name,   position) {
    for (position = 1; position <= chain_length[pom]; position++) {
        if ((chain_member[pom, position], name) in pom_property) return chain_member[pom, position]
    }
    return 0
}
function resolve_property(pom, name,   owner) {
    owner = property_owner(pom, name)
    if (!owner || !resolve(pom, pom_property[owner, name]) || resolved_text == "") return 0
    SCAN_SOURCE = pom_path[owner]
    return 1
}
function report_runtimes(pom,   position, version) {
    for (position = 1; position <= JAVA_VERSION_PROPERTY_COUNT; position++) {
        if (resolve_property(pom, JAVA_VERSION_PROPERTIES[position])) {
            version = resolved_text
            if (version ~ /^1\.[0-9]+$/) version = substr(version, 3)
            emit_node("runtime", "runtime", "java", version, "", "")
            break
        }
    }
    if (resolve_property(pom, "kotlin.version")) emit_node("runtime", "runtime", "kotlin", resolved_text, "", "")
}
AWK
}

maven_scan_all() {
    KASPER_SKIPPED_FILES="$2" run_graph_awk "" "$MAVEN_SCAN_PROGRAM" "$1"
}

gradle_detect() {
    awk '
        {
            segment_count = split($0, segments, "/")
            name = segments[segment_count]
            parent = segment_count > 1 ? segments[segment_count - 1] : ""
            grandparent = segment_count > 2 ? segments[segment_count - 2] : ""
            if (name ~ /.\.gradle(\.kts)?$/ || name == "gradle.properties" || name ~ /^((buildscript|settings)-)?gradle\.lockfile$/) print
            else if (parent == "gradle" && name ~ /.\.versions\.toml$/) print
            else if (grandparent == "gradle" && parent == "dependency-locks" && name ~ /.\.lockfile$/) print
            else if (grandparent == "gradle" && parent == "wrapper" && name == "gradle-wrapper.properties") print
        }
    '
}

gradle_scan_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
    UNRESOLVED = sprintf("%c", 1)
    LITERAL_DOLLAR = sprintf("%c", 2)
    MAX_EXPANSION_DEPTH = 10
    MAX_EXPANSION_LENGTH = 4096
    DOUBLE_QUOTE_STOPS = "[\\\\\"$]"
    SINGLE_QUOTE_STOPS = "[\\\\\047]"
    TEMPLATE_STOPS = "[{}\"\047]"
    OPENER_OF[")"] = "("
    OPENER_OF["]"] = "["
    OPENER_OF["}"] = "{"
    split("if else for while when try return throw val var def const constraints components modules attributesSchema artifactTypes registerTransform add create register println print project platform enforcedPlatform testFixtures kotlin files fileTree gradleApi localGroovy gradleTestKit module ext extra apply configurations dependencies listOf setOf arrayOf mutableListOf require check error assert it this super null true false version group name exclude because force transitive", words, " ")
    for (position in words) NOT_A_CONFIGURATION[words[position]] = 1
    split("strictly require prefer", RICH_VERSION_PREFERENCES, " ")
}
{
    file_count++
    file_path[file_count] = $1
    file_data[file_count] = $2
}
END {
    if (failed) exit 1
    index_files()
    for (file = 1; file <= file_count; file++) {
        if (file_kind[file] == "properties") read_properties(file)
        else if (file_kind[file] == "catalog") read_catalog(file)
        else if (file_kind[file] == "script") read_script(file)
    }
    for (file = 1; file <= file_count; file++) {
        if (file_kind[file] == "script" && !file_broken[file]) walk_script(file, "definitions")
    }
    for (file = 1; file <= file_count; file++) {
        if (file_broken[file]) continue
        if (file_kind[file] == "script") walk_script(file, "report")
        else if (file_kind[file] == "catalog") report_catalog(file)
        else if (file_kind[file] == "wrapper") report_wrapper(file)
    }
    for (file = 1; file <= file_count; file++) {
        if (file_kind[file] == "lockfile") report_lockfile(file)
    }
}
function file_name_of(path) {
    sub(/.*\//, "", path)
    return path
}
function directory_prefix(path) {
    sub(/[^\/]*$/, "", path)
    return path
}
function parent_directory(directory) {
    sub(/[^\/]*\/$/, "", directory)
    return directory
}
function index_files(   file, name, directory, accessor) {
    for (file = 1; file <= file_count; file++) {
        name = file_name_of(file_path[file])
        directory = directory_prefix(file_path[file])
        file_directory[file] = directory
        file_is_kotlin[file] = (name ~ /\.kts$/)
        if (name ~ /\.gradle(\.kts)?$/) file_kind[file] = "script"
        else if (name == "gradle.properties") file_kind[file] = "properties"
        else if (name ~ /\.versions\.toml$/) file_kind[file] = "catalog"
        else if (name ~ /\.lockfile$/) file_kind[file] = "lockfile"
        else file_kind[file] = "wrapper"
        if (file_kind[file] == "script" && name ~ /^settings\.gradle(\.kts)?$/) settings_directory[directory] = 1
        else if (file_kind[file] == "script" && (directory in scripts_in_directory)) scripts_in_directory[directory] = scripts_in_directory[directory] " " file
        else if (file_kind[file] == "script") scripts_in_directory[directory] = file
        if (file_kind[file] == "catalog") {
            accessor = name
            sub(/\.versions\.toml$/, "", accessor)
            directory = parent_directory(directory)
            if (!((directory, accessor) in catalog_at)) catalog_at[directory, accessor] = file
        }
    }
}
function is_build_root(directory,   name) {
    if (directory == "" || (directory in settings_directory)) return 1
    name = directory
    sub(/\/$/, "", name)
    return file_name_of(name) == "buildSrc"
}
function skip_file(file, message) {
    print tsv_safe(file_path[file]) "\t" tsv_safe(message) > SKIPPED_FILES
    file_broken[file] = 1
}
function literal_template(text) {
    gsub(/\$/, LITERAL_DOLLAR, text)
    return text
}
function is_resolved(text) {
    return !index(text, UNRESOLVED)
}
function is_coordinate(text) {
    return text ~ /^[A-Za-z0-9_.-]+$/
}
function is_exact_gradle_version(version) {
    return version != "" && version !~ /[(),+ \t$]/ && !index(version, "[") && !index(version, "]") && is_resolved(version) && !index(version, LITERAL_DOLLAR) && version !~ /^latest\./
}
function declared_version(version,   at, preferred) {
    at = index(version, "!!")
    if (at) {
        preferred = substr(version, at + 2)
        if (is_exact_gradle_version(preferred)) return preferred
        version = substr(version, 1, at - 1)
    }
    return is_exact_gradle_version(version) ? version : ""
}
function emit_runtime(name, version) {
    SCAN_SOURCE = file_path[current_file]
    emit_node("runtime", "runtime", name, version, "", "")
}
function emit_gradle_package(group, artifact, version, direct) {
    SCAN_SOURCE = file_path[current_file]
    emit_node("package", "Maven", group ":" artifact, version, purl("maven", group "/" artifact, version), direct)
}
function report_declared_package(group, artifact, version) {
    declared_coordinates[group ":" artifact] = 1
    emit_gradle_package(group, artifact, version, "true")
    if (group ":" artifact == "org.jetbrains.kotlin:kotlin-gradle-plugin" && version != "") emit_runtime("kotlin", version)
}
function report_plugin(identifier, version) {
    if (version == "") return
    if (identifier == "org.springframework.boot") report_declared_package("org.springframework.boot", "spring-boot-gradle-plugin", version)
    else if (identifier ~ /^org\.jetbrains\.kotlin\./) emit_runtime("kotlin", version)
}
function report_java_version(version) {
    if (version ~ /^1\.[0-9]+$/) version = substr(version, 3)
    if (version ~ /^[0-9]+$/) emit_runtime("java", version)
}
function read_properties(file,   line, status, pending) {
    pending = ""
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/\r$/, "", line)
        sub(/^[ \t\f]+/, "", line)
        if (pending == "" && (line == "" || line ~ /^[#!]/)) continue
        if (ends_with_odd_backslashes(line)) {
            pending = pending substr(line, 1, length(line) - 1)
            continue
        }
        take_property(file_directory[file], pending line)
        pending = ""
    }
    close(file_data[file])
    if (pending != "") take_property(file_directory[file], pending)
    if (status < 0) skip_file(file, "cannot read the file")
}
function ends_with_odd_backslashes(text,   count) {
    count = 0
    while (count < length(text) && substr(text, length(text) - count, 1) == "\\") count++
    return count % 2 == 1
}
function take_property(directory, line,   key, value) {
    match(line, /^([^=: \t\f\\]|\\.)*/)
    key = properties_unescape(substr(line, 1, RLENGTH))
    value = substr(line, RLENGTH + 1)
    sub(/^[ \t\f]*/, "", value)
    if (substr(value, 1, 1) == "=" || substr(value, 1, 1) == ":") value = substr(value, 2)
    sub(/^[ \t\f]*/, "", value)
    if (key != "") property_template[directory, key] = literal_template(properties_unescape(value))
}
function properties_unescape(text,   result, at, character) {
    result = ""
    while ((at = index(text, "\\")) > 0) {
        character = substr(text, at + 1, 1)
        if (character == "t") character = "\t"
        else if (character == "n") character = "\n"
        else if (character == "r") character = "\r"
        else if (character == "f") character = "\f"
        result = result substr(text, 1, at - 1) character
        text = substr(text, at + 2)
    }
    return result text
}
function read_script(file,   line, status) {
    current_file = file
    first_token[file] = token_count + 1
    lexer_mode = ""
    lexer_error = ""
    lexer_line = 0
    while (lexer_error == "" && (status = (getline line < file_data[file])) > 0) {
        lexer_line++
        sub(/\r$/, "", line)
        tokenize_script_line(line)
        if (lexer_mode != "string") add_newline()
    }
    close(file_data[file])
    if (status < 0) lexer_error = "cannot read the file"
    else if (lexer_error == "" && lexer_mode == "comment") lexer_error = "unterminated comment starting on line " lexer_start_line
    else if (lexer_error == "" && lexer_mode == "string") lexer_error = "unterminated string starting on line " lexer_start_line
    last_token[file] = token_count
    if (lexer_error == "") match_brackets(file)
    if (lexer_error != "") {
        token_count = first_token[file] - 1
        last_token[file] = token_count
        skip_file(file, lexer_error)
        return
    }
    add_token("end", "", "")
}
function add_token(type, text, quote) {
    token_count++
    token_type[token_count] = type
    token_text[token_count] = text
    token_quote[token_count] = quote
}
function add_newline() {
    if (token_count >= first_token[current_file] && token_type[token_count] != "newline") add_token("newline", "", "")
}
function tokenize_script_line(rest,   character, end_at) {
    while (rest != "") {
        if (lexer_mode == "comment") {
            rest = rest_after_comment(rest)
            continue
        }
        if (lexer_mode == "string") {
            end_at = index(rest, lexer_quote)
            if (!end_at) {
                lexer_text = lexer_text rest "\n"
                return
            }
            while (substr(rest, end_at + 3, 1) == substr(lexer_quote, 1, 1)) end_at++
            add_token("string", lexer_text substr(rest, 1, end_at - 1), lexer_quote)
            rest = substr(rest, end_at + 3)
            lexer_mode = ""
            continue
        }
        if (match(rest, /^[ \t\f]+/)) {
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        character = substr(rest, 1, 1)
        if (match(rest, /^[A-Za-z_][A-Za-z0-9_]*/)) {
            add_token("word", substr(rest, 1, RLENGTH), "")
            rest = substr(rest, RLENGTH + 1)
        } else if (match(rest, /^[0-9][0-9A-Za-z_.]*/)) {
            add_token("number", substr(rest, 1, RLENGTH), "")
            rest = substr(rest, RLENGTH + 1)
        } else if (character == "\"" || character == "\047") {
            if (substr(rest, 1, 3) == character character character) {
                lexer_mode = "string"
                lexer_quote = character character character
                lexer_text = ""
                lexer_start_line = lexer_line
                rest = substr(rest, 4)
                continue
            }
            end_at = closing_quote(rest, 2, character)
            if (!end_at) {
                lexer_error = "unterminated string on line " lexer_line
                return
            }
            add_token("string", substr(rest, 2, end_at - 2), character)
            rest = substr(rest, end_at + 1)
        } else if (character == "`") {
            end_at = index(substr(rest, 2), "`")
            if (!end_at) {
                lexer_error = "unterminated backtick name on line " lexer_line
                return
            }
            add_token("word", substr(rest, 2, end_at - 1), "`")
            rest = substr(rest, end_at + 2)
        } else if (substr(rest, 1, 2) == "//") {
            return
        } else if (substr(rest, 1, 2) == "/*") {
            lexer_mode = "comment"
            comment_depth = 1
            lexer_start_line = lexer_line
            rest = substr(rest, 3)
        } else if (character == "/" && starts_slashy_string() && (end_at = closing_slash(rest))) {
            add_token("string", substr(rest, 2, end_at - 2), "/")
            rest = substr(rest, end_at + 1)
        } else {
            add_token("symbol", character, "")
            rest = substr(rest, 2)
        }
    }
}
function starts_slashy_string(   previous) {
    if (file_is_kotlin[current_file]) return 0
    if (token_count < first_token[current_file]) return 1
    previous = token_text[token_count]
    if (token_type[token_count] == "newline") return 1
    if (token_type[token_count] == "word") return previous == "return"
    return token_type[token_count] == "symbol" && index("(=,[{:!&|?;~+-*", previous) > 0
}
function closing_slash(text,   position) {
    for (position = 2; position <= length(text); position++) {
        if (substr(text, position, 1) == "\\") position++
        else if (substr(text, position, 1) == "/") return position > 2 ? position : 0
    }
    return 0
}
function rest_after_comment(rest,   found) {
    found = file_is_kotlin[current_file] ? match(rest, /\/\*|\*\//) : match(rest, /\*\//)
    if (!found) return ""
    if (substr(rest, RSTART, 2) == "/*") comment_depth++
    else if (--comment_depth == 0) lexer_mode = ""
    return substr(rest, RSTART + 2)
}
function closing_quote(text, position, quote,   character) {
    while (1) {
        if (!match(substr(text, position), quote == "\"" ? DOUBLE_QUOTE_STOPS : SINGLE_QUOTE_STOPS)) return 0
        position += RSTART - 1
        character = substr(text, position, 1)
        if (character == "\\") position += 2
        else if (character == quote) return position
        else if (substr(text, position + 1, 1) == "{") {
            position = template_end(text, position + 2)
            if (!position) return 0
            position++
        } else position++
    }
}
function template_end(text, position,   depth, character, closing) {
    depth = 1
    while (1) {
        if (!match(substr(text, position), TEMPLATE_STOPS)) return 0
        position += RSTART - 1
        character = substr(text, position, 1)
        if (character == "{") depth++
        else if (character == "}") {
            if (--depth == 0) return position
        } else {
            closing = closing_quote(text, position + 1, character)
            if (!closing) return 0
            position = closing
        }
        position++
    }
}
function match_brackets(file,   position, depth, stack, text) {
    depth = 0
    for (position = first_token[file]; position <= last_token[file]; position++) {
        if (token_type[position] != "symbol") continue
        text = token_text[position]
        if (text == "(" || text == "[" || text == "{") stack[++depth] = position
        else if (text in OPENER_OF) {
            if (depth == 0 || token_text[stack[depth]] != OPENER_OF[text]) {
                lexer_error = "unbalanced brackets"
                return
            }
            partner[stack[depth]] = position
            partner[position] = stack[depth]
            depth--
        }
    }
    if (depth > 0) lexer_error = "unbalanced brackets"
}
function is_symbol(position, text) {
    return token_type[position] == "symbol" && token_text[position] == text
}
function is_word(position, text) {
    return token_type[position] == "word" && token_text[position] == text
}
function is_assignment(position) {
    return is_symbol(position, "=") && !is_symbol(position + 1, "=")
}
function walk_script(file, phase,   position, type, text) {
    current_file = file
    block_depth = 0
    for (position = first_token[file]; position <= last_token[file]; position++) {
        type = token_type[position]
        text = token_text[position]
        if (type == "symbol" && text == "{") {
            block_name[++block_depth] = name_of_block(position)
            continue
        }
        if (type == "symbol" && text == "}") {
            block_depth--
            continue
        }
        if (phase == "report") look_for_java_version(position)
        if (type == "newline" || !starts_statement(position)) continue
        if (phase == "definitions") read_definition(position)
        else read_statement(position)
    }
}
function name_of_block(position,   previous) {
    previous = position - 1
    while (previous >= first_token[current_file] && token_type[previous] == "newline") previous--
    if (previous < first_token[current_file]) return ""
    if (is_symbol(previous, ")")) previous = partner[previous] - 1
    return chain_ending_at(previous)
}
function chain_ending_at(position,   name) {
    if (position < first_token[current_file] || token_type[position] != "word") return ""
    name = token_text[position]
    while (position - 2 >= first_token[current_file] && is_symbol(position - 1, ".") && token_type[position - 2] == "word") {
        position -= 2
        name = token_text[position] "." name
    }
    return name
}
function starts_statement(position,   previous) {
    if (position == first_token[current_file]) return 1
    previous = position - 1
    return token_type[previous] == "newline" || is_symbol(previous, ";") || is_symbol(previous, "{") || is_symbol(previous, "}")
}
function enclosing_block(   level) {
    for (level = block_depth; level >= 1; level--) {
        if (block_name[level] != "if" && block_name[level] != "else") {
            enclosing_level = level
            return block_name[level]
        }
    }
    enclosing_level = 0
    return ""
}
function last_segment(name) {
    sub(/.*\./, "", name)
    return name
}
function statement_end(start,   position, last, text) {
    last = start - 1
    for (position = start; position <= last_token[current_file]; position++) {
        if (token_type[position] == "newline") {
            if (last >= start && (is_symbol(last, ",") || is_symbol(last, "+") || is_symbol(last, "="))) continue
            break
        }
        if (token_type[position] == "symbol") {
            text = token_text[position]
            if (text == "(" || text == "[") {
                position = partner[position]
                last = position
                continue
            }
            if (text == ";" || text == ")" || text == "]" || text == "}" || text == "{") break
        }
        last = position
    }
    return last
}
function split_arguments(first, last, starts, ends,   position, count, start, text) {
    count = 0
    start = first
    for (position = first; position <= last; position++) {
        if (token_type[position] != "symbol") continue
        text = token_text[position]
        if (text == "(" || text == "[" || text == "{") position = partner[position]
        else if (text == ",") {
            starts[++count] = start
            ends[count] = position - 1
            start = position + 1
        }
    }
    starts[++count] = start
    ends[count] = last
    for (position = 1; position <= count; position++) {
        while (starts[position] <= ends[position] && token_type[starts[position]] == "newline") starts[position]++
        while (starts[position] <= ends[position] && token_type[ends[position]] == "newline") ends[position]--
    }
    return count
}
function read_definition(position,   start, word, name) {
    if (token_type[position] != "word") return
    start = position
    while (token_text[start] == "const" || token_text[start] == "private" || token_text[start] == "internal") start++
    word = token_text[start]
    if ((word == "val" || word == "var" || word == "def" || word == "String") && token_type[start + 1] == "word") {
        name = token_text[start + 1]
        position = start + 2
        if (is_symbol(position, ":")) {
            position++
            while (token_type[position] == "word" || is_symbol(position, ".") || is_symbol(position, "?")) position++
        }
        if (is_assignment(position)) define("local", name, expression_template(position + 1, statement_end(position + 1)))
        else if (is_word(position, "by") && is_word(position + 1, "extra") && is_symbol(position + 2, "(")) define("ext", name, expression_template(position + 3, partner[position + 2] - 1))
        return
    }
    if (token_type[start] == "word" && is_assignment(start + 1) && (("local" KEY_SEPARATOR current_file KEY_SEPARATOR word) in definition)) {
        define("local", word, expression_template(start + 2, statement_end(start + 2)))
        return
    }
    if (last_segment(enclosing_block()) == "ext") {
        if (token_type[start] == "word" && is_assignment(start + 1)) define("ext", token_text[start], expression_template(start + 2, statement_end(start + 2)))
        else if (is_word(start, "set") && is_symbol(start + 1, "(")) define_from_set_call(start + 1)
        return
    }
    while ((is_word(start, "project") || is_word(start, "rootProject")) && is_symbol(start + 1, ".")) start += 2
    if (!is_word(start, "ext") && !is_word(start, "extra")) return
    position = start + 1
    if (is_symbol(position, ".") && is_word(position + 1, "set") && is_symbol(position + 2, "(")) {
        define_from_set_call(position + 2)
        return
    }
    if (is_symbol(position, ".") && token_type[position + 1] == "word") {
        name = token_text[position + 1]
        position += 2
    } else if (is_symbol(position, "[") && token_type[position + 1] == "string" && is_symbol(position + 2, "]")) {
        name = plain_string(position + 1)
        position += 3
    } else return
    if (name != "" && is_assignment(position)) define("ext", name, expression_template(position + 1, statement_end(position + 1)))
}
function define_from_set_call(open,   starts, ends, count, name) {
    count = split_arguments(open + 1, partner[open] - 1, starts, ends)
    if (count != 2 || starts[1] != ends[1] || token_type[starts[1]] != "string") return
    name = plain_string(starts[1])
    if (name != "") define("ext", name, expression_template(starts[2], ends[2]))
}
function define(scope, name, template,   key) {
    key = scope KEY_SEPARATOR current_file KEY_SEPARATOR name
    if ((key in definition) && definition[key] != template) definition[key] = UNRESOLVED
    else definition[key] = template
}
function plain_string(position,   text) {
    if (token_type[position] != "string") return ""
    text = token_text[position]
    if (substr(token_quote[position], 1, 1) == "\"" && index(text, "$")) return ""
    return unescape_string(text)
}
function unescape_string(text,   result, at) {
    result = ""
    while ((at = index(text, "\\")) > 0) {
        result = result substr(text, 1, at - 1) escaped_character(substr(text, at + 1, 1))
        text = substr(text, at + 2)
    }
    return result text
}
function escaped_character(character) {
    if (character == "n") return "\n"
    if (character == "t") return "\t"
    if (character == "$") return LITERAL_DOLLAR
    return character
}
function string_template(position,   text, quote, result, rest, end_at, found) {
    text = token_text[position]
    quote = token_quote[position]
    if (substr(quote, 1, 1) == "\047") return literal_template(unescape_string(text))
    result = ""
    while (1) {
        if (quote == "\"\"\"" && file_is_kotlin[current_file]) found = match(text, /\$/)
        else found = match(text, /[\\$]/)
        if (!found) break
        result = result substr(text, 1, RSTART - 1)
        rest = substr(text, RSTART + 1)
        if (substr(text, RSTART, 1) == "\\") {
            result = result escaped_character(substr(rest, 1, 1))
            text = substr(rest, 2)
        } else if (substr(rest, 1, 1) == "{") {
            end_at = template_end(rest, 2)
            if (!end_at) return result UNRESOLVED
            result = result "${" substr(rest, 2, end_at - 2) "}"
            text = substr(rest, end_at + 1)
        } else if (file_is_kotlin[current_file] ? match(rest, /^[A-Za-z_][A-Za-z0-9_]*/) : match(rest, /^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*/)) {
            result = result "${" substr(rest, 1, RLENGTH) "}"
            text = substr(rest, RLENGTH + 1)
        } else {
            result = result LITERAL_DOLLAR
            text = rest
        }
    }
    return result text
}
function source_text(first, last,   position, result, type, previous_type) {
    result = ""
    previous_type = ""
    for (position = first; position <= last; position++) {
        type = token_type[position]
        if (type == "newline") continue
        if ((type == "word" || type == "number") && (previous_type == "word" || previous_type == "number")) result = result " "
        if (type == "string") result = result token_quote[position] token_text[position] token_quote[position]
        else result = result token_text[position]
        previous_type = type
    }
    return result
}
function expression_template(first, last,   position, term_start, result) {
    if (first > last) return UNRESOLVED
    result = ""
    term_start = first
    for (position = first; position <= last; position++) {
        if (is_symbol(position, "(") || is_symbol(position, "[")) position = partner[position]
        else if (is_symbol(position, "+")) {
            result = result term_template(term_start, position - 1)
            term_start = position + 1
        }
    }
    return result term_template(term_start, last)
}
function term_template(first, last) {
    while (first <= last && token_type[first] == "newline") first++
    while (first <= last && token_type[last] == "newline") last--
    if (first > last) return UNRESOLVED
    if (first == last && token_type[first] == "string") return string_template(first)
    if (first == last && token_type[first] == "number") return literal_template(token_text[first])
    if (token_type[first] == "word") return "${" source_text(first, last) "}"
    return UNRESOLVED
}
function value_of(first, last,   value) {
    value = expand(expression_template(first, last), current_file, 0)
    gsub(LITERAL_DOLLAR, "$", value)
    return value
}
function expand(template, file, depth,   result, start, end_at) {
    if (depth > MAX_EXPANSION_DEPTH) return UNRESOLVED
    result = ""
    while ((start = index(template, "${")) > 0) {
        end_at = template_end(template, start + 2)
        if (!end_at) return result UNRESOLVED
        result = result substr(template, 1, start - 1) resolve_reference(substr(template, start + 2, end_at - start - 2), file, depth + 1)
        if (length(result) > MAX_EXPANSION_LENGTH) return UNRESOLVED
        template = substr(template, end_at + 1)
    }
    return result template
}
function resolve_reference(text, file, depth,   inner, catalog, closing) {
    sub(/[ \t]+as[ \t]+String[?]?[ \t]*$/, "", text)
    gsub(/[ \t\n]+/, "", text)
    while (sub(/(!!|\.get\(\)|\.toString\(\)|\.toInt\(\))$/, "", text)) {}
    if (text ~ /^JavaVersion\.VERSION_[0-9_]+$/) {
        sub(/^JavaVersion\.VERSION_/, "", text)
        gsub(/_/, ".", text)
        return text
    }
    if (text ~ /^(JavaLanguageVersion\.of|JavaVersion\.toVersion)\(.*\)$/) {
        sub(/^[^(]*\(/, "", text)
        return atom_value(substr(text, 1, length(text) - 1), file, depth)
    }
    if (match(text, /^[A-Za-z_][A-Za-z0-9_]*\.versions\./)) {
        inner = substr(text, RLENGTH + 1)
        catalog = visible_catalog(file, substr(text, 1, index(text, ".") - 1))
        if (catalog) return catalog_version_by_accessor(catalog, inner)
    }
    while (sub(/^(project|rootProject|settings)\./, "", text)) {}
    if (match(text, /^(ext|extra|properties|extensions\.extraProperties)\./)) text = substr(text, RLENGTH + 1)
    else if (match(text, /^(ext|extra|properties)\[/) || match(text, /^(property|findProperty|providers\.gradleProperty|ext\.get|extra\.get)\(/)) {
        closing = (substr(text, RLENGTH, 1) == "[") ? "]" : ")"
        inner = substr(text, RLENGTH + 1)
        if (substr(inner, length(inner), 1) != closing) return UNRESOLVED
        text = quoted_name(substr(inner, 1, length(inner) - 1))
        if (text == "") return UNRESOLVED
        return lookup(text, file, depth)
    }
    if (text ~ /^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$/) return lookup(text, file, depth)
    return UNRESOLVED
}
function quoted_name(text) {
    if (text ~ /^"[A-Za-z0-9_.-]+"$/ || text ~ /^\047[A-Za-z0-9_.-]+\047$/) return substr(text, 2, length(text) - 2)
    return ""
}
function atom_value(text, file, depth) {
    if (text ~ /^"[A-Za-z0-9_.-]*"$/ || text ~ /^\047[A-Za-z0-9_.-]*\047$/) return substr(text, 2, length(text) - 2)
    if (text ~ /^[0-9]+(\.[0-9]+)?$/) return text
    return resolve_reference(text, file, depth + 1)
}
function lookup(name, file, depth,   key, directory, count, members, position, script) {
    key = "local" KEY_SEPARATOR file KEY_SEPARATOR name
    if (key in definition) return expand(definition[key], file, depth)
    key = "ext" KEY_SEPARATOR file KEY_SEPARATOR name
    if (key in definition) return expand(definition[key], file, depth)
    directory = file_directory[file]
    while (1) {
        if (directory in scripts_in_directory) {
            count = split(scripts_in_directory[directory], members, " ")
            for (position = 1; position <= count; position++) {
                script = members[position] + 0
                key = "ext" KEY_SEPARATOR script KEY_SEPARATOR name
                if (script != file && (key in definition)) return expand(definition[key], script, depth)
            }
        }
        if ((directory, name) in property_template) return expand(property_template[directory, name], file, depth)
        if (is_build_root(directory)) return UNRESOLVED
        directory = parent_directory(directory)
    }
}
function visible_catalog(file, accessor,   directory) {
    directory = file_directory[file]
    while (1) {
        if ((directory, accessor) in catalog_at) return catalog_at[directory, accessor]
        if (directory == "") return 0
        directory = parent_directory(directory)
    }
}
function read_statement(position,   context) {
    context = enclosing_block()
    if (last_segment(context) == "dependencies") read_declaration(position)
    else if (context == "plugins") read_plugin(position)
    else if (context == "imports" && enclosing_level > 1 && block_name[enclosing_level - 1] == "dependencyManagement" && is_word(position, "mavenBom")) read_configuration_arguments(position + 1)
}
function read_declaration(position,   configuration) {
    if (token_type[position] == "word") configuration = token_text[position]
    else if (token_type[position] == "string" && token_quote[position] == "\"" && is_symbol(position + 1, "(")) configuration = token_text[position]
    else return
    if (configuration !~ /^[a-z][A-Za-z0-9]*$/ || (configuration in NOT_A_CONFIGURATION)) return
    read_configuration_arguments(position + 1)
}
function read_configuration_arguments(position) {
    if (is_symbol(position, "(")) read_dependency_arguments(position + 1, partner[position] - 1)
    else if (token_type[position] == "string" || token_type[position] == "word") read_dependency_arguments(position, statement_end(position))
}
function read_dependency_arguments(first, last,   starts, ends, count, argument, field, named, field_first, field_last) {
    count = split_arguments(first, last, starts, ends)
    named = 0
    for (argument = 1; argument <= count; argument++) {
        if (token_type[starts[argument]] != "word" || !(is_symbol(starts[argument] + 1, ":") || is_assignment(starts[argument] + 1))) continue
        named = 1
        field = token_text[starts[argument]]
        field_first[field] = starts[argument] + 2
        field_last[field] = ends[argument]
    }
    if (named) {
        if (("group" in field_first) && ("name" in field_first)) report_map_dependency(field_first, field_last)
        return
    }
    for (argument = 1; argument <= count; argument++) read_dependency_argument(starts[argument], ends[argument])
}
function report_map_dependency(field_first, field_last,   group, artifact, version) {
    group = value_of(field_first["group"], field_last["group"])
    artifact = value_of(field_first["name"], field_last["name"])
    if (!is_coordinate(group) || !is_coordinate(artifact)) return
    version = ("version" in field_first) ? declared_version(value_of(field_first["version"], field_last["version"])) : ""
    report_declared_package(group, artifact, version)
}
function read_dependency_argument(first, last,   word) {
    if (first > last) return
    word = token_type[first] == "word" ? token_text[first] : ""
    if ((word == "platform" || word == "enforcedPlatform" || word == "testFixtures") && is_symbol(first + 1, "(") && partner[first + 1] == last) read_dependency_arguments(first + 2, last - 1)
    else if (word == "kotlin" && is_symbol(first + 1, "(") && partner[first + 1] == last) read_kotlin_module(first + 2, last - 1)
    else if (word != "" && is_symbol(first + 1, ".") && visible_catalog(current_file, word)) return
    else report_notation(value_of(first, last))
}
function read_kotlin_module(first, last,   starts, ends, count, module) {
    count = split_arguments(first, last, starts, ends)
    if (count > 2) return
    module = value_of(starts[1], ends[1])
    if (is_coordinate(module)) report_declared_package("org.jetbrains.kotlin", "kotlin-" module, count == 2 ? declared_version(value_of(starts[2], ends[2])) : "")
}
function report_notation(notation,   at, parts, count) {
    at = index(notation, "@")
    if (at) notation = substr(notation, 1, at - 1)
    count = split(notation, parts, ":")
    if (count < 2 || count > 4 || !is_coordinate(parts[1]) || !is_coordinate(parts[2])) return
    report_declared_package(parts[1], parts[2], count >= 3 ? declared_version(parts[3]) : "")
}
function read_plugin(position,   word, identifier, after, version_first, version_last) {
    word = token_type[position] == "word" ? token_text[position] : ""
    if ((word == "id" || word == "kotlin") && is_symbol(position + 1, "(")) {
        identifier = partner[position + 1] == position + 3 ? plain_string(position + 2) : ""
        after = partner[position + 1] + 1
    } else if (word == "id" && token_type[position + 1] == "string") {
        identifier = plain_string(position + 1)
        after = position + 2
    } else return
    if (identifier == "") return
    if (word == "kotlin") identifier = "org.jetbrains.kotlin." identifier
    if (is_word(after, "version") && is_symbol(after + 1, "(")) {
        version_first = after + 2
        version_last = partner[after + 1] - 1
    } else if (is_word(after, "version")) {
        version_first = after + 1
        version_last = plugin_version_end(version_first)
    } else if (is_symbol(after, ".") && is_word(after + 1, "version") && is_symbol(after + 2, "(")) {
        version_first = after + 3
        version_last = partner[after + 2] - 1
    } else return
    report_plugin(identifier, declared_version(value_of(version_first, version_last)))
}
function plugin_version_end(start,   last, position) {
    last = statement_end(start)
    for (position = start; position <= last; position++) {
        if (is_symbol(position, "(")) position = partner[position]
        else if (is_word(position, "apply")) return position - 1
    }
    return last
}
function look_for_java_version(position,   word, start) {
    if (token_type[position] != "word") return
    word = token_text[position]
    if (word == "JavaLanguageVersion" && is_symbol(position + 1, ".") && is_word(position + 2, "of") && is_symbol(position + 3, "(")) report_java_version(value_of(position + 4, partner[position + 3] - 1))
    else if (word == "jvmToolchain" && is_symbol(position + 1, "(")) report_java_version(value_of(position + 2, partner[position + 1] - 1))
    else if (word == "sourceCompatibility" || word == "targetCompatibility") {
        start = position + 1
        if (is_assignment(start)) start++
        else if (token_type[start] != "word" && token_type[start] != "string" && token_type[start] != "number") return
        report_java_version(value_of(start, statement_end(start)))
    }
}
function report_wrapper(file,   line, status, url, version) {
    current_file = file
    url = ""
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/\r$/, "", line)
        if (match(line, /^[ \t\f]*distributionUrl[ \t\f]*[=:][ \t\f]*/)) url = substr(line, RLENGTH + 1)
    }
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return
    }
    gsub(/\\/, "", url)
    sub(/[ \t\f]+$/, "", url)
    if (url == "") return
    version = file_name_of(url)
    if (version !~ /^gradle-[0-9][0-9A-Za-z.+-]*-(bin|all)\.zip$/) {
        skip_file(file, "distributionUrl does not name a Gradle distribution")
        return
    }
    sub(/^gradle-/, "", version)
    sub(/-(bin|all)\.zip$/, "", version)
    emit_runtime("gradle", version)
}
function report_lockfile(file,   line, status, line_number, entry, parts, legacy, problem, first_entry, position) {
    current_file = file
    legacy = file_path[file] ~ /(^|\/)gradle\/dependency-locks\/[^\/]*\.lockfile$/
    first_entry = lock_entry_count + 1
    problem = ""
    line_number = 0
    while (problem == "" && (status = (getline line < file_data[file])) > 0) {
        line_number++
        sub(/\r$/, "", line)
        if (line ~ /^[ \t]*(#.*)?$/) continue
        entry = line
        if (!legacy) {
            if (!index(entry, "=")) {
                problem = "line " line_number " is not a group:artifact:version=configurations entry"
                break
            }
            entry = substr(entry, 1, index(entry, "=") - 1)
            if (entry == "empty") continue
        }
        if (split(entry, parts, ":") != 3 || !is_coordinate(parts[1]) || !is_coordinate(parts[2]) || parts[3] !~ /^[A-Za-z0-9_.+-]+$/) {
            problem = "line " line_number " is not a group:artifact:version entry"
            break
        }
        lock_entry_count++
        lock_entry_group[lock_entry_count] = parts[1]
        lock_entry_artifact[lock_entry_count] = parts[2]
        lock_entry_version[lock_entry_count] = parts[3]
    }
    close(file_data[file])
    if (status < 0) problem = "cannot read the file"
    if (problem != "") {
        skip_file(file, problem)
        return
    }
    for (position = first_entry; position <= lock_entry_count; position++) {
        emit_gradle_package(lock_entry_group[position], lock_entry_artifact[position], lock_entry_version[position], ((lock_entry_group[position] ":" lock_entry_artifact[position]) in declared_coordinates) ? "true" : "false")
    }
}
function read_catalog(catalog,   problem) {
    problem = toml_read(catalog, file_data[catalog])
    if (problem != "") skip_file(catalog, problem)
    else index_catalog(catalog)
}
function accessor_path(alias) {
    gsub(/[-_]/, ".", alias)
    return alias
}
function index_catalog(catalog,   position, path, segments, count, kind, field, part) {
    for (position = 1; position <= toml_entry_count[catalog]; position++) {
        path = toml_entry[catalog, position]
        count = split(path, segments, KEY_SEPARATOR)
        if (count < 2) continue
        if (segments[1] == "versions") kind = "version"
        else if (segments[1] == "libraries") kind = "library"
        else if (segments[1] == "plugins") kind = "plugin"
        else continue
        field = ""
        for (part = 3; part <= count; part++) field = field (part > 3 ? "." : "") segments[part]
        if (!((catalog, kind, segments[2]) in catalog_alias_seen)) {
            catalog_alias_seen[catalog, kind, segments[2]] = 1
            catalog_alias[catalog, kind, ++catalog_alias_count[catalog, kind]] = segments[2]
            if (kind == "version") catalog_version_alias[catalog, accessor_path(segments[2])] = segments[2]
        }
        catalog_field[catalog, kind, segments[2], field] = toml_value[catalog, path]
    }
}
function catalog_named_version(catalog, alias) {
    if ((catalog, "version", alias, "") in catalog_field) return declared_version(catalog_field[catalog, "version", alias, ""])
    return rich_version(catalog, "version", alias, "")
}
function rich_version(catalog, kind, alias, prefix,   position, key) {
    for (position = 1; position <= 3; position++) {
        key = (prefix == "" ? "" : prefix ".") RICH_VERSION_PREFERENCES[position]
        if (((catalog, kind, alias, key) in catalog_field) && is_exact_gradle_version(catalog_field[catalog, kind, alias, key])) return catalog_field[catalog, kind, alias, key]
    }
    return ""
}
function catalog_entry_version(catalog, kind, alias) {
    if ((catalog, kind, alias, "version") in catalog_field) return declared_version(catalog_field[catalog, kind, alias, "version"])
    if ((catalog, kind, alias, "version.ref") in catalog_field) return catalog_named_version(catalog, catalog_field[catalog, kind, alias, "version.ref"])
    return rich_version(catalog, kind, alias, "version")
}
function catalog_version_by_accessor(catalog, path,   version) {
    path = accessor_path(path)
    if (!((catalog, path) in catalog_version_alias)) return UNRESOLVED
    version = catalog_named_version(catalog, catalog_version_alias[catalog, path])
    return version == "" ? UNRESOLVED : version
}
function report_catalog(catalog,   position, alias, version) {
    current_file = catalog
    for (position = 1; position <= catalog_alias_count[catalog, "library"]; position++) report_catalog_library(catalog, catalog_alias[catalog, "library", position])
    for (position = 1; position <= catalog_alias_count[catalog, "plugin"]; position++) report_catalog_plugin(catalog, catalog_alias[catalog, "plugin", position])
    if ((catalog, "version", "kotlin") in catalog_alias_seen) {
        version = catalog_named_version(catalog, "kotlin")
        if (version != "") emit_runtime("kotlin", version)
    }
}
function report_catalog_library(catalog, alias,   parts, count, group, artifact, version) {
    if ((catalog, "library", alias, "") in catalog_field) {
        count = split(catalog_field[catalog, "library", alias, ""], parts, ":")
        if (count < 2 || count > 3) return
        group = parts[1]
        artifact = parts[2]
        version = count == 3 ? declared_version(parts[3]) : ""
    } else {
        if ((catalog, "library", alias, "module") in catalog_field) {
            if (split(catalog_field[catalog, "library", alias, "module"], parts, ":") != 2) return
            group = parts[1]
            artifact = parts[2]
        } else {
            group = catalog_field[catalog, "library", alias, "group"]
            artifact = catalog_field[catalog, "library", alias, "name"]
        }
        version = catalog_entry_version(catalog, "library", alias)
    }
    if (is_coordinate(group) && is_coordinate(artifact)) report_declared_package(group, artifact, version)
}
function report_catalog_plugin(catalog, alias,   parts, count) {
    if ((catalog, "plugin", alias, "") in catalog_field) {
        count = split(catalog_field[catalog, "plugin", alias, ""], parts, ":")
        if (count == 2) report_plugin(parts[1], declared_version(parts[2]))
    } else if ((catalog, "plugin", alias, "id") in catalog_field) report_plugin(catalog_field[catalog, "plugin", alias, "id"], catalog_entry_version(catalog, "plugin", alias))
}
AWK
}

gradle_scan_all() {
    KASPER_SKIPPED_FILES="$2" run_graph_awk "" "$GRADLE_SCAN_PROGRAM" "$1"
}

cargo_detect() {
    lockfiles_and_unlocked_manifests '^Cargo\.lock$' '^Cargo\.toml$' '^Cargo\.lock$'
}

cargo_manifest_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
}
{
    file_count++
    file_path[file_count] = $1
    file_data[file_count] = $2
}
END {
    if (failed) exit 1
    for (file = 1; file <= file_count; file++) {
        problem = toml_read(file, file_data[file])
        if (problem != "") {
            print tsv_safe(file_path[file]) "\t" tsv_safe(problem) > SKIPPED_FILES
            continue
        }
        file_read[file] = 1
        file_directory[file] = substr(file_path[file], 1, length(file_path[file]) - length("Cargo.toml"))
        if (toml_is_type(file, "workspace", "table")) workspace_root_in[file_directory[file]] = file
    }
    for (file = 1; file <= file_count; file++) {
        if (!file_read[file]) continue
        SCAN_SOURCE = file_path[file]
        workspace_root = enclosing_workspace_root(file_directory[file])
        declare_cargo_tables(file, "")
        if (!toml_is_type(file, "target", "table")) continue
        for (position = 1; position <= toml_child_count[file, "target"]; position++) declare_cargo_tables(file, toml_join("target", toml_child[file, "target", position]))
    }
}
function enclosing_workspace_root(directory) {
    while (1) {
        if (directory in workspace_root_in) return workspace_root_in[directory]
        if (directory == "") return 0
        sub(/[^\/]*\/$/, "", directory)
    }
}
function declare_cargo_tables(file, prefix,   kinds, kind_count, position, table, entry) {
    kind_count = split("dependencies dev-dependencies build-dependencies dev_dependencies build_dependencies", kinds, " ")
    for (position = 1; position <= kind_count; position++) {
        table = toml_join(prefix, kinds[position])
        if (!toml_is_type(file, table, "table")) continue
        for (entry = 1; entry <= toml_child_count[file, table]; entry++) declare_cargo_dependency(file, table, toml_child[file, table, entry])
    }
}
function declare_cargo_dependency(file, table, key,   path, inherited) {
    path = toml_join(table, key)
    if (toml_is_type(file, path, "table") && toml_is_type(file, path KEY_SEPARATOR "workspace", "other") && toml_value[file, path KEY_SEPARATOR "workspace"] == "true") {
        inherited = toml_join("workspace" KEY_SEPARATOR "dependencies", key)
        if (workspace_root && ((workspace_root, inherited) in toml_type)) emit_cargo_declaration(workspace_root, inherited, key)
        return
    }
    emit_cargo_declaration(file, path, key)
}
function emit_cargo_declaration(file, path, key,   name, version) {
    name = key
    version = ""
    if (toml_is_type(file, path, "string")) version = exact_cargo_version(toml_value[file, path])
    else if (toml_is_type(file, path, "table")) {
        if (((file, path KEY_SEPARATOR "path") in toml_type) || ((file, path KEY_SEPARATOR "git") in toml_type) || (((file, path KEY_SEPARATOR "registry") in toml_type) && toml_string(file, path KEY_SEPARATOR "registry") != "crates-io") || ((file, path KEY_SEPARATOR "registry-index") in toml_type)) return
        if (toml_is_type(file, path KEY_SEPARATOR "package", "string")) name = toml_value[file, path KEY_SEPARATOR "package"]
        version = exact_cargo_version(toml_string(file, path KEY_SEPARATOR "version"))
    } else return
    emit_node("package", "crates.io", name, version, purl("cargo", name, version), "true")
}
function exact_cargo_version(requirement) {
    requirement = trim(requirement)
    if (substr(requirement, 1, 1) != "=") return ""
    requirement = trim(substr(requirement, 2))
    return requirement ~ /^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?(\+[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?$/ ? requirement : ""
}
AWK
}

cargo_lockfile_program() {
    cat <<'AWK'
BEGIN {
    TOML_DISCARDED_PATHS["metadata"] = 1
    TOML_DISCARD_COUNT = 1
    lock_problem = toml_read("lock", ENVIRON["KASPER_CARGO_LOCK_DATA"])
    if (lock_problem != "") fail(lock_problem)
    if ((("lock", "version") in toml_type) && !(toml_is_type("lock", "version", "other") && toml_value["lock", "version"] ~ /^[1-4]$/)) fail("unsupported Cargo.lock version " toml_value["lock", "version"])
    if (!toml_is_type("lock", "package", "table_array")) fail("no [[package]] entries")
    for (element = 1; element <= toml_child_count["lock", "package"]; element++) add_cargo_entry(toml_join("package", element), "")
    if (toml_is_type("lock", "root", "table")) add_cargo_entry("root", "project")
    emit_cargo_graph()
}
function cargo_package_key(entry) {
    return node_key("package", "crates.io", cargo_entry_name[entry], cargo_entry_version[entry])
}
function cargo_source_role(source) {
    if (source == "") return "project"
    if (source ~ /^(registry|sparse)\+/) return "package"
    return "other"
}
function add_cargo_entry(base, role,   entry, dependencies, position, element) {
    entry = ++cargo_entry_count
    cargo_entry_name[entry] = toml_string("lock", base KEY_SEPARATOR "name")
    cargo_entry_version[entry] = toml_string("lock", base KEY_SEPARATOR "version")
    cargo_entry_source[entry] = toml_string("lock", base KEY_SEPARATOR "source")
    if (role == "") role = cargo_source_role(cargo_entry_source[entry])
    if (role == "package" && (cargo_entry_name[entry] == "" || cargo_entry_version[entry] == "")) role = "other"
    cargo_entry_role[entry] = role
    cargo_entries_named[cargo_entry_name[entry]] = cargo_entries_named[cargo_entry_name[entry]] " " entry
    cargo_entry_dependency_count[entry] = 0
    dependencies = base KEY_SEPARATOR "dependencies"
    if (!toml_is_type("lock", dependencies, "array")) return
    for (position = 1; position <= toml_child_count["lock", dependencies]; position++) {
        element = toml_join(dependencies, position)
        if (toml_is_type("lock", element, "string")) cargo_entry_dependency[entry, ++cargo_entry_dependency_count[entry]] = toml_value["lock", element]
    }
}
function resolved_cargo_entry(reference,   fields, field_count, source, candidates, candidate_count, position, candidate) {
    field_count = split(reference, fields, " ")
    if (field_count < 1 || field_count > 3) return 0
    source = fields[3]
    if (field_count == 3 && source ~ /^\(.*\)$/) source = substr(source, 2, length(source) - 2)
    candidate_count = split(cargo_entries_named[fields[1]], candidates, " ")
    for (position = 1; position <= candidate_count; position++) {
        candidate = candidates[position]
        if (field_count >= 2 && cargo_entry_version[candidate] != fields[2]) continue
        if (field_count == 3 && cargo_entry_source[candidate] != source) continue
        return candidate
    }
    return 0
}
function emit_cargo_graph(   entry, position, target, key, edge, direct_is_known, direct) {
    direct_is_known = 0
    for (entry = 1; entry <= cargo_entry_count; entry++) {
        if (cargo_entry_role[entry] != "project") continue
        direct_is_known = 1
        for (position = 1; position <= cargo_entry_dependency_count[entry]; position++) {
            target = resolved_cargo_entry(cargo_entry_dependency[entry, position])
            if (target && cargo_entry_role[target] == "package") cargo_direct_key[cargo_package_key(target)] = 1
        }
    }
    for (entry = 1; entry <= cargo_entry_count; entry++) {
        if (cargo_entry_role[entry] != "package") continue
        key = cargo_package_key(entry)
        for (position = 1; position <= cargo_entry_dependency_count[entry]; position++) {
            target = resolved_cargo_entry(cargo_entry_dependency[entry, position])
            if (!target || cargo_entry_role[target] != "package") continue
            edge = key "\t" cargo_package_key(target)
            if (edge in cargo_edge_emitted) continue
            cargo_edge_emitted[edge] = 1
            printf "edge\t%s\n", edge
        }
        if (key in cargo_node_emitted) continue
        cargo_node_emitted[key] = 1
        direct = direct_is_known ? ((key in cargo_direct_key) ? "true" : "false") : ""
        emit_node("package", "crates.io", cargo_entry_name[entry], cargo_entry_version[entry], purl("cargo", cargo_entry_name[entry], cargo_entry_version[entry]), direct)
    }
}
AWK
}

cargo_scan_all() {
    local list=$1 skipped=$2 path file
    : >"$WORK_DIR/cargo-manifests"
    : >"$WORK_DIR/cargo-manifest-skipped"
    while IFS=$TAB read -r path file; do
        case $path in
            Cargo.toml | */Cargo.toml)
                printf '%s\t%s\n' "$path" "$file" >>"$WORK_DIR/cargo-manifests"
                continue
                ;;
        esac
        if KASPER_CARGO_LOCK_DATA="$file" run_graph_awk "$path" "$CARGO_LOCKFILE_PROGRAM" >"$WORK_DIR/cargo-records" 2>"$WORK_DIR/cargo.err"; then
            cat "$WORK_DIR/cargo-records"
        else
            printf '%s\t%s\n' "$path" "$(first_line_of "$WORK_DIR/cargo.err")" >>"$skipped"
        fi
    done <"$list"
    if [ -s "$WORK_DIR/cargo-manifests" ]; then
        KASPER_SKIPPED_FILES="$WORK_DIR/cargo-manifest-skipped" run_graph_awk "" "$CARGO_MANIFEST_PROGRAM" "$WORK_DIR/cargo-manifests" || return 1
    fi
    cat "$WORK_DIR/cargo-manifest-skipped" >>"$skipped"
}

composer_detect() {
    lockfiles_and_unlocked_manifests '^composer\.lock$' '^composer\.json$' '^composer\.lock$'
}

composer_inputs() {
    paths_beside_lockfiles composer.json composer.lock
}

composer_lockfile_program() {
    cat <<'AWK'
BEGIN {
    manifest_data = ENVIRON["KASPER_COMPOSER_JSON_DATA"]
    manifest_only = (ENVIRON["KASPER_COMPOSER_MANIFEST_ONLY"] == "1")
    lock_source = SCAN_SOURCE
}
function json_file_started(name) {
    reading_manifest = (manifest_data != "" && name == manifest_data)
}
function json_file_invalid(message) {
    if (!reading_manifest || manifest_only) fail(message)
    json_file_abandoned = 1
}
function json_file_finished() {
    if (reading_manifest) manifest_read = 1
    else lock_read = 1
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (reading_manifest) {
        if (role == "root" && type == "object" && (key == "require" || key == "require-dev")) return "declarations"
        if (role == "root" && type == "object" && key == "config") return "config"
        if (role == "config" && type == "object" && key == "platform") return "config_platform"
        return "ignored"
    }
    if (role == "root" && type == "array" && (key == "packages" || key == "packages-dev")) return "package_list"
    if (role == "package_list" && type == "object") return "package"
    if (role == "package" && type == "object" && (key == "require" || key == "replace" || key == "provide" || key == "dist")) return key
    if (role == "root" && type == "object" && (key == "platform" || key == "platform-overrides")) return key
    return "ignored"
}
function json_container_opened(role) {
    if (role != "package") return
    package_count++
    package_name[package_count] = ""
    package_version[package_count] = ""
    package_dist_type[package_count] = ""
    package_dist_url[package_count] = ""
    package_link_count[package_count] = 0
}
function json_key_read(role, key,   link) {
    if (role == "declarations") manifest_declared[tolower(key)] = 1
    else if (role == "require" || role == "replace" || role == "provide") {
        link = ++package_link_count[package_count]
        package_link_kind[package_count, link] = role
        package_link_name[package_count, link] = tolower(key)
    }
}
function json_scalar_read(parent, type, value,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (type != "string") return
    if (role == "package") {
        if (key == "name") package_name[package_count] = tolower(value)
        else if (key == "version") package_version[package_count] = value
    } else if (role == "dist") {
        if (key == "type") package_dist_type[package_count] = value
        else if (key == "url") package_dist_url[package_count] = value
    } else if (role == "declarations") {
        manifest_constraint[tolower(key)] = value
    } else if (key == "php") {
        if (role == "platform") lock_platform_php = value
        else if (role == "platform-overrides") lock_platform_override_php = value
        else if (role == "config_platform") manifest_platform_php = value
    }
}
function is_composer_dev_version(version) {
    version = tolower(version)
    sub(/\+.*$/, "", version)
    return version ~ /^dev-/ || version ~ /dev$/
}
function is_local_composer_url(url) {
    return tolower(url) ~ /^(file:\/\/|\/|\/?[a-z]:[\\\/]|\.\.[\\\/]|[a-z0-9_.-]+[\\\/])/
}
function composer_package_role(position,   dist_type) {
    if (package_name[position] == "" || package_version[position] == "") return "other"
    dist_type = package_dist_type[position]
    if (dist_type == "path") return "project"
    if (is_local_composer_url(package_dist_url[position])) return "other"
    if (is_composer_dev_version(package_version[position])) return "other"
    return "package"
}
function composer_package_key(position) {
    return node_key("package", "Packagist", package_name[position], package_exact_version[position])
}
function resolve_composer_requirement(name) {
    resolved_count = 0
    if (!index(name, "/")) return 0
    if (name in package_named) {
        if (package_role[package_named[name]] == "package") resolved_position[++resolved_count] = package_named[name]
        return resolved_count
    }
    if (name in package_providers) resolved_count = split(substr(package_providers[name], 2), resolved_position, " ")
    return resolved_count
}
function exact_php_version(version) {
    version = trim(version)
    sub(/^v/, "", version)
    return version ~ /^[0-9]+(\.[0-9]+)*$/ ? version : ""
}
function exact_composer_constraint_version(constraint,   flag_at) {
    constraint = trim(constraint)
    flag_at = index(constraint, "@")
    if (flag_at && tolower(substr(constraint, flag_at + 1)) ~ /^(stable|rc|beta|alpha|dev)$/) constraint = trim(substr(constraint, 1, flag_at - 1))
    if (substr(constraint, 1, 2) == "==") constraint = trim(substr(constraint, 3))
    else if (substr(constraint, 1, 1) == "=") constraint = trim(substr(constraint, 2))
    if (constraint ~ /^[vV][0-9]/) constraint = substr(constraint, 2)
    if (tolower(constraint) !~ /^[0-9]+(\.[0-9]+)?(\.[0-9]+)?(\.[0-9]+)?([._-]?(stable|beta|b|rc|alpha|a|patch|pl|p)([.-]?[0-9]+)*)?$/) return ""
    return constraint
}
function emit_composer_declarations(   name, names, name_count, position, version) {
    for (name in manifest_declared) {
        if (index(name, "/")) names[++name_count] = name
    }
    for (position = 1; position <= name_count; position++) {
        name = names[position]
        version = exact_composer_constraint_version(manifest_constraint[name])
        emit_node("package", "Packagist", name, version, purl("composer", name, version), "true")
    }
    if (exact_php_version(manifest_platform_php) != "") emit_runtime_version("php", exact_php_version(manifest_platform_php))
}
function json_input_finished(   position, link, name, target, key, edge, direct) {
    if (manifest_only && manifest_read) {
        emit_composer_declarations()
        return
    }
    if (!lock_read) fail("invalid JSON: unexpected end of input")
    for (position = 1; position <= package_count; position++) {
        package_role[position] = composer_package_role(position)
        package_exact_version[position] = package_version[position]
        if (package_exact_version[position] ~ /^[vV][0-9]/) package_exact_version[position] = substr(package_exact_version[position], 2)
        if (package_name[position] != "" && !(package_name[position] in package_named)) package_named[package_name[position]] = position
    }
    for (position = 1; position <= package_count; position++) {
        if (package_role[position] != "package") continue
        for (link = 1; link <= package_link_count[position]; link++) {
            if (package_link_kind[position, link] == "require") continue
            name = package_link_name[position, link]
            if (!(name in package_providers)) package_providers[name] = ""
            if (index(package_providers[name] " ", " " position " ")) continue
            package_providers[name] = package_providers[name] " " position
        }
    }
    if (manifest_read) {
        for (name in manifest_declared) {
            for (target = resolve_composer_requirement(name); target > 0; target--) composer_direct_key[composer_package_key(resolved_position[target])] = 1
        }
        for (position = 1; position <= package_count; position++) {
            if (package_role[position] != "project") continue
            for (link = 1; link <= package_link_count[position]; link++) {
                if (package_link_kind[position, link] != "require") continue
                for (target = resolve_composer_requirement(package_link_name[position, link]); target > 0; target--) composer_direct_key[composer_package_key(resolved_position[target])] = 1
            }
        }
    }
    for (position = 1; position <= package_count; position++) {
        if (package_role[position] != "package") continue
        key = composer_package_key(position)
        for (link = 1; link <= package_link_count[position]; link++) {
            if (package_link_kind[position, link] != "require") continue
            for (target = resolve_composer_requirement(package_link_name[position, link]); target > 0; target--) {
                if (resolved_position[target] == position) continue
                edge = key "\t" composer_package_key(resolved_position[target])
                if (edge in composer_edge_emitted) continue
                composer_edge_emitted[edge] = 1
                printf "edge\t%s\n", edge
            }
        }
        if (key in composer_node_emitted) continue
        composer_node_emitted[key] = 1
        direct = manifest_read ? ((key in composer_direct_key) ? "true" : "false") : ""
        emit_node("package", "Packagist", package_name[position], package_exact_version[position], purl("composer", package_name[position], package_exact_version[position]), direct)
    }
    if (exact_php_version(lock_platform_override_php) != "") emit_runtime_version("php", exact_php_version(lock_platform_override_php))
    else if (manifest_read && exact_php_version(manifest_platform_php) != "") {
        SCAN_SOURCE = ENVIRON["KASPER_COMPOSER_JSON_PATH"]
        emit_runtime_version("php", exact_php_version(manifest_platform_php))
        SCAN_SOURCE = lock_source
    } else if (exact_php_version(lock_platform_php) != "") emit_runtime_version("php", exact_php_version(lock_platform_php))
}
AWK
}

composer_scan() {
    local directory
    case $1 in
        composer.json | */composer.json)
            KASPER_COMPOSER_MANIFEST_ONLY=1 KASPER_COMPOSER_JSON_DATA="$2" run_graph_awk "$1" "$COMPOSER_LOCKFILE_PROGRAM" "$2"
            return
            ;;
    esac
    directory=$(directory_prefix_of "$1")
    collect_selected_inputs "$directory" composer.json
    if [ "${#SELECTED_INPUT_FILES[@]}" -gt 0 ]; then
        KASPER_COMPOSER_JSON_PATH="${directory}composer.json" KASPER_COMPOSER_JSON_DATA="${SELECTED_INPUT_FILES[0]}" \
            run_graph_awk "$1" "$COMPOSER_LOCKFILE_PROGRAM" "${SELECTED_INPUT_FILES[0]}" "$2"
    else
        run_graph_awk "$1" "$COMPOSER_LOCKFILE_PROGRAM" "$2"
    fi
}

bundler_detect() {
    lockfiles_and_unlocked_manifests '^(Gemfile\.lock|gems\.locked)$' '^(Gemfile|gems\.rb|.+\.gemspec)$' '^(Gemfile\.lock|gems\.locked)$'
}

bundler_manifest_program() {
    cat <<'AWK'
BEGIN {
    gemspec_mode = (ENVIRON["KASPER_GEM_MANIFEST_KIND"] == "gemspec")
    split("git github gitlab bitbucket path", local_option_names, " ")
    for (position in local_option_names) local_option[local_option_names[position]] = 1
    token_count = 0
}
{
    sub(/\r$/, "")
    if (in_block_comment) {
        if ($0 ~ /^=end([ \t]|$)/) in_block_comment = 0
        next
    }
    if ($0 ~ /^=begin([ \t]|$)/) {
        in_block_comment = 1
        next
    }
    tokenize_ruby_line($0)
    if (!statement_continues()) finish_ruby_statement()
}
END {
    if (failed) exit 1
    finish_ruby_statement()
    emit_gem_declarations()
}
function add_ruby_token(type, text) {
    token_type[++token_count] = type
    token_text[token_count] = text
}
function statement_continues(   last) {
    if (!token_count) return 0
    if (bracket_depth > 0) return 1
    last = token_text[token_count]
    return token_type[token_count] == "op" && (last == "," || last == "\\" || last == "(" || last == "[" || last == "=>" || last == ".")
}
function closing_delimiter(opening) {
    if (opening == "<") return ">"
    if (opening == "{") return "}"
    if (opening == "(") return ")"
    if (opening == "[") return "]"
    return opening
}
function tokenize_ruby_line(rest,   character, end_at, text, closing, escaped, dynamic) {
    while (rest != "") {
        if (match(rest, /^[ \t]+/)) {
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        character = substr(rest, 1, 1)
        if (character == "#") break
        if (character == "\047" || character == "\"" || (character == "%" && substr(rest, 2, 1) ~ /[qQ]/ && substr(rest, 3, 1) ~ /[<{(\[|!\/]/)) {
            dynamic = 0
            if (character == "%") {
                dynamic = (substr(rest, 2, 1) == "Q")
                closing = closing_delimiter(substr(rest, 3, 1))
                rest = substr(rest, 4)
            } else {
                dynamic = (character == "\"")
                closing = character
                rest = substr(rest, 2)
            }
            text = ""
            escaped = 0
            end_at = 0
            while (rest != "") {
                character = substr(rest, 1, 1)
                rest = substr(rest, 2)
                if (escaped) {
                    text = text character
                    escaped = 0
                } else if (character == "\\") escaped = 1
                else if (character == closing) {
                    end_at = 1
                    break
                } else text = text character
            }
            if (!end_at || (dynamic && index(text, "#{"))) {
                add_ruby_token("dynamic", text)
                if (!end_at) break
            } else add_ruby_token("string", text)
            continue
        }
        if (match(rest, /^:[A-Za-z_][A-Za-z0-9_]*[?!]?/)) {
            add_ruby_token("symbol", substr(rest, 2, RLENGTH - 1))
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        if (match(rest, /^[A-Za-z_][A-Za-z0-9_]*[?!]?:/) && substr(rest, RLENGTH + 1, 1) != ":") {
            add_ruby_token("label", substr(rest, 1, RLENGTH - 1))
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        if (match(rest, /^[A-Za-z_][A-Za-z0-9_]*[?!]?/)) {
            add_ruby_token("word", substr(rest, 1, RLENGTH))
            rest = substr(rest, RLENGTH + 1)
            continue
        }
        if (substr(rest, 1, 2) == "=>" || substr(rest, 1, 2) == "->" || substr(rest, 1, 2) == "::") {
            add_ruby_token("op", substr(rest, 1, 2))
            rest = substr(rest, 3)
            continue
        }
        if (character == ";") {
            finish_ruby_statement()
            rest = substr(rest, 2)
            continue
        }
        if (index("([{", character)) bracket_depth++
        else if (index(")]}", character) && bracket_depth > 0) bracket_depth--
        add_ruby_token("op", character)
        rest = substr(rest, 2)
    }
}
function finish_ruby_statement(   position) {
    if (token_count) {
        if (gemspec_mode) read_gemspec_statement()
        else read_gemfile_statement()
    }
    token_count = 0
    bracket_depth = 0
}
function is_public_gem_source(type, text) {
    if (type == "symbol") return text == "rubygems"
    if (type != "string") return 0
    return text == "rubygems" || tolower(text) ~ /^https?:\/\/(www\.)?rubygems\.org\/?$/
}
function is_ruby_op(position, text) {
    return position <= token_count && token_type[position] == "op" && token_text[position] == text
}
function first_argument_position() {
    return is_ruby_op(2, "(") ? 3 : 2
}
function inside_block_of_kind(kind,   level) {
    for (level = 1; level <= block_depth; level++) {
        if (block_kind[level] == kind) return 1
    }
    return 0
}
function opens_do_block(   position) {
    for (position = 1; position <= token_count; position++) {
        if (token_type[position] == "word" && token_text[position] == "do") return 1
    }
    return 0
}
function track_ruby_blocks(head, kind,   position) {
    if (head ~ /^(if|unless|case|while|until|begin|def|class|module|for)$/) block_kind[++block_depth] = "neutral"
    for (position = 1; position <= token_count; position++) {
        if (token_type[position] != "word") continue
        if (token_text[position] == "do") block_kind[++block_depth] = kind
        else if (token_text[position] == "end" && block_depth > 0) block_depth--
    }
}
function read_gemfile_statement(   head, kind, position) {
    head = (token_type[1] == "word") ? token_text[1] : ""
    kind = "neutral"
    position = first_argument_position()
    if (head == "source") {
        kind = is_public_gem_source(token_type[position], token_text[position]) ? "public_source" : "private_source"
        if (!opens_do_block()) {
            global_source_count++
            if (kind == "public_source") global_source_is_public = 1
        }
    } else if (head in local_option) kind = "local_source"
    else if (head == "git_source" && token_type[position] == "symbol") local_option[token_text[position]] = 1
    else if (!inside_block_of_kind("private_source") && !inside_block_of_kind("local_source")) {
        if (head == "gem") read_gem_call(position)
        else if (head == "ruby") read_ruby_call(position)
    }
    track_ruby_blocks(head, kind)
}
function is_option_key(position) {
    return token_type[position] == "label" || ((token_type[position] == "symbol" || token_type[position] == "string") && is_ruby_op(position + 1, "=>"))
}
function option_value_position(position) {
    if (token_type[position] == "label") return position + 1
    return position + 2
}
function after_freeze(position) {
    if (is_ruby_op(position, ".") && token_type[position + 1] == "word" && token_text[position + 1] == "freeze") return position + 2
    return position
}
function read_requirements(position) {
    requirement_count = 0
    requirements_are_literal = 1
    while (position <= token_count) {
        if (is_option_key(position)) return position
        if (token_type[position] == "string") {
            requirement[++requirement_count] = token_text[position]
            position = after_freeze(position + 1)
        } else if (is_ruby_op(position, "[")) {
            position++
            while (!is_ruby_op(position, "]")) {
                if (token_type[position] != "string") {
                    requirements_are_literal = 0
                    return position
                }
                requirement[++requirement_count] = token_text[position]
                position = after_freeze(position + 1)
                if (is_ruby_op(position, ",")) position++
            }
            position++
        } else {
            requirements_are_literal = 0
            return position
        }
        if (!is_ruby_op(position, ",")) return position
        position++
    }
    return position
}
function exact_gem_requirement_version(   text) {
    if (!requirements_are_literal || requirement_count != 1) return ""
    text = trim(requirement[1])
    if (substr(text, 1, 1) == "=") text = trim(substr(text, 2))
    return text ~ /^[0-9]+(\.[0-9a-zA-Z]+)*(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?$/ ? text : ""
}
function read_gem_name(position) {
    if (token_type[position] != "string" || token_text[position] !~ /^[A-Za-z0-9._-]+$/) return ""
    return token_text[position]
}
function arguments_after_name(position) {
    position = after_freeze(position + 1)
    if (is_ruby_op(position, ",")) return read_requirements(position + 1)
    requirement_count = 0
    requirements_are_literal = 1
    return position
}
function read_gem_call(position,   name, version, scan, key, value_at, public_source) {
    name = read_gem_name(position)
    if (name == "") return
    scan = arguments_after_name(position)
    version = exact_gem_requirement_version()
    public_source = inside_block_of_kind("public_source")
    for (; scan <= token_count; scan++) {
        if (!is_option_key(scan)) continue
        key = token_text[scan]
        value_at = option_value_position(scan)
        if (key in local_option) return
        if (key == "source") {
            if (!is_public_gem_source(token_type[value_at], token_text[value_at])) return
            public_source = 1
        }
    }
    remember_declared_gem(name, version, public_source)
}
function remember_declared_gem(name, version, public_source) {
    declared_gem_count++
    declared_gem_name[declared_gem_count] = name
    declared_gem_version[declared_gem_count] = version
    declared_gem_public[declared_gem_count] = public_source
}
function read_ruby_call(position,   scan, value_at) {
    if (token_type[position] != "string") return
    scan = read_requirements(position)
    for (; scan <= token_count; scan++) {
        if (!is_option_key(scan)) continue
        value_at = option_value_position(scan)
        if (token_text[scan] == "engine" && !(token_type[value_at] == "string" && token_text[value_at] == "ruby")) return
    }
    ruby_runtime_version = exact_gem_requirement_version()
}
function read_gemspec_statement(   position, name) {
    for (position = 2; position <= token_count; position++) {
        if (token_type[position] != "word" || !is_ruby_op(position - 1, ".") || token_text[position] !~ /^add_(runtime_|development_)?dependency$/) continue
        name = read_gem_name(position + (is_ruby_op(position + 1, "(") ? 2 : 1))
        if (name == "") continue
        arguments_after_name(position + (is_ruby_op(position + 1, "(") ? 2 : 1))
        remember_declared_gem(name, exact_gem_requirement_version(), 1)
    }
}
function emit_gem_declarations(   position, key, global_is_public) {
    global_is_public = !global_source_count || global_source_is_public
    for (position = 1; position <= declared_gem_count; position++) {
        if (!declared_gem_public[position] && !global_is_public) continue
        key = declared_gem_name[position] "\037" declared_gem_version[position]
        if (key in gem_emitted) continue
        gem_emitted[key] = 1
        emit_node("package", "RubyGems", declared_gem_name[position], declared_gem_version[position], purl("gem", declared_gem_name[position], declared_gem_version[position]), "true")
    }
    if (ruby_runtime_version != "") emit_runtime_version("ruby", ruby_runtime_version)
}
AWK
}

bundler_lockfile_program() {
    cat <<'AWK'
BEGIN {
    section = ""
}
{
    sub(/\r$/, "")
    if (index($0, "<<<<<<<") || index($0, "=======") || index($0, ">>>>>>>") || index($0, "|||||||")) fail("the lockfile contains merge conflict markers")
}
$0 == "" {
    next
}
$0 == "GEM" || $0 == "GIT" || $0 == "PATH" || $0 == "PLUGIN SOURCE" {
    section = "source"
    source_type = $0
    source_remote_count = 0
    source_has_public_remote = 0
    source_specs_started = 0
    current_spec = 0
    lockfile_sections++
    next
}
$0 == "DEPENDENCIES" {
    section = "dependencies"
    dependencies_listed = 1
    lockfile_sections++
    next
}
$0 == "RUBY VERSION" {
    section = "ruby"
    next
}
/^[^ \t]/ {
    section = ""
    next
}
section == "source" {
    read_source_line($0)
    next
}
section == "dependencies" && /^  [^ ]/ {
    split_gem_line(substr($0, 3))
    sub(/!$/, "", gem_line_name)
    direct_gem_name[gem_line_name] = 1
    next
}
section == "ruby" {
    ruby_version_line = trim($0)
    next
}
END {
    if (failed) exit 1
    if (!lockfile_sections) fail("not a Gemfile.lock: no GEM, GIT, PATH or DEPENDENCIES section")
    emit_bundler_graph()
    emit_ruby_version()
}
function read_source_line(line,   option_value) {
    if (line == "  specs:") {
        source_specs_started = 1
        source_is_public = (source_type == "GEM" && (source_remote_count == 0 || source_has_public_remote))
        return
    }
    if (!source_specs_started && match(line, /^  [A-Za-z]+: /)) {
        if (substr(line, 3, RLENGTH - 4) != "remote") return
        option_value = substr(line, RLENGTH + 1)
        source_remote_count++
        if (tolower(option_value) ~ /^https?:\/\/(www\.)?rubygems\.org\/?$/) source_has_public_remote = 1
        return
    }
    if (!source_specs_started) return
    if (line ~ /^    [^ ]/) {
        current_spec = 0
        split_gem_line(substr(line, 5))
        if (!source_is_public || gem_line_name == "" || gem_line_version == "") return
        current_spec = ++spec_count
        spec_name[current_spec] = gem_line_name
        spec_version[current_spec] = gem_line_version
        spec_dependency_count[current_spec] = 0
        if (!((gem_line_name, gem_line_version) in spec_named)) {
            spec_named[gem_line_name, gem_line_version] = current_spec
            gem_versions[gem_line_name] = gem_versions[gem_line_name] " " current_spec
        }
    } else if (line ~ /^      [^ ]/ && current_spec) {
        split_gem_line(substr(line, 7))
        spec_dependency[current_spec, ++spec_dependency_count[current_spec]] = gem_line_name
    }
}
function split_gem_line(text,   open_at, inner, dash_at) {
    gem_line_name = text
    gem_line_version = ""
    open_at = index(text, " (")
    if (!open_at) return
    if (substr(text, length(text), 1) != ")") {
        if (substr(text, length(text) - 1) != ")!") return
        text = substr(text, 1, length(text) - 1)
    }
    gem_line_name = substr(text, 1, open_at - 1)
    inner = substr(text, open_at + 2, length(text) - open_at - 2)
    dash_at = index(inner, "-")
    gem_line_version = dash_at ? substr(inner, 1, dash_at - 1) : inner
}
function bundler_gem_key(spec) {
    return node_key("package", "RubyGems", spec_name[spec], spec_version[spec])
}
function emit_bundler_graph(   spec, key, position, targets, target_count, target, edge, direct) {
    for (spec = 1; spec <= spec_count; spec++) {
        key = bundler_gem_key(spec)
        for (position = 1; position <= spec_dependency_count[spec]; position++) {
            target_count = split(gem_versions[spec_dependency[spec, position]], targets, " ")
            for (target = 1; target <= target_count; target++) {
                edge = key "\t" bundler_gem_key(targets[target])
                if (targets[target] == spec || (edge in bundler_edge_emitted)) continue
                bundler_edge_emitted[edge] = 1
                printf "edge\t%s\n", edge
            }
        }
        if (key in bundler_node_emitted) continue
        bundler_node_emitted[key] = 1
        direct = dependencies_listed ? ((spec_name[spec] in direct_gem_name) ? "true" : "false") : ""
        emit_node("package", "RubyGems", spec_name[spec], spec_version[spec], purl("gem", spec_name[spec], spec_version[spec]), direct)
    }
}
function emit_ruby_version(   version) {
    if (ruby_version_line !~ /^ruby [0-9]+(\.[0-9]+)*(p[0-9]+)?$/) return
    version = substr(ruby_version_line, 6)
    sub(/p[0-9]+$/, "", version)
    emit_runtime_version("ruby", version)
}
AWK
}

bundler_scan() {
    case $1 in
        *.gemspec)
            KASPER_GEM_MANIFEST_KIND=gemspec run_graph_awk "$1" "$BUNDLER_MANIFEST_PROGRAM" "$2"
            ;;
        Gemfile | */Gemfile | gems.rb | */gems.rb)
            KASPER_GEM_MANIFEST_KIND=gemfile run_graph_awk "$1" "$BUNDLER_MANIFEST_PROGRAM" "$2"
            ;;
        *) run_graph_awk "$1" "$BUNDLER_LOCKFILE_PROGRAM" "$2" ;;
    esac
}

nuget_detect() {
    awk '
        {
            segment_count = split($0, segments, "/")
            name = segments[segment_count]
            for (position = 1; position < segment_count; position++) {
                if (segments[position] == "obj" || segments[position] == "bin") next
            }
            if (name ~ /.\.(csproj|fsproj|vbproj)$/ || name == "packages.config") has_project = 1
            if (name ~ /.\.(csproj|fsproj|vbproj)$/ || name ~ /^(packages\.config|packages(\..+)?\.lock\.json|global\.json|Directory\.Build\.props|Directory\.Build\.targets|Directory\.Packages\.props)$/) candidate[++candidate_count] = $0
        }
        END {
            if (!has_project) exit
            for (position = 1; position <= candidate_count; position++) print candidate[position]
        }
    '
}

nuget_package_library() {
    cat <<'AWK'
function nuget_package_key(id, version) {
    return node_key("package", "NuGet", id, version)
}
function emit_nuget_package(id, version, direct) {
    emit_node("package", "NuGet", id, version, purl("nuget", id, version), direct)
}
function file_directory(path) {
    if (!index(path, "/")) return ""
    sub(/[^\/]*$/, "", path)
    return path
}
function file_base_name(path) {
    sub(/.*\//, "", path)
    return path
}
AWK
}

nuget_lockfile_program() {
    cat <<'AWK'
BEGIN {
    JSONC = 1
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
    json_file_list = ENVIRON["KASPER_NUGET_JSON_LIST"]
    RS = "\n"
    while ((getline json_file_entry < json_file_list) > 0) {
        split(json_file_entry, json_file_fields, "\t")
        json_file_path[json_file_fields[2]] = json_file_fields[1]
    }
    close(json_file_list)
    RS = ","
}
function json_file_started(name) {
    SCAN_SOURCE = json_file_path[name]
    reading_global_json = (file_base_name(SCAN_SOURCE) == "global.json")
    lock_format_version = ""
    sdk_version = ""
    lock_entry_count = 0
    split("", lock_entry_with_id)
}
function json_file_invalid(message) {
    print tsv_safe(SCAN_SOURCE) "\t" tsv_safe(message) > SKIPPED_FILES
    json_file_abandoned = 1
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (reading_global_json) {
        if (role == "root" && type == "object" && key == "sdk") return "sdk"
        return "ignored"
    }
    if (role == "root" && type == "object" && key == "dependencies") return "frameworks"
    if (role == "frameworks" && type == "object") return "framework"
    if (role == "framework" && type == "object") return "package"
    if (role == "package" && type == "object" && key == "dependencies") return "package_dependencies"
    return "ignored"
}
function json_container_opened(role,   entry) {
    if (role == "framework") lock_framework = container_key[depth - 1]
    else if (role == "package") {
        entry = ++lock_entry_count
        lock_entry_framework[entry] = lock_framework
        lock_entry_id[entry] = container_key[depth - 1]
        lock_entry_type[entry] = ""
        lock_entry_resolved[entry] = ""
        lock_entry_dependency_count[entry] = 0
        if (!((lock_framework, tolower(lock_entry_id[entry])) in lock_entry_with_id)) lock_entry_with_id[lock_framework, tolower(lock_entry_id[entry])] = entry
    }
}
function json_key_read(role, key) {
    if (role == "package_dependencies") lock_entry_dependency[lock_entry_count, ++lock_entry_dependency_count[lock_entry_count]] = key
}
function json_scalar_read(parent, type, value,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (role == "root" && key == "version") lock_format_version = value
    else if (role == "sdk" && key == "version" && type == "string") sdk_version = value
    else if (role == "package" && type == "string") {
        if (key == "type") lock_entry_type[lock_entry_count] = value
        else if (key == "resolved") lock_entry_resolved[lock_entry_count] = value
    }
}
function is_lock_package(entry) {
    return lock_entry_type[entry] != "Project" && lock_entry_id[entry] != "" && lock_entry_resolved[entry] != ""
}
function lock_entry_key(entry) {
    return nuget_package_key(lock_entry_id[entry], lock_entry_resolved[entry])
}
function json_file_finished(   entry, key, position, target, edge) {
    if (reading_global_json) {
        emit_runtime_version("dotnet", sdk_version)
        return
    }
    if (lock_format_version != "1" && lock_format_version != "2") {
        print tsv_safe(SCAN_SOURCE) "\t" tsv_safe("unsupported packages.lock.json version " lock_format_version) > SKIPPED_FILES
        return
    }
    split("", lock_direct_key)
    split("", lock_node_emitted)
    split("", lock_edge_emitted)
    for (entry = 1; entry <= lock_entry_count; entry++) {
        if (is_lock_package(entry) && lock_entry_type[entry] == "Direct") lock_direct_key[lock_entry_key(entry)] = 1
    }
    for (entry = 1; entry <= lock_entry_count; entry++) {
        if (!is_lock_package(entry)) continue
        key = lock_entry_key(entry)
        for (position = 1; position <= lock_entry_dependency_count[entry]; position++) {
            if (!((lock_entry_framework[entry], tolower(lock_entry_dependency[entry, position])) in lock_entry_with_id)) continue
            target = lock_entry_with_id[lock_entry_framework[entry], tolower(lock_entry_dependency[entry, position])]
            if (!is_lock_package(target) || lock_entry_key(target) == key) continue
            edge = key "\t" lock_entry_key(target)
            if (edge in lock_edge_emitted) continue
            lock_edge_emitted[edge] = 1
            printf "edge\t%s\n", edge
        }
        if (key in lock_node_emitted) continue
        lock_node_emitted[key] = 1
        emit_nuget_package(lock_entry_id[entry], lock_entry_resolved[entry], (key in lock_direct_key) ? "true" : "false")
    }
}
function json_input_finished() {
}
AWK
}

nuget_project_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
    lockfile_list = ENVIRON["KASPER_NUGET_JSON_LIST"]
    while ((getline lockfile_entry < lockfile_list) > 0) {
        split(lockfile_entry, lockfile_fields, "\t")
        if (file_base_name(lockfile_fields[1]) ~ /^packages(\..+)?\.lock\.json$/) directory_with_lockfile[file_directory(lockfile_fields[1])] = 1
    }
    close(lockfile_list)
    MAX_IMPORT_DEPTH = 32
    MAX_EXPANSION_LENGTH = 4096
}
{
    read_msbuild_file($1, $2)
}
END {
    if (failed) exit 1
    for (file = 1; file <= file_count; file++) {
        if (file_broken[file]) continue
        if (file_kind[file] == "project") report_project(file)
        else if (file_kind[file] == "packages_config") report_packages_config(file)
    }
}
function read_msbuild_file(path, data,   name, problem) {
    file = ++file_count
    file_path[file] = path
    file_with_path[path] = file
    name = file_base_name(path)
    if (name ~ /\.(csproj|fsproj|vbproj)$/) file_kind[file] = "project"
    else if (name == "packages.config") file_kind[file] = "packages_config"
    else file_kind[file] = "import"
    file_event_count[file] = 0
    problem = read_xml_file(data)
    if (problem == "" && file_kind[file] != "packages_config" && root_element_name != "Project") problem = "not an MSBuild project: the root element is not <Project>"
    if (problem == "" && file_kind[file] == "packages_config" && root_element_name != "packages") problem = "not a packages.config: the root element is not <packages>"
    if (problem != "") {
        file_broken[file] = 1
        print tsv_safe(path) "\t" tsv_safe(problem) > SKIPPED_FILES
    }
}
function start_element(path,   condition) {
    if (depth == 1) {
        root_element_name = element_name[1]
        element_evaluated[1] = 1
        element_condition[1] = ""
        return
    }
    element_evaluated[depth] = 0
    element_condition[depth] = element_condition[depth - 1]
    condition = xml_attribute(element_attributes[depth], "Condition")
    if (xml_attribute_found && trim(condition) != "") element_condition[depth] = element_condition[depth] "\034" condition
    if (element_name[depth] == "Otherwise") element_condition[depth] = element_condition[depth] "\034" "@unknown@"
    if (!element_evaluated[depth - 1]) return
    if (element_name[depth - 1] == "Project" || element_name[depth - 1] == "When" || element_name[depth - 1] == "Otherwise") {
        element_evaluated[depth] = (element_name[depth] ~ /^(PropertyGroup|ItemGroup|ImportGroup|Choose|Import|package)$/)
    } else if (element_name[depth - 1] == "Choose") element_evaluated[depth] = (element_name[depth] == "When" || element_name[depth] == "Otherwise")
    else if (element_name[depth - 1] == "ImportGroup") element_evaluated[depth] = (element_name[depth] == "Import")
    else if (element_name[depth - 1] == "PropertyGroup") element_evaluated[depth] = 1
    else if (element_name[depth - 1] == "ItemGroup") {
        element_evaluated[depth] = 1
        start_item(element_attributes[depth])
    } else if (depth > 2 && element_name[depth - 2] == "ItemGroup" && element_evaluated[depth - 1]) {
        element_evaluated[depth] = 0
        item_metadata_condition = (element_condition[depth] != element_condition[depth - 1])
    }
}
function start_item(attributes,   value) {
    parsed_item_operation = ""
    parsed_item_specification = ""
    value = xml_attribute(attributes, "Include")
    if (xml_attribute_found) {
        parsed_item_operation = "include"
        parsed_item_specification = value
    } else {
        value = xml_attribute(attributes, "Update")
        if (xml_attribute_found) {
            parsed_item_operation = "update"
            parsed_item_specification = value
        } else {
            value = xml_attribute(attributes, "Remove")
            if (xml_attribute_found) {
                parsed_item_operation = "remove"
                parsed_item_specification = value
            }
        }
    }
    parsed_item_version = xml_attribute(attributes, "Version")
    parsed_item_has_version = xml_attribute_found
    parsed_item_version_override = xml_attribute(attributes, "VersionOverride")
    parsed_item_has_version_override = xml_attribute_found
}
function end_element(path, text,   metadata) {
    if (depth == 1) return
    if (file_kind[file] == "packages_config") {
        if (depth == 2 && element_name[2] == "package") add_event("package", xml_attribute(element_attributes[2], "id"), xml_attribute(element_attributes[2], "version"))
        return
    }
    if (depth > 2 && element_name[depth - 2] == "ItemGroup" && element_evaluated[depth - 2] && element_evaluated[depth - 1]) {
        metadata = tolower(element_name[depth])
        if (metadata == "version") {
            parsed_item_version = item_metadata_condition ? "$(@unknown@)" : text
            parsed_item_has_version = 1
        } else if (metadata == "versionoverride") {
            parsed_item_version_override = item_metadata_condition ? "$(@unknown@)" : text
            parsed_item_has_version_override = 1
        }
        return
    }
    if (!element_evaluated[depth]) return
    if (element_name[depth] == "Import") add_event("import", xml_attribute(element_attributes[depth], "Project"), "")
    else if (element_name[depth - 1] == "PropertyGroup") add_event("property", tolower(element_name[depth]), text)
    else if (element_name[depth - 1] == "ItemGroup") {
        if (parsed_item_operation == "") return
        add_event("item", tolower(element_name[depth]), parsed_item_specification)
        event_operation[file, file_event_count[file]] = parsed_item_operation
        event_version[file, file_event_count[file]] = parsed_item_has_version ? parsed_item_version : "@none@"
        event_version_override[file, file_event_count[file]] = parsed_item_has_version_override ? parsed_item_version_override : "@none@"
    }
}
function add_event(type, name, value,   event) {
    event = ++file_event_count[file]
    event_type[file, event] = type
    event_name[file, event] = name
    event_value[file, event] = value
    event_condition[file, event] = element_condition[depth]
}
function nearest_file_above(directory, name) {
    while (1) {
        if (((directory name) in file_with_path) && !file_broken[file_with_path[directory name]]) return file_with_path[directory name]
        if (directory == "") return 0
        sub(/[^\/]*\/$/, "", directory)
    }
}
function parent_directory(directory) {
    if (directory == "") return "@none@"
    sub(/[^\/]*\/$/, "", directory)
    return directory
}
function normalized_path(path,   segments, segment_count, position, kept, kept_count, result) {
    gsub(/\\/, "/", path)
    if (substr(path, 1, 1) == "/") return ""
    segment_count = split(path, segments, "/")
    kept_count = 0
    for (position = 1; position <= segment_count; position++) {
        if (segments[position] == "" || segments[position] == ".") continue
        if (segments[position] == "..") {
            if (kept_count == 0) return ""
            kept_count--
        } else kept[++kept_count] = segments[position]
    }
    result = ""
    for (position = 1; position <= kept_count; position++) result = result (position > 1 ? "/" : "") kept[position]
    return result
}
function begin_evaluation(project, target_framework) {
    split("", property_value)
    split("", property_unknown)
    split("", property_global)
    split("", file_imported)
    evaluation_file_count = 0
    evaluation_project = project
    evaluation_target_framework = target_framework
    evaluation_items_pass = 0
    if (target_framework != "") {
        property_value["targetframework"] = target_framework
        property_global["targetframework"] = 1
    }
    property_value["msbuildprojectname"] = file_base_name(file_path[project])
    sub(/\.[^.]*$/, "", property_value["msbuildprojectname"])
    property_value["msbuildprojectextension"] = substr(file_base_name(file_path[project]), length(property_value["msbuildprojectname"]) + 1)
    property_global["msbuildprojectname"] = 1
    property_global["msbuildprojectextension"] = 1
}
function is_environment_property(name) {
    return name ~ /^(configuration|platform|os|targetframeworkidentifier|targetframeworkversion|runtimeidentifier)$/ || substr(name, 1, 7) == "msbuild"
}
function expand_properties(text,   result, at, close_at, name, rounds) {
    expansion_unknown = 0
    result = ""
    rounds = 0
    while ((at = index(text, "$(")) > 0) {
        result = result substr(text, 1, at - 1)
        text = substr(text, at + 2)
        close_at = index(text, ")")
        name = tolower(trim(substr(text, 1, close_at - 1)))
        if (!close_at || name !~ /^[a-z_][a-z0-9_.-]*$/ || index(name, ".")) {
            expansion_unknown = 1
            return ""
        }
        text = substr(text, close_at + 1)
        if (name == "msbuildthisfiledirectory") result = result evaluation_file_directory
        else if (name == "msbuildthisfile") result = result file_base_name(evaluation_file_path)
        else if (name in property_unknown) {
            expansion_unknown = 1
            return ""
        } else if (name in property_value) result = result property_value[name]
        else if (evaluation_items_pass && name == "targetframeworkidentifier" && target_framework_identifier() != "") result = result target_framework_identifier()
        else if (is_environment_property(name)) {
            expansion_unknown = 1
            return ""
        }
        if (length(result) > MAX_EXPANSION_LENGTH) {
            expansion_unknown = 1
            return ""
        }
    }
    result = result text
    if (index(result, "@(") || index(result, "%(") || index(result, "$(")) {
        expansion_unknown = 1
        return ""
    }
    return result
}
function target_framework_identifier(   framework) {
    framework = ("targetframework" in property_unknown) ? "" : tolower(property_value["targetframework"])
    sub(/-.*$/, "", framework)
    if (framework ~ /^netstandard[0-9]/) return ".NETStandard"
    if (framework ~ /^netcoreapp[0-9]/ || framework ~ /^net[0-9]+\.[0-9]+$/) return ".NETCoreApp"
    if (framework ~ /^net[0-9]+$/) return ".NETFramework"
    return ""
}
function tokenize_condition(text,   character, quote_end, word) {
    condition_token_count = 0
    condition_position = 1
    while (text != "") {
        sub(/^[ \t\r\n]+/, "", text)
        if (text == "") break
        character = substr(text, 1, 1)
        if (character == "\047") {
            quote_end = index(substr(text, 2), "\047")
            if (!quote_end) return 0
            condition_token[++condition_token_count] = "string"
            condition_token_text[condition_token_count] = substr(text, 2, quote_end - 1)
            text = substr(text, quote_end + 2)
        } else if (substr(text, 1, 2) == "==" || substr(text, 1, 2) == "!=" || substr(text, 1, 2) == "<=" || substr(text, 1, 2) == ">=") {
            condition_token[++condition_token_count] = substr(text, 1, 2)
            text = substr(text, 3)
        } else if (index("()!<>,", character)) {
            condition_token[++condition_token_count] = character
            text = substr(text, 2)
        } else if (substr(text, 1, 2) == "$(" || substr(text, 1, 2) == "@(" || substr(text, 1, 2) == "%(") {
            quote_end = index(text, ")")
            if (!quote_end) return 0
            condition_token[++condition_token_count] = "string"
            condition_token_text[condition_token_count] = substr(text, 1, quote_end)
            text = substr(text, quote_end + 1)
        } else if (match(text, /^[A-Za-z0-9_.:+-]+/)) {
            word = substr(text, 1, RLENGTH)
            text = substr(text, RLENGTH + 1)
            condition_token[++condition_token_count] = (tolower(word) == "and" || tolower(word) == "or") ? tolower(word) : "word"
            condition_token_text[condition_token_count] = word
        } else return 0
    }
    return 1
}
function next_condition_token() {
    return condition_position <= condition_token_count ? condition_token[condition_position] : ""
}
function condition_or(   left, right) {
    left = condition_and()
    while (next_condition_token() == "or") {
        condition_position++
        right = condition_and()
        if (left == "true" || right == "true") left = "true"
        else if (left == "false" && right == "false") left = "false"
        else left = "unknown"
    }
    return left
}
function condition_and(   left, right) {
    left = condition_not()
    while (next_condition_token() == "and") {
        condition_position++
        right = condition_not()
        if (left == "false" || right == "false") left = "false"
        else if (left == "true" && right == "true") left = "true"
        else left = "unknown"
    }
    return left
}
function condition_not(   value) {
    if (next_condition_token() == "!") {
        condition_position++
        value = condition_not()
        return value == "unknown" ? value : (value == "true" ? "false" : "true")
    }
    return condition_primary()
}
function condition_primary(   value, left, left_known, operator, right, right_known) {
    if (next_condition_token() == "(") {
        condition_position++
        value = condition_or()
        if (next_condition_token() != ")") condition_malformed = 1
        condition_position++
        return value
    }
    left = condition_operand()
    left_known = condition_operand_known
    operator = next_condition_token()
    if (operator == "==" || operator == "!=" || operator == "<" || operator == ">" || operator == "<=" || operator == ">=") {
        condition_position++
        right = condition_operand()
        right_known = condition_operand_known
        if (!left_known || !right_known || (operator != "==" && operator != "!=")) return "unknown"
        if ((tolower(left) == tolower(right)) == (operator == "==")) return "true"
        return "false"
    }
    if (!left_known) return "unknown"
    if (tolower(left) == "true") return "true"
    if (tolower(left) == "false") return "false"
    return "unknown"
}
function condition_operand(   type, text, nesting) {
    condition_operand_known = 0
    type = next_condition_token()
    if (type != "string" && type != "word") {
        condition_malformed = 1
        condition_position++
        return ""
    }
    text = condition_token_text[condition_position]
    condition_position++
    if (type == "word" && next_condition_token() == "(") {
        nesting = 0
        while (condition_position <= condition_token_count) {
            if (condition_token[condition_position] == "(") nesting++
            else if (condition_token[condition_position] == ")") nesting--
            condition_position++
            if (nesting == 0) break
        }
        return ""
    }
    text = expand_properties(text)
    condition_operand_known = !expansion_unknown
    return text
}
function condition_result(conditions,   parts, part_count, part, value, result) {
    result = "true"
    part_count = split(conditions, parts, "\034")
    for (part = 1; part <= part_count; part++) {
        if (parts[part] == "") continue
        if (parts[part] == "@unknown@") {
            result = "unknown"
            continue
        }
        condition_malformed = 0
        if (!tokenize_condition(parts[part])) value = "unknown"
        else {
            value = condition_or()
            if (condition_malformed || condition_position <= condition_token_count) value = "unknown"
        }
        if (value == "false") return "false"
        if (value == "unknown") result = "unknown"
    }
    return result
}
function evaluate_properties_of(file, import_depth,   event, condition, value, target) {
    if ((file in file_imported) || import_depth > MAX_IMPORT_DEPTH) return
    file_imported[file] = 1
    evaluation_file[++evaluation_file_count] = file
    for (event = 1; event <= file_event_count[file]; event++) {
        evaluation_file_path = file_path[file]
        evaluation_file_directory = file_directory(file_path[file])
        if (event_type[file, event] == "import") {
            if (condition_result(event_condition[file, event]) == "false") continue
            target = imported_file(file, event_value[file, event])
            if (target) evaluate_properties_of(target, import_depth + 1)
            continue
        }
        if (event_type[file, event] != "property") continue
        if (event_name[file, event] in property_global) continue
        condition = condition_result(event_condition[file, event])
        if (condition == "false") continue
        value = expand_properties(event_value[file, event])
        if (condition == "unknown" || expansion_unknown) property_unknown[event_name[file, event]] = 1
        else {
            delete property_unknown[event_name[file, event]]
            property_value[event_name[file, event]] = value
        }
    }
}
function without_this_file_directory(text,   at) {
    while ((at = index(tolower(text), "$(msbuildthisfiledirectory)")) > 0) text = substr(text, 1, at - 1) substr(text, at + 27)
    return text
}
function imported_file(file, project,   directory, name, expanded) {
    directory = file_directory(file_path[file])
    if (project ~ /GetPathOfFileAbove|GetDirectoryNameOfFileAbove/) {
        if (match(project, /Directory\.(Build\.props|Build\.targets|Packages\.props)/)) {
            name = substr(project, RSTART, RLENGTH)
            if (parent_directory(directory) == "@none@") return 0
            return nearest_file_above(parent_directory(directory), name)
        }
        return 0
    }
    expanded = expand_properties(without_this_file_directory(project))
    if (expansion_unknown || expanded ~ /[*?;]/) return 0
    expanded = normalized_path(directory expanded)
    if (expanded != "" && (expanded in file_with_path) && !file_broken[file_with_path[expanded]]) return file_with_path[expanded]
    return 0
}
function evaluate_project(project, target_framework,   directory, imported) {
    begin_evaluation(project, target_framework)
    directory = file_directory(file_path[project])
    imported = nearest_file_above(directory, "Directory.Build.props")
    if (imported) evaluate_properties_of(imported, 1)
    imported = nearest_file_above(directory, "Directory.Packages.props")
    if (imported) evaluate_properties_of(imported, 1)
    evaluate_properties_of(project, 0)
    imported = nearest_file_above(directory, "Directory.Build.targets")
    if (imported) evaluate_properties_of(imported, 1)
}
function evaluated_property(name) {
    if (name in property_unknown) return "@unknown@"
    return property_value[name]
}
function evaluate_items(   position, file, event, condition, specification, ids, id_count, id_position, id, item, version, version_override) {
    item_count = 0
    evaluation_items_pass = 1
    for (position = 1; position <= evaluation_file_count; position++) {
        file = evaluation_file[position]
        evaluation_file_path = file_path[file]
        evaluation_file_directory = file_directory(file_path[file])
        for (event = 1; event <= file_event_count[file]; event++) {
            if (event_type[file, event] != "item" || event_name[file, event] !~ /^(packagereference|packageversion|globalpackagereference)$/) continue
            condition = condition_result(event_condition[file, event])
            if (condition == "false") continue
            specification = expand_properties(event_value[file, event])
            if (expansion_unknown) continue
            version = evaluated_metadata(event_version[file, event])
            version_override = evaluated_metadata(event_version_override[file, event])
            if (condition == "unknown" && event_operation[file, event] != "include") {
                if (version != "@none@") version = "@unknown@"
                if (version_override != "@none@") version_override = "@unknown@"
            }
            id_count = split(specification, ids, ";")
            for (id_position = 1; id_position <= id_count; id_position++) {
                id = trim(ids[id_position])
                if (id == "" || id ~ /[*?]/) continue
                if (event_operation[file, event] == "include") {
                    item = ++item_count
                    item_type[item] = event_name[file, event]
                    item_id[item] = id
                    item_version[item] = version
                    item_version_override[item] = version_override
                    item_source[item] = file_path[file]
                    item_removed[item] = 0
                    continue
                }
                for (item = 1; item <= item_count; item++) {
                    if (item_removed[item] || item_type[item] != event_name[file, event] || tolower(item_id[item]) != tolower(id)) continue
                    if (event_operation[file, event] == "remove") {
                        if (condition == "true") item_removed[item] = 1
                        continue
                    }
                    if (version != "@none@") item_version[item] = version
                    if (version_override != "@none@") item_version_override[item] = version_override
                }
            }
        }
    }
    evaluation_items_pass = 0
}
function evaluated_metadata(value) {
    if (value == "@none@") return value
    value = expand_properties(value)
    if (expansion_unknown) return "@unknown@"
    return trim(value) == "" ? "@none@" : value
}
function exact_nuget_version(version) {
    if (version == "@none@" || version == "@unknown@") return ""
    version = trim(version)
    if (version ~ /^\[[^],]*\]$/) version = trim(substr(version, 2, length(version) - 2))
    if (version ~ /^[0-9]+(\.[0-9]+)*(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?$/) return version
    return ""
}
function report_evaluated_packages(   central, item, version, position, central_version) {
    central = (tolower(evaluated_property("managepackageversionscentrally")) == "true")
    split("", central_package_version)
    if (central) {
        for (item = 1; item <= item_count; item++) {
            if (!item_removed[item] && item_type[item] == "packageversion") central_package_version[tolower(item_id[item])] = item_version[item]
        }
    }
    for (item = 1; item <= item_count; item++) {
        if (item_removed[item]) continue
        if (item_type[item] == "packagereference") {
            version = item_version[item]
            if (central) {
                if (item_version_override[item] != "@none@") version = item_version_override[item]
                else if (version == "@none@" && (tolower(item_id[item]) in central_package_version)) version = central_package_version[tolower(item_id[item])]
            }
        } else if (item_type[item] == "globalpackagereference" && central) version = item_version[item]
        else continue
        SCAN_SOURCE = item_source[item]
        emit_nuget_package(item_id[item], exact_nuget_version(version), "true")
    }
}
function dotnet_runtime_version(framework) {
    framework = tolower(trim(framework))
    sub(/-.*$/, "", framework)
    if (framework ~ /^netcoreapp[0-9]+\.[0-9]+$/) return substr(framework, 11)
    if (framework ~ /^net[0-9]+\.[0-9]+$/ && substr(framework, 4) + 0 >= 5) return substr(framework, 4)
    return ""
}
function dotnet_framework_version(framework,   digits) {
    framework = tolower(trim(framework))
    sub(/-.*$/, "", framework)
    if (framework !~ /^net[1-4][0-9][0-9]?$/) return ""
    digits = substr(framework, 4)
    return known_dotnet_framework_version(substr(digits, 1, 1) "." substr(digits, 2, 1) (length(digits) > 2 ? "." substr(digits, 3, 1) : ""))
}
function known_dotnet_framework_version(version) {
    return (version ~ /^(1\.[01]|2\.0|3\.[05]|4\.0|4\.5(\.[12])?|4\.6(\.[12])?|4\.7(\.[12])?|4\.8(\.1)?)$/) ? version : ""
}
function report_old_style_framework(   identifier, version) {
    identifier = tolower(trim(evaluated_property("targetframeworkidentifier")))
    if (identifier != "" && identifier != ".netframework") return
    version = trim(evaluated_property("targetframeworkversion"))
    sub(/^[vV]/, "", version)
    version = known_dotnet_framework_version(version)
    if (version != "") emit_runtime_version("dotnetfx", version)
}
function report_project(project,   frameworks, framework_text, framework_count, position, framework, seen_framework, packages_wanted) {
    evaluate_project(project, "")
    framework_text = evaluated_property("targetframeworks")
    if (trim(framework_text) == "") framework_text = evaluated_property("targetframework")
    framework_count = (framework_text == "@unknown@") ? 0 : split(framework_text, frameworks, ";")
    SCAN_SOURCE = file_path[project]
    for (position = 1; position <= framework_count; position++) {
        framework = trim(frameworks[position])
        if (framework == "" || (framework in seen_framework)) continue
        seen_framework[framework] = 1
        if (dotnet_runtime_version(framework) != "") emit_runtime_version("dotnet", dotnet_runtime_version(framework))
        else if (dotnet_framework_version(framework) != "") emit_runtime_version("dotnetfx", dotnet_framework_version(framework))
    }
    if (trim(framework_text) == "") report_old_style_framework()
    packages_wanted = !(file_directory(file_path[project]) in directory_with_lockfile)
    if (!packages_wanted) return
    framework_text = evaluated_property("targetframeworks")
    if (framework_text == "@unknown@" || trim(framework_text) == "") {
        evaluate_items()
        report_evaluated_packages()
        return
    }
    split("", seen_framework)
    framework_count = split(framework_text, frameworks, ";")
    for (position = 1; position <= framework_count; position++) {
        framework = trim(frameworks[position])
        if (framework == "" || (framework in seen_framework)) continue
        seen_framework[framework] = 1
        evaluate_project(project, framework)
        evaluate_items()
        report_evaluated_packages()
    }
}
function report_packages_config(file,   event) {
    if (file_directory(file_path[file]) in directory_with_lockfile) return
    SCAN_SOURCE = file_path[file]
    for (event = 1; event <= file_event_count[file]; event++) {
        if (event_type[file, event] == "package" && trim(event_name[file, event]) != "") emit_nuget_package(trim(event_name[file, event]), exact_nuget_version(event_value[file, event]), "true")
    }
}
AWK
}

nuget_scan_all() {
    local list=$1 skipped=$2 path file
    : >"$WORK_DIR/nuget-json"
    : >"$WORK_DIR/nuget-msbuild"
    : >"$WORK_DIR/nuget-json-skipped"
    : >"$WORK_DIR/nuget-msbuild-skipped"
    set --
    while IFS=$TAB read -r path file; do
        case $path in
            *.json)
                if [ -s "$file" ]; then
                    printf '%s\t%s\n' "$path" "$file" >>"$WORK_DIR/nuget-json"
                    set -- "$@" "$file"
                else
                    printf '%s\tinvalid JSON: the file is empty\n' "$path" >>"$skipped"
                fi
                ;;
            *) printf '%s\t%s\n' "$path" "$file" >>"$WORK_DIR/nuget-msbuild" ;;
        esac
    done <"$list"
    if [ "$#" -gt 0 ]; then
        KASPER_SKIPPED_FILES="$WORK_DIR/nuget-json-skipped" KASPER_NUGET_JSON_LIST="$WORK_DIR/nuget-json" \
            run_graph_awk "" "$NUGET_LOCKFILE_PROGRAM" "$@" || return 1
    fi
    if [ -s "$WORK_DIR/nuget-msbuild" ]; then
        KASPER_SKIPPED_FILES="$WORK_DIR/nuget-msbuild-skipped" KASPER_NUGET_JSON_LIST="$WORK_DIR/nuget-json" \
            run_graph_awk "" "$NUGET_PROJECT_PROGRAM" "$WORK_DIR/nuget-msbuild" || return 1
    fi
    cat "$WORK_DIR/nuget-json-skipped" "$WORK_DIR/nuget-msbuild-skipped" >>"$skipped"
}

swift_detect() {
    paths_with_file_name_matching '^Package\.resolved$'
}

swift_inputs() {
    paths_beside_lockfiles Package.swift Package.resolved
}

swift_resolved_program() {
    cat <<'AWK'
BEGIN {
    package_manifest = ENVIRON["KASPER_PACKAGE_SWIFT_DATA"]
    manifest_declares_every_dependency = 0
    if (package_manifest != "") read_package_manifest(package_manifest)
    RS = ","
}
function read_package_manifest(path,   line, text) {
    RS = "\n"
    text = ""
    while ((getline line < path) > 0) text = text line "\n"
    close(path)
    manifest_declares_every_dependency = 1
    read_package_dependencies(swift_code_without_comments(text))
}
function swift_code_without_comments(text,   code, character, end_at, literal) {
    code = ""
    swift_literal_count = 0
    while (match(text, /["\/]/)) {
        code = code substr(text, 1, RSTART - 1)
        character = substr(text, RSTART, 1)
        text = substr(text, RSTART)
        if (character == "\"") {
            end_at = swift_string_end(text)
            literal = substr(text, 2, end_at - 2)
            swift_literal[++swift_literal_count] = index(literal, "\\(") ? "\001" : literal
            code = code "\"" swift_literal_count "\""
            text = substr(text, end_at + 1)
        } else if (substr(text, 2, 1) == "/") {
            end_at = index(text, "\n")
            text = end_at ? substr(text, end_at) : ""
        } else if (substr(text, 2, 1) == "*") {
            end_at = index(substr(text, 3), "*/")
            text = end_at ? substr(text, end_at + 4) : ""
            code = code " "
        } else {
            code = code character
            text = substr(text, 2)
        }
    }
    return code text
}
function swift_string_end(text,   position, character) {
    for (position = 2; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (character == "\\") position++
        else if (character == "\"" || character == "\n") return position
    }
    return length(text)
}
function read_package_dependencies(code,   rest, nesting, position, character) {
    while (match(code, /\.package[ \t\r\n]*\(/)) {
        rest = substr(code, RSTART + RLENGTH)
        nesting = 1
        for (position = 1; position <= length(rest) && nesting > 0; position++) {
            character = substr(rest, position, 1)
            if (character == "(") nesting++
            else if (character == ")") nesting--
        }
        read_package_dependency(substr(rest, 1, position - 1))
        code = substr(rest, position)
    }
}
function read_package_dependency(arguments,   literal) {
    if (match(arguments, /(^|[(, \t\r\n])url[ \t\r\n]*:[ \t\r\n]*"[0-9]+"[ \t\r\n]*[,)]/)) {
        literal = substr(arguments, RSTART, RLENGTH)
        sub(/^[^"]*"/, "", literal)
        sub(/".*$/, "", literal)
        literal = swift_literal[literal + 0]
        if (literal == "\001" || swift_repository_name(literal) == "") manifest_declares_every_dependency = 0
        else declared_repository[tolower(swift_repository_name(literal))] = 1
    } else if (!match(arguments, /(^|[(, \t\r\n])id[ \t\r\n]*:/)) manifest_declares_every_dependency = 0
}
function swift_repository_name(location,   authority, path, slash, colon, port) {
    location = trim(location)
    sub(/[?#].*$/, "", location)
    if (match(location, /^[A-Za-z][A-Za-z0-9+.-]*:\/\//)) {
        if (tolower(substr(location, 1, RLENGTH)) == "file://") return ""
        location = substr(location, RLENGTH + 1)
    } else if (substr(location, 1, 1) == "/" || substr(location, 1, 1) == ".") return ""
    slash = index(location, "/")
    authority = slash ? substr(location, 1, slash - 1) : location
    path = slash ? substr(location, slash) : ""
    sub(/^.*@/, "", authority)
    colon = index(authority, ":")
    if (colon) {
        port = substr(authority, colon + 1)
        authority = substr(authority, 1, colon - 1)
        if (port !~ /^[0-9]*$/) path = "/" port path
    }
    sub(/\/+$/, "", path)
    sub(/\.[Gg][Ii][Tt]$/, "", path)
    sub(/\/+$/, "", path)
    if (authority == "" || authority ~ /[ \t]/ || path ~ /[ \t]/) return ""
    return tolower(authority) path
}
function json_file_started(name) {
}
function json_file_invalid(message) {
    fail(message)
}
function json_child_role(parent, type,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (role == "root" && type == "object" && key == "object") return "object"
    if ((role == "root" || role == "object") && type == "array" && key == "pins") return "pins"
    if (role == "pins" && type == "object") return "pin"
    if (role == "pin" && type == "object" && key == "state") return "state"
    return "ignored"
}
function json_container_opened(role) {
    if (role != "pin") return
    pin_count++
    pin_location[pin_count] = ""
    pin_kind[pin_count] = ""
    pin_version[pin_count] = ""
}
function json_key_read(role, key) {
}
function json_scalar_read(parent, type, value,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (role == "root" && key == "version") resolved_format_version = value
    else if (role == "pin" && type == "string") {
        if (key == "repositoryURL" || key == "location") pin_location[pin_count] = value
        else if (key == "kind") pin_kind[pin_count] = value
    } else if (role == "state" && key == "version" && type == "string") pin_version[pin_count] = trim(value)
}
function json_file_finished(   position, name, version, key, direct) {
    if (resolved_format_version !~ /^[123]$/) fail("unsupported Package.resolved version " resolved_format_version)
    for (position = 1; position <= pin_count; position++) {
        if (pin_kind[position] != "" && pin_kind[position] != "remoteSourceControl") continue
        name = swift_repository_name(pin_location[position])
        if (name == "") continue
        version = pin_version[position]
        key = name "\037" version
        if (key in pin_emitted) continue
        pin_emitted[key] = 1
        if (tolower(name) in declared_repository) direct = "true"
        else direct = manifest_declares_every_dependency ? "false" : ""
        emit_node("package", "SwiftURL", name, version, purl("swift", name, version), direct)
    }
}
function json_input_finished() {
}
AWK
}

swift_scan() {
    collect_selected_inputs "$(directory_prefix_of "$1")" Package.swift
    KASPER_PACKAGE_SWIFT_DATA="${SELECTED_INPUT_FILES[0]-}" run_graph_awk "$1" "$SWIFT_RESOLVED_PROGRAM" "$2"
}

pub_detect() {
    lockfiles_and_unlocked_manifests '^pubspec\.lock$' '^pubspec\.yaml$' '^pubspec\.lock$'
}

pub_program() {
    cat <<'AWK'
BEGIN {
    reading_manifest = (ENVIRON["KASPER_PUB_FILE_KIND"] == "manifest")
    entry_indentation = -1
    field_indentation = -1
}
{
    read_pub_line($0)
}
END {
    if (failed) exit 1
    finish_pub_entry()
    if (!reading_manifest && !packages_found) fail("no packages section")
}
function read_pub_line(line,   indentation, content) {
    line_number++
    sub(/\r$/, "", line)
    if (yaml_skips_block_scalar_line(line)) return
    if (line ~ /^[ \t]*(#.*)?$/ || line ~ /^(---|\.\.\.)([ \t].*)?$/) return
    match(line, /^ */)
    indentation = RLENGTH
    content = substr(line, indentation + 1)
    if (substr(content, 1, 1) == "\t") fail("line " line_number ": tab indentation")
    if (substr(content, 1, 1) == "-") return
    if (indentation == 0) {
        parse_pub_key_and_value(content)
        begin_block_scalar_value(indentation)
        finish_pub_entry()
        section = parsed_key
        entry_indentation = -1
        if (reading_manifest && section ~ /^(dependencies|dev_dependencies|dependency_overrides)$/) read_flow_section(parsed_value)
        else if (!reading_manifest && section == "packages") packages_found = 1
        return
    }
    if (reading_manifest ? (section !~ /^(dependencies|dev_dependencies|dependency_overrides)$/) : (section != "packages")) return
    parse_pub_key_and_value(content)
    begin_block_scalar_value(indentation)
    if (entry_indentation < 0) entry_indentation = indentation
    if (indentation < entry_indentation) fail("line " line_number ": unexpected indentation")
    if (indentation == entry_indentation) {
        finish_pub_entry()
        start_pub_entry(parsed_key, parsed_value)
        field_indentation = -1
        return
    }
    if (field_indentation < 0) field_indentation = indentation
    if (indentation == field_indentation) {
        entry_field = parsed_key
        read_entry_field(parsed_key, parsed_value)
    } else if (indentation > field_indentation && (entry_field == "description" || entry_field == "hosted") && parsed_key == "url") entry_url = parsed_value
}
function begin_block_scalar_value(indentation) {
    if (!yaml_is_block_scalar_header(parsed_value)) return
    yaml_begin_block_scalar(indentation)
    parsed_value = ""
}
function quoted_text_end(text,   quote, position, character) {
    quote = substr(text, 1, 1)
    for (position = 2; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote == "\"" && character == "\\") position++
        else if (character == quote) {
            if (quote == "\047" && substr(text, position + 1, 1) == "\047") position++
            else return position
        }
    }
    fail("line " line_number ": unterminated string")
}
function unquoted_text(text, quote_end,   inner) {
    inner = substr(text, 2, quote_end - 2)
    if (substr(text, 1, 1) == "\"") return json_unescape(inner)
    gsub(/\047\047/, "\047", inner)
    return inner
}
function yaml_scalar(text,   quote_end) {
    text = trim(text)
    if (substr(text, 1, 1) == "\"" || substr(text, 1, 1) == "\047") {
        quote_end = quoted_text_end(text)
        return unquoted_text(text, quote_end)
    }
    sub(/[ \t]+#.*$/, "", text)
    if (text == "~" || text == "null" || text == "Null" || text == "NULL") return ""
    return text
}
function parse_pub_key_and_value(content,   key_end, separator, rest) {
    if (substr(content, 1, 1) == "\"" || substr(content, 1, 1) == "\047") {
        key_end = quoted_text_end(content)
        parsed_key = unquoted_text(content, key_end)
        rest = substr(content, key_end + 1)
        if (substr(rest, 1, 1) != ":") fail("line " line_number ": expected a colon after the key")
        rest = substr(rest, 2)
    } else if (match(content, /:([ \t]|$)/)) {
        parsed_key = substr(content, 1, RSTART - 1)
        rest = substr(content, RSTART + 1)
    } else fail("line " line_number ": expected a key and a colon")
    rest = trim(rest)
    if (substr(rest, 1, 1) == "#") rest = ""
    parsed_value = (substr(rest, 1, 1) == "{") ? rest : yaml_scalar(rest)
}
function read_flow_mapping(text,   position, character, nesting, quote, entry, entry_count, separator) {
    sub(/[ \t]+#[^}]*$/, "", text)
    text = trim(text)
    if (substr(text, 1, 1) != "{" || substr(text, length(text)) != "}") fail("line " line_number ": unsupported flow mapping")
    text = substr(text, 2, length(text) - 2)
    flow_entry_count = 0
    entry = ""
    nesting = 0
    quote = ""
    for (position = 1; position <= length(text) + 1; position++) {
        character = position <= length(text) ? substr(text, position, 1) : ","
        if (quote != "") {
            if (character == quote) quote = ""
        } else if (character == "\"" || character == "\047") quote = character
        else if (character == "{" || character == "[") nesting++
        else if (character == "}" || character == "]") nesting--
        else if (character == "," && nesting == 0) {
            entry = trim(entry)
            if (entry != "") {
                separator = match(entry, /:([ \t]|$)/)
                if (!separator && substr(entry, 1, 1) != "\"" && substr(entry, 1, 1) != "\047") fail("line " line_number ": expected a key and a colon")
                parse_pub_key_and_value(entry)
                flow_key[++flow_entry_count] = parsed_key
                flow_value[flow_entry_count] = parsed_value
            }
            entry = ""
            continue
        }
        entry = entry character
    }
    return flow_entry_count
}
function read_flow_section(text,   count, position, keys, values) {
    if (substr(text, 1, 1) != "{") return
    count = read_flow_mapping(text)
    for (position = 1; position <= count; position++) {
        keys[position] = flow_key[position]
        values[position] = flow_value[position]
    }
    for (position = 1; position <= count; position++) {
        start_pub_entry(keys[position], values[position])
        finish_pub_entry()
    }
}
function start_pub_entry(name, value,   count, position, keys, values) {
    entry_active = 1
    entry_name = name
    entry_field = ""
    entry_dependency = ""
    entry_source = reading_manifest ? "hosted" : ""
    entry_version = ""
    entry_url = ""
    if (substr(value, 1, 1) == "{") {
        count = read_flow_mapping(value)
        for (position = 1; position <= count; position++) {
            keys[position] = flow_key[position]
            values[position] = flow_value[position]
        }
        for (position = 1; position <= count; position++) read_entry_field(keys[position], values[position])
    } else if (reading_manifest) entry_version = value
}
function read_entry_field(key, value) {
    if (reading_manifest) {
        if (key == "sdk" || key == "path" || key == "git") entry_source = key
        else if (key == "version") entry_version = (substr(value, 1, 1) == "{") ? "" : value
        else if (key == "hosted") read_hosted_url(value)
        return
    }
    if (key == "dependency") entry_dependency = value
    else if (key == "source") entry_source = value
    else if (key == "version") entry_version = value
    else if (key == "description") read_hosted_url(value)
}
function read_hosted_url(value,   count, position) {
    if (substr(value, 1, 1) != "{") {
        if (reading_manifest) entry_url = value
        return
    }
    count = read_flow_mapping(value)
    for (position = 1; position <= count; position++) {
        if (flow_key[position] == "url") entry_url = flow_value[position]
    }
}
function is_pub_dev_url(url) {
    url = trim(url)
    sub(/\/+$/, "", url)
    return url == "" || url == "https://pub.dev" || url == "https://pub.dartlang.org"
}
function exact_pub_version(constraint) {
    constraint = trim(constraint)
    if (constraint ~ /^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?(\+[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?$/) return constraint
    return ""
}
function finish_pub_entry(   name, version, direct) {
    if (!entry_active) return
    entry_active = 0
    if (entry_source != "hosted" || !is_pub_dev_url(entry_url)) return
    name = tolower(trim(entry_name))
    if (name == "") return
    if (reading_manifest) {
        version = exact_pub_version(entry_version)
        direct = "true"
    } else {
        version = trim(entry_version)
        if (version == "") return
        if (entry_dependency ~ /^direct (main|dev|overridden)$/) direct = "true"
        else if (entry_dependency == "transitive") direct = "false"
        else direct = ""
    }
    emit_node("package", "Pub", name, version, purl("pub", name, version), direct)
}
AWK
}

pub_scan() {
    case $1 in
        pubspec.yaml | */pubspec.yaml) KASPER_PUB_FILE_KIND=manifest run_graph_awk "$1" "$PUB_PROGRAM" "$2" ;;
        *) run_graph_awk "$1" "$PUB_PROGRAM" "$2" ;;
    esac
}

container_detect() {
    awk '
        {
            segment_count = split($0, segments, "/")
            name = segments[segment_count]
            if (name ~ /\.dockerignore$/) next
            if (name ~ /^(Dockerfile|Containerfile)(\..+)?$/ || name ~ /.\.[Dd]ockerfile$/ || name ~ /^(docker-)?compose([.-][^\/]*)?\.ya?ml$/) print
        }
    '
}

image_reference_library() {
    cat <<'AWK'
BEGIN {
    UNRESOLVED = sprintf("%c", 1)
}
function clear_variables(   name) {
    for (name in variable_value) delete variable_value[name]
}
function expand_variables(text, style,   result, position, character, following, in_double_quotes, closing) {
    result = ""
    position = 1
    in_double_quotes = 0
    while (position <= length(text)) {
        character = substr(text, position, 1)
        if (style == "dockerfile" && character == DOCKERFILE_ESCAPE) {
            following = substr(text, position + 1, 1)
            if (!in_double_quotes || following == "\"" || following == "$" || following == DOCKERFILE_ESCAPE) result = result following
            else result = result character following
            position += 2
        } else if (style == "dockerfile" && character == "\047" && !in_double_quotes) {
            closing = index(substr(text, position + 1), "\047")
            if (!closing) return result substr(text, position + 1)
            result = result substr(text, position + 1, closing - 1)
            position += closing + 1
        } else if (style == "dockerfile" && character == "\"") {
            in_double_quotes = !in_double_quotes
            position++
        } else if (character == "$") {
            result = result expand_reference(text, position, style)
            position = reference_end
        } else {
            result = result character
            position++
        }
    }
    return result
}
function expand_reference(text, start, style,   rest, name, depth, position, character, finish, body, is_set, value, operator, expanded) {
    rest = substr(text, start + 1)
    if (style == "compose" && substr(rest, 1, 1) == "$") {
        reference_end = start + 2
        return "$"
    }
    if (match(rest, /^[A-Za-z_][A-Za-z0-9_]*/)) {
        name = substr(rest, 1, RLENGTH)
        reference_end = start + 1 + RLENGTH
        return (name in variable_value) ? variable_value[name] : UNRESOLVED
    }
    if (substr(rest, 1, 1) != "{") {
        reference_end = start + 1
        return "$"
    }
    depth = 1
    for (position = 2; position <= length(rest); position++) {
        character = substr(rest, position, 1)
        if (character == "{") depth++
        else if (character == "}") {
            depth--
            if (!depth) break
        }
    }
    if (depth) {
        reference_end = length(text) + 1
        return UNRESOLVED
    }
    finish = start + 1 + position
    body = substr(rest, 2, position - 2)
    reference_end = finish
    if (!match(body, /^[A-Za-z_][A-Za-z0-9_]*/)) return UNRESOLVED
    name = substr(body, 1, RLENGTH)
    body = substr(body, RLENGTH + 1)
    is_set = (name in variable_value)
    value = is_set ? variable_value[name] : ""
    if (body == "") return is_set ? value : UNRESOLVED
    if (!match(body, /^:?[-+?]/)) return UNRESOLVED
    operator = substr(body, RLENGTH, 1)
    if (RLENGTH == 2) is_set = is_set && value != ""
    body = substr(body, RLENGTH + 1)
    if (operator == "?") return is_set ? value : UNRESOLVED
    if (operator == "-" && is_set) return value
    if (operator == "+" && !is_set) return ""
    expanded = expand_variables(body, style)
    reference_end = finish
    return expanded
}
function report_image_reference(reference,   at, digest, has_digest, slash_at, position, name, tag, version) {
    if (reference == "") return
    at = index(reference, "@")
    has_digest = at > 0
    digest = has_digest ? substr(reference, at + 1) : ""
    if (has_digest) reference = substr(reference, 1, at - 1)
    slash_at = 0
    for (position = length(reference); position > 0; position--) {
        if (substr(reference, position, 1) == "/") {
            slash_at = position
            break
        }
    }
    name = reference
    tag = ""
    at = index(substr(reference, slash_at + 1), ":")
    if (at) {
        name = substr(reference, 1, slash_at + at - 1)
        tag = substr(reference, slash_at + at + 1)
        if (tag == "") return
    }
    if (index(name, UNRESOLVED)) return
    name = tolower(name)
    if (name !~ /^[a-z0-9]+([._-]+[a-z0-9]+)*(:[0-9]+)?(\/[a-z0-9]+([._-]+[a-z0-9]+)*)*$/) return
    if (has_digest && !index(digest, UNRESOLVED) && digest !~ /^[a-z0-9]+([+._-][a-z0-9]+)*:[A-Za-z0-9=_-]+$/) return
    if (index(tag, UNRESOLVED)) version = ""
    else if (tag != "") {
        if (tag !~ /^[A-Za-z0-9_][A-Za-z0-9_.-]*$/ || length(tag) > 128) return
        version = tag
    } else version = has_digest ? "" : "latest"
    sub(/^(docker\.io|index\.docker\.io|registry-1\.docker\.io)\//, "", name)
    if (name ~ /^library\/[^\/]+$/) name = substr(name, 9)
    if (name == "scratch") return
    emit_node("container-image", "docker", name, version, "", "true")
}
AWK
}

container_scan_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
}
{
    file_count++
    file_path[file_count] = $1
    file_data[file_count] = $2
}
END {
    if (failed) exit 1
    for (file = 1; file <= file_count; file++) {
        SCAN_SOURCE = file_path[file]
        file_name = file_path[file]
        sub(/.*\//, "", file_name)
        if (file_name ~ /^(docker-)?compose([.-][^\/]*)?\.ya?ml$/) read_compose_file(file)
        else read_dockerfile(file)
    }
}
function skip_file(file, message) {
    print tsv_safe(file_path[file]) "\t" tsv_safe(message) > SKIPPED_FILES
}
function read_dockerfile(file,   line, status, instruction, continuing, reading_directives, trimmed, candidate, position, alias_name) {
    clear_variables()
    for (alias_name in stage_alias) delete stage_alias[alias_name]
    DOCKERFILE_ESCAPE = "\\"
    dockerfile_seen_from = 0
    copy_source_count = 0
    heredoc_count = 0
    heredoc_next = 1
    reading_directives = 1
    continuing = 0
    instruction = ""
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/\r$/, "", line)
        if (heredoc_next <= heredoc_count) {
            candidate = line
            if (heredoc_strips_tabs[heredoc_next]) sub(/^\t+/, "", candidate)
            if (candidate == heredoc_word[heredoc_next]) heredoc_next++
            continue
        }
        if (reading_directives) {
            if (line ~ /^#[ \t]*[A-Za-z][A-Za-z0-9]*[ \t]*=/) {
                read_parser_directive(line)
                continue
            }
            reading_directives = 0
        }
        if (line ~ /^[ \t]*#/ || line ~ /^[ \t]*$/) continue
        instruction = continuing ? instruction line : line
        trimmed = instruction
        sub(/[ \t]+$/, "", trimmed)
        if (substr(trimmed, length(trimmed), 1) == DOCKERFILE_ESCAPE) {
            instruction = substr(trimmed, 1, length(trimmed) - 1)
            continuing = 1
            continue
        }
        continuing = 0
        read_dockerfile_instruction(instruction)
    }
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return
    }
    if (continuing) read_dockerfile_instruction(instruction)
    for (position = 1; position <= copy_source_count; position++) {
        if (!(tolower(copy_source[position]) in stage_alias)) report_image_reference(expand_variables(copy_source[position], "dockerfile"))
    }
}
function read_parser_directive(line,   name, value) {
    sub(/^#[ \t]*/, "", line)
    name = line
    sub(/[ \t]*=.*/, "", name)
    value = line
    sub(/^[^=]*=/, "", value)
    value = trim(value)
    if (tolower(name) == "escape" && (value == "`" || value == "\\")) DOCKERFILE_ESCAPE = value
}
function read_dockerfile_instruction(text,   keyword, rest) {
    sub(/^[ \t]+/, "", text)
    match(text, /^[^ \t]+/)
    keyword = toupper(substr(text, 1, RLENGTH))
    rest = substr(text, RLENGTH + 1)
    if (keyword == "ARG" && !dockerfile_seen_from) read_global_arguments(rest)
    else if (keyword == "FROM") read_from_instruction(rest)
    else if (keyword == "COPY") read_copy_instruction(rest)
    if (keyword == "RUN" || keyword == "COPY" || keyword == "ADD") remember_heredocs(rest)
}
function read_global_arguments(text,   word_count, position, word, equals_at) {
    word_count = split_shell_words(text)
    for (position = 1; position <= word_count; position++) {
        word = shell_word[position]
        equals_at = index(word, "=")
        if (!equals_at) {
            delete variable_value[word]
            continue
        }
        variable_value[substr(word, 1, equals_at - 1)] = expand_variables(substr(word, equals_at + 1), "dockerfile")
    }
}
function split_shell_words(text,   count, position, character, word, quote, in_word) {
    count = 0
    word = ""
    quote = ""
    in_word = 0
    for (position = 1; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote == "" && (character == " " || character == "\t")) {
            if (in_word) shell_word[++count] = word
            word = ""
            in_word = 0
            continue
        }
        in_word = 1
        word = word character
        if (character == DOCKERFILE_ESCAPE && quote != "\047" && position < length(text)) {
            word = word substr(text, ++position, 1)
            continue
        }
        if (quote == "" && (character == "\"" || character == "\047")) quote = character
        else if (character == quote) quote = ""
    }
    if (in_word) shell_word[++count] = word
    return count
}
function read_from_instruction(text,   words, word_count, first, argument_count, reference) {
    dockerfile_seen_from = 1
    word_count = split(text, words, " ")
    first = 1
    while (first <= word_count && substr(words[first], 1, 2) == "--") first++
    argument_count = word_count - first + 1
    if (argument_count != 1 && !(argument_count == 3 && toupper(words[first + 1]) == "AS")) return
    reference = expand_variables(words[first], "dockerfile")
    if (index(reference, UNRESOLVED) || !(tolower(reference) in stage_alias)) report_image_reference(reference)
    if (argument_count == 3) stage_alias[tolower(words[first + 2])] = 1
}
function read_copy_instruction(text,   words, word_count, position, source) {
    word_count = split(text, words, " ")
    for (position = 1; position <= word_count && substr(words[position], 1, 2) == "--"; position++) {
        if (substr(words[position], 1, 7) != "--from=") continue
        source = substr(words[position], 8)
        if (source == "" || index(source, "$") || source ~ /^[0-9]+$/) continue
        copy_source[++copy_source_count] = source
    }
}
function remember_heredocs(text,   words, word_count, position, word, strips_tabs) {
    heredoc_count = 0
    heredoc_next = 1
    word_count = split(text, words, " ")
    for (position = 1; position <= word_count; position++) {
        word = words[position]
        if (word !~ /^[0-9]*<<[^<]*$/) continue
        sub(/^[0-9]*<</, "", word)
        strips_tabs = substr(word, 1, 1) == "-"
        if (strips_tabs) word = substr(word, 2)
        gsub(/["\047]/, "", word)
        if (word == "") continue
        heredoc_word[++heredoc_count] = word
        heredoc_strips_tabs[heredoc_count] = strips_tabs
    }
}
function read_compose_file(file,   line, status, indent, content, skip_mode, flow_depth, quote_character, position, image) {
    compose_depth = 0
    compose_service_count = 0
    skip_mode = ""
    yaml_end_block_scalar()
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/\r$/, "", line)
        match(line, /^ */)
        indent = RLENGTH
        content = substr(line, indent + 1)
        if (yaml_skips_block_scalar_line(line)) continue
        if (skip_mode == "flow") {
            flow_depth += yaml_flow_depth_change(line)
            if (flow_depth <= 0) skip_mode = ""
            continue
        } else if (skip_mode == "quote") {
            if (yaml_closing_quote(line, 1, quote_character)) skip_mode = ""
            continue
        }
        if (content == "" || content ~ /^#/ || substr(content, 1, 1) == "\t" || line ~ /^(---|\.\.\.)([ \t]|$)/ || line ~ /^%/) continue
        read_compose_line(file, indent, content)
        if (yaml_value_kind == "block") yaml_begin_block_scalar(compose_line_indent)
        else if (yaml_value_kind == "flow_open") {
            skip_mode = "flow"
            flow_depth = yaml_flow_depth
        } else if (yaml_value_kind == "quote_open") {
            skip_mode = "quote"
            quote_character = yaml_quote_character
        }
    }
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return
    }
    for (position = 1; position <= compose_service_count; position++) {
        image = compose_image_of(file, compose_service[position], 0)
        if (image == "") continue
        clear_variables()
        report_image_reference(expand_variables(image, "compose"))
    }
}
function read_compose_line(file, indent, content,   rest, parent_kind, parent_entity, kind, entity, key, anchor) {
    yaml_value_kind = ""
    compose_line_indent = indent
    while (content ~ /^-([ \t]|$)/) {
        compose_line_indent = indent
        pop_compose_entries(indent)
        push_compose_entry(indent, "sequence", 0)
        rest = substr(content, 2)
        match(rest, /^[ \t]*/)
        indent += 1 + RLENGTH
        content = substr(rest, RLENGTH + 1)
        if (content == "" || content ~ /^#/) return
    }
    if (!split_yaml_key(content)) {
        read_yaml_value(content)
        if (yaml_anchor != "" && yaml_value_kind == "empty") anchor_open_compose_entry(file, indent, yaml_anchor)
        return
    }
    compose_line_indent = indent
    key = yaml_key
    read_yaml_value(yaml_value)
    pop_compose_entries(indent)
    parent_kind = compose_depth ? compose_kind[compose_depth] : "root"
    parent_entity = compose_depth ? compose_entity[compose_depth] : 0
    kind = "other"
    entity = 0
    if (parent_kind == "root" && key == "services") kind = "services"
    else if (parent_kind == "services") {
        kind = "service"
        entity = ++compose_entity_count
        compose_service[++compose_service_count] = entity
    }
    anchor = yaml_anchor
    if (anchor != "" && (yaml_value_kind == "empty" || yaml_value_kind == "flow") && (kind == "other" || kind == "service")) {
        if (!entity) {
            entity = ++compose_entity_count
            kind = "anchor"
        }
        compose_anchor_entity[file, anchor] = entity
    }
    if (anchor != "" && yaml_value_kind == "scalar") compose_anchor_scalar[file, anchor] = yaml_scalar
    if (parent_kind == "service" || parent_kind == "anchor") remember_compose_field(parent_entity, key)
    if (kind == "service" && yaml_value_kind == "alias") add_compose_merge(entity, yaml_alias)
    if (entity && yaml_value_kind == "flow" && substr(yaml_flow_text, 1, 1) == "{") read_compose_flow_mapping(entity, yaml_flow_text)
    push_compose_entry(indent, kind, entity)
}
function anchor_open_compose_entry(file, indent, anchor) {
    if (!compose_depth || indent <= compose_indent[compose_depth]) return
    if (compose_kind[compose_depth] != "other" && compose_kind[compose_depth] != "service" && compose_kind[compose_depth] != "anchor") return
    if (!compose_entity[compose_depth]) {
        compose_entity[compose_depth] = ++compose_entity_count
        compose_kind[compose_depth] = "anchor"
    }
    compose_anchor_entity[file, anchor] = compose_entity[compose_depth]
}
function pop_compose_entries(indent) {
    while (compose_depth && compose_indent[compose_depth] >= indent) compose_depth--
}
function push_compose_entry(indent, kind, entity) {
    compose_depth++
    compose_indent[compose_depth] = indent
    compose_kind[compose_depth] = kind
    compose_entity[compose_depth] = entity
}
function remember_compose_field(entity, key,   alias_count, aliases, position) {
    if (key == "image") {
        if (yaml_value_kind == "scalar" || yaml_value_kind == "empty") compose_image[entity] = yaml_scalar
        else if (yaml_value_kind == "alias") compose_image_alias[entity] = yaml_alias
    } else if (key == "<<") {
        if (yaml_value_kind == "alias") add_compose_merge(entity, yaml_alias)
        else if (yaml_value_kind == "flow" && substr(yaml_flow_text, 1, 1) == "[") {
            alias_count = split(substr(yaml_flow_text, 2, length(yaml_flow_text) - 2), aliases, ",")
            for (position = 1; position <= alias_count; position++) {
                aliases[position] = trim(aliases[position])
                if (aliases[position] ~ /^\*[^ \t]+$/) add_compose_merge(entity, substr(aliases[position], 2))
            }
        }
    }
}
function add_compose_merge(entity, alias_name) {
    compose_merge[entity, ++compose_merge_count[entity]] = alias_name
}
function read_compose_flow_mapping(entity, text,   inner, items, item_count, position, item) {
    inner = substr(text, 2, length(text) - 2)
    item_count = split_yaml_flow_items(inner, items)
    for (position = 1; position <= item_count; position++) {
        item = trim(items[position])
        if (!split_yaml_key(item)) continue
        read_yaml_value(yaml_value)
        remember_compose_field(entity, yaml_key)
    }
}
function compose_image_of(file, entity, depth,   position, alias_name, found) {
    if (depth > 20) return ""
    if (entity in compose_image) return compose_image[entity]
    if (entity in compose_image_alias) {
        alias_name = compose_image_alias[entity]
        return ((file, alias_name) in compose_anchor_scalar) ? compose_anchor_scalar[file, alias_name] : ""
    }
    for (position = 1; position <= compose_merge_count[entity]; position++) {
        alias_name = compose_merge[entity, position]
        if (!((file, alias_name) in compose_anchor_entity)) continue
        found = compose_image_of(file, compose_anchor_entity[file, alias_name], depth + 1)
        if (found != "") return found
    }
    return ""
}
AWK
}

container_scan_all() {
    KASPER_SKIPPED_FILES="$2" run_graph_awk "" "$CONTAINER_SCAN_PROGRAM" "$1"
}

actions_detect() {
    awk '
        {
            if ($0 ~ /^\.github\/workflows\/[^\/]+\.ya?ml$/) {
                print
                next
            }
            segment_count = split($0, segments, "/")
            if (segments[segment_count] ~ /^action\.ya?ml$/) print
        }
    '
}

actions_scan_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
}
{
    file_count++
    file_path[file_count] = $1
    file_data[file_count] = $2
}
END {
    if (failed) exit 1
    for (file = 1; file <= file_count; file++) {
        SCAN_SOURCE = file_path[file]
        read_actions_file(file, file_path[file] ~ /^\.github\/workflows\/[^\/]+$/)
    }
}
function skip_file(file, message) {
    print tsv_safe(file_path[file]) "\t" tsv_safe(message) > SKIPPED_FILES
}
function read_actions_file(file, is_workflow,   line, status, indent, content, skip_mode, flow_depth, quote_character) {
    actions_depth = 0
    action_using = ""
    action_image = ""
    skip_mode = ""
    yaml_end_block_scalar()
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/\r$/, "", line)
        match(line, /^ */)
        indent = RLENGTH
        content = substr(line, indent + 1)
        if (yaml_skips_block_scalar_line(line)) continue
        if (skip_mode == "flow") {
            flow_depth += yaml_flow_depth_change(line)
            if (flow_depth <= 0) skip_mode = ""
            continue
        } else if (skip_mode == "quote") {
            if (yaml_closing_quote(line, 1, quote_character)) skip_mode = ""
            continue
        }
        if (content == "" || content ~ /^#/ || substr(content, 1, 1) == "\t" || line ~ /^(---|\.\.\.)([ \t]|$)/ || line ~ /^%/) continue
        read_actions_line(indent, content, is_workflow)
        if (yaml_value_kind == "block") yaml_begin_block_scalar(actions_line_indent)
        else if (yaml_value_kind == "flow_open") {
            skip_mode = "flow"
            flow_depth = yaml_flow_depth
        } else if (yaml_value_kind == "quote_open") {
            skip_mode = "quote"
            quote_character = yaml_quote_character
        }
    }
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return
    }
    if (!is_workflow && tolower(action_using) == "docker" && substr(action_image, 1, 9) == "docker://") report_action_reference(action_image, "")
}
function read_actions_line(indent, content, is_workflow,   rest, key, parent_kind, kind) {
    yaml_value_kind = ""
    actions_line_indent = indent
    while (content ~ /^-([ \t]|$)/) {
        actions_line_indent = indent
        pop_actions_sequence_siblings(indent)
        push_actions_entry(indent, actions_parent_kind() == "steps" ? "step" : "item", 1)
        rest = substr(content, 2)
        match(rest, /^[ \t]*/)
        indent += 1 + RLENGTH
        content = substr(rest, RLENGTH + 1)
        if (content == "" || content ~ /^#/) return
    }
    if (!split_yaml_key(content)) {
        read_yaml_value(content)
        if (actions_parent_kind() == "step" && yaml_value_kind == "flow") read_flow_mapping_uses(yaml_flow_text, yaml_comment)
        return
    }
    actions_line_indent = indent
    key = yaml_key
    read_yaml_value(yaml_value)
    pop_actions_entries(indent)
    parent_kind = actions_parent_kind()
    kind = "other"
    if (is_workflow && parent_kind == "root" && key == "jobs") kind = "jobs"
    else if (is_workflow && parent_kind == "jobs") {
        kind = "job"
        if (yaml_value_kind == "flow") read_flow_mapping_uses(yaml_flow_text, yaml_comment)
    } else if (!is_workflow && parent_kind == "root" && key == "runs") kind = "runs"
    else if ((parent_kind == "job" || parent_kind == "runs") && key == "steps") {
        kind = "steps"
        if (yaml_value_kind == "flow") read_flow_steps(yaml_flow_text, yaml_comment)
    } else if ((parent_kind == "job" || parent_kind == "step") && key == "uses") {
        if (yaml_value_kind == "scalar") report_action_reference(yaml_scalar, yaml_comment)
    } else if (parent_kind == "runs" && key == "using" && yaml_value_kind == "scalar") action_using = yaml_scalar
    else if (parent_kind == "runs" && key == "image" && yaml_value_kind == "scalar") action_image = yaml_scalar
    push_actions_entry(indent, kind, 0)
}
function actions_parent_kind() {
    return actions_depth ? actions_kind[actions_depth] : "root"
}
function pop_actions_entries(indent) {
    while (actions_depth && actions_indent[actions_depth] >= indent) actions_depth--
}
function pop_actions_sequence_siblings(indent) {
    while (actions_depth && (actions_indent[actions_depth] > indent || (actions_indent[actions_depth] == indent && actions_is_item[actions_depth]))) actions_depth--
}
function push_actions_entry(indent, kind, is_item) {
    actions_depth++
    actions_indent[actions_depth] = indent
    actions_kind[actions_depth] = kind
    actions_is_item[actions_depth] = is_item
}
function read_flow_steps(text, comment,   items, item_count, position, item) {
    if (substr(text, 1, 1) != "[") return
    item_count = split_yaml_flow_items(substr(text, 2, length(text) - 2), items)
    for (position = 1; position <= item_count; position++) {
        item = trim(items[position])
        if (substr(item, 1, 1) == "{") read_flow_mapping_uses(item, comment)
    }
}
function read_flow_mapping_uses(text, comment,   items, item_count, position, item) {
    if (substr(text, 1, 1) != "{" || substr(text, length(text)) != "}") return
    item_count = split_yaml_flow_items(substr(text, 2, length(text) - 2), items)
    for (position = 1; position <= item_count; position++) {
        item = trim(items[position])
        if (!split_yaml_key(item) || yaml_key != "uses") continue
        read_yaml_value(yaml_value)
        if (yaml_value_kind == "scalar") report_action_reference(yaml_scalar, comment)
        return
    }
}
function report_action_reference(reference, comment,   parts, segments, name, version) {
    if (reference == "" || index(reference, "${{")) return
    if (substr(reference, 1, 9) == "docker://") {
        report_image_reference(substr(reference, 10))
        return
    }
    if (split(reference, parts, "@") != 2 || parts[2] == "") return
    if (split(parts[1], segments, "/") < 2) return
    if (segments[1] !~ /^[A-Za-z0-9][A-Za-z0-9_.-]*$/ || segments[2] !~ /^[A-Za-z0-9_.-]+$/) return
    name = tolower(segments[1] "/" segments[2])
    version = action_version(parts[2], comment)
    emit_node("package", "GitHub Actions", name, version, purl("githubactions", name, version), "true")
}
function is_full_version(text) {
    return text ~ /^[vV]?[0-9]+\.[0-9]+\.[0-9]+(\.[0-9]+)*(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?$/
}
function without_v_prefix(text) {
    return (substr(text, 1, 1) == "v" || substr(text, 1, 1) == "V") ? substr(text, 2) : text
}
function is_commit_sha(text) {
    return length(text) == 40 && text ~ /^[0-9A-Fa-f]+$/
}
function action_version(ref, comment) {
    if (is_full_version(ref)) return without_v_prefix(ref)
    if (is_commit_sha(ref)) return version_from_pin_comment(comment)
    return ""
}
function version_from_pin_comment(comment,   token) {
    token = trim(comment)
    sub(/[ \t].*$/, "", token)
    if (substr(token, 1, 4) == "tag=") token = substr(token, 5)
    else if (substr(token, 1, 8) == "ratchet:") token = substr(token, 9)
    sub(/^.*@/, "", token)
    return is_full_version(token) ? without_v_prefix(token) : ""
}
AWK
}

actions_scan_all() {
    KASPER_SKIPPED_FILES="$2" run_graph_awk "" "$ACTIONS_SCAN_PROGRAM" "$1"
}

runtime_detect() {
    awk '
        {
            segment_count = split($0, segments, "/")
            name = segments[segment_count]
            directory = substr($0, 1, length($0) - length(name))
            if (name ~ /^(\.nvmrc|\.node-version|\.ruby-version|\.java-version|\.go-version|\.terraform-version|\.tool-versions|\.sdkmanrc|\.?mise\.toml|rust-toolchain|rust-toolchain\.toml)$/) print
            else if (name == "package.json") {
                package_json_path[++package_json_count] = $0
                package_json_directory[package_json_count] = directory
            } else if (name ~ /^(package-lock\.json|npm-shrinkwrap\.json|yarn\.lock|pnpm-lock\.yaml|bun\.lockb?)$/) lockfile_directory[directory] = 1
        }
        END {
            for (position = 1; position <= package_json_count; position++) {
                if (package_json_directory[position] in lockfile_directory) print package_json_path[position]
            }
        }
    '
}

runtime_version_library() {
    cat <<'AWK'
function tool_product(tool) {
    if (tool == "nodejs" || tool == "node") return "nodejs"
    if (tool == "golang" || tool == "go") return "go"
    if (tool == "dotnet" || tool == "dotnet-core") return "dotnet"
    if (tool == "maven") return "apache-maven"
    if (tool ~ /^(python|ruby|java|terraform|deno|bun|elixir|erlang|php|rust|kotlin|gradle)$/) return tool
    return ""
}
function emit_runtime_version(product, version) {
    version = trim(version)
    if (product == "java") {
        sub(/^([A-Za-z][A-Za-z0-9]*-)+/, "", version)
        sub(/\+.*$/, "", version)
        if (version ~ /^1\.[0-9]/) version = substr(version, 3)
    } else if (product == "ruby") sub(/^ruby-/, "", version)
    else if (product == "elixir") sub(/-otp-[0-9]+$/, "", version)
    if (version ~ /^v[0-9]/) version = substr(version, 2)
    if (product == "" || version !~ /^[0-9]+(\.[0-9]+)*$/) return
    emit_node("runtime", "runtime", product, version, "", "")
}
AWK
}

runtime_scan_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
}
{
    file_count++
    file_path[file_count] = $1
    file_data[file_count] = $2
}
END {
    if (failed) exit 1
    for (file = 1; file <= file_count; file++) {
        SCAN_SOURCE = file_path[file]
        file_name = file_path[file]
        sub(/.*\//, "", file_name)
        if (file_name == ".nvmrc" || file_name == ".node-version") read_version_file(file, "nodejs")
        else if (file_name == ".ruby-version") read_version_file(file, "ruby")
        else if (file_name == ".java-version") read_version_file(file, "java")
        else if (file_name == ".go-version") read_version_file(file, "go")
        else if (file_name == ".terraform-version") read_version_file(file, "terraform")
        else if (file_name == ".tool-versions") read_tool_versions(file)
        else if (file_name == ".sdkmanrc") read_sdkmanrc(file)
        else if (file_name == "mise.toml" || file_name == ".mise.toml") read_mise_toml(file)
        else if (file_name == "rust-toolchain.toml") read_rust_toolchain_toml(file)
        else if (file_name == "rust-toolchain") read_rust_toolchain(file)
    }
}
function skip_file(file, message) {
    print tsv_safe(file_path[file]) "\t" tsv_safe(message) > SKIPPED_FILES
}
function first_version_line(file,   line, status) {
    first_line_found = ""
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/[ \t]+#.*$/, "", line)
        line = trim(line)
        if (line == "" || substr(line, 1, 1) == "#") continue
        first_line_found = line
        break
    }
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return 0
    }
    return 1
}
function read_version_file(file, product) {
    if (first_version_line(file)) emit_runtime_version(product, first_line_found)
}
function read_tool_versions(file,   line, status, fields, field_count, product, seen_product) {
    while ((status = (getline line < file_data[file])) > 0) {
        sub(/#.*$/, "", line)
        field_count = split(line, fields, " ")
        if (field_count < 2) continue
        product = tool_product(fields[1])
        if (product == "" || (product in seen_product)) continue
        seen_product[product] = 1
        emit_runtime_version(product, fields[2])
    }
    close(file_data[file])
    if (status < 0) skip_file(file, "cannot read the file")
}
function read_sdkmanrc(file,   line, status, equals_at, candidate, version) {
    while ((status = (getline line < file_data[file])) > 0) {
        line = trim(line)
        equals_at = index(line, "=")
        if (substr(line, 1, 1) == "#" || !equals_at) continue
        candidate = trim(substr(line, 1, equals_at - 1))
        version = trim(substr(line, equals_at + 1))
        if (candidate == "java") {
            sub(/-.*$/, "", version)
            emit_runtime_version("java", version)
        } else if (candidate == "gradle" || candidate == "kotlin") emit_runtime_version(candidate, version)
        else if (candidate == "maven") emit_runtime_version("apache-maven", version)
    }
    close(file_data[file])
    if (status < 0) skip_file(file, "cannot read the file")
}
function read_toml_file(file,   problem) {
    problem = toml_read(file, file_data[file])
    if (problem == "") return 1
    skip_file(file, problem)
    return 0
}
function read_mise_toml(file,   tools, position, tool, entry, product) {
    if (!read_toml_file(file)) return
    tools = "tools"
    if (!toml_is_type(file, tools, "table")) return
    for (position = 1; position <= toml_child_count[file, tools]; position++) {
        tool = toml_child[file, tools, position]
        product = tool_product(tool)
        if (product == "") continue
        entry = toml_join(tools, tool)
        if (toml_is_type(file, entry, "array")) entry = toml_join(entry, 1)
        if (toml_is_type(file, entry, "table")) entry = entry KEY_SEPARATOR "version"
        if (toml_is_type(file, entry, "string")) emit_runtime_version(product, toml_value[file, entry])
    }
}
function read_rust_toolchain_toml(file) {
    if (read_toml_file(file)) emit_runtime_version("rust", toml_string(file, "toolchain" KEY_SEPARATOR "channel"))
}
function read_rust_toolchain(file,   line, status, is_toml) {
    is_toml = 0
    while ((status = (getline line < file_data[file])) > 0) {
        if (line ~ /^[ \t]*\[/) is_toml = 1
    }
    close(file_data[file])
    if (status < 0) {
        skip_file(file, "cannot read the file")
        return
    }
    if (is_toml) read_rust_toolchain_toml(file)
    else read_version_file(file, "rust")
}
AWK
}

runtime_package_json_program() {
    cat <<'AWK'
BEGIN {
    SKIPPED_FILES = ENVIRON["KASPER_SKIPPED_FILES"]
    package_json_list = ENVIRON["KASPER_PACKAGE_JSON_LIST"]
    RS = "\n"
    while ((getline package_json_entry < package_json_list) > 0) {
        split(package_json_entry, package_json_fields, "\t")
        package_json_path[package_json_fields[2]] = package_json_fields[1]
    }
    close(package_json_list)
    RS = ","
}
function json_file_started(name) {
    SCAN_SOURCE = package_json_path[name]
    engines_node = ""
    volta_node = ""
}
function json_file_invalid(message) {
    print tsv_safe(SCAN_SOURCE) "\t" tsv_safe(message) > SKIPPED_FILES
    json_file_abandoned = 1
}
function json_file_finished() {
    if (engines_node != "") emit_runtime_version("nodejs", engines_node)
    if (volta_node != "") emit_runtime_version("nodejs", volta_node)
}
function json_input_finished() {
}
function json_container_opened(role) {
}
function json_key_read(role, key) {
}
function json_child_role(parent, type,   key) {
    key = container_key[parent]
    if (container_role[parent] == "root" && type == "object" && (key == "engines" || key == "volta")) return key
    return "ignored"
}
function json_scalar_read(parent, type, value) {
    if (type != "string" || container_key[parent] != "node") return
    if (container_role[parent] == "engines") engines_node = value
    else if (container_role[parent] == "volta") volta_node = value
}
AWK
}

runtime_scan_all() {
    local list=$1 skipped=$2 path file
    : >"$WORK_DIR/runtime-files"
    : >"$WORK_DIR/runtime-package-json"
    : >"$WORK_DIR/runtime-skipped"
    : >"$WORK_DIR/runtime-package-json-skipped"
    set --
    while IFS=$TAB read -r path file; do
        case $path in
            package.json | */package.json)
                if [ -s "$file" ]; then
                    printf '%s\t%s\n' "$path" "$file" >>"$WORK_DIR/runtime-package-json"
                    set -- "$@" "$file"
                else
                    printf '%s\tinvalid JSON: the file is empty\n' "$path" >>"$skipped"
                fi
                ;;
            *) printf '%s\t%s\n' "$path" "$file" >>"$WORK_DIR/runtime-files" ;;
        esac
    done <"$list"
    if [ -s "$WORK_DIR/runtime-files" ]; then
        KASPER_SKIPPED_FILES="$WORK_DIR/runtime-skipped" run_graph_awk "" "$RUNTIME_SCAN_PROGRAM" "$WORK_DIR/runtime-files" || return 1
    fi
    if [ "$#" -gt 0 ]; then
        KASPER_SKIPPED_FILES="$WORK_DIR/runtime-package-json-skipped" KASPER_PACKAGE_JSON_LIST="$WORK_DIR/runtime-package-json" \
            run_graph_awk "" "$RUNTIME_PACKAGE_JSON_PROGRAM" "$@" || return 1
    fi
    cat "$WORK_DIR/runtime-skipped" "$WORK_DIR/runtime-package-json-skipped" >>"$skipped"
}

commit_file_index_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    CONTROL_CHARACTER_PATTERN = "[" sprintf("%c", 1) "-" sprintf("%c", 31) sprintf("%c", 127) "]"
    split("node_modules vendor .git testdata bower_components jspm_packages third_party .venv venv site-packages __pycache__ Pods Carthage .yarn .build .dart_tool .pub-cache __fixtures__", excluded_names, " ")
    for (position in excluded_names) excluded_directory[excluded_names[position]] = 1
    split("test tests spec", fixture_parent_names, " ")
    for (position in fixture_parent_names) fixture_parent_directory[fixture_parent_names[position]] = 1
}
NF != 2 || $2 ~ CONTROL_CHARACTER_PATTERN {
    next
}
{
    split($1, metadata, " ")
    if (metadata[2] != "blob" || metadata[1] == "120000" || in_excluded_directory($2) || is_secret_file($2)) next
    file_count++
    printf "%d\t%s\t%s\n", file_count, $2, metadata[3]
}
function in_excluded_directory(path,   segments, segment_count, position) {
    segment_count = split(path, segments, "/")
    for (position = 1; position < segment_count; position++) {
        if (segments[position] in excluded_directory) return 1
        if ((segments[position] in fixture_parent_directory) && position + 1 < segment_count && segments[position + 1] == "fixtures") return 1
    }
    return 0
}
function is_secret_file(path,   segments, segment_count) {
    segment_count = split(path, segments, "/")
    return tolower(segments[segment_count]) ~ /^(\.env.*|\.npmrc|\.pypirc|\.netrc|\.git-credentials|\.dockercfg|\.htpasswd|credentials.*|secrets?(\..*)?|.*\.(pem|key|p12|pfx|jks|keystore|kdbx))$/
}
AWK
}

list_commit_files() {
    git ls-tree -r -z --full-tree "$1" </dev/null >"$WORK_DIR/ls-tree" 2>"$WORK_DIR/git.err" ||
        fail "git ls-tree $1 failed: $(first_line_of "$WORK_DIR/git.err")"
    tr '\n\000' '\001\n' <"$WORK_DIR/ls-tree" | awk "$(commit_file_index_program)" >"$WORK_DIR/files"
}

find_manifests() {
    local rank=0 ecosystem
    cut -f2 "$WORK_DIR/files" >"$WORK_DIR/paths"
    : >"$WORK_DIR/detected"
    : >"$WORK_DIR/detected-inputs"
    for ecosystem in $ECOSYSTEMS; do
        rank=$((rank + 1))
        "${ecosystem}_detect" <"$WORK_DIR/paths" | awk -v rank="$rank" -v ecosystem="$ecosystem" '{ print rank "\t" ecosystem "\t" $0 }' >>"$WORK_DIR/detected"
        if declare -F "${ecosystem}_inputs" >/dev/null; then
            "${ecosystem}_inputs" <"$WORK_DIR/paths" >>"$WORK_DIR/detected-inputs"
        fi
    done
    awk '
        BEGIN { FS = "\t" }
        FILENAME == ARGV[1] {
            sequence_of[$2] = $1
            object_of[$2] = $3
            next
        }
        ($3 in sequence_of) {
            printf "%s\t%s\t%s\t%s\t%s\n", sequence_of[$3], $1, $2, object_of[$3], $3
        }
    ' "$WORK_DIR/files" "$WORK_DIR/detected" | sort -t "$TAB" -k1,1n -k2,2n >"$WORK_DIR/manifests.unsized"
    awk '
        BEGIN { FS = "\t" }
        FILENAME == ARGV[1] {
            sequence_of[$2] = $1
            object_of[$2] = $3
            next
        }
        ($0 in sequence_of) && !($0 in already_selected) {
            already_selected[$0] = 1
            printf "%s\t%s\t%s\n", sequence_of[$0], object_of[$0], $0
        }
    ' "$WORK_DIR/files" "$WORK_DIR/detected-inputs" | sort -t "$TAB" -k1,1n >"$WORK_DIR/inputs.unsized"
    { cut -f4 "$WORK_DIR/manifests.unsized" && cut -f2 "$WORK_DIR/inputs.unsized"; } | git cat-file --batch-check >"$WORK_DIR/object-sizes" 2>"$WORK_DIR/git.err" ||
        fail "git cat-file --batch-check failed: $(first_line_of "$WORK_DIR/git.err")"
    with_object_sizes 4 "$WORK_DIR/manifests.unsized" >"$WORK_DIR/manifests" 2>"$WORK_DIR/git.err" ||
        fail "cannot read the pushed commit: $(first_line_of "$WORK_DIR/git.err")"
    with_object_sizes 2 "$WORK_DIR/inputs.unsized" >"$WORK_DIR/inputs" 2>"$WORK_DIR/git.err" ||
        fail "cannot read the pushed commit: $(first_line_of "$WORK_DIR/git.err")"
}

with_object_sizes() {
    awk -v object_column="$1" '
        BEGIN { FS = "\t" }
        FILENAME == ARGV[1] {
            split($0, object_fields, " ")
            if (object_fields[2] == "blob") size_of[object_fields[1]] = object_fields[3]
            next
        }
        {
            if (!($object_column in size_of)) {
                printf "object %s of %s is missing\n", $object_column, $NF | "cat 1>&2"
                exit 1
            }
            line = ""
            for (column = 1; column <= NF; column++) {
                line = line (column > 1 ? "\t" : "") $column
                if (column == object_column) line = line "\t" size_of[$column]
            }
            print line
        }
    ' "$WORK_DIR/object-sizes" "$2"
}

read_manifest_blobs() {
    awk -v limit="$MAX_MANIFEST_BYTES" '
        BEGIN { FS = "\t" }
        FILENAME == ARGV[1] && $3 <= limit + 0 { print $2 }
        FILENAME == ARGV[2] && $5 <= limit + 0 { print $4 }
    ' "$WORK_DIR/inputs" "$WORK_DIR/manifests" >"$WORK_DIR/blob-objects"
    : >"$WORK_DIR/blobs"
    [ -s "$WORK_DIR/blob-objects" ] || return 0
    git cat-file --batch <"$WORK_DIR/blob-objects" >"$WORK_DIR/blobs" 2>"$WORK_DIR/git.err" ||
        fail "git cat-file --batch failed: $(first_line_of "$WORK_DIR/git.err")"
}

copy_next_blob() {
    local object=$1 size=$2 header separator
    IFS= read -r header || fail "git cat-file --batch ended before object $object"
    [ "$header" = "$object blob $size" ] || fail "cannot read object $object: git cat-file --batch printed: $header"
    if [ "$size" -gt 0 ]; then
        dd bs="$size" count=1 2>/dev/null || fail "cannot copy object $object from the git cat-file --batch output"
    fi
    IFS= read -r separator || fail "git cat-file --batch output ended inside object $object"
    [ -z "$separator" ] || fail "git cat-file --batch output is longer than expected for object $object"
}

blob_stream_is_exhausted() {
    local leftover=""
    ! IFS= read -r leftover && [ -z "$leftover" ]
}

copy_selected_inputs() {
    local sequence object size path
    : >"$WORK_DIR/inputs.index"
    while IFS=$TAB read -r sequence object size path; do
        if [ "$size" -gt "$MAX_MANIFEST_BYTES" ]; then
            warn "skipping $path: larger than 20 MB"
            continue
        fi
        copy_next_blob "$object" "$size" <&3 >"$WORK_DIR/input.$sequence"
        printf '%s\t%s\n' "$path" "$WORK_DIR/input.$sequence" >>"$WORK_DIR/inputs.index"
    done <"$WORK_DIR/inputs"
}

scans_all_manifests_at_once() {
    declare -F "${1}_scan_all" >/dev/null
}

scan_manifests() {
    local graph=$1 sequence ecosystem object size path
    copy_selected_inputs
    for ecosystem in $ECOSYSTEMS; do
        : >"$WORK_DIR/$ecosystem.manifests"
    done
    while IFS=$TAB read -r sequence _ ecosystem object size path; do
        if [ "$size" -gt "$MAX_MANIFEST_BYTES" ]; then
            warn "skipping $path: larger than 20 MB"
            continue
        fi
        if scans_all_manifests_at_once "$ecosystem"; then
            copy_next_blob "$object" "$size" <&3 >"$WORK_DIR/manifest.$sequence"
            printf '%s\t%s\n' "$path" "$WORK_DIR/manifest.$sequence" >>"$WORK_DIR/$ecosystem.manifests"
            continue
        fi
        copy_next_blob "$object" "$size" <&3 >"$WORK_DIR/manifest"
        if "${ecosystem}_scan" "$path" "$WORK_DIR/manifest" >"$WORK_DIR/records" 2>"$WORK_DIR/scan.err"; then
            cat "$WORK_DIR/records" >>"$graph"
        else
            warn "skipping $path ($ecosystem parser): $(first_line_of "$WORK_DIR/scan.err")"
        fi
    done <"$WORK_DIR/manifests"
    blob_stream_is_exhausted <&3 || fail "git cat-file --batch printed more objects than requested"
    scan_ecosystems_at_once "$graph"
}

scan_ecosystems_at_once() {
    local graph=$1 ecosystem path message
    for ecosystem in $ECOSYSTEMS; do
        [ -s "$WORK_DIR/$ecosystem.manifests" ] || continue
        : >"$WORK_DIR/skipped"
        if "${ecosystem}_scan_all" "$WORK_DIR/$ecosystem.manifests" "$WORK_DIR/skipped" >"$WORK_DIR/records" 2>"$WORK_DIR/scan.err"; then
            cat "$WORK_DIR/records" >>"$graph"
            while IFS=$TAB read -r path message; do
                warn "skipping $path ($ecosystem parser): $message"
            done <"$WORK_DIR/skipped"
        else
            warn "skipping every $ecosystem manifest ($ecosystem parser): $(first_line_of "$WORK_DIR/scan.err")"
        fi
    done
}

load_awk_programs() {
    local json_reader_library npm_package_library toml_reader_library python_package_library runtime_version_library xml_reader_library nuget_package_library yaml_block_scalar_library yaml_value_library image_reference_library
    AWK_GRAPH_LIBRARY=$(awk_graph_library)
    yaml_block_scalar_library=$(awk_yaml_block_scalar_library)
    yaml_value_library=$(awk_yaml_value_library)
    image_reference_library=$(image_reference_library)
    runtime_version_library=$(runtime_version_library)
    json_reader_library=$(awk_json_reader_library)
    toml_reader_library=$(awk_toml_reader_library)
    xml_reader_library=$(awk_xml_reader_library)
    nuget_package_library=$(nuget_package_library)
    python_package_library=$(python_package_library)
    npm_package_library=$(npm_package_library)
    NPM_LOCKFILE_READER_PROGRAM="$json_reader_library
$npm_package_library
$(npm_lockfile_reader_program)"
    NPM_GRAPH_BUILDER_PROGRAM="$npm_package_library
$(npm_graph_builder_program)"
    NPM_MANIFEST_PROGRAM="$json_reader_library
$npm_package_library
$(npm_manifest_program)"
    PROJECT_MANIFEST_READER_PROGRAM="$json_reader_library
$(project_manifest_reader_program)"
    YARN_LOCKFILE_PROGRAM="$npm_package_library
$(yarn_lockfile_program)"
    PNPM_LOCKFILE_PROGRAM="$npm_package_library
$yaml_block_scalar_library
$(pnpm_lockfile_program)"
    BUN_LOCKFILE_PROGRAM="$json_reader_library
$npm_package_library
$(bun_lockfile_program)"
    GOMOD_SCAN_PROGRAM=$(gomod_scan_program)
    REQUIREMENTS_SCAN_PROGRAM="$python_package_library
$(requirements_scan_program)"
    PYTHON_SCAN_PROGRAM="$toml_reader_library
$python_package_library
$(pipfile_declarations_library)
$(python_scan_program)"
    CONDA_ENVIRONMENT_PROGRAM="$python_package_library
$yaml_block_scalar_library
$(conda_environment_program)"
    PIPENV_LOCKFILE_PROGRAM="$json_reader_library
$toml_reader_library
$python_package_library
$(pipfile_declarations_library)
$(pipenv_lockfile_program)"
    MAVEN_SCAN_PROGRAM="$xml_reader_library
$(maven_scan_program)"
    GRADLE_SCAN_PROGRAM="$toml_reader_library
$(gradle_scan_program)"
    CARGO_LOCKFILE_PROGRAM="$toml_reader_library
$(cargo_lockfile_program)"
    CARGO_MANIFEST_PROGRAM="$toml_reader_library
$(cargo_manifest_program)"
    COMPOSER_LOCKFILE_PROGRAM="$json_reader_library
$runtime_version_library
$(composer_lockfile_program)"
    BUNDLER_LOCKFILE_PROGRAM="$runtime_version_library
$(bundler_lockfile_program)"
    BUNDLER_MANIFEST_PROGRAM="$runtime_version_library
$(bundler_manifest_program)"
    NUGET_LOCKFILE_PROGRAM="$json_reader_library
$runtime_version_library
$nuget_package_library
$(nuget_lockfile_program)"
    NUGET_PROJECT_PROGRAM="$xml_reader_library
$runtime_version_library
$nuget_package_library
$(nuget_project_program)"
    SWIFT_RESOLVED_PROGRAM="$json_reader_library
$(swift_resolved_program)"
    PUB_PROGRAM="$yaml_block_scalar_library
$(pub_program)"
    CONTAINER_SCAN_PROGRAM="$image_reference_library
$yaml_block_scalar_library
$yaml_value_library
$(container_scan_program)"
    ACTIONS_SCAN_PROGRAM="$image_reference_library
$yaml_block_scalar_library
$yaml_value_library
$(actions_scan_program)"
    RUNTIME_SCAN_PROGRAM="$toml_reader_library
$runtime_version_library
$(runtime_scan_program)"
    RUNTIME_PACKAGE_JSON_PROGRAM="$json_reader_library
$runtime_version_library
$(runtime_package_json_program)"
}

scan_commit() {
    local commit=$1 graph=$2
    [ -n "$AWK_GRAPH_LIBRARY" ] || load_awk_programs
    : >"$graph.partial"
    list_commit_files "$commit"
    find_manifests
    read_manifest_blobs
    scan_manifests "$graph.partial" 3<"$WORK_DIR/blobs"
    mv "$graph.partial" "$graph"
}

graph_merge_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    nodes_file = ENVIRON["KASPER_GRAPH_NODES"]
    edges_file = ENVIRON["KASPER_GRAPH_EDGES"]
}
$1 == "node" && NF == 9 {
    if (!($2 in node_position)) {
        node_count++
        node_position[$2] = node_count
        node_kind[node_count] = $3
        node_ecosystem[node_count] = $4
        node_name[node_count] = $5
        node_version[node_count] = $6
        node_purl[node_count] = $7
        node_direct[node_count] = $8
        node_source[node_count] = $9
        next
    }
    existing = node_position[$2]
    node_direct[existing] = merge_direct(node_direct[existing], $8)
    if (node_purl[existing] == "") node_purl[existing] = $7
    next
}
$1 == "edge" && NF == 3 {
    edge_count++
    edge_parent[edge_count] = $2
    edge_child[edge_count] = $3
}
END {
    drop_versionless_nodes_with_a_versioned_twin()
    for (position = 1; position <= node_count; position++) {
        if (node_dropped[position]) continue
        preferred_id[position] = preferred_technology_id(position)
        nodes_with_preferred_id[preferred_id[position]]++
    }
    for (position = 1; position <= node_count; position++) {
        if (node_dropped[position]) continue
        if (nodes_with_preferred_id[preferred_id[position]] > 1) technology_id[position] = merge_key_technology_id(position)
        else technology_id[position] = preferred_id[position]
    }
    for (position = 1; position <= edge_count; position++) {
        if (!(edge_parent[position] in node_position) || !(edge_child[position] in node_position)) continue
        parent = node_position[edge_parent[position]]
        child = node_position[edge_child[position]]
        if (parent == child || node_dropped[parent] || node_dropped[child]) continue
        print technology_id[parent] "\t" technology_id[child] > edges_file
    }
    for (position = 1; position <= node_count; position++) {
        if (node_dropped[position]) continue
        print technology_id[position] "\t" node_kind[position] "\t" node_ecosystem[position] "\t" node_name[position] "\t" node_version[position] "\t" node_purl[position] "\t" node_direct[position] "\t" node_source[position] > nodes_file
    }
}
function drop_versionless_nodes_with_a_versioned_twin(   position, name_key) {
    for (position = 1; position <= node_count; position++) {
        if (node_version[position] != "") versioned_name[node_kind[position] "\037" node_ecosystem[position] "\037" node_name[position]] = 1
    }
    for (position = 1; position <= node_count; position++) {
        name_key = node_kind[position] "\037" node_ecosystem[position] "\037" node_name[position]
        node_dropped[position] = node_ecosystem[position] ~ /^(Maven|PyPI|NuGet|docker|npm|Packagist|crates\.io|RubyGems|SwiftURL|Pub|GitHub Actions)$/ && node_version[position] == "" && (name_key in versioned_name)
    }
}
function merge_direct(first, second) {
    if (first == "") return second
    if (second == "") return first
    return (first == "true" || second == "true") ? "true" : "false"
}
function version_suffix(position) {
    return node_version[position] == "" ? "" : "@" purl_escape(node_version[position])
}
function merge_key_technology_id(position) {
    return purl_escape(node_kind[position]) ":" purl_escape(node_ecosystem[position]) ":" purl_escape(node_name[position]) version_suffix(position)
}
function purl_identifies_node(position,   name, coordinates) {
    name = node_name[position]
    if (node_ecosystem[position] == "npm") return name == tolower(name)
    if (node_ecosystem[position] == "Maven") return !index(name, "/") && split(name, coordinates, ":") == 2
    return 1
}
function preferred_technology_id(position) {
    if (node_kind[position] == "package" && node_purl[position] != "" && purl_identifies_node(position)) return node_purl[position]
    if (node_kind[position] == "runtime") return "runtime:" purl_escape(node_name[position]) version_suffix(position)
    return merge_key_technology_id(position)
}
AWK
}

payload_json_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    ROOT_REF = "kasper:repository"
    remote_url = ENVIRON["KASPER_PAYLOAD_REMOTE_URL"]
    printf "{\"bomFormat\":\"CycloneDX\",\"specVersion\":\"1.6\",\"version\":1,\"metadata\":{"
    printf "\"tools\":{\"components\":[{\"type\":\"application\",\"name\":%s,\"version\":%s}]}", json_string(ENVIRON["KASPER_PAYLOAD_TOOL_NAME"]), json_string(ENVIRON["KASPER_PAYLOAD_TOOL_VERSION"])
    if (ENVIRON["KASPER_PAYLOAD_EMAIL"] != "") printf ",\"authors\":[{\"email\":%s}]", json_string(ENVIRON["KASPER_PAYLOAD_EMAIL"])
    printf ",\"component\":{\"type\":\"application\",\"bom-ref\":%s,\"name\":%s", json_string(ROOT_REF), json_string(repository_name(remote_url))
    if (remote_url != "") printf ",\"externalReferences\":[{\"type\":\"vcs\",\"url\":%s}]", json_string(remote_url)
    printf "},\"properties\":["
    print_property("kasper:git:branch", ENVIRON["KASPER_PAYLOAD_BRANCH"], "")
    print_property("kasper:git:commit", ENVIRON["KASPER_PAYLOAD_COMMIT"], ",")
    if (ENVIRON["KASPER_PAYLOAD_OS"] != "") print_property("kasper:scanner:os", ENVIRON["KASPER_PAYLOAD_OS"], ",")
    if (ENVIRON["KASPER_PAYLOAD_ARCH"] != "") print_property("kasper:scanner:arch", ENVIRON["KASPER_PAYLOAD_ARCH"], ",")
    printf "]},\"components\":["
}
FILENAME == ARGV[1] {
    if ($1 in depends_on) depends_on[$1] = depends_on[$1] ","
    depends_on[$1] = depends_on[$1] json_string($2)
    next
}
{
    split_group_and_name($3, $4)
    printf "%s\n{\"bom-ref\":%s,\"type\":%s", (component_count++ ? "," : ""), json_string($1), json_string(component_type($2))
    if (component_group != "") printf ",\"group\":%s", json_string(component_group)
    printf ",\"name\":%s", json_string(component_name)
    if ($5 != "") printf ",\"version\":%s", json_string($5)
    if ($6 != "") printf ",\"purl\":%s", json_string($6)
    if ($8 != "") printf ",\"evidence\":{\"occurrences\":[{\"location\":%s}]}", json_string($8)
    printf "}"
    if ($7 == "true" && $1 != last_direct_ref) {
        if (direct_refs != "") direct_refs = direct_refs ","
        direct_refs = direct_refs json_string($1)
        last_direct_ref = $1
    }
    if ($1 in depends_on) {
        parent_count++
        parent_ref[parent_count] = $1
    }
}
END {
    printf "%s],\"dependencies\":[\n{\"ref\":%s,\"dependsOn\":[%s]}", (component_count ? "\n" : ""), json_string(ROOT_REF), direct_refs
    for (position = 1; position <= parent_count; position++) {
        printf ",\n{\"ref\":%s,\"dependsOn\":[%s]}", json_string(parent_ref[position]), depends_on[parent_ref[position]]
    }
    printf "\n]}\n"
}
function print_property(name, value, separator) {
    printf "%s{\"name\":%s,\"value\":%s}", separator, json_string(name), json_string(value)
}
function repository_name(url,   name) {
    name = url
    sub(/\/+$/, "", name)
    if (index(name, "/")) sub(/.*\//, "", name)
    else sub(/.*:/, "", name)
    sub(/\.git$/, "", name)
    return name == "" ? "repository" : name
}
function component_type(kind) {
    if (kind == "container-image") return "container"
    if (kind == "runtime") return "platform"
    return "library"
}
function split_group_and_name(ecosystem, full_name,   separator_position) {
    component_group = ""
    component_name = full_name
    separator_position = 0
    if (ecosystem == "Maven") separator_position = index(full_name, ":")
    else if (ecosystem ~ /^(npm|Go|Packagist|SwiftURL|GitHub Actions)$/ && match(full_name, /\/[^\/]*$/)) separator_position = RSTART
    if (separator_position <= 1 || separator_position >= length(full_name)) return
    component_group = substr(full_name, 1, separator_position - 1)
    component_name = substr(full_name, separator_position + 1)
}
AWK
}

write_payload() {
    local branch=$1 commit=$2 graph=$3
    : >"$WORK_DIR/nodes.unsorted"
    : >"$WORK_DIR/edges"
    KASPER_GRAPH_NODES="$WORK_DIR/nodes.unsorted" KASPER_GRAPH_EDGES="$WORK_DIR/edges" \
        awk "$(awk_graph_library)
$(graph_merge_program)" "$graph"
    sort -t "$TAB" -k1,1 "$WORK_DIR/nodes.unsorted" >"$WORK_DIR/nodes"
    sort -t "$TAB" -k1,1 -k2,2 -u "$WORK_DIR/edges" >"$WORK_DIR/edges.sorted"
    KASPER_PAYLOAD_TOOL_NAME="$HOOK_TOOL_NAME" \
        KASPER_PAYLOAD_TOOL_VERSION="$HOOK_TOOL_VERSION" \
        KASPER_PAYLOAD_OS="$SCANNER_OS" \
        KASPER_PAYLOAD_ARCH="$SCANNER_ARCH" \
        KASPER_PAYLOAD_EMAIL="$AUTHOR_EMAIL" \
        KASPER_PAYLOAD_REMOTE_URL="$REMOTE_URL" \
        KASPER_PAYLOAD_BRANCH="$branch" \
        KASPER_PAYLOAD_COMMIT="$commit" \
        awk "$(awk_graph_library)
$(payload_json_program)" "$WORK_DIR/edges.sorted" "$WORK_DIR/nodes" >"$WORK_DIR/payload.json"
}

upload_status_hint() {
    case $1 in
        400) printf ' (the server rejected the payload as invalid)' ;;
        401) printf " (the Kasper token is invalid; check \`git config kasper.token\` or KASPER_TOKEN)" ;;
        403) printf ' (your git user.email is not a verified email on the token'\''s Kasper account)' ;;
        429) printf ' (rate limited; try again later)' ;;
    esac
}

payload_size_in_bytes() {
    local size
    size=$(wc -c <"$WORK_DIR/payload.json")
    printf '%s' "$((size + 0))"
}

upload_payload() {
    local branch=$1 upload_url="$SERVER_URL/api/v1/scans" http_status status=0 payload_size
    payload_size=$(payload_size_in_bytes)
    if [ "$payload_size" -gt "$MAX_PAYLOAD_BYTES" ]; then
        warn "the scan of branch $branch is too large ($payload_size bytes, the server accepts at most $MAX_PAYLOAD_BYTES) and was not sent"
        return 0
    fi
    printf 'Authorization: Bearer %s\nContent-Type: application/vnd.cyclonedx+json\n' "$KASPER_TOKEN_VALUE" >"$WORK_DIR/headers"
    http_status=$(curl --disable --silent --show-error \
        --max-time "$UPLOAD_TIMEOUT_SECONDS" \
        --header "@$WORK_DIR/headers" \
        --user-agent "$HOOK_USER_AGENT" \
        --data-binary "@$WORK_DIR/payload.json" \
        --output "$WORK_DIR/response" \
        --write-out '%{http_code}' \
        --url "$upload_url" </dev/null 2>"$WORK_DIR/curl.err") || status=$?
    if [ "$status" -ne 0 ]; then
        fail "could not reach $upload_url: $(first_line_of "$WORK_DIR/curl.err")"
    fi
    case $http_status in
        2[0-9][0-9]) return 0 ;;
        413)
            warn "the server rejected the scan of branch $branch as too large (HTTP 413); it was not stored"
            return 0
            ;;
    esac
    fail "server rejected scan: HTTP $http_status$(upload_status_hint "$http_status")"
}

resolve_commit() {
    local rev=$1 commit
    case $rev in
        -*) fail "not a commit: $rev" ;;
    esac
    commit=$(git rev-parse --verify --quiet --end-of-options "$rev^{commit}" </dev/null 2>"$WORK_DIR/git.err") ||
        fail "not a commit: $rev"
    is_hex_sha "$commit" || fail "unexpected commit id for $rev: $commit"
    printf '%s' "$commit"
}

current_branch_or() {
    local rev=$1 branch=""
    if [ "$rev" = "HEAD" ]; then
        branch=$(git symbolic-ref --short -q HEAD </dev/null 2>/dev/null) || branch=""
    fi
    if [ -n "$branch" ]; then
        printf '%s' "$branch"
    else
        printf '%s' "$rev"
    fi
}

origin_url_without_credentials() {
    local url status=0
    url=$(git remote get-url origin </dev/null 2>"$WORK_DIR/git.err") || status=$?
    case $status in
        0) remote_url_without_credentials "$url" ;;
        2) ;;
        *) fail "git remote get-url origin failed: $(first_line_of "$WORK_DIR/git.err")" ;;
    esac
}

line_count_of() {
    local count
    count=$(wc -l <"$1")
    printf '%s' "$((count + 0))"
}

user_mode_main() {
    local rev commit branch payload_size
    [ "$#" -le 1 ] || usage_error "--user-mode takes at most one <rev>, got $# arguments"
    rev=${1-HEAD}
    exec </dev/null
    require_tools
    umask 077
    create_work_dir
    git rev-parse --git-dir >/dev/null 2>"$WORK_DIR/git.err" || fail "not inside a git repository: $(first_line_of "$WORK_DIR/git.err")"
    commit=$(resolve_commit "$rev") || exit 1
    branch=$(current_branch_or "$rev")
    REMOTE_URL=$(origin_url_without_credentials) || exit 1
    AUTHOR_EMAIL=$(read_git_config user.email) || exit 1
    SCANNER_OS=$(normalized_os)
    SCANNER_ARCH=$(normalized_arch)
    scan_commit "$commit" "$WORK_DIR/graph"
    write_payload "$branch" "$commit" "$WORK_DIR/graph"
    cat "$WORK_DIR/payload.json"
    payload_size=$(payload_size_in_bytes)
    if [ "$payload_size" -gt "$MAX_PAYLOAD_BYTES" ]; then
        inform "user mode: the scan is $payload_size bytes; the hook would not send it (the server accepts at most $MAX_PAYLOAD_BYTES)"
    fi
    inform "user mode: scanned $(printf '%.12s' "$commit") ($branch): $(line_count_of "$WORK_DIR/nodes") technologies from $(line_count_of "$WORK_DIR/manifests") manifest(s); nothing was sent."
}

main() {
    local pushed branch commit
    if [ "${1-}" = "--user-mode" ]; then
        shift
        user_mode_main "$@"
        exit 0
    fi
    [ "$#" -eq 2 ] || usage_error "expected <remote-name> <remote-url>, got $# arguments"
    REMOTE_URL=$(remote_url_without_credentials "$2")
    pushed=$(select_pushed_branches) || exit 1
    [ -n "$pushed" ] || exit 0
    require_tools curl
    umask 077
    create_work_dir
    AUTHOR_EMAIL=$(read_author_email) || exit 1
    KASPER_TOKEN_VALUE=$(read_kasper_token) || exit 1
    SERVER_URL=$(server_base_url)
    SCANNER_OS=$(normalized_os)
    SCANNER_ARCH=$(normalized_arch)
    printf '%s\n' "$pushed" >"$WORK_DIR/pushed"
    while IFS=$TAB read -r branch commit; do
        if [ ! -f "$WORK_DIR/graph.$commit" ]; then
            scan_commit "$commit" "$WORK_DIR/graph.$commit"
        fi
        write_payload "$branch" "$commit" "$WORK_DIR/graph.$commit"
        upload_payload "$branch"
    done <"$WORK_DIR/pushed"
}

main "$@"
