#!/usr/bin/env bash
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
sample="$root/hook/sample"
script=${KASPER_HOOK_SCRIPT:-$root/hook/v1/script.sh}
cache="$sample/.cache"
reports="$sample/reports"
script_timeout=${KASPER_SAMPLE_SCRIPT_TIMEOUT:-300}
scanner_timeout=${KASPER_SAMPLE_SCANNER_TIMEOUT:-900}
clone_timeout=${KASPER_SAMPLE_CLONE_TIMEOUT:-900}
max_size_mb=${KASPER_SAMPLE_MAX_SIZE_MB:-2048}
snapshot=${KASPER_SAMPLE_SNAPSHOT:-$(date -u +%F)}
keep=${KEEP:-0}

syft_image="anchore/syft:v1.57.1@sha256:03215d0e98b661d0ecbc8575dbc14d65be1743b5de5df6410aecb7e80f95b060"
osv_image="ghcr.io/google/osv-scanner:v2.7.1@sha256:a70ffffc2bfd33482953e5d6b64c6fcdb30239717a07b0f0d3ab2859ce3e4cde"
python_image="kasper-hook-sample-python:1"

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1 GIT_TERMINAL_PROMPT=0 GIT_LFS_SKIP_SMUDGE=1
export LC_ALL=C
sample_email="sample@kasper.invalid"

usage() {
  echo "usage: hook/sample/run.sh [<count, default 50>] [<seed, default random>]" >&2
  exit 2
}

say() { printf '%s\n' "$*" >&2; }

now_ms() { date +%s%3N; }

seconds_since() {
  local elapsed=$(($(now_ms) - $1))
  printf '%d.%03d' $((elapsed / 1000)) $((elapsed % 1000))
}

[ "$#" -le 2 ] || usage
count=${1:-50}
seed=${2:-}
[[ "$count" =~ ^[1-9][0-9]*$ ]] || usage
if [ -z "$seed" ]; then
  seed=$(((RANDOM << 15 | RANDOM) % 1000000))
