#!/usr/bin/env bash
# End-to-end test of the Kasper hook script against real repositories.
#
#   hook/e2e/run.sh [<filter>]
#
# For every repository in hook/e2e/corpus.tsv (or only those whose id or
# primary ecosystem equals <filter>) it:
#   1. fetches the pinned commit as a shallow, blobless partial clone into
#      dist/e2e-cache/repos/<id> with only the manifests checked out (reruns
#      reuse the clone and work offline);
#   2. lists the manifests the hook should pick up (same file names and
#      excluded directories as the hook's documentation);
#   3. computes the expected technologies with each ecosystem's own tooling in
#      pinned Docker images (hook/e2e/oracle/*; results are cached per commit
#      and oracle version):
#        npm    @npmcli/arborist loadVirtual (bundled with the image's npm);
#               npm-package-arg and semver for package.json without a lockfile
#        yarn   @yarnpkg/lockfile (classic) and @yarnpkg/parsers parseSyml
#               (berry), workspaces matched with minimatch
#        pnpm   js-yaml
#        bun    jsonc-parser
#        Go     go mod edit -json
#        PyPI   pip-requirements-parser + packaging for requirements files
#               (with pip-compile/uv "# via" edges); tomllib, json,
#               configparser, ast and packaging for pyproject.toml, Pipfile,
#               setup.cfg, setup.py, poetry.lock, uv.lock, pdm.lock,
#               Pipfile.lock, pylock.toml, .python-version and runtime.txt;
#               conda's environment loader and MatchSpec for environment.yml
#        Maven  Maven's DefaultModelBuilder, resolving parents and BOMs
#               among the repository's own poms only
#        Gradle tomllib for version catalogs, line parsers for lockfiles
#               and the wrapper, hand-reviewed build script records from
#               hook/e2e/gradle-reviewed/<id>.tsv
#        Rust, PHP, Ruby manifests without a lockfile: tomllib with Cargo's
#               rules, Composer's VersionParser, Bundler's Dsl (Gemfile) and
#               Prism (gemspec literals)
#        .NET   MSBuild evaluation with the SDK's own assemblies, NuGet's
#               lockfile reader and NuGetFramework for target frameworks
#        Swift  Package.resolved decoded like SwiftPM's pin store (v1 to v3),
#               direct dependencies from `swift package dump-package`
#        Dart   package:yaml with pub's lockfile rules for pubspec.lock,
#               pubspec_parse and pub_semver for pubspec.yaml without a lock
#   4. runs `script.sh --user-mode` twice (timed; both outputs must be
#      byte-identical) and validates the JSON with check-payload.py;
#   5. diffs expected and actual records for the whole repository (identical
#      technologies from several manifests merge, as in the hook): missing,
#      extra, wrong version, wrong direct flag, wrong source, edge differences,
#      plus every warning the script printed;
#   6. drops differences listed in hook/e2e/allowlist.tsv and fails on the rest
#      (and on allowlist entries that no longer match anything);
#   7. reruns the script under bash 3.2 with busybox awk and with mawk
#      (image kasper-hook-portability:bash-3.2.57, as `just hook-test-portable`)
#      and requires byte-identical output.
#
# Needs network access (first fetch, image pulls) and Docker; on the host only
# bash, git and coreutils/awk are used. Outputs of the last run are kept in
# dist/e2e-cache/results/<id>/ for inspection.
#
# Environment:
#   KASPER_HOOK_SCRIPT     script to test (default hook/v1/script.sh)
#   KASPER_E2E_TIME_LIMIT  seconds one host run may take (default 60)
#   KASPER_E2E_PORTABLE    0 skips step 7 (default 1)
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
e2e="$root/hook/e2e"
script=${KASPER_HOOK_SCRIPT:-$root/hook/v1/script.sh}
cache="$root/dist/e2e-cache"
results="$cache/results"
time_limit=${KASPER_E2E_TIME_LIMIT:-60}
portable=${KASPER_E2E_PORTABLE:-1}

node_image="node:22.21.1-alpine3.22"
go_image="golang:1.25.4-alpine3.22"
maven_image="maven:3.9.11-eclipse-temurin-21-alpine"
composer_image="composer:2.8.12"
ruby_image="ruby:3.4.7-alpine3.22"
conda_image="condaforge/miniforge3:25.9.1-0"
python_image="kasper-hook-e2e-python:1"
container_oracle_image="kasper-hook-e2e-container:1"
node_oracle_image="kasper-hook-e2e-node:1"
nuget_oracle_image="kasper-hook-e2e-nuget:1"
swift_oracle_image="kasper-hook-e2e-swift:1"
pub_oracle_image="kasper-hook-e2e-pub:1"
portable_image="kasper-hook-portability:bash-3.2.57"

# The fetched repositories and the script must not see the user's git config
# (signing, aliases, hooks); user.email is set per cache repository.
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 GIT_TERMINAL_PROMPT=0
export LC_ALL=C
e2e_email="e2e@kasper.invalid"

usage() {
  echo "usage: hook/e2e/run.sh [<repo id or ecosystem>]" >&2
  exit 2
}

