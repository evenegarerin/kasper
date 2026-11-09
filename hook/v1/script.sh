#!/usr/bin/env bash
# Kasper pre-push hook script, version 1.
#
# Kasper (https://kasper.progeek.de) watches repositories for vulnerable and
# end-of-life dependencies. This script builds a graph of the technologies a
# pushed commit uses and sends it to the Kasper server. It downloads nothing
# and runs nothing from the repository.
#
# Invocation: the pre-push snippet in .git/hooks/pre-push runs
#     bash -c "$script" kasper-hook <remote-name> <remote-url>
# with git's pre-push input on stdin, one line per pushed ref:
#     <local ref> <local sha> <remote ref> <remote sha>
#
# What it reads: for every pushed ref whose remote side is a branch
# (refs/heads/*, whatever the local side is; tags, other remote refs and
# deletions are skipped) it reads the files of the pushed commit itself
# through `git ls-tree` and one `git cat-file --batch` per commit, never the
# working tree, so uncommitted changes are ignored. Only the selected
# manifests are read (a partial clone fetches just those). A commit pushed to
# several branches is scanned once. Manifests in subdirectories are found too;
# files under node_modules, bower_components, jspm_packages, vendor,
# third_party, Pods, Carthage, .yarn, .venv, venv, site-packages, __pycache__,
# .git, testdata, __fixtures__, test/fixtures, tests/fixtures and
# spec/fixtures directories are not. Files whose name looks like a secret
# (.env*, .npmrc, .pypirc, .netrc, .git-credentials, .dockercfg, .htpasswd,
# credentials*, secret or secrets with any extension, *.pem, *.key, *.p12,
# *.pfx, *.jks, *.keystore, *.kdbx; any case) are never read.
#
# Project types it recognises:
#     npm      package-lock.json (lockfile v2/v3, direct and transitive)
#     Go       go.mod (modules, `// indirect`, replace directives, the `go`
#              directive as runtime)
#     Python   requirements*.txt (exactly pinned `name==version` lines)
#     Maven    pom.xml (direct dependencies, ${property} resolution, Java)
#
# What it sends: one JSON document per pushed branch (schema scan-v1: remote
# URL without any user:password@ part, branch, commit, author email and the
# technology graph; a node's id is its purl, runtime:<name>@<version>, or
# <kind>:<ecosystem>:<name>@<version> when a purl does not identify it, and
# nodes are sorted by id), POSTed to
#     $KASPER_URL/api/v1/scans
# with the token as a Bearer credential. Nothing else leaves the machine.
# A scan larger than the server's 5 MB limit is not sent; that only prints a
# warning.
#
# Configuration:
#     token       `git config kasper.token`, else the KASPER_TOKEN env var
#     email       `git config user.email`, must be verified in Kasper
#     KASPER_URL  server base URL, default https://kasper.progeek.de
#
# A missing token or email, a git error, an unreachable server or a rejected
# upload (any non-2xx status except 413) makes the script exit non-zero, which
# blocks the push. Files that cannot be parsed are skipped with a warning.
#
# User mode, to see exactly what the hook would report: run it by hand inside
# a repository (any directory of the work tree, or a bare repository) as
#     curl -fsSL https://kasper.progeek.de/hook/v1/script.sh | bash -s -- --user-mode [<rev>]
#     bash script.sh --user-mode [<rev>]
# It scans the commit <rev> (default HEAD) with the same code as the hook and
# prints the JSON document the hook would send to stdout, with a one-line
# summary on stderr. It sends nothing to Kasper: it never runs curl, does not
# read stdin and needs no token (in a partial clone git fetches missing objects
# on demand, exactly as in the hook). The branch is the current branch when
# <rev> is HEAD and HEAD is attached, else <rev> as given; the remote URL is
# the `origin` remote without credentials; a missing origin or user.email is
# printed as "". Exit status: 0 on success, 1 when the commit cannot be
# scanned, 2 on a usage error.
set +x
set -eu
set -o pipefail
export LC_ALL=C

readonly HOOK_SCANNER_VERSION="hook-v1"
readonly HOOK_USER_AGENT="kasper-hook/v1"
readonly DEFAULT_KASPER_URL="https://kasper.progeek.de"
readonly MAX_MANIFEST_BYTES=20971520
readonly MAX_PAYLOAD_BYTES=5242880
readonly UPLOAD_TIMEOUT_SECONDS=20
readonly TAB=$'\t'

ECOSYSTEMS="npm gomod requirements maven"

WORK_DIR=""
AWK_GRAPH_LIBRARY=""
NPM_LOCKFILE_READER_PROGRAM=""
NPM_GRAPH_BUILDER_PROGRAM=""
GOMOD_SCAN_PROGRAM=""
REQUIREMENTS_SCAN_PROGRAM=""
MAVEN_SCAN_PROGRAM=""

without_control_characters() {
    printf '%s' "$1" | tr -d '\001-\037\177'
}

fail() {
    printf 'kasper: %s\n' "$(without_control_characters "$*")" >&2
    exit 1
}

warn() {
    printf 'kasper: warning: %s\n' "$(without_control_characters "$*")" >&2
}

usage_error() {
    printf 'kasper: %s\n' "$(without_control_characters "$*")" >&2
    printf 'usage: kasper-hook <remote-name> <remote-url>   (reads git pre-push stdin, uploads the scan)\n' >&2
    printf '       kasper-hook --user-mode [<rev>]          (prints the scan of <rev>, default HEAD; sends nothing)\n' >&2
    exit 2
}

inform() {
    printf 'kasper: %s\n' "$(without_control_characters "$*")" >&2
}

first_line_of() {
    sed -n '1p' "$1"
}

trim_whitespace() {
    local text=$1
    text=${text#"${text%%[![:space:]]*}"}
    text=${text%"${text##*[![:space:]]}"}
    printf '%s' "$text"
}

is_all_zero_sha() {
    case $1 in
        *[!0]*) return 1 ;;
    esac
    return 0
}

is_hex_sha() {
    case $1 in
        '' | *[!0-9a-f]*) return 1 ;;
    esac
    return 0
}

select_pushed_branches() {
    local local_ref local_sha remote_ref remote_sha extra
    while read -r local_ref local_sha remote_ref remote_sha extra || [ -n "${local_ref:-}" ]; do
        if [ -z "${local_ref:-}" ]; then
            continue
        fi
        if [ -z "${remote_sha:-}" ] || [ -n "${extra:-}" ]; then
            fail "unexpected pre-push input line: $local_ref ${local_sha:-} ${remote_ref:-} ${remote_sha:-} ${extra:-}"
        fi
        if is_all_zero_sha "$local_sha"; then
            continue
        fi
        case $remote_ref in
            refs/heads/?*) ;;
            *) continue ;;
        esac
        is_hex_sha "$local_sha" || fail "unexpected commit id in pre-push input: $local_sha"
        printf '%s\t%s\n' "${remote_ref#refs/heads/}" "$local_sha"
    done
}

require_tools() {
    local tool
    for tool in "$@" git awk sed sort tr cut mktemp uname dd; do
        command -v "$tool" >/dev/null 2>&1 || fail "$tool is required but was not found on PATH"
    done
}

create_work_dir() {
    WORK_DIR=$(mktemp -d "${TMPDIR:-/tmp}/kasper-hook.XXXXXX") || fail "cannot create a temporary directory"
    trap 'rm -rf "$WORK_DIR"' EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM
}

read_git_config() {
    local value status=0
    value=$(git config --get "$1" </dev/null 2>"$WORK_DIR/git-config.err") || status=$?
    case $status in
        0) trim_whitespace "$value" ;;
        1) ;;
        *) fail "git config --get $1 failed: $(first_line_of "$WORK_DIR/git-config.err")" ;;
    esac
}

