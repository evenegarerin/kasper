#!/usr/bin/env bash
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage() {
    echo "usage: $(basename "$0") [TARGET_DIR]" >&2
    exit 2
}

[ "$#" -le 1 ] || usage
case "${1:-}" in -h | --help) usage ;; esac

source_dir="${KASPER_HOOK_DIST:-$KASPER_ROOT/dist/hook}"
target_dir="${1:-$KASPER_BACKUP_DIR/hook}"
keep="${KASPER_BACKUP_KEEP:-0}"
[[ "$keep" =~ ^[0-9]+$ ]] || die "KASPER_BACKUP_KEEP must be a non-negative integer, got '$keep'"

[ -d "$source_dir" ] || die "hook directory not found: $source_dir"
file_count="$(list_files_relative "$source_dir" | wc -l | tr -d ' ')"
[ "$file_count" -gt 0 ] || die "hook directory is empty: $source_dir"

umask 077
mkdir -p "$target_dir"
archive="$target_dir/kasper-hook-$(utc_timestamp).tar.gz"
[ ! -e "$archive" ] || die "refusing to overwrite existing $archive"

work_dir="$(mktemp -d)"
cleanup() { rm -rf "$work_dir" "$archive.partial"; }
trap cleanup EXIT

mkdir -p "$work_dir/stage" "$work_dir/check"
cp -Rp "$source_dir" "$work_dir/stage/hook"
write_manifest "$work_dir/stage/hook" >"$work_dir/stage/SHA256SUMS"
verify_manifest "$work_dir/stage/SHA256SUMS" "$source_dir" || die "$source_dir changed while it was being copied; run again"

tar -C "$work_dir/stage" -czf "$archive.partial" SHA256SUMS hook
tar -C "$work_dir/check" -xzf "$archive.partial"
verify_manifest "$work_dir/check/SHA256SUMS" "$work_dir/check/hook" || die "archive does not match its manifest"
mv "$archive.partial" "$archive"
printf '%s  %s\n' "$(sha256_of "$archive")" "$(basename "$archive")" >"$archive.sha256"

log "wrote $archive ($file_count files, manifest verified against $source_dir and the archive)"
sed 's/^/  /' "$work_dir/stage/SHA256SUMS" >&2

if [ "$keep" -gt 0 ]; then
    find "$target_dir" -maxdepth 1 -type f -name 'kasper-hook-*.tar.gz' | sort -r | tail -n +"$((keep + 1))" \
        | while IFS= read -r old; do
            rm -f -- "$old" "$old.sha256"
            log "retention: removed $old (keeping the newest $keep)"
        done
fi

printf '%s\n' "$archive"