[ "$#" -le 1 ] || usage
filter=${1:-}
case "$filter" in -*) usage ;; esac
[ -f "$script" ] || {
  echo "missing $script" >&2
  exit 1
}
command -v docker >/dev/null || {
  echo "hook-e2e needs Docker" >&2
  exit 1
}

say() { printf '%s\n' "$*" >&2; }

now_ms() { date +%s%3N; }

seconds_since() { # <start ms> -> "1.234"
  local elapsed=$(($(now_ms) - $1))
  printf '%d.%03d' $((elapsed / 1000)) $((elapsed % 1000))
}

docker_run() { # docker run as the calling user, removed afterwards
  docker run --rm -u "$(id -u):$(id -g)" "$@"
}

# --- Corpus ---------------------------------------------------------------

corpus=()
while IFS=$'\t' read -r id ecosystem url sha notes; do
  case "$id" in '' | '#'*) continue ;; esac
  [[ "$sha" =~ ^[0-9a-f]{40}$ ]] || {
    say "corpus.tsv: $id: '$sha' is not a full commit sha"
    exit 1
  }
  if [ -z "$filter" ] || [ "$filter" = "$id" ] || [ "$filter" = "$ecosystem" ]; then
    corpus+=("$id"$'\t'"$ecosystem"$'\t'"$url"$'\t'"$sha"$'\t'"$notes")
  fi
done <"$e2e/corpus.tsv"
[ "${#corpus[@]}" -gt 0 ] || {
  say "no corpus entry matches '$filter' (use a repo id or npm, yarn, pnpm, bun, gomod, requirements, python, pipenv, conda, maven, gradle, cargo, composer, bundler, nuget, swift, pub, actions, container, runtime)"
  exit 2
}

# --- Images ---------------------------------------------------------------

prepare_images() {
  local image
  for image in "$node_image" "$go_image" "$maven_image" "$composer_image" "$ruby_image" "$conda_image"; do
    docker image inspect "$image" >/dev/null 2>&1 || docker pull -q "$image" >/dev/null
  done
  docker build -q -t "$python_image" -f "$e2e/oracle/python.Dockerfile" "$e2e/oracle" >/dev/null
  docker build -q -t "$node_oracle_image" -f "$e2e/oracle/node.Dockerfile" "$e2e/oracle" >/dev/null
  docker build -q -t "$container_oracle_image" "$e2e/oracle/container" >/dev/null
  docker build -q -t "$nuget_oracle_image" "$e2e/oracle/nuget" >/dev/null
  docker build -q -t "$swift_oracle_image" "$e2e/oracle/swift" >/dev/null
  docker build -q -t "$pub_oracle_image" "$e2e/oracle/pub" >/dev/null
  if [ "$portable" = 1 ]; then
    printf 'FROM bash:3.2.57\nRUN apk add --no-cache git mawk\n' | docker build -q -t "$portable_image" - >/dev/null
  fi
}

# Identifies the oracle implementation; a change invalidates cached results.
oracle_version() {
  {
    printf '%s\n' "$node_image" "$go_image" "$maven_image" "$composer_image" "$ruby_image" "$conda_image"
    docker image inspect -f '{{.Id}}' "$python_image"
    docker image inspect -f '{{.Id}}' "$node_oracle_image"
    docker image inspect -f '{{.Id}}' "$container_oracle_image"
    docker image inspect -f '{{.Id}}' "$nuget_oracle_image"
    docker image inspect -f '{{.Id}}' "$swift_oracle_image"
    docker image inspect -f '{{.Id}}' "$pub_oracle_image"
    find "$e2e/oracle" -type f -print0 | sort -z | xargs -0 cat
  } | sha256sum | cut -c1-16
}

# --- Fetch ----------------------------------------------------------------

# These run in `||` context, where set -e is off, so every step checks errors.
clone_commit() { # <dir> <url> <sha>
  mkdir -p "$1" &&
    git -C "$1" init -q &&
    git -C "$1" remote add origin "$2" &&
    git -C "$1" fetch -q --depth 1 --filter=blob:none origin "$3" </dev/null &&
    check_out_manifests "$1" "$3"
}