read_author_email() {
    local email
    email=$(read_git_config user.email) || exit 1
    [ -n "$email" ] || fail "git user.email is not set; run: git config --global user.email you@example.com"
    printf '%s' "$email"
}

read_kasper_token() {
    local token
    token=$(read_git_config kasper.token) || exit 1
    if [ -z "$token" ]; then
        token=$(trim_whitespace "${KASPER_TOKEN:-}")
    fi
    [ -n "$token" ] || fail "no Kasper token configured; run: git config --global kasper.token <token>  (or set KASPER_TOKEN)"
    case $token in
        *[[:cntrl:]]*) fail "the Kasper token contains control characters; check git config kasper.token or KASPER_TOKEN" ;;
    esac
    printf '%s' "$token"
}

remote_url_without_credentials() {
    local url=$1 scheme rest authority
    case $url in
        *://*) ;;
        *)
            printf '%s' "$url"
            return 0
            ;;
    esac
    scheme=${url%%://*}
    rest=${url#*://}
    authority=${rest%%/*}
    rest=${rest#"$authority"}
    authority=${authority##*@}
    printf '%s://%s%s' "$scheme" "$authority" "$rest"
}

server_base_url() {
    local url=${KASPER_URL:-$DEFAULT_KASPER_URL}
    while [ "${url%/}" != "$url" ]; do
        url=${url%/}
    done
    printf '%s' "$url"
}

normalized_os() {
    local name
    name=$(uname -s 2>/dev/null) || return 0
    case $name in
        Linux) printf 'linux' ;;
        Darwin) printf 'darwin' ;;
        MINGW* | MSYS* | CYGWIN*) printf 'windows' ;;
        *) printf '%s' "$name" | tr '[:upper:]' '[:lower:]' ;;
    esac
}

normalized_arch() {
    local machine
    machine=$(uname -m 2>/dev/null) || return 0
    case $machine in
        x86_64 | amd64) printf 'amd64' ;;
        arm64 | aarch64) printf 'arm64' ;;
        i386 | i486 | i586 | i686) printf '386' ;;
        *) printf '%s' "$machine" ;;
    esac
}

awk_graph_library() {
    cat <<'AWK'
BEGIN {
    for (byte = 1; byte < 256; byte++) BYTE_CODE[sprintf("%c", byte)] = byte
    CONTROL_CHARACTER_PATTERN = "[" sprintf("%c", 1) "-" sprintf("%c", 31) sprintf("%c", 127) "]"
}
function fail(message) {
    if (!failed) printf "%s\n", message | "cat 1>&2"
    failed = 1
    exit 1
}
function trim(text) {
    sub(/^[ \t\r\n\f\v]+/, "", text)
    sub(/[ \t\r\n\f\v]+$/, "", text)
    return text
}
function tsv_safe(text) {
    gsub(/[\t\n\r]/, " ", text)
    return text
}
function node_key(kind, ecosystem, name, version) {
    return tsv_safe(kind) "\037" tsv_safe(ecosystem) "\037" tsv_safe(name) "\037" tsv_safe(version)
}
function emit_node(kind, ecosystem, name, version, purl_text, direct) {
    printf "node\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n", node_key(kind, ecosystem, name, version), tsv_safe(kind), tsv_safe(ecosystem), tsv_safe(name), tsv_safe(version), tsv_safe(purl_text), direct, tsv_safe(ENVIRON["KASPER_SCAN_SOURCE"])
}
function emit_edge(parent_key, child_key) {
    printf "edge\t%s\t%s\n", parent_key, child_key
}
function hex_byte(code) {
    return substr("0123456789ABCDEF", int(code / 16) + 1, 1) substr("0123456789ABCDEF", code % 16 + 1, 1)
}
function purl_escape(text,   result, position, character) {
    if (text ~ /^[A-Za-z0-9._~-]*$/) return text
    result = ""
    for (position = 1; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (character ~ /^[A-Za-z0-9._~-]$/) result = result character
        else result = result "%" hex_byte(BYTE_CODE[character])
    }
    return result
}
function purl(type, name, version,   segments, segment_count, position, result) {
    segment_count = split(name, segments, "/")
    result = "pkg:" type "/"
    for (position = 1; position <= segment_count; position++) result = result (position > 1 ? "/" : "") purl_escape(segments[position])
    if (version != "") result = result "@" purl_escape(version)
    return result
}
function byte_char(code) {
    return sprintf("%c", code)
}
function utf8_char(code) {
    if (code < 1) return ""
    if (code < 128) return sprintf("%c", code)
    if (code < 2048) return byte_char(192 + int(code / 64)) byte_char(128 + code % 64)
    if (code < 65536) return byte_char(224 + int(code / 4096)) byte_char(128 + int(code / 64) % 64) byte_char(128 + code % 64)
    return byte_char(240 + int(code / 262144)) byte_char(128 + int(code / 4096) % 64) byte_char(128 + int(code / 64) % 64) byte_char(128 + code % 64)
}
function hex_value(text,   value, position) {
    value = 0
    for (position = 1; position <= length(text); position++) value = value * 16 + index("0123456789abcdef", tolower(substr(text, position, 1))) - 1
    return value
}
function is_hex4(text) {
    return text ~ /^[0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f]$/
}
function json_unescape(text,   result, at, escaped, code, low) {
    if (!index(text, "\\")) return text
    result = ""
    while ((at = index(text, "\\")) > 0) {
        result = result substr(text, 1, at - 1)
        escaped = substr(text, at + 1, 1)
        text = substr(text, at + 2)
        if (escaped == "n") result = result "\n"
        else if (escaped == "t") result = result "\t"
        else if (escaped == "r") result = result "\r"
        else if (escaped == "b") result = result "\b"
        else if (escaped == "f") result = result "\f"
        else if (escaped == "u" && is_hex4(substr(text, 1, 4))) {
            code = hex_value(substr(text, 1, 4))
            text = substr(text, 5)
            if (code >= 55296 && code < 57344) {
                low = (substr(text, 1, 2) == "\\u" && is_hex4(substr(text, 3, 4))) ? hex_value(substr(text, 3, 4)) : 0
                if (code < 56320 && low >= 56320 && low < 57344) {
                    code = 65536 + (code - 55296) * 1024 + (low - 56320)
                    text = substr(text, 7)
                } else code = 65533
            }
            result = result utf8_char(code)
        }
        else result = result escaped
    }
    return result text
}
function is_continuation_byte(code, lowest, highest) {
    return code >= lowest && code <= highest
}
function utf8_sequence_length(text, position, length_of_text,   lead, second, needed, offset) {
    lead = BYTE_CODE[substr(text, position, 1)]
    if (lead >= 194 && lead <= 223) needed = 1
    else if (lead >= 224 && lead <= 239) needed = 2
    else if (lead >= 240 && lead <= 244) needed = 3
    else return 0
    if (position + needed > length_of_text) return 0
    second = BYTE_CODE[substr(text, position + 1, 1)]
    if (lead == 224 && !is_continuation_byte(second, 160, 191)) return 0
    if (lead == 237 && !is_continuation_byte(second, 128, 159)) return 0
    if (lead == 240 && !is_continuation_byte(second, 144, 191)) return 0
    if (lead == 244 && !is_continuation_byte(second, 128, 143)) return 0
    for (offset = 1; offset <= needed; offset++) {
        if (!is_continuation_byte(BYTE_CODE[substr(text, position + offset, 1)], 128, 191)) return 0
    }
    return needed + 1
}
function json_string(text,   result, position, length_of_text, character, code, sequence_length) {
    if (text !~ /[^ -~]/ && !index(text, "\"") && !index(text, "\\")) return "\"" text "\""
    result = ""
    length_of_text = length(text)
    position = 1
    while (position <= length_of_text) {
        character = substr(text, position, 1)
        code = BYTE_CODE[character]
        if (code >= 128) {
            sequence_length = utf8_sequence_length(text, position, length_of_text)
            if (sequence_length) {
                result = result substr(text, position, sequence_length)
                position += sequence_length
            } else {
                result = result "\\ufffd"
                position++
            }
            continue
        }
        if (character == "\"") result = result "\\\""
        else if (character == "\\") result = result "\\\\"
        else if (character == "\n") result = result "\\n"
        else if (character == "\r") result = result "\\r"
        else if (character == "\t") result = result "\\t"
        else if (code < 32) result = result sprintf("\\u%04x", code)
        else result = result character
        position++
    }
    return "\"" result "\""
}
AWK
}

run_graph_awk() {
    local source_path=$1 program=$2
    shift 2
    KASPER_SCAN_SOURCE="$source_path" awk "$AWK_GRAPH_LIBRARY
$program" "$@"
}

paths_with_file_name_matching() {
    KASPER_FILE_NAME_PATTERN="$1" awk '
        {
            segment_count = split($0, segments, "/")
            if (segments[segment_count] ~ ENVIRON["KASPER_FILE_NAME_PATTERN"]) print
        }
    '
}

npm_detect() {
    paths_with_file_name_matching '^package-lock\.json$'
}

npm_lockfile_reader_program() {
    cat <<'AWK'
BEGIN {
    RS = ","
    depth = 0
}
NR > 1 {
    tokenize_chunk(previous_chunk ",")
}
{
    previous_chunk = $0
}
END {
    if (failed) exit 1
    if (NR > 0) tokenize_chunk(previous_chunk)
    if (failed) exit 1
    if (string_in_progress || !document_done) fail("invalid JSON: unexpected end of input")
    if (!packages_found) fail("unsupported lockfileVersion " (lockfile_version == "" ? 0 : lockfile_version) " (no \"packages\" map)")
    for (package_path in package_seen) {
        if (package_path ~ /[\t\n]/) continue
        printf "package\t%s\t%s\t%s\t%d\n", package_path, tsv_safe(package_name[package_path]), tsv_safe(package_version[package_path]), package_link[package_path]
        print_dependency_lines(package_path, package_dependencies[package_path], 0)
        print_dependency_lines(package_path, package_dev_dependencies[package_path], 1)
    }
}
function print_dependency_lines(package_path, joined_names, dev,   names, name_count, position) {
    name_count = split(joined_names, names, "\n")
    for (position = 1; position <= name_count; position++) {
        if (names[position] != "") printf "dependency\t%s\t%s\t%d\n", package_path, names[position], dev
    }
}
function tokenize_chunk(text,   first_character, literal, quote_at) {
    if (string_in_progress) {
        quote_at = closing_quote_position(text, 1, unfinished_string_backslashes)
        if (!quote_at) {
            remember_string_piece(text)
            return
        }
        unfinished_string_parts[++unfinished_string_part_count] = substr(text, 1, quote_at - 1)
        string_in_progress = 0
        accept_token("string", json_unescape(joined_string_parts()))
        text = substr(text, quote_at + 1)
        if (failed) return
    }
    while (text != "") {
        sub(/^[ \t\r\n]+/, "", text)
        if (text == "") return
        first_character = substr(text, 1, 1)
        if (first_character == "\"") {
            quote_at = closing_quote_position(text, 2, 0)
            if (!quote_at) {
                string_in_progress = 1
                unfinished_string_part_count = 0
                unfinished_string_backslashes = 0
                remember_string_piece(substr(text, 2))
                return
            }
            accept_token("string", json_unescape(substr(text, 2, quote_at - 2)))
            text = substr(text, quote_at + 1)
        } else if (index("{}[]:,", first_character)) {
            accept_token(first_character, first_character)
            text = substr(text, 2)
        } else if (match(text, /^[-+.0-9A-Za-z]+/)) {
            literal = substr(text, 1, RLENGTH)
            if (literal !~ /^(true|false|null|-?[0-9]+(\.[0-9]+)?([eE][-+]?[0-9]+)?)$/) fail("invalid JSON: unexpected literal " literal)
            accept_token("literal", literal)
            text = substr(text, RLENGTH + 1)
        } else fail("invalid JSON: unexpected character")
        if (failed) return
    }
}
function closing_quote_position(text, content_start, backslashes_before_text,   search_from, offset, quote_at, backslashes, position) {
    search_from = content_start
    while (1) {
        offset = index(substr(text, search_from), "\"")
        if (!offset) return 0
        quote_at = search_from + offset - 1
        backslashes = 0
        for (position = quote_at - 1; position >= content_start && substr(text, position, 1) == "\\"; position--) backslashes++
        if (position < content_start) backslashes += backslashes_before_text
        if (backslashes % 2 == 0) return quote_at
        search_from = quote_at + 1
    }
}
function remember_string_piece(piece,   trailing) {
    unfinished_string_parts[++unfinished_string_part_count] = piece
    trailing = 0
    while (trailing < length(piece) && substr(piece, length(piece) - trailing, 1) == "\\") trailing++
    unfinished_string_backslashes = (trailing == length(piece)) ? unfinished_string_backslashes + trailing : trailing
}
function joined_string_parts(   count, part, merged) {
    count = unfinished_string_part_count
    while (count > 1) {
        merged = 0
        for (part = 1; part <= count; part += 2) {
            unfinished_string_parts[++merged] = unfinished_string_parts[part] (part < count ? unfinished_string_parts[part + 1] : "")
        }
        count = merged
    }
    return count ? unfinished_string_parts[1] : ""
}
function accept_token(type, value,   state) {
    if (depth == 0) {
        if (document_done) fail("invalid JSON: data after the top-level value")
        if (type != "{") fail("invalid JSON: the lockfile is not an object")
        open_container("object", "root")
        return
    }
    state = container_state[depth]
    if (container_type[depth] == "object") {
        if (type == "}" && (state == "first_key" || state == "comma_or_end")) { close_container(); return }
        if (state == "first_key" || state == "key") {
            if (type != "string") fail("invalid JSON: expected an object key")
            container_key[depth] = value
            if (container_role[depth] == "dependency_names") add_dependency_name(value, 0)
            if (container_role[depth] == "dev_dependency_names") add_dependency_name(value, 1)
            container_state[depth] = "colon"
            return
        }
        if (state == "colon") {
            if (type != ":") fail("invalid JSON: expected a colon")
            container_state[depth] = "value"
            return
        }
        if (state == "comma_or_end") {
            if (type != ",") fail("invalid JSON: expected a comma or the end of an object")
            container_state[depth] = "key"
            return
        }
        start_value(type, value)
        return
    }
    if (type == "]" && (state == "first_value" || state == "comma_or_end")) { close_container(); return }
    if (state == "comma_or_end") {
        if (type != ",") fail("invalid JSON: expected a comma or the end of an array")
        container_state[depth] = "value"
        return
    }
    start_value(type, value)
}
function start_value(type, value,   parent) {
    parent = depth
    container_state[parent] = "comma_or_end"
    if (type == "{") open_container("object", child_role(parent))
    else if (type == "[") open_container("array", "ignored")
    else if (type == "string" || type == "literal") take_scalar(parent, type, value)
    else fail("invalid JSON: unexpected " type)
}
function child_role(parent,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (container_type[parent] != "object") return "ignored"
    if (role == "root" && key == "packages") return "packages"
    if (role == "packages") return "package"
    if (role == "package" && (key == "dependencies" || key == "optionalDependencies" || key == "peerDependencies")) return "dependency_names"
    if (role == "package" && key == "devDependencies") return "dev_dependency_names"
    return "ignored"
}
function open_container(type, role) {
    depth++
    container_type[depth] = type
    container_role[depth] = role
    container_key[depth] = ""
    container_state[depth] = (type == "object") ? "first_key" : "first_value"
    if (role == "packages") packages_found = 1
    if (role == "package") begin_package(container_key[depth - 1])
}
function close_container() {
    depth--
    if (depth == 0) document_done = 1
}
function begin_package(package_path) {
    current_package = package_path
    package_seen[package_path] = 1
    package_name[package_path] = ""
    package_version[package_path] = ""
    package_link[package_path] = 0
    package_dependencies[package_path] = ""
    package_dev_dependencies[package_path] = ""
}
function add_dependency_name(name, dev) {
    if (name ~ /[\t\n]/ || name == "") return
    if (dev) package_dev_dependencies[current_package] = package_dev_dependencies[current_package] "\n" name
    else package_dependencies[current_package] = package_dependencies[current_package] "\n" name
}
function take_scalar(parent, type, value,   role, key) {
    role = container_role[parent]
    key = container_key[parent]
    if (role == "root" && key == "lockfileVersion") lockfile_version = value
    if (role != "package") return
    if (key == "name" && type == "string") package_name[current_package] = value
    else if (key == "version" && type == "string") package_version[current_package] = value
    else if (key == "link") package_link[current_package] = (value == "true")
}
AWK
}

npm_graph_builder_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    NODE_MODULES = "node_modules/"
}
$1 == "package" {
    package_count++
    package_path[package_count] = $2
    package_index[$2] = package_count
    package_name[package_count] = $3
    package_version[package_count] = $4
    package_link[package_count] = $5
}
$1 == "dependency" {
    dependency_count++
    dependency_from[dependency_count] = $2
    dependency_name[dependency_count] = $3
    dependency_dev[dependency_count] = $4
}
END {
    for (position = 1; position <= package_count; position++) {
        path = package_path[position]
        if (!is_installed(path) || package_link[position] == 1 || package_version[position] == "") continue
        name = package_name[position]
        if (name == "") name = substr(path, last_index(path, NODE_MODULES) + length(NODE_MODULES))
        node_name[position] = name
        node_direct[position] = "false"
    }
    for (position = 1; position <= dependency_count; position++) {
        from_path = dependency_from[position]
        from = package_index[from_path]
        if (package_link[from] == 1) continue
        if (!is_installed(from_path)) {
            target = resolve(from_path, dependency_name[position])
            if (target) node_direct[target] = "true"
            continue
        }
        if (dependency_dev[position] == 1 || !(from in node_name)) continue
        target = resolve(from_path, dependency_name[position])
        if (target) {
            edge_count++
            edge_from[edge_count] = from
            edge_to[edge_count] = target
        }
    }
    for (position = 1; position <= package_count; position++) {
        if (position in node_name) emit_node("package", "npm", node_name[position], package_version[position], purl("npm", tolower(node_name[position]), package_version[position]), node_direct[position])
    }
    for (position = 1; position <= edge_count; position++) {
        emit_edge(npm_node_key(edge_from[position]), npm_node_key(edge_to[position]))
    }
}
function npm_node_key(position) {
    return node_key("package", "npm", node_name[position], package_version[position])
}
function is_installed(path) {
    return substr(path, 1, length(NODE_MODULES)) == NODE_MODULES || index(path, "/" NODE_MODULES) > 0
}
function last_index(text, needle,   found, offset) {
    found = 0
    while ((offset = index(substr(text, found + 1), needle)) > 0) found += offset
    return found
}
function resolve(from_path, dependency,   directory, candidate, cut) {
    directory = from_path
    while (1) {
        candidate = (directory == "" ? "" : directory "/") NODE_MODULES dependency
        if (candidate in package_index) {
            if (package_link[package_index[candidate]] == 1) return 0
            return (package_index[candidate] in node_name) ? package_index[candidate] : 0
        }
        if (directory == "") return 0
        cut = last_index(directory, NODE_MODULES)
        if (cut == 0) {
            directory = ""
            continue
        }
        directory = substr(directory, 1, cut - 1)
        sub(/\/$/, "", directory)
    }
}
AWK
}

npm_scan() {
    run_graph_awk "$1" "$NPM_LOCKFILE_READER_PROGRAM" "$2" | sort | run_graph_awk "$1" "$NPM_GRAPH_BUILDER_PROGRAM"
}

gomod_detect() {
    paths_with_file_name_matching '^go\.mod$'
}

gomod_scan_program() {
    cat <<'AWK'
{
    sub(/\r$/, "")
    line = $0
    comment = ""
    comment_start = index(line, "//")
    if (comment_start > 0) {
        comment = trim(substr(line, comment_start + 2))
        line = substr(line, 1, comment_start - 1)
    }
    field_count = split(line, fields, " ")
    if (current_block != "") {
        if (field_count == 1 && fields[1] == ")") current_block = ""
        else if (current_block == "require") remember_requirement(1, field_count, comment)
        else if (current_block == "replace") remember_replacement(1, field_count)
        next
    }
    if (field_count == 0) next
    if (fields[1] == "go" && field_count == 2) {
        technology_count++
        technology_is_runtime[technology_count] = 1
        technology_version[technology_count] = fields[2]
    } else if (fields[1] == "require" || fields[1] == "replace") {
        if (field_count == 2 && fields[2] == "(") current_block = fields[1]
        else if (fields[1] == "require") remember_requirement(2, field_count, comment)
        else remember_replacement(2, field_count)
    }
}
END {
    for (position = 1; position <= technology_count; position++) {
        if (technology_is_runtime[position]) {
            emit_node("runtime", "runtime", "go", technology_version[position], "", "")
            continue
        }
        emit_resolved_module(technology_module[position], technology_version[position], technology_direct[position])
    }
}
function go_unquote(text,   inner, result, at) {
    if (length(text) >= 2 && substr(text, 1, 1) == "`" && substr(text, length(text), 1) == "`") return substr(text, 2, length(text) - 2)
    if (length(text) < 2 || substr(text, 1, 1) != "\"" || substr(text, length(text), 1) != "\"") return text
    inner = substr(text, 2, length(text) - 2)
    result = ""
    while ((at = index(inner, "\\")) > 0) {
        result = result substr(inner, 1, at - 1) substr(inner, at + 1, 1)
        inner = substr(inner, at + 2)
    }
    return result inner
}
function is_indirect(comment) {
    return comment == "indirect" || substr(comment, 1, 9) == "indirect;"
}
function remember_requirement(first, last, comment,   module_path, version) {
    if (last - first != 1) return
    module_path = go_unquote(fields[first])
    version = go_unquote(fields[last])
    if (module_path == "" || version == "") return
    technology_count++
    technology_module[technology_count] = module_path
    technology_version[technology_count] = version
    technology_direct[technology_count] = is_indirect(comment) ? "false" : "true"
}
function remember_replacement(first, last,   arrow, old_key, new_count) {
    for (arrow = first; arrow <= last && fields[arrow] != "=>"; arrow++) {}
    if (arrow > last) return
    if (arrow - first == 1) old_key = go_unquote(fields[first])
    else if (arrow - first == 2) old_key = go_unquote(fields[first]) "@" go_unquote(fields[first + 1])
    else return
    new_count = last - arrow
    if (new_count == 1) {
        replacement_module[old_key] = ""
        replacement_version[old_key] = ""
    } else if (new_count == 2) {
        replacement_module[old_key] = go_unquote(fields[arrow + 1])
        replacement_version[old_key] = go_unquote(fields[arrow + 2])
    }
}
function emit_resolved_module(module_path, version, direct,   key) {
    key = module_path "@" version
    if (!(key in replacement_module)) key = module_path
    if (key in replacement_module) {
        if (replacement_module[key] == "") {
            emit_node("package", "Go", module_path, "", purl("golang", module_path, ""), direct)
            return
        }
        module_path = replacement_module[key]
        version = replacement_version[key]
    }
    emit_node("package", "Go", module_path, version, purl("golang", module_path, version), direct)
}
AWK
}

gomod_scan() {
    run_graph_awk "$1" "$GOMOD_SCAN_PROGRAM" "$2"
}

requirements_detect() {
    paths_with_file_name_matching '^requirements.*\.txt$'
}

requirements_scan_program() {
    cat <<'AWK'
{
    sub(/\r$/, "")
    if ($0 ~ /\\$/) {
        continued_line = continued_line substr($0, 1, length($0) - 1) " "
        next
    }
    handle_requirement_line(continued_line $0)
    continued_line = ""
}
END {
    if (continued_line != "") handle_requirement_line(continued_line)
}
function skip_spaces(text) {
    sub(/^[ \t\r\n\f]+/, "", text)
    return text
}
function pep503_normalize(name) {
    name = tolower(trim(name))
    gsub(/[-_.]+/, "-", name)
    return name
}
function handle_requirement_line(line,   hash_at, name, rest, bracket_end, version, after_version) {
    hash_at = index(line, "#")
    if (hash_at == 1 || (hash_at > 1 && substr(line, hash_at - 1, 1) ~ /[ \t]/)) line = substr(line, 1, hash_at - 1)
    line = trim(line)
    if (line == "" || substr(line, 1, 1) == "-") return
    if (!match(line, /^[A-Za-z0-9][A-Za-z0-9._-]*/)) return
    name = substr(line, 1, RLENGTH)
    rest = skip_spaces(substr(line, RLENGTH + 1))
    if (substr(rest, 1, 1) == "[") {
        bracket_end = index(rest, "]")
        if (!bracket_end) return
        rest = skip_spaces(substr(rest, bracket_end + 1))
    }
    if (substr(rest, 1, 2) != "==") return
    rest = skip_spaces(substr(rest, 3))
    if (!match(rest, /^[^ \t\r\n\f;,=*]+/)) return
    version = substr(rest, 1, RLENGTH)
    after_version = substr(rest, RLENGTH + 1)
    if (after_version != "" && after_version !~ /^[ \t\r\n\f;,]/) return
    name = pep503_normalize(name)
    emit_node("package", "PyPI", name, version, purl("pypi", name, version), "true")
}
AWK
}

