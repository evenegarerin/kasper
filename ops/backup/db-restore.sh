#!/usr/bin/env bash
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage() {
    echo "usage: $(basename "$0") [--force] FILE [TARGET_DB]" >&2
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

dump_file="${positional[0]}"
check_dump_readable "$dump_file"

resolve_pg_connection
target_db="${positional[1]:-$PGDATABASE}"
[ -n "$target_db" ] || usage

query_maintenance_db() {
    PGDATABASE=postgres pg_client psql --no-password -X -At -v ON_ERROR_STOP=1 -v target="$target_db"
}

database_exists="$(query_maintenance_db <<<"SELECT count(*) FROM pg_database WHERE datname = :'target';")" \
    || die "cannot connect to $PGUSER@$PGHOST:$PGPORT"

user_table_count=0
if [ "$database_exists" = "1" ]; then
    user_table_count="$(PGDATABASE="$target_db" pg_client psql --no-password -X -At -v ON_ERROR_STOP=1 -c \
        "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
         WHERE c.relkind IN ('r', 'p') AND n.nspname NOT IN ('pg_catalog', 'information_schema')
           AND n.nspname NOT LIKE 'pg_toast%'")" || die "cannot inspect database '$target_db'"
fi

target_description="$PGUSER@$PGHOST:$PGPORT/$target_db"
if [ "$user_table_count" -gt 0 ]; then
    [ "$force" -eq 1 ] || die "refusing to restore into non-empty database $target_description ($user_table_count tables); pass --force to overwrite the objects in the dump"
    log "--force: overwriting $user_table_count existing tables in $target_description"
elif [ "$force" -eq 0 ]; then
    confirm "Restore $dump_file into $target_description?" || die "aborted"
fi

if [ "$database_exists" != "1" ]; then
    log "creating database $target_db"
    query_maintenance_db <<<'CREATE DATABASE :"target";' >/dev/null || die "cannot create database '$target_db'"
fi

restore_options=(--no-password --no-owner --no-acl --exit-on-error --single-transaction --dbname="$target_db")
[ "$user_table_count" -gt 0 ] && restore_options+=(--clean --if-exists)

log "restoring $dump_file into $target_description"
PGDATABASE="$target_db" pg_client pg_restore "${restore_options[@]}" <"$dump_file" || die "pg_restore failed; the single transaction was rolled back"
log "restore complete"
