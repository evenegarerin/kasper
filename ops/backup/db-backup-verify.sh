#!/usr/bin/env bash
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage() {
    echo "usage: $(basename "$0") FILE" >&2
    exit 2
}

[ "$#" -eq 1 ] || usage
case "$1" in -h | --help | -*) usage ;; esac

dump_file="$1"
check_dump_readable "$dump_file"

scratch_db="kasper_verify"
scratch_container=""
scratch_dir=""

scratch_start_docker() {
    scratch_container="kasper-backup-verify-$(utc_timestamp | tr 'TZ' 'tz')-$$"
    docker run -d --rm --name "$scratch_container" --network none \
        -e POSTGRES_HOST_AUTH_METHOD=trust -e POSTGRES_DB="$scratch_db" \
        --label kasper.backup-verify=1 "$KASPER_PG_IMAGE" >/dev/null
}

scratch_start_local() {
    scratch_dir="$(mktemp -d)"
    initdb --auth=trust --username=postgres --no-locale --encoding=UTF8 --pgdata="$scratch_dir/data" >/dev/null
    pg_ctl --pgdata="$scratch_dir/data" --log="$scratch_dir/server.log" --silent \
        -o "-c listen_addresses='' -k $scratch_dir" start
    createdb --host="$scratch_dir" --username=postgres "$scratch_db"
}

scratch_exec() {
    case "$KASPER_PG_CLIENT" in
        docker) docker exec -i "$scratch_container" "$@" ;;
        local) PGHOST="$scratch_dir" "$@" ;;
    esac
}

scratch_ready() {
    scratch_exec pg_isready --username=postgres --dbname="$scratch_db" >/dev/null 2>&1 \
        && scratch_exec psql -X -At --username=postgres --dbname="$scratch_db" -c 'SELECT 1' >/dev/null 2>&1
}

scratch_sql() {
    scratch_exec psql -X -At -v ON_ERROR_STOP=1 --username=postgres --dbname="$scratch_db" -c "$1"
}

scratch_stop() {
    if [ -n "$scratch_container" ]; then
        docker rm -f "$scratch_container" >/dev/null 2>&1 || true
        log "removed throwaway container $scratch_container"
    fi
    if [ -n "$scratch_dir" ]; then
        pg_ctl --pgdata="$scratch_dir/data" --silent --mode=immediate stop >/dev/null 2>&1 || true
        rm -rf "$scratch_dir"
    fi
}
trap scratch_stop EXIT

unset PGHOST PGPORT PGDATABASE PGUSER PGPASSWORD PGSERVICE
case "$KASPER_PG_CLIENT" in
    docker) scratch_start_docker; log "started throwaway container $scratch_container ($KASPER_PG_IMAGE)" ;;
    local) scratch_start_local; log "started throwaway server in $scratch_dir" ;;
    *) die "KASPER_PG_CLIENT must be 'docker' or 'local', got '$KASPER_PG_CLIENT'" ;;
esac

for _ in $(seq 1 60); do
    scratch_ready && break
    sleep 1
done
scratch_ready || die "throwaway Postgres did not become ready"

log "restoring $dump_file"
scratch_exec pg_restore --username=postgres --dbname="$scratch_db" --no-owner --no-acl \
    --exit-on-error --single-transaction <"$dump_file" || die "test restore failed"

failures=0
fail() {
    log "FAIL: $*"
    failures=$((failures + 1))
}

has_flyway="$(scratch_sql "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'flyway_schema_history'")"
if [ "$has_flyway" != "1" ]; then
    fail "table flyway_schema_history is missing"
else
    migrations="$(scratch_sql "SELECT count(*) FROM flyway_schema_history WHERE success")"
    failed_migrations="$(scratch_sql "SELECT count(*) FROM flyway_schema_history WHERE NOT success")"
    latest_version="$(scratch_sql "SELECT coalesce(max(version), '-') FROM (SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1) latest")"
    [ "$migrations" -gt 0 ] || fail "flyway_schema_history has no successful migrations"
    [ "$failed_migrations" -eq 0 ] || fail "flyway_schema_history has $failed_migrations failed migrations"
    log "flyway_schema_history: $migrations successful migrations, latest version $latest_version"
fi

expected_tables="$(dump_toc "$dump_file" | grep -c ' TABLE public ' || true)"
restored_tables="$(scratch_sql "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'")"
[ "$expected_tables" -eq "$restored_tables" ] || fail "dump lists $expected_tables tables in schema public, restore has $restored_tables"

row_counts="$(scratch_sql "SELECT table_name || '=' || (xpath('/row/n/text()', query_to_xml(format('SELECT count(*) AS n FROM public.%I', table_name), false, true, '')))[1]::text
    FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' ORDER BY table_name")"
log "row counts: $(printf '%s' "$row_counts" | tr '\n' ' ')"

for required_table in users flyway_schema_history; do
    printf '%s\n' "$row_counts" | grep -q "^$required_table=" || fail "table $required_table is missing"
done
while IFS='=' read -r table rows; do
    [ -n "$table" ] || continue
    [[ "$rows" =~ ^[0-9]+$ ]] || fail "could not count rows of $table"
done <<<"$row_counts"

[ "$failures" -eq 0 ] || die "verification FAILED for $dump_file ($failures problems)"
log "verification OK: $dump_file restores cleanly ($restored_tables tables)"