requirements_scan() {
    run_graph_awk "$1" "$REQUIREMENTS_SCAN_PROGRAM" "$2"
}

maven_detect() {
    paths_with_file_name_matching '^pom\.xml$'
}

maven_scan_program() {
    cat <<'AWK'
BEGIN {
    MAX_PROPERTY_EXPANSION_LENGTH = 4096
    MAX_PROPERTY_EXPANSION_ROUNDS = 10
}
{
    sub(/\r$/, "")
    piece_count = split($0 "\n", pieces_after_less_than, "<")
    for (piece = 1; piece <= piece_count && !document_done && !failed; piece++) {
        unread_xml = unread_xml (piece > 1 ? "<" : "") pieces_after_less_than[piece]
        consume_xml()
    }
}
END {
    if (failed) exit 1
    if (!document_done) fail("XML syntax error: unexpected end of file")
    group_id = first_non_empty(project_group_id, parent_group_id)
    project_version_value = first_non_empty(project_version, parent_version)
    default_property("project.groupId", group_id)
    default_property("pom.groupId", group_id)
    default_property("project.version", project_version_value)
    default_property("pom.version", project_version_value)
    default_property("project.parent.version", parent_version)
    default_property("project.parent.groupId", parent_group_id)
    for (position = 1; position <= dependency_count; position++) {
        if (!resolve_properties(dependency_group[position])) continue
        group = resolved_text
        if (!resolve_properties(dependency_artifact[position])) continue
        artifact = resolved_text
        if (!resolve_properties(dependency_version[position])) continue
        version = resolved_text
        if (group == "" || artifact == "" || version == "") continue
        emit_node("package", "Maven", group ":" artifact, version, purl("maven", group "/" artifact, version), "true")
    }
    split("maven.compiler.release java.version", java_property_names, " ")
    for (position = 1; position <= 2; position++) {
        if ((java_property_names[position] in property_value) && resolve_properties(property_value[java_property_names[position]]) && resolved_text != "") {
            emit_node("runtime", "runtime", "java", resolved_text, "", "")
            break
        }
    }
}
function first_non_empty(first, second) {
    first = trim(first)
    return first != "" ? first : trim(second)
}
function default_property(name, value) {
    if (!(name in property_value) && value != "") property_value[name] = value
}
function resolve_properties(text,   round, result, start, rest, close_at, name) {
    text = trim(text)
    for (round = 0; round < MAX_PROPERTY_EXPANSION_ROUNDS && index(text, "${"); round++) {
        result = ""
        while ((start = index(text, "${")) > 0) {
            rest = substr(text, start + 2)
            close_at = index(rest, "}")
            if (close_at < 2) return 0
            name = substr(rest, 1, close_at - 1)
            if (!(name in property_value)) return 0
            result = result substr(text, 1, start - 1) property_value[name]
            if (length(result) > MAX_PROPERTY_EXPANSION_LENGTH) return 0
            text = substr(rest, close_at + 1)
        }
        text = result text
        if (length(text) > MAX_PROPERTY_EXPANSION_LENGTH) return 0
    }
    resolved_text = text
    return !index(text, "${")
}
function consume_xml(   less_than, end_at, tag) {
    while (unread_xml != "" && !document_done && !failed) {
        less_than = index(unread_xml, "<")
        if (less_than == 0) {
            add_text(unread_xml)
            unread_xml = ""
            return
        }
        if (less_than > 1) {
            add_text(substr(unread_xml, 1, less_than - 1))
            unread_xml = substr(unread_xml, less_than)
        }
        if (substr(unread_xml, 1, 4) == "<!--") {
            end_at = index(unread_xml, "-->")
            if (!end_at) return
            unread_xml = substr(unread_xml, end_at + 3)
        } else if (substr(unread_xml, 1, 9) == "<![CDATA[") {
            end_at = index(unread_xml, "]]>")
            if (!end_at) return
            add_raw_text(substr(unread_xml, 10, end_at - 10))
            unread_xml = substr(unread_xml, end_at + 3)
        } else if (substr(unread_xml, 1, 2) == "<?") {
            end_at = index(unread_xml, "?>")
            if (!end_at) return
            unread_xml = substr(unread_xml, end_at + 2)
        } else if (substr(unread_xml, 1, 2) == "<!") {
            end_at = index(unread_xml, ">")
            if (!end_at) return
            unread_xml = substr(unread_xml, end_at + 1)
        } else {
            end_at = tag_end(unread_xml)
            if (!end_at) return
            tag = substr(unread_xml, 2, end_at - 2)
            unread_xml = substr(unread_xml, end_at + 1)
            handle_tag(tag)
        }
    }
}
function tag_end(text,   position, character, quote) {
    quote = ""
    for (position = 2; position <= length(text); position++) {
        character = substr(text, position, 1)
        if (quote != "") {
            if (character == quote) quote = ""
        } else if (character == "\"" || character == "\047") quote = character
        else if (character == ">") return position
    }
    return 0
}
function local_name(name,   colon) {
    colon = index(name, ":")
    return colon ? substr(name, colon + 1) : name
}
function handle_tag(tag,   name, self_closing) {
    if (substr(tag, 1, 1) == "/") {
        name = local_name(trim(substr(tag, 2)))
        if (depth == 0 || name != element_name[depth]) fail("XML syntax error: unexpected end element </" name ">")
        end_element(element_path[depth], element_text[depth])
        depth--
        if (depth == 0) document_done = 1
        return
    }
    self_closing = (substr(tag, length(tag), 1) == "/")
    if (self_closing) tag = substr(tag, 1, length(tag) - 1)
    if (!match(tag, /^[^ \t\r\n\/>]+/)) fail("XML syntax error: invalid start element")
    name = local_name(substr(tag, 1, RLENGTH))
    depth++
    element_name[depth] = name
    element_text[depth] = ""
    element_path[depth] = (depth == 1) ? "" : element_path[depth - 1] "/" name
    start_element(element_path[depth])
    if (self_closing) {
        end_element(element_path[depth], "")
        depth--
        if (depth == 0) document_done = 1
    }
}
function add_text(text) {
    if (depth > 0) element_text[depth] = element_text[depth] decode_entities(text)
}
function add_raw_text(text) {
    if (depth > 0) element_text[depth] = element_text[depth] text
}
function decode_entities(text,   result, at, semicolon, entity) {
    if (!index(text, "&")) return text
    result = ""
    while ((at = index(text, "&")) > 0) {
        result = result substr(text, 1, at - 1)
        text = substr(text, at)
        semicolon = index(text, ";")
        entity = semicolon ? substr(text, 2, semicolon - 2) : ""
        if (entity == "lt") result = result "<"
        else if (entity == "gt") result = result ">"
        else if (entity == "amp") result = result "&"
        else if (entity == "quot") result = result "\""
        else if (entity == "apos") result = result "\047"
        else if (entity ~ /^#[0-9]+$/) result = result utf8_char(substr(entity, 2) + 0)
        else if (entity ~ /^#x[0-9A-Fa-f]+$/) result = result utf8_char(hex_value(substr(entity, 3)))
        else {
            result = result "&"
            text = substr(text, 2)
            continue
        }
        text = substr(text, semicolon + 1)
    }
    return result text
}
function start_element(path) {
    if (path == "/dependencies/dependency") {
        current_group = ""
        current_artifact = ""
        current_version = ""
    }
}
function end_element(path, text,   property_name) {
    if (path == "/groupId") project_group_id = text
    else if (path == "/version") project_version = text
    else if (path == "/parent/groupId") parent_group_id = text
    else if (path == "/parent/version") parent_version = text
    else if (path ~ /^\/properties\/[^\/]+$/) {
        property_name = substr(path, length("/properties/") + 1)
        property_value[property_name] = trim(text)
    }
    else if (path == "/dependencies/dependency/groupId") current_group = text
    else if (path == "/dependencies/dependency/artifactId") current_artifact = text
    else if (path == "/dependencies/dependency/version") current_version = text
    else if (path == "/dependencies/dependency") {
        dependency_count++
        dependency_group[dependency_count] = current_group
        dependency_artifact[dependency_count] = current_artifact
        dependency_version[dependency_count] = current_version
    }
}
AWK
}

maven_scan() {
    run_graph_awk "$1" "$MAVEN_SCAN_PROGRAM" "$2"
}

commit_file_index_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    CONTROL_CHARACTER_PATTERN = "[" sprintf("%c", 1) "-" sprintf("%c", 31) sprintf("%c", 127) "]"
    split("node_modules vendor .git testdata bower_components jspm_packages third_party .venv venv site-packages __pycache__ Pods Carthage .yarn __fixtures__", excluded_names, " ")
    for (position in excluded_names) excluded_directory[excluded_names[position]] = 1
    split("test tests spec", fixture_parent_names, " ")
    for (position in fixture_parent_names) fixture_parent_directory[fixture_parent_names[position]] = 1
}
NF != 2 || $2 ~ CONTROL_CHARACTER_PATTERN {
    next
}
{
    split($1, metadata, " ")
    if (metadata[2] != "blob" || metadata[1] == "120000" || in_excluded_directory($2) || is_secret_file($2)) next
    file_count++
    printf "%d\t%s\t%s\n", file_count, $2, metadata[3]
}
function in_excluded_directory(path,   segments, segment_count, position) {
    segment_count = split(path, segments, "/")
    for (position = 1; position < segment_count; position++) {
        if (segments[position] in excluded_directory) return 1
        if ((segments[position] in fixture_parent_directory) && position + 1 < segment_count && segments[position + 1] == "fixtures") return 1
    }
    return 0
}
function is_secret_file(path,   segments, segment_count) {
    segment_count = split(path, segments, "/")
    return tolower(segments[segment_count]) ~ /^(\.env.*|\.npmrc|\.pypirc|\.netrc|\.git-credentials|\.dockercfg|\.htpasswd|credentials.*|secrets?(\..*)?|.*\.(pem|key|p12|pfx|jks|keystore|kdbx))$/
}
AWK
}

