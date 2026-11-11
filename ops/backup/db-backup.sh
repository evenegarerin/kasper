#!/usr/bin/env bash
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage() {
    echo "usage: $(basename "$0") [TARGET_DIR]" >&2
    exit 2
}

[ "$#" -le 1 ] || usage
case "${1:-}" in -h | --help) usage ;; esac

target_dir="${1:-$KASPER_BACKUP_DIR/db}"
keep="${KASPER_BACKUP_KEEP:-0}"
[[ "$keep" =~ ^[0-9]+$ ]] || die "KASPER_BACKUP_KEEP must be a non-negative integer, got '$keep'"

resolve_pg_connection
umask 077
mkdir -p "$target_dir"

dump_file="$target_dir/kasper-$PGDATABASE-$(utc_timestamp).dump"
partial_file="$dump_file.partial"
[ ! -e "$dump_file" ] || die "refusing to overwrite existing $dump_file"

remove_partial() { rm -f "$partial_file"; }
trap remove_partial EXIT

log "dumping $(describe_pg_connection) with $([ "$KASPER_PG_CLIENT" = docker ] && echo "$KASPER_PG_IMAGE" || echo "local pg_dump")"
pg_client pg_dump --format=custom --compress=9 --no-password >"$partial_file" || die "pg_dump failed"
check_dump_readable "$partial_file"
mv "$partial_file" "$dump_file"
trap - EXIT

log "wrote $dump_file ($(wc -c <"$dump_file" | tr -d ' ') bytes, $(dump_toc "$dump_file" | grep -c ' TABLE DATA ') tables with data)"

if [ "$keep" -gt 0 ]; then
    find "$target_dir" -maxdepth 1 -type f -name "kasper-$PGDATABASE-*.dump" | sort -r | tail -n +"$((keep + 1))" \
        | while IFS= read -r old; do
            rm -f -- "$old"
            log "retention: removed $old (keeping the newest $keep)"
        done
fi

printf '%s\n' "$dump_file"
