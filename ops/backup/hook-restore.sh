#!/usr/bin/env bash
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage() {
    echo "usage: $(basename "$0") [--force] ARCHIVE [TARGET_DIR]" >&2
    exit 2
}

force=0
positional=()
for arg in "$@"; do
    case "$arg" in
        -f | --force) force=1 ;;
        -h | --help) usage ;;
        -*) usage ;;
        *) positional+=("$arg") ;;
    esac
done
if [ "${#positional[@]}" -lt 1 ] || [ "${#positional[@]}" -gt 2 ]; then usage; fi

archive="${positional[0]}"
target_dir="${positional[1]:-${KASPER_HOOK_DIST:-$KASPER_ROOT/dist/hook}}"
[ -f "$archive" ] || die "archive not found: $archive"

if [ -f "$archive.sha256" ]; then
    expected_archive_hash="$(cut -d' ' -f1 "$archive.sha256")"
    [ "$(sha256_of "$archive")" = "$expected_archive_hash" ] || die "archive hash does not match $archive.sha256"
    log "archive hash matches $(basename "$archive").sha256"
fi

while IFS= read -r entry; do
    case "$entry" in
        SHA256SUMS | hook | hook/ | hook/*) ;;
        *) die "unexpected entry in archive: $entry" ;;
    esac
    case "/$entry/" in
        */../*) die "unsafe path in archive: $entry" ;;
    esac
done < <(tar -tzf "$archive")

work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT
tar -C "$work_dir" -xzf "$archive"
manifest="$work_dir/SHA256SUMS"
[ -s "$manifest" ] || die "archive has no SHA256SUMS manifest"
verify_manifest "$manifest" "$work_dir/hook" || die "archive contents do not match its manifest; nothing was restored"
log "manifest verified: $(wc -l <"$manifest" | tr -d ' ') files"

to_restore=()
conflicts=0
unchanged=0
while IFS= read -r line; do
    expected="${line%%  *}"
    relative="${line#*  }"
    destination="$target_dir/$relative"
    if [ -e "$destination" ]; then
        if [ "$(sha256_of "$destination")" = "$expected" ]; then
            unchanged=$((unchanged + 1))
            continue
        fi
        log "differs: $destination"
        conflicts=$((conflicts + 1))
    fi
    to_restore+=("$relative")
done <"$manifest"

if [ "$conflicts" -gt 0 ] && [ "$force" -eq 0 ]; then
    die "refusing to overwrite $conflicts file(s) whose hash differs from the backup; nothing was restored (pass --force to overwrite)"
fi

for relative in ${to_restore[@]+"${to_restore[@]}"}; do
    destination="$target_dir/$relative"
    mkdir -p "$(dirname "$destination")"
    cp -p "$work_dir/hook/$relative" "$destination.partial"
    mv -f "$destination.partial" "$destination"
    log "restored $destination"
done

while IFS= read -r line; do
    expected="${line%%  *}"
    relative="${line#*  }"
    [ "$(sha256_of "$target_dir/$relative")" = "$expected" ] || die "after restore, $target_dir/$relative does not match the manifest"
done <"$manifest"

log "done: ${#to_restore[@]} restored, $unchanged already identical, all files in $target_dir match the manifest"