# Checking out only the manifests downloads exactly the blobs the hook and
# the oracles read, in one batch. Cached clones get the current patterns too.
check_out_manifests() { # <dir> <sha>
  git -C "$1" sparse-checkout set --no-cone 'package-lock.json' 'npm-shrinkwrap.json' 'yarn.lock' 'pnpm-lock.yaml' \
    'bun.lock' 'package.json' 'go.mod' 'requirements*.txt' 'pom.xml' '*.gradle' '*.gradle.kts' 'gradle.properties' \
    '*.lockfile' '*.versions.toml' 'gradle-wrapper.properties' '*requirements*.txt' '*requirements*.in' \
    '**/requirements/*.txt' '**/requirements/*.in' 'pyproject.toml' 'poetry.lock' 'uv.lock' 'pdm.lock' 'Pipfile' \
    'Pipfile.lock' 'setup.cfg' 'setup.py' '.python-version' 'runtime.txt' 'Dockerfile' 'Dockerfile.*' 'Containerfile' \
    'Containerfile.*' '*.Dockerfile' '*.dockerfile' 'docker-compose*.yml' 'docker-compose*.yaml' 'compose*.yml' \
    'compose*.yaml' '.nvmrc' '.node-version' '.ruby-version' '.java-version' '.go-version' '.terraform-version' \
    '.tool-versions' '.sdkmanrc' 'mise.toml' '.mise.toml' 'rust-toolchain' 'rust-toolchain.toml' 'Cargo.lock' \
    'composer.lock' 'composer.json' 'Gemfile.lock' 'gems.locked' '*.csproj' '*.fsproj' '*.vbproj' 'packages.config' \
    'packages.lock.json' 'packages.*.lock.json' 'global.json' 'Directory.Build.props' 'Directory.Build.targets' \
    'Directory.Packages.props' 'environment.yml' 'environment.yaml' 'pylock.toml' 'pylock.*.toml' 'Cargo.toml' 'Gemfile' \
    'gems.rb' '*.gemspec' 'Package.resolved' 'Package.swift' 'pubspec.lock' 'pubspec.yaml' \
    '/.github/workflows/*.yml' '/.github/workflows/*.yaml' 'action.yml' 'action.yaml' </dev/null 2>/dev/null &&
    git -C "$1" -c advice.detachedHead=false checkout -q --detach "$2" </dev/null
}

fetch_repo() { # <id> <url> <sha>
  local id=$1 url=$2 sha=$3 dir="$cache/repos/$1"
  if [ "$(git -C "$dir" rev-parse -q --verify HEAD 2>/dev/null)" != "$sha" ] ||
    [ "$(git -C "$dir" remote get-url origin 2>/dev/null)" != "$url" ]; then
    say "fetching $id at ${sha:0:12} from $url"
    rm -rf "$dir"
    if ! clone_commit "$dir" "$url" "$sha"; then
      rm -rf "$dir"
      return 1
    fi
  else
    check_out_manifests "$dir" "$sha" || return 1
  fi
  git -C "$dir" config user.email "$e2e_email"
}