list_commit_files() {
    git ls-tree -r -z --full-tree "$1" </dev/null >"$WORK_DIR/ls-tree" 2>"$WORK_DIR/git.err" ||
        fail "git ls-tree $1 failed: $(first_line_of "$WORK_DIR/git.err")"
    tr '\n\000' '\001\n' <"$WORK_DIR/ls-tree" | awk "$(commit_file_index_program)" >"$WORK_DIR/files"
}

find_manifests() {
    local rank=0 ecosystem
    cut -f2 "$WORK_DIR/files" >"$WORK_DIR/paths"
    : >"$WORK_DIR/detected"
    for ecosystem in $ECOSYSTEMS; do
        rank=$((rank + 1))
        "${ecosystem}_detect" <"$WORK_DIR/paths" | awk -v rank="$rank" -v ecosystem="$ecosystem" '{ print rank "\t" ecosystem "\t" $0 }' >>"$WORK_DIR/detected"
    done
    awk '
        BEGIN { FS = "\t" }
        FILENAME == ARGV[1] {
            sequence_of[$2] = $1
            object_of[$2] = $3
            next
        }
        ($3 in sequence_of) {
            printf "%s\t%s\t%s\t%s\t%s\n", sequence_of[$3], $1, $2, object_of[$3], $3
        }
    ' "$WORK_DIR/files" "$WORK_DIR/detected" | sort -t "$TAB" -k1,1n -k2,2n >"$WORK_DIR/manifests.unsized"
    cut -f4 "$WORK_DIR/manifests.unsized" | git cat-file --batch-check >"$WORK_DIR/object-sizes" 2>"$WORK_DIR/git.err" ||
        fail "git cat-file --batch-check failed: $(first_line_of "$WORK_DIR/git.err")"
    awk '
        BEGIN { FS = "\t" }
        FILENAME == ARGV[1] {
            split($0, object_fields, " ")
            if (object_fields[2] == "blob") size_of[object_fields[1]] = object_fields[3]
            next
        }
        {
            if (!($4 in size_of)) {
                printf "object %s of %s is missing\n", $4, $5 | "cat 1>&2"
                exit 1
            }
            printf "%s\t%s\t%s\t%s\t%s\t%s\n", $1, $2, $3, $4, size_of[$4], $5
        }
    ' "$WORK_DIR/object-sizes" "$WORK_DIR/manifests.unsized" >"$WORK_DIR/manifests" 2>"$WORK_DIR/git.err" ||
        fail "cannot read the pushed commit: $(first_line_of "$WORK_DIR/git.err")"
}

