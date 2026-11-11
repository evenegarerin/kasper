#!/usr/bin/env bash

KASPER_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
KASPER_PG_IMAGE="${KASPER_PG_IMAGE:-postgres:17.11-alpine}"
KASPER_PG_CLIENT="${KASPER_PG_CLIENT:-docker}"
KASPER_BACKUP_DIR="${KASPER_BACKUP_DIR:-$KASPER_ROOT/backups}"

log() {
    printf '%s: %s\n' "$(basename "$0" .sh)" "$*" >&2
}

die() {
    log "$*"
    exit 1
}

utc_timestamp() {
    date -u +%Y%m%dT%H%M%SZ
}

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | cut -d' ' -f1
    else
        shasum -a 256 "$1" | cut -d' ' -f1
    fi
}

parse_jdbc_url() {
    local url="${DATABASE_URL:-}"
    url="${url#jdbc:}"
    JDBC_HOST="" JDBC_PORT="" JDBC_DB=""
    if [[ "$url" =~ ^postgres(ql)?://([^/:?]+)(:([0-9]+))?/([^?]+) ]]; then
        JDBC_HOST="${BASH_REMATCH[2]}"
        JDBC_PORT="${BASH_REMATCH[4]}"
        JDBC_DB="${BASH_REMATCH[5]}"
    fi
}

resolve_pg_connection() {
    parse_jdbc_url
    PGHOST="${PGHOST:-${DATABASE_HOST:-${JDBC_HOST:-127.0.0.1}}}"
    PGPORT="${PGPORT:-${DATABASE_PORT:-${JDBC_PORT:-5731}}}"
    PGDATABASE="${PGDATABASE:-${DATABASE_NAME:-${JDBC_DB:-kasper}}}"
    PGUSER="${PGUSER:-${DATABASE_USERNAME:-kasper}}"
    PGPASSWORD="${PGPASSWORD:-${DATABASE_PASSWORD:-}}"
    [ -n "$PGPASSWORD" ] || die "no database password: set PGPASSWORD or DATABASE_PASSWORD (from .envrc / OpenBao)"
    export PGHOST PGPORT PGDATABASE PGUSER PGPASSWORD
    case "$PGHOST" in
        localhost | 127.0.0.1 | ::1) KASPER_PG_DOCKER_NETWORK="${KASPER_PG_DOCKER_NETWORK:-host}" ;;
        *) KASPER_PG_DOCKER_NETWORK="${KASPER_PG_DOCKER_NETWORK:-bridge}" ;;
    esac
}

describe_pg_connection() {
    printf '%s@%s:%s/%s' "$PGUSER" "$PGHOST" "$PGPORT" "$PGDATABASE"
}

pg_client() {
    case "$KASPER_PG_CLIENT" in
        local)
            "$@"
            ;;
        docker)
            docker run --rm -i \
                --network "$KASPER_PG_DOCKER_NETWORK" \
                -e PGHOST -e PGPORT -e PGDATABASE -e PGUSER -e PGPASSWORD \
                "$KASPER_PG_IMAGE" "$@"
            ;;
        *)
            die "KASPER_PG_CLIENT must be 'docker' or 'local', got '$KASPER_PG_CLIENT'"
            ;;
    esac
}

pg_offline_tool() {
    case "$KASPER_PG_CLIENT" in
        local) "$@" ;;
        docker) docker run --rm -i --network none "$KASPER_PG_IMAGE" "$@" ;;
        *) die "KASPER_PG_CLIENT must be 'docker' or 'local', got '$KASPER_PG_CLIENT'" ;;
    esac
}

dump_toc() {
    pg_offline_tool pg_restore --list <"$1"
}

check_dump_readable() {
    local file="$1"
    [ -f "$file" ] || die "dump not found: $file"
    [ -s "$file" ] || die "dump is empty: $file"
    dump_toc "$file" >/dev/null || die "not a readable pg_dump custom-format archive: $file"
}

list_files_relative() {
    (cd "$1" && find . -type f ! -name '*.partial' | sed 's|^\./||' | LC_ALL=C sort)
}

write_manifest() {
    local dir="$1" relative
    list_files_relative "$dir" | while IFS= read -r relative; do
        printf '%s  %s\n' "$(sha256_of "$dir/$relative")" "$relative"
    done
}

verify_manifest() {
    local manifest="$1" dir="$2" problems=0 expected relative actual
    while IFS= read -r line; do
        expected="${line%%  *}"
        relative="${line#*  }"
        if [ ! -f "$dir/$relative" ]; then
            log "manifest: missing $relative"
            problems=$((problems + 1))
            continue
        fi
        actual="$(sha256_of "$dir/$relative")"
        if [ "$actual" != "$expected" ]; then
            log "manifest: hash mismatch for $relative (expected $expected, got $actual)"
            problems=$((problems + 1))
        fi
    done <"$manifest"
    while IFS= read -r relative; do
        if ! cut -d' ' -f3- "$manifest" | grep -Fxq -- "$relative"; then
            log "manifest: $relative is not listed"
            problems=$((problems + 1))
        fi
    done < <(list_files_relative "$dir")
    [ "$problems" -eq 0 ]
}

confirm() {
    local prompt="$1" answer
    [ -t 0 ] || die "refusing without confirmation: stdin is not a terminal (pass --force to skip the prompt)"
    read -r -p "$prompt [y/N] " answer
    [[ "$answer" =~ ^[Yy]([Ee][Ss])?$ ]]
}