# Prints "<ecosystem>\t<path>" for every manifest of the commit, using the
# hook's documented rules: regular files (no symlinks) named package-lock.json,
# npm-shrinkwrap.json, yarn.lock, pnpm-lock.yaml, bun.lock, go.mod,
# requirements files, Python project files, pom.xml, Gradle build files,
# Package.resolved or pubspec.lock,
# outside the excluded directories (dependency,
# virtualenv, cache and fixture directories) and not named like a secret.
# Every package.json passing the same rules is listed as "package-json".
# package.json, Cargo.toml, composer.json, Gemfile, gems.rb, *.gemspec and
# pubspec.yaml files without a lockfile of their ecosystem in their directory or
# above are listed as "npm-manifest", "cargo-manifest", "composer-manifest",
# "bundler-manifest", "pub-manifest".
list_manifests() { # <repo dir>
  git -C "$1" ls-tree -r -z --full-tree HEAD | tr '\n\0' '\001\n' | awk -F'\t' '
    BEGIN {
      n = split("node_modules bower_components jspm_packages vendor third_party Pods Carthage .yarn .venv venv site-packages __pycache__ .build .dart_tool .pub-cache .git testdata __fixtures__", names, " ")
      for (i = 1; i <= n; i++) excluded[names[i]] = 1
      fixture_parent["test"] = fixture_parent["tests"] = fixture_parent["spec"] = 1
    }
    {
      split($1, meta, " ")
      if (meta[2] != "blob" || meta[1] == "120000") next
      path = $2
      count = split(path, part, "/")
      for (i = 1; i < count; i++) {
        if (part[i] in excluded) next
        if ((part[i] in fixture_parent) && i + 1 < count && part[i + 1] == "fixtures") next
      }
      name = part[count]
      dotnet_build_output = 0
      for (i = 1; i < count; i++) if (part[i] == "obj" || part[i] == "bin") dotnet_build_output = 1
      if (!dotnet_build_output && (name ~ /.\.(csproj|fsproj|vbproj)$/ || name == "packages.config")) dotnet_project_found = 1
      if (!dotnet_build_output && (name ~ /.\.(csproj|fsproj|vbproj)$/ || name ~ /^(packages\.config|packages(\..+)?\.lock\.json|global\.json|Directory\.Build\.props|Directory\.Build\.targets|Directory\.Packages\.props)$/)) nuget_file[++nuget_count] = path
      if (tolower(name) ~ /^(\.env.*|\.npmrc|\.pypirc|\.netrc|\.git-credentials|\.dockercfg|\.htpasswd|credentials.*|secrets?(\..*)?|.*\.(pem|key|p12|pfx|jks|keystore|kdbx))$/) next
      if (path ~ /^\.github\/workflows\/[^\/]+\.ya?ml$/ || name ~ /^action\.ya?ml$/) print "actions\t" path
      if (name == "package-lock.json" || name == "npm-shrinkwrap.json") print "npm\t" path
      else if (name == "yarn.lock") print "yarn\t" path
      else if (name == "pnpm-lock.yaml") print "pnpm\t" path
      else if (name == "bun.lock") print "bun\t" path
      else if (name == "package.json") {
        print "package-json\t" path
        package_json[path] = substr(path, 1, length(path) - length(name))
        unlocked["npm-manifest", path] = package_json[path]
      }
      else if (name == "go.mod") print "gomod\t" path
      else if (name ~ /^requirements.*\.(txt|in)$/ || name ~ /.[-_]requirements\.(txt|in)$/) print "requirements\t" path
      else if (count > 1 && part[count - 1] == "requirements" && name ~ /.\.(txt|in)$/) print "requirements\t" path
      else if (name ~ /^(pyproject\.toml|poetry\.lock|uv\.lock|pdm\.lock|pylock\.([^.]+\.)?toml|Pipfile|setup\.cfg|setup\.py|\.python-version|runtime\.txt)$/) print "python\t" path
      else if (name ~ /^environment\.ya?ml$/) print "conda\t" path
      else if (name == "Cargo.toml") unlocked["cargo-manifest", path] = substr(path, 1, length(path) - length(name))
      else if (name == "composer.json") unlocked["composer-manifest", path] = substr(path, 1, length(path) - length(name))
      else if (name == "Gemfile" || name == "gems.rb" || name ~ /.\.gemspec$/) unlocked["bundler-manifest", path] = substr(path, 1, length(path) - length(name))
      else if (name == "pubspec.yaml") unlocked["pub-manifest", path] = substr(path, 1, length(path) - length(name))
      else if (name == "Package.resolved") print "swift\t" path
      else if (name == "pubspec.lock") print "pub\t" path
      else if (name == "Pipfile.lock") print "pipenv\t" path
      else if (name == "Cargo.lock") print "cargo\t" path
      else if (name == "composer.lock") print "composer\t" path
      else if (name == "Gemfile.lock" || name == "gems.locked") print "bundler\t" path
      else if (name == "pom.xml") print "maven\t" path
      else if (name ~ /.\.gradle(\.kts)?$/ || name == "gradle.properties" || name ~ /^((buildscript|settings)-)?gradle\.lockfile$/) print "gradle\t" path
      else if (count > 1 && part[count - 1] == "gradle" && name ~ /.\.versions\.toml$/) print "gradle\t" path
      else if (count > 2 && part[count - 2] == "gradle" && part[count - 1] == "dependency-locks" && name ~ /.\.lockfile$/) print "gradle\t" path
      else if (count > 2 && part[count - 2] == "gradle" && part[count - 1] == "wrapper" && name == "gradle-wrapper.properties") print "gradle\t" path
      else if (name !~ /\.dockerignore$/ && (name ~ /^(Dockerfile|Containerfile)(\..+)?$/ || name ~ /.\.[Dd]ockerfile$/ || name ~ /^(docker-)?compose([.-][^\/]*)?\.ya?ml$/)) print "container\t" path
      else if (name ~ /^(\.nvmrc|\.node-version|\.ruby-version|\.java-version|\.go-version|\.terraform-version|\.tool-versions|\.sdkmanrc|\.?mise\.toml|rust-toolchain|rust-toolchain\.toml)$/) print "runtime\t" path
      if (name ~ /^(package-lock\.json|npm-shrinkwrap\.json|yarn\.lock|pnpm-lock\.yaml|bun\.lockb?)$/) lockfile_directory[substr(path, 1, length(path) - length(name))] = 1
      if (name ~ /^(package-lock\.json|npm-shrinkwrap\.json|yarn\.lock|pnpm-lock\.yaml|bun\.lock)$/) covered["npm-manifest", substr(path, 1, length(path) - length(name))] = 1
      if (name == "Cargo.lock") covered["cargo-manifest", substr(path, 1, length(path) - length(name))] = 1
      if (name == "composer.lock") covered["composer-manifest", substr(path, 1, length(path) - length(name))] = 1
      if (name == "Gemfile.lock" || name == "gems.locked") covered["bundler-manifest", substr(path, 1, length(path) - length(name))] = 1
      if (name == "pubspec.lock") covered["pub-manifest", substr(path, 1, length(path) - length(name))] = 1
    }
    END {
      for (key in unlocked) {
        split(key, parts, SUBSEP)
        directory = unlocked[key]
        while (!((parts[1], directory) in covered) && directory != "") sub(/[^\/]*\/$/, "", directory)
        if (!((parts[1], directory) in covered)) print parts[1] "\t" parts[2]
      }
      for (path in package_json) if (package_json[path] in lockfile_directory) print "runtime\t" path
      if (dotnet_project_found) for (i = 1; i <= nuget_count; i++) print "nuget\t" nuget_file[i]
    }' | sort
}

# --- Oracles --------------------------------------------------------------