fi
[[ "$seed" =~ ^[0-9]+$ ]] || usage
[[ "$snapshot" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] || {
  say "KASPER_SAMPLE_SNAPSHOT must be a date like 2026-01-31"
  exit 2
}
[ -f "$script" ] || {
  say "missing $script"
  exit 1
}
command -v docker >/dev/null || {
  say "hook-sample needs Docker"
  exit 1
}

docker_as_user() { docker run --rm -u "$(id -u):$(id -g)" "$@"; }

in_python_image() {
  local docker_args=()
  while [ "$1" != "--" ]; do
    docker_args+=("$1")
    shift
  done
  shift
  docker_as_user -v "$sample:/sample:ro" "${docker_args[@]}" "$python_image" python -I "$@"
}

prepare_images() {
  local image
  for image in "$syft_image" "$osv_image"; do
    docker image inspect "$image" >/dev/null 2>&1 || docker pull -q "$image" >/dev/null
  done
  docker build -q -t "$python_image" -f "$sample/python.Dockerfile" "$sample" >/dev/null
}

tool_version() {
  docker run --rm "$@" 2>/dev/null | awk '/^Version:/ || /^osv-scanner version:/ { print $NF; exit }'
}

write_run_meta() {
  local script_sha script_dirty="" harness_sha
  script_sha=$(git -C "$root" log -1 --format=%h -- "$script" 2>/dev/null || true)
  git -C "$root" diff --quiet HEAD -- "$script" 2>/dev/null || script_dirty=" (with uncommitted changes)"
  harness_sha=$(git -C "$root" log -1 --format=%h -- hook/sample 2>/dev/null || true)
  {
    printf 'seed\t%s\n' "$seed"
    printf 'count\t%s\n' "$count"
    printf 'started\t%s\n' "$(date -u '+%Y-%m-%d %H:%M UTC')"
    printf 'script_sha\t%s\n' "${script_sha:-uncommitted}"
    printf 'script_dirty\t%s\n' "$script_dirty"
    printf 'harness_sha\t%s\n' "${harness_sha:-uncommitted}"
    printf 'syft_image\t%s\n' "$syft_image"
    printf 'osv_image\t%s\n' "$osv_image"
    printf 'syft_version\t%s\n' "$(tool_version "$syft_image" version)"
    printf 'osv_version\t%s\n' "$(tool_version "$osv_image" --version)"
    printf 'host\t%s, bash %s, %s\n' "$(uname -sm)" "${BASH_VERSION%%(*}" "$(awk --version 2>/dev/null | head -1 | cut -d, -f1)"
    printf 'script_timeout\t%s\n' "$script_timeout"
    printf 'scanner_timeout\t%s\n' "$scanner_timeout"
  } >"$run/meta.tsv"
}

draw_sample() {
  local token_args=()
  if [ -n "${GITHUB_TOKEN:-}" ]; then
    token_args=(-e GITHUB_TOKEN)
  else
    say "warning: GITHUB_TOKEN is not set; GitHub search is limited to 10 requests per minute, sampling will be slow"
  fi
  mkdir -p "$cache/github"
  in_python_image "${token_args[@]}" -v "$cache/github:/github" -v "$run:/run" -- /sample/sample.py --count "$count" --seed "$seed" --snapshot "$snapshot" \
    --max-size-mb "$max_size_mb" --cache /github --meta /run/sample.json >"$run/sample.tsv"
}

clone_repo() {
  local url=$1 branch=$2 dir=$3 branch_args=()
  [ -z "$branch" ] || branch_args=(--branch "$branch")
  rm -rf "$dir"
  mkdir -p "$(dirname "$dir")"
  timeout -k 10 "$clone_timeout" git clone -q --depth 1 --single-branch --no-tags "${branch_args[@]}" \
    "$url" "$dir" </dev/null 2>"$dir.clone-error" &&
    git -C "$dir" config user.email "$sample_email"
}

run_timed() {
  local name=$1 start status=0
  shift
  start=$(now_ms)
  "$@" || status=$?
  printf '%s %s\n' "$status" "$(seconds_since "$start")" >"$out/$name.status"
}

run_kasper() {
  (cd "$1" && exec timeout -k 10 "$script_timeout" bash "$script" --user-mode) \
    >"$out/kasper.json" 2>"$out/kasper.stderr" </dev/null
}

run_container() {
  local name=$1 status=0
  shift
  timeout -k 15 "$scanner_timeout" docker run --rm --name "$name" --network none -u "$(id -u):$(id -g)" "$@" </dev/null ||
    status=$?
  docker rm -f "$name" >/dev/null 2>&1 || true
  return "$status"
}

run_syft() {
  run_container "kasper-sample-syft-$$" -v "$1:/src:ro" -e SYFT_CHECK_FOR_APP_UPDATE=false \
    -e SYFT_FILE_METADATA_SELECTION=none -e SYFT_FILE_METADATA_DIGESTS= -e SYFT_JAVASCRIPT_INCLUDE_DEV_DEPENDENCIES=true \
    "$syft_image" scan dir:/src -o syft-json -q >"$out/syft.json" 2>"$out/syft.stderr"
}

run_osv() {
  run_container "kasper-sample-osv-$$" -v "$1:/src:ro" "$osv_image" scan source -r --offline \
    --x-disable-plugins vulnmatch/osvlocal --no-call-analysis=all --allow-no-lockfiles --all-packages --format json \
    /src >"$out/osv.json" 2>"$out/osv.stderr"
}

analyse_repo() {
  if [ -d "${1:-}" ]; then
    in_python_image -v "$out:/out" -v "$1:/repo:ro" -- /sample/analyse.py repo /out /repo
  else
    in_python_image -v "$out:/out" -- /sample/analyse.py repo /out
  fi
}

scan_repo() {
  local status full_name url branch size_kb stars language created pushed html id dir sha summary
  IFS=$'\t' read -r status full_name url branch size_kb stars language created pushed html <<<"$1"
  id=${full_name//\//__}
  out="$run/repos/$id"
  dir="$cache/repos/$id"
  mkdir -p "$out"
  {
    printf 'full_name\t%s\nhtml_url\t%s\nlanguage\t%s\nstars\t%s\nsize_kb\t%s\nbranch\t%s\ncreated_at\t%s\npushed_at\t%s\n' \
      "$full_name" "$html" "$language" "$stars" "$size_kb" "$branch" "$created" "$pushed"
  } >"$out/meta.tsv"
  say "== $full_name (${language:-no language}, $stars stars, $((size_kb / 1024)) MB)"
  if ! clone_repo "$url" "$branch" "$dir"; then
    printf 'clone_error\t%s\n' "$(tr '\t\n' '  ' <"$dir.clone-error" | cut -c1-200)" >>"$out/meta.tsv"
    say "   clone failed: $(tail -1 "$dir.clone-error")"
    rm -rf "$dir" "$dir.clone-error"
    analyse_repo >/dev/null || true
    return 0
  fi
  rm -f "$dir.clone-error"
  sha=$(git -C "$dir" rev-parse HEAD)
  printf 'sha\t%s\n' "$sha" >>"$out/meta.tsv"
  run_timed kasper run_kasper "$dir"
  run_timed syft run_syft "$dir"
  run_timed osv run_osv "$dir"
  if summary=$(analyse_repo "$dir"); then
    say "   ${sha:0:12}: $summary"
  else
    say "   analysis failed"
    failures=$((failures + 1))
  fi
  [ "$keep" = 1 ] || rm -rf "$dir"
}

main() {
  local stamp report line start
  start=$(now_ms)
  stamp=$(date -u +%Y%m%dT%H%M%SZ)
  run="$cache/runs/$stamp-seed$seed"
  report="$reports/$stamp-seed$seed.md"
  failures=0
  mkdir -p "$run/repos" "$reports"
  say "hook sample: $count repositories, seed $seed (rerun with: just hook-sample $count $seed)"
  prepare_images
  write_run_meta
  if ! draw_sample; then
    say "hook sample: drawing the sample failed"
    exit 1
  fi
  while IFS= read -r line; do
    case "$line" in sample$'\t'*) scan_repo "$line" ;; esac
  done <"$run/sample.tsv"
  if ! in_python_image -v "$run:/run:ro" -v "$reports:/reports" -v "$root/coverage.md:/coverage.md:ro" -- \
    /sample/analyse.py report /run "/reports/$stamp-seed$seed.md" /coverage.md; then
    say "hook sample: writing the report failed (raw results in $run)"
    exit 1
  fi
  say "hook sample: done in $(seconds_since "$start")s, seed $seed"
  say "report: $report"
  say "raw results: $run"
  [ "$failures" -eq 0 ] || {
    say "hook sample: $failures repositories could not be analysed"
    exit 1
  }
}

main
