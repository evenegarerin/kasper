#!/usr/bin/env bash
# Release a Kasper pre-push hook script.
#
#   hook/release.sh <version> [--force]      e.g. hook/release.sh v1
#
# Copies hook/<version>/script.sh to dist/hook/<version>/script.sh and prints
# the hash users pin in their pre-push snippet, plus the snippet itself.
#
# Released scripts are immutable: an existing dist/hook/<version>/script.sh with
# different content is never overwritten unless --force is given.
set -euo pipefail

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
source_script="$root/hook/$version/script.sh"
[ -f "$source_script" ] || die "missing $source_script"
out="$root/dist/hook"
script="$out/$version/script.sh"

sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum | cut -d' ' -f1
  else
    shasum -a 256 | cut -d' ' -f1
  fi
}

if [ -e "$script" ] && ! cmp -s "$script" "$source_script"; then
  if [ "$force" -ne 1 ]; then
    die "$script already exists with different content; released versions are immutable (use --force to overwrite)"
  fi
  echo "release: --force given, overwriting $script" >&2
fi

mkdir -p "$out/$version"
tmp=$(mktemp "$out/$version/.script.sh.XXXXXX")
trap 'rm -f "$tmp"' EXIT
cp "$source_script" "$tmp"
chmod 644 "$tmp"
mv -f "$tmp" "$script"
trap - EXIT

# Same computation as the snippet: command substitution strips trailing
# newlines before hashing.
snippet_hash=$(printf '%s' "$(cat "$script")" | sha256)

echo
echo "Released $version into ${script#"$root"/}"
echo
echo "Snippet hash: $snippet_hash"
echo
echo "Pre-push snippet (add to .git/hooks/pre-push after a #!/usr/bin/env bash line, and chmod +x it):"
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
  bash <(printf '%s' "$script") "$@"
  status=$?
  if [ "$status" -ne 0 ]; then
    echo "kasper-hook: script from $url failed with exit code $status" >&2
    exit "$status"
  fi
)
SNIPPET