run_oracle() { # <ecosystem> <repo dir> <package.json list> <paths...>; records on stdout
  local ecosystem=$1 repo=$2 package_json_list=$3
  shift 3
  local mounts=(-v "$e2e/oracle:/oracle:ro" -v "$repo:/repo:ro")
  case "$ecosystem" in
    npm) docker_run "${mounts[@]}" "$node_image" node /oracle/npm-oracle.js /repo "$@" ;;
    yarn | pnpm | bun)
      docker_run "${mounts[@]}" -v "$package_json_list:/package-json.txt:ro" "$node_oracle_image" \
        node /oracle/js-lockfile-oracle.js "$ecosystem" /repo /package-json.txt "$@"
      ;;
    gomod)
      mkdir -p "$cache/go-build"
      docker_run "${mounts[@]}" -v "$cache/go-build:/gocache" -e GOCACHE=/gocache -e GOTOOLCHAIN=local -w /tmp \
        "$go_image" go run /oracle/gomod-oracle.go /repo "$@"
      ;;
    requirements) docker_run "${mounts[@]}" "$python_image" python -I /oracle/requirements-oracle.py /repo "$@" ;;
    python | pipenv) docker_run "${mounts[@]}" "$python_image" python -I /oracle/python-oracle.py "$ecosystem" /repo "$@" ;;
    maven)
      docker_run "${mounts[@]}" --entrypoint java "$maven_image" \
        -cp '/usr/share/maven/lib/*' /oracle/MavenOracle.java /repo "$@"
      ;;
    gradle)
      docker_run "${mounts[@]}" -v "$reviewed_records:/reviewed.tsv:ro" "$python_image" \
        python -I /oracle/gradle-oracle.py /repo /reviewed.tsv "$@"
      ;;
    cargo) docker_run "${mounts[@]}" "$python_image" python -I /oracle/cargo-oracle.py /repo "$@" ;;
    composer) docker_run "${mounts[@]}" --entrypoint php "$composer_image" /oracle/composer-oracle.php /repo "$@" ;;
    bundler) docker_run "${mounts[@]}" -e HOME=/tmp -w /tmp "$ruby_image" ruby /oracle/bundler-oracle.rb /repo "$@" ;;
    npm-manifest) docker_run "${mounts[@]}" "$node_image" node /oracle/npm-manifest-oracle.js /repo "$@" ;;
    conda) docker_run --network none "${mounts[@]}" -e HOME=/tmp "$conda_image" python -I /oracle/conda-oracle.py /repo "$@" ;;
    cargo-manifest) docker_run "${mounts[@]}" "$python_image" python -I /oracle/cargo-manifest-oracle.py /repo "$@" ;;
    composer-manifest)
      docker_run --network none "${mounts[@]}" --entrypoint php "$composer_image" /oracle/composer-manifest-oracle.php /repo "$@"
      ;;
    bundler-manifest)
      docker_run --network none "${mounts[@]}" -e HOME=/tmp -w /tmp "$ruby_image" ruby /oracle/gem-manifest-oracle.rb /repo "$@"
      ;;
    nuget) docker_run --network none -v "$repo:/repo:ro" "$nuget_oracle_image" /repo "$@" ;;
    swift) docker_run --network none -e HOME=/tmp -v "$repo:/repo:ro" "$swift_oracle_image" swift-oracle /repo "$@" ;;
    pub) docker_run --network none -v "$repo:/repo:ro" "$pub_oracle_image" pub-oracle lock /repo "$@" ;;
    pub-manifest) docker_run --network none -v "$repo:/repo:ro" "$pub_oracle_image" pub-oracle manifest /repo "$@" ;;
    container) docker_run -v "$repo:/repo:ro" "$container_oracle_image" container-oracle /repo "$@" ;;
    runtime) docker_run "${mounts[@]}" "$python_image" python -I /oracle/runtime-oracle.py /repo "$@" ;;
    actions) docker_run --network none "${mounts[@]}" "$python_image" python -I /oracle/actions-oracle.py /repo "$@" ;;
  esac
}

reviewed_records_of() {
  if [ -f "$e2e/gradle-reviewed/$1.tsv" ]; then
    printf '%s\n' "$e2e/gradle-reviewed/$1.tsv"
  else
    printf '%s\n' /dev/null
  fi
}

expected_records() { # <id> <repo dir> <manifests file> <out dir>; writes expected.raw
  local id=$1 repo=$2 manifests=$3 out=$4 ecosystem key cached paths
  reviewed_records=$(reviewed_records_of "$id")
  : >"$out/expected.raw"
  : >"$out/oracle.log"
  awk -F'\t' '$1 == "package-json" { print $2 }' "$manifests" >"$out/package-json.txt"
  for ecosystem in npm npm-manifest yarn pnpm bun gomod requirements python pipenv conda maven gradle cargo cargo-manifest composer composer-manifest bundler bundler-manifest nuget swift pub pub-manifest actions container runtime; do
    mapfile -t paths < <(awk -F'\t' -v e="$ecosystem" '$1 == e { print $2 }' "$manifests")
    [ "${#paths[@]}" -gt 0 ] || continue
    key=$( (printf '%s\n' "$id" "$(git -C "$repo" rev-parse HEAD)" "$oracle_key" "${paths[@]}" && cat "$out/package-json.txt" "$reviewed_records") | sha256sum | cut -c1-16)
    cached="$cache/oracle/$id.$ecosystem.$key"
    if [ ! -f "$cached.tsv" ]; then
      mkdir -p "$cache/oracle"
      rm -f "$cache/oracle/$id.$ecosystem."*
      if ! run_oracle "$ecosystem" "$repo" "$out/package-json.txt" "${paths[@]}" >"$cached.tmp" 2>"$cached.log"; then
        cat "$cached.log" >>"$out/oracle.log"
        say "  $ecosystem oracle failed:"
        sed 's/^/    /' "$cached.log" | tail -20 >&2
        rm -f "$cached.tmp"
        return 1
      fi
      mv "$cached.tmp" "$cached.tsv"
    fi
    cat "$cached.tsv" >>"$out/expected.raw"
    cat "$cached.log" >>"$out/oracle.log"
  done
}

