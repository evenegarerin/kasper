#!/usr/bin/env bash
# Build a Kasper pre-push loader release.
#
#   hook/release.sh <version> [--force]      e.g. hook/release.sh v1
#
# Cross-compiles scanner/ for linux, darwin and windows on amd64 and arm64
# into dist/hook/<version>/, renders hook/<version>.sh.tmpl into
# dist/hook/<version>/script.sh with the binaries' SHA-256 hashes, and prints the
# hash users pin in their pre-push snippet.
#
# Released loaders are immutable: an existing dist/hook/<version>/script.sh with
# different content is never overwritten unless --force is given.
#
# Uses `go` from PATH (or $GO). If Go is not installed, falls back to the
# pinned golang Docker image below.
set -euo pipefail

GO_IMAGE="golang:1.23.12-bookworm"
PLATFORMS="linux/amd64 linux/arm64 darwin/amd64 darwin/arm64 windows/amd64 windows/arm64"

usage() {
  echo "usage: hook/release.sh <version> [--force]   (e.g. hook/release.sh v1)" >&2
  exit 2
}
die() {
  echo "release: $*" >&2
  exit 1
}

version=""
force=0
for arg in "$@"; do
  case "$arg" in
    --force) force=1 ;;
    -*) usage ;;
    *)
      [ -z "$version" ] || usage
      version="$arg"
      ;;
  esac
done
[ -n "$version" ] || usage
[[ "$version" =~ ^v[0-9]+$ ]] || die "version must look like v1, got '$version'"

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
tmpl="$root/hook/$version.sh.tmpl"
[ -f "$tmpl" ] || die "missing template $tmpl"
out="$root/dist/hook"
script="$out/$version/script.sh"

sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum | cut -d' ' -f1
  else
    shasum -a 256 | cut -d' ' -f1
  fi
}

if short=$(git -C "$root" rev-parse --short HEAD 2>/dev/null); then
  build_version="$version-$short"
else
  build_version="$version-dev"
fi

# Go toolchain: $GO, then go on PATH, then the pinned Docker image.
if [ -n "${GO:-}" ]; then
  read -r -a go_cmd <<<"$GO"
elif command -v go >/dev/null 2>&1; then
  go_cmd=(go)
elif command -v docker >/dev/null 2>&1; then
  echo "release: go not found, using Docker image $GO_IMAGE" >&2
  mkdir -p "$root/dist/.go"
  go_cmd=(docker run --rm -u "$(id -u):$(id -g)"
    -v "$root:$root" -w "$root/scanner"
    -e HOME="$root/dist/.go" -e GOCACHE="$root/dist/.go/cache"
    -e GOMODCACHE="$root/dist/.go/mod" -e GOFLAGS=-modcacherw
    -e CGO_ENABLED -e GOOS -e GOARCH
    "$GO_IMAGE" go)
else
  die "neither go nor docker is available"
fi

mkdir -p "$out"
work=$(mktemp -d "$root/dist/.release-$version.XXXXXX")
trap 'rm -rf "$work"' EXIT

ldflags="-s -w -X main.version=$build_version"
render=(sed)
declare -A hashes
for platform in $PLATFORMS; do
  goos=${platform%/*}
  goarch=${platform#*/}
  ext=""
  [ "$goos" = windows ] && ext=".exe"
  name="kasper-scanner-$goos-$goarch$ext"
  echo "release: building $name ($build_version)" >&2
  (cd "$root/scanner" && CGO_ENABLED=0 GOOS="$goos" GOARCH="$goarch" \
    "${go_cmd[@]}" build -trimpath -buildvcs=false -ldflags "$ldflags" -o "$work/$name" .) ||
    die "build failed for $goos/$goarch"
  hash=$(sha256 <"$work/$name")
  hashes[$goos-$goarch]=$hash
  placeholder="@@SHA256_$(echo "${goos}_$goarch" | tr '[:lower:]' '[:upper:]')@@"
  render+=(-e "s/$placeholder/$hash/")
done

"${render[@]}" "$tmpl" >"$work/script.sh"
if grep -q '@@SHA256_' "$work/script.sh"; then
  die "template has unsubstituted placeholders"
fi

if [ -e "$script" ] && ! cmp -s "$script" "$work/script.sh"; then
  if [ "$force" -ne 1 ]; then
    die "$script already exists with different content; released versions are immutable (use --force to overwrite)"
  fi
  echo "release: --force given, overwriting $script" >&2
fi

mkdir -p "$out/$version"
for platform in $PLATFORMS; do
  goos=${platform%/*}
  goarch=${platform#*/}
  ext=""
  [ "$goos" = windows ] && ext=".exe"
  mv -f "$work/kasper-scanner-$goos-$goarch$ext" "$out/$version/"
done
mv -f "$work/script.sh" "$script"
chmod 644 "$script"

# Same computation as the snippet: command substitution strips trailing
# newlines before hashing.
snippet_hash=$(printf '%s' "$(cat "$script")" | sha256)

echo
echo "Released $version (scanner $build_version) into ${out#"$root"/}/"
for platform in $PLATFORMS; do
  key=${platform/\//-}
  printf '  %-14s %s\n' "$key" "${hashes[$key]}"
done
echo
echo "Snippet hash: $snippet_hash"
echo
echo "Pre-push snippet (add to .git/hooks/pre-push after a #!/bin/sh line, and chmod +x it):"
echo
sed "s/@@HASH@@/$snippet_hash/; s/@@VERSION@@/$version/" <<'SNIPPET'
(
  url="${KASPER_URL:-https://kasper.progeek.de}/hook/@@VERSION@@/script.sh"
  expected_hash="@@HASH@@"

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
  bash -c "$script" kasper-hook "$@"
  status=$?
  if [ "$status" -ne 0 ]; then
    echo "kasper-hook: script from $url failed with exit code $status" >&2
    exit "$status"
  fi
)
SNIPPET