read_manifest_blobs() {
    awk -v limit="$MAX_MANIFEST_BYTES" 'BEGIN { FS = "\t" } $5 <= limit + 0 { print $4 }' "$WORK_DIR/manifests" >"$WORK_DIR/blob-objects"
    : >"$WORK_DIR/blobs"
    [ -s "$WORK_DIR/blob-objects" ] || return 0
    git cat-file --batch <"$WORK_DIR/blob-objects" >"$WORK_DIR/blobs" 2>"$WORK_DIR/git.err" ||
        fail "git cat-file --batch failed: $(first_line_of "$WORK_DIR/git.err")"
}

copy_next_blob() {
    local object=$1 size=$2 header separator
    IFS= read -r header || fail "git cat-file --batch ended before object $object"
    [ "$header" = "$object blob $size" ] || fail "cannot read object $object: git cat-file --batch printed: $header"
    if [ "$size" -gt 0 ]; then
        dd bs="$size" count=1 2>/dev/null || fail "cannot copy object $object from the git cat-file --batch output"
    fi
    IFS= read -r separator || fail "git cat-file --batch output ended inside object $object"
    [ -z "$separator" ] || fail "git cat-file --batch output is longer than expected for object $object"
}

blob_stream_is_exhausted() {
    local leftover=""
    ! IFS= read -r leftover && [ -z "$leftover" ]
}