# Merges the per-manifest oracle records into repository-level records, the
# way the hook merges its graph: one node per kind/ecosystem/name/version,
# direct if any manifest says so, all sources kept (comma-separated); edges
# deduplicated, self-edges dropped (the hook never emits a node depending on
# itself); a Maven, PyPI, NuGet, npm, Packagist, crates.io, RubyGems, SwiftURL or
# Pub package or a container image without a version is dropped when the same
# package also has a version.
merge_expected() { # <raw> <out>
  awk -F'\t' -v OFS='\t' '
    $1 == "node" {
      key = $2 OFS $3 OFS $4 OFS $5
      if (!(key in direct)) { order[++count] = key; direct[key] = $6; sources[key] = $7; next }
      if ($6 == "true") direct[key] = "true"
      else if ($6 == "false" && direct[key] == "") direct[key] = "false"
      if (index("," sources[key] ",", "," $7 ",") == 0) sources[key] = sources[key] "," $7
      next
    }
    $1 == "edge" && $3 != $4 { edges[$2 OFS $3 OFS $4] = 1 }
    END {
      for (i = 1; i <= count; i++) {
        split(order[i], f, OFS)
        if (f[4] != "") versioned[f[1] OFS f[2] OFS f[3]] = 1
      }
      for (i = 1; i <= count; i++) {
        split(order[i], f, OFS)
        if (f[2] ~ /^(Maven|PyPI|NuGet|docker|npm|Packagist|crates\.io|RubyGems|SwiftURL|Pub|GitHub Actions)$/ && f[4] == "" && ((f[1] OFS f[2] OFS f[3]) in versioned)) continue
        print "node", order[i], direct[order[i]], sources[order[i]]
      }
      for (edge in edges) print "edge", edge
    }' "$1" | sort >"$2"
}

# --- Comparison -----------------------------------------------------------

# Prints one difference per line: type, ecosystem, subject, detail, info.
compare_records() { # <expected> <actual>
  awk -F'\t' -v OFS='\t' '
    function id(name, version) { return name "@" version }
    FILENAME == ARGV[1] && $1 == "node" {
      key = $2 OFS $3 OFS $4 OFS $5
      expected[key] = $6; expected_sources[key] = $7
      next
    }
    FILENAME == ARGV[1] && $1 == "edge" { expected_edge[$2 OFS $3 OFS $4] = 1; next }
    $1 == "node" {
      key = $2 OFS $3 OFS $4 OFS $5
      actual[key] = $6; actual_source[key] = $7
      next
    }
    $1 == "edge" { actual_edge[$2 OFS $3 OFS $4] = 1 }
    END {
      for (key in expected) if (!(key in actual)) note_missing(key)
      for (key in actual) {
        if (!(key in expected)) { note_extra(key); continue }
        split(key, f, OFS)
        if ((actual[key] == "true") != (expected[key] == "true"))
          print "direct", f[2], id(f[3], f[4]), "expected=" expected[key] " got=" actual[key], "sources " expected_sources[key]
        if (index("," expected_sources[key] ",", "," actual_source[key] ",") == 0)
          print "source", f[2], id(f[3], f[4]), "got=" actual_source[key], "expected one of " expected_sources[key]
      }
      for (name in missing_count) {
        if (missing_count[name] == 1 && extra_count[name] == 1) {
          split(name, f, OFS)
          print "version", f[2], f[3], "expected=" missing_version[name] " got=" extra_version[name], "sources " missing_sources[name]
          paired[name] = 1
        }
      }
      for (key in expected) if (!(key in actual)) {
        split(key, f, OFS)
        if (!((f[1] OFS f[2] OFS f[3]) in paired))
          print "missing", f[2], id(f[3], f[4]), "direct=" expected[key], "sources " expected_sources[key]
      }
      for (key in actual) if (!(key in expected)) {
        split(key, f, OFS)
        if (!((f[1] OFS f[2] OFS f[3]) in paired))
          print "extra", f[2], id(f[3], f[4]), "direct=" actual[key], "source " actual_source[key]
      }
      for (edge in expected_edge) if (!(edge in actual_edge)) { split(edge, f, OFS); print "missing-edge", f[1], f[2] " -> " f[3], "-", "" }
      for (edge in actual_edge) if (!(edge in expected_edge)) { split(edge, f, OFS); print "extra-edge", f[1], f[2] " -> " f[3], "-", "" }
    }
    function note_missing(key,   f, name) {
      split(key, f, OFS); name = f[1] OFS f[2] OFS f[3]
      missing_count[name]++; missing_version[name] = f[4]; missing_sources[name] = expected_sources[key]
    }
    function note_extra(key,   f, name) {
      split(key, f, OFS); name = f[1] OFS f[2] OFS f[3]
      extra_count[name]++; extra_version[name] = f[4]
    }' "$1" "$2" | sort
}

# Splits differences into allowlisted ones (recorded with the allowlist line
# they matched) and unexpected ones. Allowlist fields may use * as a wildcard.
apply_allowlist() { # <id> <differences> <unexpected out> <allowed out>
  awk -F'\t' -v OFS='\t' -v repo="$1" -v unexpected="$3" -v allowed="$4" '
    function glob(pattern) {
      gsub(/[][\\.^$+?(){}|\/]/, "\\\\&", pattern)
      gsub(/\*/, ".*", pattern)
      return "^" pattern "$"
    }
    FILENAME == ARGV[1] {
      if ($0 ~ /^#/ || NF < 6) next
      if ($1 != repo && $1 != "*") next
      rules++
      rule_line[rules] = FNR
      for (i = 2; i <= 5; i++) rule[rules, i] = glob($i)
      next
    }
    {
      for (r = 1; r <= rules; r++) {
        if ($1 ~ rule[r, 2] && $2 ~ rule[r, 3] && $3 ~ rule[r, 4] && $4 ~ rule[r, 5]) {
          print rule_line[r], $0 > allowed
          next
        }
      }
      print > unexpected
    }' "$e2e/allowlist.tsv" "$2"
  touch "$3" "$4"
}

print_differences() { # <file> <indent>
  awk -F'\t' -v indent="$2" '
    { by_type[$1] = by_type[$1] sprintf("%s%-12s %-8s %s  %s%s\n", indent, $1, $2, $3, $4, ($5 == "" ? "" : "  (" $5 ")")); count[$1]++ }
    END {
      split("missing extra version direct source missing-edge extra-edge purl payload warning run", order, " ")
      for (i = 1; i in order; i++) {
        type = order[i]
        if (!(type in count)) continue
        lines = split(by_type[type], text, "\n") - 1
        for (j = 1; j <= lines && j <= 25; j++) print text[j]
        if (lines > 25) printf "%s... and %d more %s differences\n", indent, lines - 25, type
      }
    }' "$1" >&2
}

# --- Script runs ----------------------------------------------------------

run_user_mode() { # <repo dir> <out prefix>; prints the elapsed seconds
  local start status=0
  start=$(now_ms)
  (cd "$1" && bash "$script" --user-mode) >"$2.json" 2>"$2.stderr" </dev/null || status=$?
  seconds_since "$start"
  return "$status"
}

# Records of the run itself that are not graph differences.
run_problem() { printf 'run\t-\t%s\t-\t\n' "$*" >>"$out/differences"; }

test_repo() { # <corpus line>
  local id ecosystem url sha notes repo out manifests first_time second_time summary
  IFS=$'\t' read -r id ecosystem url sha notes <<<"$1"
  repo="$cache/repos/$id"
  out="$results/$id"
  rm -rf "$out"
  mkdir -p "$out"
  : >"$out/differences"
  fetch_repo "$id" "$url" "$sha" || { say "== $id: fetching $url at $sha failed"; return 1; }
  manifests="$out/manifests.tsv"
  list_manifests "$repo" >"$manifests" || { say "== $id: listing the manifests failed"; return 1; }
  summary=$(awk -F'\t' '$1 != "package-json" { n[$1]++ } END { for (e in n) printf "%s%s:%d", (s++ ? " " : ""), e, n[e] }' "$manifests")
  say "== $id (${sha:0:12}, $ecosystem): $(grep -vc '^package-json' "$manifests") manifests [${summary}]"

  if ! expected_records "$id" "$repo" "$manifests" "$out"; then
    run_problem "oracle failed (see $out/oracle.log)"
  fi

  if ! first_time=$(run_user_mode "$repo" "$out/payload"); then
    run_problem "script --user-mode exited non-zero: $(tail -1 "$out/payload.stderr")"
  fi
  if ! second_time=$(run_user_mode "$repo" "$out/payload-2"); then
    run_problem "second script run exited non-zero"
  fi
  cmp -s "$out/payload.json" "$out/payload-2.json" || run_problem "two runs printed different output (not deterministic)"
  awk -v limit="$time_limit" -v t="$first_time" 'BEGIN { exit !(t + 0 > limit + 0) }' &&
    run_problem "run took ${first_time}s, limit ${time_limit}s"
  # Every warning is a difference. A manifest the script skipped with a
  # warning is left out of the expected records: the warning (allowlisted or
  # not) already accounts for it.
  sed -n 's/^kasper: warning: //p' "$out/payload.stderr" >"$out/warnings"
  awk '{ printf "warning\t-\t%s\t-\t\n", $0 }' "$out/warnings" >>"$out/differences"
  sed -n -e 's/^skipping \(.*\) ([a-z]* parser): .*/\1/p' -e 's/^skipping \(.*\): larger than 20 MB$/\1/p' \
    "$out/warnings" >"$out/skipped-manifests"
  awk -F'\t' 'FILENAME == ARGV[1] { skipped[$0] = 1; next } !($NF in skipped)' \
    "$out/skipped-manifests" "$out/expected.raw" >"$out/expected.kept"
  merge_expected "$out/expected.kept" "$out/expected.tsv"

  # Payload problems come back already in the difference format.
  if ! docker_run -v "$e2e/oracle:/oracle:ro" -v "$out:/out:ro" "$python_image" \
    python -I /oracle/check-payload.py /out/payload.json >"$out/actual.tsv" 2>"$out/check.log"; then
    [ -s "$out/check.log" ] || run_problem "payload check failed without a message"
  fi
  cat "$out/check.log" >>"$out/differences"
  sort -o "$out/actual.tsv" "$out/actual.tsv"
  compare_records "$out/expected.tsv" "$out/actual.tsv" >>"$out/differences"

  apply_allowlist "$id" "$out/differences" "$out/unexpected" "$out/allowed"
  say "   expected $(grep -c '^node' "$out/expected.tsv") nodes / $(grep -c '^edge' "$out/expected.tsv") edges;" \
    "script $(grep -c '^node' "$out/actual.tsv") nodes / $(grep -c '^edge' "$out/actual.tsv") edges;" \
    "run ${first_time}s + ${second_time}s; $(wc -l <"$out/allowed") allowlisted, $(wc -l <"$out/unexpected") unexpected differences"
  printf '%s\t%s\n' "$id" "$first_time" >>"$results/times.tsv"
  if [ -s "$out/unexpected" ]; then
    print_differences "$out/unexpected" "   "
    return 1
  fi
}

# Byte-compares the output of bash 3.2 + busybox awk and + mawk with the host run.
test_portability() { # <ids...>
  local id flavour failed=0
  # shellcheck disable=SC2016 # the program runs in the container with its own variables
  docker_run -v "$root/hook:/hook:ro" -v "$cache/repos:/repos:ro" -v "$results:/results" \
    -e GIT_CONFIG_GLOBAL=/dev/null -e GIT_CONFIG_NOSYSTEM=1 -e HOME=/tmp \
    "$portable_image" bash -c '
      set -u
      mkdir -p /tmp/mawk-bin && ln -s "$(command -v mawk)" /tmp/mawk-bin/awk
      script=/hook/${0#*/hook/}
      for id in "$@"; do
        cd "/repos/$id" || continue
        start=$(date +%s)
        bash "$script" --user-mode >"/results/$id/portable-busybox.json" 2>"/results/$id/portable-busybox.stderr"
        middle=$(date +%s)
        PATH=/tmp/mawk-bin:$PATH bash "$script" --user-mode >"/results/$id/portable-mawk.json" 2>"/results/$id/portable-mawk.stderr"
        echo "   $id: busybox awk $((middle - start))s, mawk $(($(date +%s) - middle))s" >&2
      done' "$script" "$@" || failed=1
  for id in "$@"; do
    for flavour in busybox mawk; do
      if ! cmp -s "$results/$id/payload.json" "$results/$id/portable-$flavour.json"; then
        say "   $id: bash 3.2 + $flavour output differs from the host run (see $results/$id/portable-$flavour.*)"
        failed=1
      fi
    done
  done
  return "$failed"
}

# Allowlist entries for the repos that ran but matched nothing are stale.
check_stale_allowlist() { # <ids...>
  local ids=" $* " stale=0 line_number=0 line entry_repo used id
  used=$(for id in "$@"; do cut -f1 "$results/$id/allowed" 2>/dev/null; done | sort -u)
  while IFS= read -r line; do
    line_number=$((line_number + 1))
    case "$line" in '' | '#'*) continue ;; esac
    entry_repo=${line%%$'\t'*}
    if [ "$entry_repo" = "*" ]; then
      [ -z "$filter" ] || continue
    else
      case "$ids" in *" $entry_repo "*) ;; *) continue ;; esac
    fi
    if ! grep -qx "$line_number" <<<"$used"; then
      say "stale allowlist entry (line $line_number matched nothing): $line"
      stale=1
    fi
  done <"$e2e/allowlist.tsv"
  return "$stale"
}