scan_manifests() {
    local graph=$1 ecosystem object size path
    while IFS=$TAB read -r _ _ ecosystem object size path; do
        if [ "$size" -gt "$MAX_MANIFEST_BYTES" ]; then
            warn "skipping $path: larger than 20 MB"
            continue
        fi
        copy_next_blob "$object" "$size" <&3 >"$WORK_DIR/manifest"
        if "${ecosystem}_scan" "$path" "$WORK_DIR/manifest" >"$WORK_DIR/records" 2>"$WORK_DIR/scan.err"; then
            cat "$WORK_DIR/records" >>"$graph"
        else
            warn "skipping $path ($ecosystem parser): $(first_line_of "$WORK_DIR/scan.err")"
        fi
    done <"$WORK_DIR/manifests"
    blob_stream_is_exhausted <&3 || fail "git cat-file --batch printed more objects than requested"
}

load_awk_programs() {
    AWK_GRAPH_LIBRARY=$(awk_graph_library)
    NPM_LOCKFILE_READER_PROGRAM=$(npm_lockfile_reader_program)
    NPM_GRAPH_BUILDER_PROGRAM=$(npm_graph_builder_program)
    GOMOD_SCAN_PROGRAM=$(gomod_scan_program)
    REQUIREMENTS_SCAN_PROGRAM=$(requirements_scan_program)
    MAVEN_SCAN_PROGRAM=$(maven_scan_program)
}