main() {
  local entry id scanned=() failed=() start slowest
  start=$(now_ms)
  [[ "$script" = "$root/hook/"* ]] || {
    say "KASPER_HOOK_SCRIPT must live below $root/hook (it is mounted into the portability image)"
    exit 1
  }
  say "hook e2e: $script, ${#corpus[@]} repositories"
  prepare_images
  oracle_key=$(oracle_version)
  mkdir -p "$results"
  : >"$results/times.tsv"
  for entry in "${corpus[@]}"; do
    id=${entry%%$'\t'*}
    test_repo "$entry" || failed+=("$id")
    [ ! -s "$results/$id/payload.json" ] || scanned+=("$id")
  done
  if [ "$portable" = 1 ] && [ "${#scanned[@]}" -gt 0 ]; then
    say "== portability: bash 3.2 with busybox awk and with mawk"
    test_portability "${scanned[@]}" || failed+=("portability")
  fi
  check_stale_allowlist "${scanned[@]}" || failed+=("allowlist")
  slowest=$(sort -t$'\t' -k2,2nr "$results/times.tsv" | head -1)
  say ""
  say "hook e2e: total $(seconds_since "$start")s; slowest script run: ${slowest:+${slowest%%$'\t'*} ${slowest#*$'\t'}s}"
  if [ "${#failed[@]}" -gt 0 ]; then
    say "hook e2e: FAILED: ${failed[*]} (details in $results/<id>/)"
    exit 1
  fi
  say "hook e2e: OK"
}

main