scan_commit() {
    local commit=$1 graph=$2
    [ -n "$AWK_GRAPH_LIBRARY" ] || load_awk_programs
    : >"$graph.partial"
    list_commit_files "$commit"
    find_manifests
    read_manifest_blobs
    scan_manifests "$graph.partial" 3<"$WORK_DIR/blobs"
    mv "$graph.partial" "$graph"
}

graph_merge_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    nodes_file = ENVIRON["KASPER_GRAPH_NODES"]
    edges_file = ENVIRON["KASPER_GRAPH_EDGES"]
}
$1 == "node" && NF == 9 {
    if (!($2 in node_position)) {
        node_count++
        node_position[$2] = node_count
        node_kind[node_count] = $3
        node_ecosystem[node_count] = $4
        node_name[node_count] = $5
        node_version[node_count] = $6
        node_purl[node_count] = $7
        node_direct[node_count] = $8
        node_source[node_count] = $9
        next
    }
    existing = node_position[$2]
    node_direct[existing] = merge_direct(node_direct[existing], $8)
    if (node_purl[existing] == "") node_purl[existing] = $7
    next
}
$1 == "edge" && NF == 3 {
    edge_count++
    edge_parent[edge_count] = $2
    edge_child[edge_count] = $3
}
END {
    for (position = 1; position <= node_count; position++) {
        preferred_id[position] = preferred_technology_id(position)
        nodes_with_preferred_id[preferred_id[position]]++
    }
    for (position = 1; position <= node_count; position++) {
        if (nodes_with_preferred_id[preferred_id[position]] > 1) technology_id[position] = merge_key_technology_id(position)
        else technology_id[position] = preferred_id[position]
    }
    for (position = 1; position <= edge_count; position++) {
        if (!(edge_parent[position] in node_position) || !(edge_child[position] in node_position)) continue
        parent = node_position[edge_parent[position]]
        child = node_position[edge_child[position]]
        if (parent == child) continue
        print technology_id[parent] "\t" technology_id[child] > edges_file
    }
    for (position = 1; position <= node_count; position++) {
        print technology_id[position] "\t" node_kind[position] "\t" node_ecosystem[position] "\t" node_name[position] "\t" node_version[position] "\t" node_purl[position] "\t" node_direct[position] "\t" node_source[position] > nodes_file
    }
}
function merge_direct(first, second) {
    if (first == "") return second
    if (second == "") return first
    return (first == "true" || second == "true") ? "true" : "false"
}
function version_suffix(position) {
    return node_version[position] == "" ? "" : "@" purl_escape(node_version[position])
}
function merge_key_technology_id(position) {
    return purl_escape(node_kind[position]) ":" purl_escape(node_ecosystem[position]) ":" purl_escape(node_name[position]) version_suffix(position)
}
function purl_identifies_node(position,   name, coordinates) {
    name = node_name[position]
    if (node_ecosystem[position] == "npm") return name == tolower(name)
    if (node_ecosystem[position] == "Maven") return !index(name, "/") && split(name, coordinates, ":") == 2
    return 1
}
function preferred_technology_id(position) {
    if (node_kind[position] == "package" && node_purl[position] != "" && purl_identifies_node(position)) return node_purl[position]
    if (node_kind[position] == "runtime") return "runtime:" purl_escape(node_name[position]) version_suffix(position)
    return merge_key_technology_id(position)
}
AWK
}

payload_json_program() {
    cat <<'AWK'
BEGIN {
    FS = "\t"
    printf "{\"schemaVersion\":1,\"scanner\":{\"version\":%s", json_string(ENVIRON["KASPER_PAYLOAD_SCANNER_VERSION"])
    if (ENVIRON["KASPER_PAYLOAD_OS"] != "") printf ",\"os\":%s", json_string(ENVIRON["KASPER_PAYLOAD_OS"])
    if (ENVIRON["KASPER_PAYLOAD_ARCH"] != "") printf ",\"arch\":%s", json_string(ENVIRON["KASPER_PAYLOAD_ARCH"])
    printf "},\"author\":{\"email\":%s}", json_string(ENVIRON["KASPER_PAYLOAD_EMAIL"])
    printf ",\"repository\":{\"remoteUrl\":%s,\"branch\":%s,\"commit\":%s}", json_string(ENVIRON["KASPER_PAYLOAD_REMOTE_URL"]), json_string(ENVIRON["KASPER_PAYLOAD_BRANCH"]), json_string(ENVIRON["KASPER_PAYLOAD_COMMIT"])
    printf ",\"technologies\":["
}
FILENAME == ARGV[1] {
    if ($1 in depends_on) depends_on[$1] = depends_on[$1] ","
    depends_on[$1] = depends_on[$1] json_string($2)
    next
}
{
    printf "%s\n{\"id\":%s,\"kind\":%s,\"ecosystem\":%s,\"name\":%s", (technology_count++ ? "," : ""), json_string($1), json_string($2), json_string($3), json_string($4)
    if ($5 != "") printf ",\"version\":%s", json_string($5)
    if ($6 != "") printf ",\"purl\":%s", json_string($6)
    if ($7 != "") printf ",\"direct\":%s", $7
    if ($8 != "") printf ",\"source\":%s", json_string($8)
    if ($1 in depends_on) printf ",\"dependsOn\":[%s]", depends_on[$1]
    printf "}"
}
END {
    printf "%s]}\n", (technology_count ? "\n" : "")
}
AWK
}

write_payload() {
    local branch=$1 commit=$2 graph=$3
    : >"$WORK_DIR/nodes.unsorted"
    : >"$WORK_DIR/edges"
    KASPER_GRAPH_NODES="$WORK_DIR/nodes.unsorted" KASPER_GRAPH_EDGES="$WORK_DIR/edges" \
        awk "$(awk_graph_library)
$(graph_merge_program)" "$graph"
    sort -t "$TAB" -k1,1 "$WORK_DIR/nodes.unsorted" >"$WORK_DIR/nodes"
    sort -t "$TAB" -k1,1 -k2,2 -u "$WORK_DIR/edges" >"$WORK_DIR/edges.sorted"
    KASPER_PAYLOAD_SCANNER_VERSION="$HOOK_SCANNER_VERSION" \
        KASPER_PAYLOAD_OS="$SCANNER_OS" \
        KASPER_PAYLOAD_ARCH="$SCANNER_ARCH" \
        KASPER_PAYLOAD_EMAIL="$AUTHOR_EMAIL" \
        KASPER_PAYLOAD_REMOTE_URL="$REMOTE_URL" \
        KASPER_PAYLOAD_BRANCH="$branch" \
        KASPER_PAYLOAD_COMMIT="$commit" \
        awk "$(awk_graph_library)
$(payload_json_program)" "$WORK_DIR/edges.sorted" "$WORK_DIR/nodes" >"$WORK_DIR/payload.json"
}

upload_status_hint() {
    case $1 in
        400) printf ' (the server rejected the payload as invalid)' ;;
        401) printf " (the Kasper token is invalid; check \`git config kasper.token\` or KASPER_TOKEN)" ;;
        403) printf ' (your git user.email is not a verified email on the token'\''s Kasper account)' ;;
        429) printf ' (rate limited; try again later)' ;;
    esac
}

payload_size_in_bytes() {
    local size
    size=$(wc -c <"$WORK_DIR/payload.json")
    printf '%s' "$((size + 0))"
}

upload_payload() {
    local branch=$1 upload_url="$SERVER_URL/api/v1/scans" http_status status=0 payload_size
    payload_size=$(payload_size_in_bytes)
    if [ "$payload_size" -gt "$MAX_PAYLOAD_BYTES" ]; then
        warn "the scan of branch $branch is too large ($payload_size bytes, the server accepts at most $MAX_PAYLOAD_BYTES) and was not sent"
        return 0
    fi
    printf 'Authorization: Bearer %s\nContent-Type: application/json\n' "$KASPER_TOKEN_VALUE" >"$WORK_DIR/headers"
    http_status=$(curl --disable --silent --show-error \
        --max-time "$UPLOAD_TIMEOUT_SECONDS" \
        --header "@$WORK_DIR/headers" \
        --user-agent "$HOOK_USER_AGENT" \
        --data-binary "@$WORK_DIR/payload.json" \
        --output "$WORK_DIR/response" \
        --write-out '%{http_code}' \
        --url "$upload_url" </dev/null 2>"$WORK_DIR/curl.err") || status=$?
    if [ "$status" -ne 0 ]; then
        fail "could not reach $upload_url: $(first_line_of "$WORK_DIR/curl.err")"
    fi
    case $http_status in
        2[0-9][0-9]) return 0 ;;
        413)
            warn "the server rejected the scan of branch $branch as too large (HTTP 413); it was not stored"
            return 0
            ;;
    esac
    fail "server rejected scan: HTTP $http_status$(upload_status_hint "$http_status")"
}

resolve_commit() {
    local rev=$1 commit
    case $rev in
        -*) fail "not a commit: $rev" ;;
    esac
    commit=$(git rev-parse --verify --quiet --end-of-options "$rev^{commit}" </dev/null 2>"$WORK_DIR/git.err") ||
        fail "not a commit: $rev"
    is_hex_sha "$commit" || fail "unexpected commit id for $rev: $commit"
    printf '%s' "$commit"
}

current_branch_or() {
    local rev=$1 branch=""
    if [ "$rev" = "HEAD" ]; then
        branch=$(git symbolic-ref --short -q HEAD </dev/null 2>/dev/null) || branch=""
    fi
    if [ -n "$branch" ]; then
        printf '%s' "$branch"
    else
        printf '%s' "$rev"
    fi
}

origin_url_without_credentials() {
    local url status=0
    url=$(git remote get-url origin </dev/null 2>"$WORK_DIR/git.err") || status=$?
    case $status in
        0) remote_url_without_credentials "$url" ;;
        2) ;;
        *) fail "git remote get-url origin failed: $(first_line_of "$WORK_DIR/git.err")" ;;
    esac
}

line_count_of() {
    local count
    count=$(wc -l <"$1")
    printf '%s' "$((count + 0))"
}

user_mode_main() {
    local rev commit branch payload_size
    [ "$#" -le 1 ] || usage_error "--user-mode takes at most one <rev>, got $# arguments"
    rev=${1-HEAD}
    exec </dev/null
    require_tools
    umask 077
    create_work_dir
    git rev-parse --git-dir >/dev/null 2>"$WORK_DIR/git.err" || fail "not inside a git repository: $(first_line_of "$WORK_DIR/git.err")"
    commit=$(resolve_commit "$rev") || exit 1
    branch=$(current_branch_or "$rev")
    REMOTE_URL=$(origin_url_without_credentials) || exit 1
    AUTHOR_EMAIL=$(read_git_config user.email) || exit 1
    SCANNER_OS=$(normalized_os)
    SCANNER_ARCH=$(normalized_arch)
    scan_commit "$commit" "$WORK_DIR/graph"
    write_payload "$branch" "$commit" "$WORK_DIR/graph"
    cat "$WORK_DIR/payload.json"
    payload_size=$(payload_size_in_bytes)
    if [ "$payload_size" -gt "$MAX_PAYLOAD_BYTES" ]; then
        inform "user mode: the scan is $payload_size bytes; the hook would not send it (the server accepts at most $MAX_PAYLOAD_BYTES)"
    fi
    inform "user mode: scanned $(printf '%.12s' "$commit") ($branch): $(line_count_of "$WORK_DIR/nodes") technologies from $(line_count_of "$WORK_DIR/manifests") manifest(s); nothing was sent."
}

main() {
    local pushed branch commit
    if [ "${1-}" = "--user-mode" ]; then
        shift
        user_mode_main "$@"
        exit 0
    fi
    [ "$#" -eq 2 ] || usage_error "expected <remote-name> <remote-url>, got $# arguments"
    REMOTE_URL=$(remote_url_without_credentials "$2")
    pushed=$(select_pushed_branches) || exit 1
    [ -n "$pushed" ] || exit 0
    require_tools curl
    umask 077
    create_work_dir
    AUTHOR_EMAIL=$(read_author_email) || exit 1
    KASPER_TOKEN_VALUE=$(read_kasper_token) || exit 1
    SERVER_URL=$(server_base_url)
    SCANNER_OS=$(normalized_os)
    SCANNER_ARCH=$(normalized_arch)
    printf '%s\n' "$pushed" >"$WORK_DIR/pushed"
    while IFS=$TAB read -r branch commit; do
        if [ ! -f "$WORK_DIR/graph.$commit" ]; then
            scan_commit "$commit" "$WORK_DIR/graph.$commit"
        fi
        write_payload "$branch" "$commit" "$WORK_DIR/graph.$commit"
        upload_payload "$branch"
    done <"$WORK_DIR/pushed"
}

main "$@"
