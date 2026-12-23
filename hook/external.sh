#!/usr/bin/env bash
#
# Kasper hook script - implements hook script interface version 1.
#
#   script.sh <remote-name> <remote-url>   git pre-push hook: scans every pushed branch
#                                          and uploads one scan document per branch
#   script.sh --user-mode [<rev>]          prints the scan document of <rev> (default HEAD)
#
# The technology graph is built from the files of the commit (its git tree), never from
# the working tree. Messages go to stderr only, as "kasper: ..." / "kasper: warning: ...".
#
# Needs: bash 3.2+, git, awk, sed, sort, tr, xargs, mkdir, wc; for uploads curl or GNU wget.

set -u
export LC_ALL=C

HOOK_VERSION=1 # the <version> of hook/<version>/script.sh
SCANNER_VERSION="hook-$HOOK_VERSION"
DEFAULT_URL=https://kasper.progeek.de
MAX_UPLOAD=$((5 * 1024 * 1024))   # larger scan documents are not sent
MAX_CONTENT=$((64 * 1024 * 1024)) # larger files are never read
HTTP_TIMEOUT=20
TAB=$(printf '\t')
# dependency/vendored directories and test fixtures are ignored
EXCL='(^|/)(node_modules|bower_components|jspm_packages|vendor|third_party|\.venv|venv|site-packages|__pycache__|Pods|Carthage|\.yarn|testdata|__fixtures__)/|(^|/)(test|tests|spec)/fixtures/'
# environment and secret files are never read
SECRETS='^(\.env.*|\.npmrc|\.pypirc|\.netrc|\.git-credentials|\.dockercfg|\.htpasswd|credentials.*|secrets?(\..*)?|.*\.(pem|key|p12|pfx|jks|keystore|kdbx))$'

# ---------------------------------------------------------------- messages (stderr only)
clean() { printf '%s' "$*" | tr -d '\000-\037\177'; } # no control characters
msg() { printf 'kasper: %s\n' "$(clean "$*")" >&2; }
warn() { printf 'kasper: warning: %s\n' "$(clean "$*")" >&2; }
die() {
  msg "$1"
  exit "${2:-1}"
}

# strip_creds URL: remove credentials (all user info for http/ftp, the password otherwise)
strip_creds() {
  local u=$1 scheme lscheme rest auth path user host
  case $u in *://*) ;; *)
    printf '%s' "$u"
    return
    ;;
  esac
  scheme=${u%%://*}
  rest=${u#*://}
  auth=${rest%%/*}
  path=${rest#"$auth"}
  case $auth in *@*) ;; *)
    printf '%s' "$u"
    return
    ;;
  esac
  user=${auth%@*}
  host=${auth##*@}
  lscheme=$(printf '%s' "$scheme" | tr 'A-Z' 'a-z')
  case $lscheme in
  http | https | ftp | ftps) auth=$host ;;
  *) auth=${user%%:*}@$host ;;
  esac
  printf '%s://%s%s' "$scheme" "$auth" "$path"
}

# ---------------------------------------------------------------- git access
find_git_dir() {
  GIT_DIR_ABS=$(git rev-parse --absolute-git-dir 2>/dev/null)
  [ -n "$GIT_DIR_ABS" ] && [ -d "$GIT_DIR_ABS" ] && return 0
  local d
  d=$(git rev-parse --git-dir 2>/dev/null) || die "not inside a git repository"
  GIT_DIR_ABS=$(cd "$d" && pwd -P) || die "cannot access the git directory"
}
g() { git --git-dir="$GIT_DIR_ABS" "$@"; } # works from any directory
# cfg_get KEY: prints the value ("" when unset); fails only when git itself fails
cfg_get() {
  local v s
  v=$(g config --get "$1" 2>/dev/null)
  s=$?
  [ "$s" -eq 0 ] && {
    printf '%s' "$v"
    return 0
  }
  [ "$s" -eq 1 ]
}

# ---------------------------------------------------------------- scanner helpers
# (run inside DIR/tree, where the commit's files are extracted on demand)
add() { printf '%s\t%s\t%s\t%s\n' "$1" "$2" "${3:-}" "${4:-}" >>"$FOUND"; }
byname() { RX=$1 awk -F/ 'BEGIN{re=ENVIRON["RX"]} $NF ~ re' "$FILES"; }
bypath() { RX=$1 awk 'BEGIN{re=ENVIRON["RX"]} ("/" $0) ~ re' "$FILES"; }

# ensure: stdin = paths; extracts the commit's version of the readable (text, not too big)
# ones that are not extracted yet; stdout = the paths that are now readable
ensure() {
  cat >"$D/want"
  awk -v X="$D/extracted" -v C="$D/content" -v R="$D/req" -v P="$D/reqp" '
    BEGIN { while ((getline l < X) > 0) E[l] = 1; close(X)
            while ((getline l < C) > 0) { p = index(l, "\t"); S[substr(l, p + 1)] = substr(l, 1, p - 1) }
            close(C); printf "" > R; printf "" > P }
    !($0 in E) && ($0 in S) && !($0 in Q) { Q[$0] = 1; print S[$0] > R; print > P }' "$D/want"
  if [ -s "$D/req" ]; then
    awk '{ if (sub(/\/[^\/]*$/, "")) print }' "$D/reqp" | sort -u | tr '\n' '\0' | xargs -0 mkdir -p -- 2>/dev/null
    g cat-file --batch <"$D/req" 2>/dev/null | awk -v X="$D/extracted" "$AWK_SPLIT" "$D/reqp" - ||
      warn "could not read the contents of some files of the commit"
  fi
  awk -v X="$D/extracted" 'BEGIN { while ((getline l < X) > 0) E[l] = 1 } ($0 in E)' "$D/want"
}
# each CMD...: run CMD with the readable files of the list on stdin appended as arguments
each() {
  local list
  list=$(ensure)
  [ -n "$list" ] || return 0
  printf '%s\n' "$list" | tr '\n' '\0' | xargs -0 "$@" 2>/dev/null
}
# route: parser output "T kind eco name version direct source key deps" -> technologies,
#        "N dir name range" -> npm declarations, "X eco name" -> packages of the repository itself, "W file reason" -> warnings (file skipped)
route() {
  awk -F'\t' -v T="$TECH" -v N="$D/npmdecl" -v W="$WARN" -v X="$D/local" '
    $1 == "T" && $4 != "" { print substr($0, 3) >> T; next }
    $1 == "N" { print $2 "\t" $3 "\t" $4 >> N; next }
    $1 == "X" { print $2 "\t" $3 >> X; next }
    $1 == "W" { print $2 "\t" $3 >> W }'
}
parse() { byname "$1" | each awk "$AWK_LIB
$2" | route; }

# splits "git cat-file --batch" output into files (first input: the paths, in request order)
read -r -d '' AWK_SPLIT <<'EOF'
FNR == NR { P[++np] = $0; next }
st == 0 {
  n = split($0, h, " ")
  if (n == 2 && h[2] == "missing") { k++; next }
  if (n != 3 || h[2] != "blob" || h[3] !~ /^[0-9]+$/) { bad = 1; exit 3 }
  f = P[++k]; need = h[3] + 1; printf "" > f; st = 1; next
}
{ need -= length($0) + 1
  if (need > 0) { printf "%s\n", $0 > f; next }
  if (need < 0) { bad = 1; exit 3 }
  printf "%s", $0 > f; close(f); print f >> X; st = 0 }
END { if (bad || st) exit 3 }
EOF

# ---------------------------------------------------------------- JSON helpers
read -r -d '' AWK_JSON <<'EOF'
BEGIN { for (i = 1; i < 32; i++) CH[i] = sprintf("%c", i); for (i = 1; i < 256; i++) ORD[sprintf("%c", i)] = i }
function pct(s,   r, i, c) { r = ""; for (i = 1; i <= length(s); i++) { c = substr(s, i, 1); r = r (c ~ /[A-Za-z0-9._~-]/ ? c : sprintf("%%%02X", ORD[c])) } return r }
# purl ECOSYSTEM NAME VERSION: package URL of a package (version optional)
function purl(eco, name, ver,   t, p, n, q, i) {
  if (eco == "npm") { t = "npm"; i = index(name, "/"); p = (substr(name, 1, 1) == "@" && i) ? pct(substr(name, 1, i - 1)) "/" pct(substr(name, i + 1)) : pct(name) }
  else if (eco == "PyPI") { t = "pypi"; p = pct(name) }
  else if (eco == "Maven") { t = "maven"; i = index(name, ":"); p = pct(substr(name, 1, i - 1)) "/" pct(substr(name, i + 1)) }
  else if (eco == "Go") { t = "golang"; n = split(name, q, "/"); p = ""; for (i = 1; i <= n; i++) p = p (i > 1 ? "/" : "") pct(q[i]) }
  else if (eco == "crates.io") { t = "cargo"; p = pct(name) }
  else return ""
  return "pkg:" t "/" p (ver != "" ? "@" pct(ver) : "") }
# tid KIND ECOSYSTEM NAME VERSION: the node id (one node per kind, ecosystem, name, version)
function tid(kind, eco, name, ver) {
  if (kind == "package") return purl(eco, name, ver)
  if (kind == "container-image") return "docker:" name (ver != "" ? ":" ver : "")
  return "runtime:" name (ver != "" ? "@" ver : "") }
function rep(s, sep, to,   n, a, r, i) { n = split(s, a, sep); if (n == 0) return ""; r = a[1]; for (i = 2; i <= n; i++) r = r to a[i]; return r }
function js(s,   i) {
  s = s ""
  if (index(s, "\\")) s = rep(s, "\\", "\\\\")
  if (index(s, "\"")) s = rep(s, "\"", "\\\"")
  for (i = 1; i < 32; i++) if (index(s, CH[i])) s = rep(s, CH[i], i == 9 ? "\\t" : i == 10 ? "\\n" : i == 13 ? "\\r" : sprintf("\\u%04x", i))
  return "\"" s "\""
}
function isort(A, n,   i, j, t) { for (i = 2; i <= n; i++) { t = A[i] ""; for (j = i - 1; j >= 1 && (A[j] "") > t; j--) A[j + 1] = A[j]; A[j + 1] = t } }
function jarr(A, n,   i, r) { r = "["; for (i = 1; i <= n; i++) r = r (i > 1 ? "," : "") js(A[i]); return r "]" }
EOF

# ================================================================ parser library
read -r -d '' AWK_LIB <<'EOF'
function trim(s) { gsub(/^[ \t\r]+|[ \t\r]+$/, "", s); return s }
function unq(s) { s = trim(s); gsub(/^["']+|["',;]+$/, "", s); return trim(s) }
function after_eq(s) { sub(/^[^=]*=[ \t]*/, "", s); return s }
function outl(l) { if (BUFFER) BUF = BUF l "\n"; else print l }
function done_file(ok, why) { if (ok) printf "%s", BUF; else print "W\t" CUR "\t" why; BUF = "" }
function dirof(f) { if (!sub(/\/[^\/]*$/, "", f)) f = "."; return f }
function sibling(f, name,   d) { d = dirof(f); return (d == "." ? "" : d "/") name }
function qval(s, key,   t) {
  if (match(s, key "[ \t]*[=:][ \t]*[\"'][^\"']*[\"']")) {
    t = substr(s, RSTART, RLENGTH); sub(/^[^"']*["']/, "", t); sub(/["']$/, "", t); return t }
  return "" }
# unresolvable placeholders count as no version
function isph(v) { return index(v, "${") || index(v, "$(") || index(v, "{{") || index(v, "@{") || v ~ /^\$/ }
# emit: one technology occurrence; KEY/DEPS link occurrences of the same file (DEPS joined by \034)
function emit(kind, eco, name, ver, direct, src, key, deps) {
  name = trim(name); ver = trim(ver); if (name == "" || isph(name) || name ~ /[ \t]/) return
  if (isph(ver) || ver ~ /[ \t]/) ver = ""
  outl("T\t" kind "\t" eco "\t" name "\t" ver "\t" (direct ? 1 : 0) "\t" src "\t" key "\t" deps) }
function pkg(eco, name, ver, direct, src, key, deps) { emit("package", eco, name, ver, direct, src, key, deps) }
function pep503(n) { n = tolower(n); gsub(/[-_.]+/, "-", n); return n }
# exact-version checks: a range or constraint is never a version
function npmexact(v) { v = trim(v); sub(/^=[ \t]*/, "", v); sub(/^v/, "", v)
  return (v ~ /^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?$/) ? v : "" }
function pyexact(s) { s = trim(s); sub(/[ \t]*;.*$/, "", s)
  if (s ~ /^===?[ \t]*[0-9A-Za-z][^ \t,;*<>=!~]*$/) { sub(/^===?[ \t]*/, "", s); return s } return "" }
function mvnexact(v) { v = trim(v)
  if (v == "" || isph(v) || v ~ /[][(),+$]/ || v ~ /^(LATEST|RELEASE)$/ || v ~ /^latest\./) return ""; return v }
function cargoexact(v) { v = trim(v); if (v ~ /^=[ \t]*[0-9][0-9A-Za-z.+-]*$/) { sub(/^=[ \t]*/, "", v); return v } return "" }
# PEP 508 requirement string -> normalised name / exact version
function reqname(s) { s = unq(s); if (match(s, /^[A-Za-z0-9][A-Za-z0-9._-]*/)) return pep503(substr(s, 1, RLENGTH)); return "" }
function reqver(s,   p) { s = unq(s); if (!match(s, /^[A-Za-z0-9][A-Za-z0-9._-]*/)) return ""; s = trim(substr(s, RLENGTH + 1))
  if (substr(s, 1, 1) == "[") { p = index(s, "]"); s = p ? trim(substr(s, p + 1)) : "" }
  if (s ~ /^@/ || s ~ /^[^;]*[ \t]@[ \t]/) return ""
  gsub(/[()]/, "", s); return pyexact(s) }
# runtimes: endoflife.date product names, version as declared (plain numbers only)
function rtname(t) { t = tolower(unq(t))
  if (t ~ /^node(js)?$/) return "nodejs"; if (t ~ /^python3?$/) return "python"; if (t ~ /^go(lang)?$/) return "go"
  if (t ~ /^(java|jdk|openjdk|temurin|corretto|zulu|liberica|graalvm)$/) return "java"
  if (t ~ /^(ruby|php|deno|bun|rust|kotlin|elixir|perl)$/) return t
  if (t ~ /^(erlang|otp)$/) return "erlang"; if (t ~ /^(dotnet|dotnet-core|dotnet-sdk)$/) return "dotnet"
  return "" }
function runtime(t, v, src,   n) { n = rtname(t); if (n == "") return
  v = unq(v); sub(/^v/, "", v)
  if (n == "java") { sub(/^1\./, "", v); sub(/[-+_].*$/, "", v) }
  if (n == "ruby") sub(/^ruby-/, "", v)
  emit("runtime", "runtime", n, (v ~ /^[0-9]+(\.[0-9]+)*$/) ? v : "", 1, src, "", "") }
# container image reference -> name without tag/digest, version = tag ("latest" if none)
function image(ref, src,   r, tag) {
  r = unq(ref); sub(/[ \t].*$/, "", r); sub(/@[A-Za-z0-9]+:[0-9A-Fa-f]+$/, "", r)
  tag = ""; if (match(r, /:[^\/:]*$/)) { tag = substr(r, RSTART + 1); r = substr(r, 1, RSTART - 1) }
  if (r == "" || isph(r)) return
  r = tolower(r); sub(/^(docker\.io|index\.docker\.io|registry-1\.docker\.io)\//, "", r); sub(/^library\//, "", r)
  if (r == "scratch" || r !~ /^[a-z0-9][a-z0-9._\/:-]*$/) return
  emit("container-image", "docker", r, tag == "" ? "latest" : tag, 1, src, "", "") }
EOF

# streaming JSON reader: calls jv(path, value) for every scalar (path parts joined by \034);
# a parser defines init(), jv() and finish(); invalid JSON skips the file with a warning
read -r -d '' AWK_JREAD <<'EOF'
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") jfinish(); CUR = FILENAME; jreset(); init() }
{ jline($0) }
END { if (CUR != "") jfinish() }
function jfinish() { if (jerr || jd != 0 || !jany) { BUF = ""; done_file(0, "invalid JSON"); return } finish(); done_file(1, "") }
function jreset() { jd = 0; jerr = 0; jany = 0; jcom = 0 }
function jpath(   i, p) { p = JK[1]; for (i = 2; i <= jd; i++) p = p "\034" JK[i]; return p }
function jopen(t) {
  if (jd > 0 && JT[jd] == "o") { if (JE[jd] != 0) { jerr = 1; return } JE[jd] = 3 } else if (jd == 0 && jany) { jerr = 1; return }
  jd++; JT[jd] = t; JK[jd] = (t == "a") ? 0 : ""; JE[jd] = (t == "o") ? 1 : 0; jany = 1 }
function jclose(t) { if (jd == 0 || JT[jd] != t || (t == "o" && (JE[jd] == 0 || JE[jd] == 2))) { jerr = 1; return } jd-- }
function jcomma() { if (jd == 0) { jerr = 1; return } if (JT[jd] == "o") { if (JE[jd] != 3) { jerr = 1; return } JE[jd] = 1 } else JK[jd]++ }
function jcolon() { if (jd == 0 || JT[jd] != "o" || JE[jd] != 2) { jerr = 1; return } JE[jd] = 0 }
function jscalar(v, isstr) { if (jd == 0) { jerr = 1; return }
  if (JT[jd] == "o") { if (JE[jd] == 1) { if (!isstr) { jerr = 1; return } JK[jd] = v; JE[jd] = 2; return }
    if (JE[jd] != 0) { jerr = 1; return } JE[jd] = 3 }
  jv(jpath(), v) }
function junesc(t,   r, i, c) { r = ""
  while ((i = index(t, "\\")) > 0) { c = substr(t, i + 1, 1); r = r substr(t, 1, i - 1) (c == "n" ? "\n" : c == "t" ? "\t" : c == "u" ? "\\u" : c); t = substr(t, i + 2) }
  return r t }
function jline(L,   s, pos, n, c, t, e) {
  if (jcom) { e = index(L, "*/"); if (!e) return; L = substr(L, e + 2); jcom = 0 }
  n = length(L); pos = 1; s = ""
  while (!jerr) {
    if (length(s) < 1024 && pos <= n) { s = s substr(L, pos, 16384); pos += 16384 }
    sub(/^[ \t\r]+/, "", s)
    if (s == "") { if (pos > n) return; continue }
    c = substr(s, 1, 1)
    if (c == "\"") {
      if (!match(s, /^"([^"\\]|\\.)*"/)) { if (pos <= n) { s = s substr(L, pos, 65536); pos += 65536; continue } jerr = 1; return }
      t = substr(s, 2, RLENGTH - 2); s = substr(s, RLENGTH + 1)
      if (index(t, "\\")) t = junesc(t)
      jscalar(t, 1); continue }
    if (c == "/" && substr(s, 2, 1) == "/") return
    if (c == "/" && substr(s, 2, 1) == "*") { e = index(substr(s, 3), "*/"); if (e) { s = substr(s, e + 4); continue } jcom = 1; return }
    if (c == "{") jopen("o"); else if (c == "[") jopen("a"); else if (c == "}") jclose("o"); else if (c == "]") jclose("a")
    else if (c == ",") jcomma(); else if (c == ":") jcolon()
    else if (match(s, /^[-+0-9A-Za-z.]+/)) {
      if (RLENGTH == length(s) && pos <= n) { s = s substr(L, pos, 16384); pos += 16384; continue }
      jscalar(substr(s, 1, RLENGTH), 0); s = substr(s, RLENGTH + 1); continue }
    else { jerr = 1; return }
    s = substr(s, 2) }
}
EOF

# ================================================================ detection (runs inside DIR/tree)
run_scanners() {
  export NPMDECL="$D/npmdecl"
  : >"$NPMDECL"

  # ---------------------------------------------------------------- npm
  parse '^package\.json$' "$AWK_JREAD"'
function init() { nd = 0; split("", RTV) }
function jv(p, v,   n, a) { n = split(p, a, "\034")
  if (n == 2 && a[1] ~ /^(dependencies|devDependencies|optionalDependencies)$/) { DEPN[++nd] = a[2]; DEPV[nd] = v }
  else if (n == 2 && (a[1] == "engines" || a[1] == "volta") && a[2] == "node") RTV[a[1]] = v
  else if (p == "name") outl("X\tnpm\t" v) }
function finish(   i, name, spec, p) {
  for (i = 1; i <= nd; i++) { name = DEPN[i]; spec = trim(DEPV[i])
    outl("N\t" dirof(CUR) "\t" name "\t" spec)
    if (spec ~ /^npm:/) { spec = substr(spec, 5); p = (substr(spec, 1, 1) == "@") ? index(substr(spec, 2), "@") + 1 : index(spec, "@")
      if (p > 1) { name = substr(spec, 1, p - 1); spec = substr(spec, p + 1) } else { name = spec; spec = "" } }
    if (spec ~ /^(file:|link:|workspace:|portal:|patch:|catalog:|git|github:|gitlab:|bitbucket:|https?:|\.|\/|~\/)/ || spec ~ /^[^@\/ ]+\/[^@\/ ]+$/) continue
    pkg("npm", name, npmexact(spec), 1, CUR, "", "") }
  if ("volta" in RTV) runtime("node", RTV["volta"], CUR); else if ("engines" in RTV) runtime("node", RTV["engines"], CUR) }'

  parse '^(package-lock\.json|npm-shrinkwrap\.json)$' "$AWK_JREAD"'
function init() { split("", VER); split("", NM); split("", LNK); split("", DN); split("", DC); split("", V1)
  split("", R1); split("", R1C); split("", NODE); split("", DIR); split("", PJ); any2 = 0; pjn = 0 }
function jv(p, v,   n, a, i, node) { n = split(p, a, "\034")
  if (a[1] == "packages" && n >= 3) { any2 = 1; node = a[2]
    if (n == 3) { if (a[3] == "version") VER[node] = v; else if (a[3] == "name") NM[node] = v; else if (a[3] == "link" && v == "true") LNK[node] = 1 }
    else if (n == 4 && a[3] ~ /^(dependencies|optionalDependencies|devDependencies|peerDependencies)$/) DN[node, ++DC[node]] = a[4]
    return }
  if (a[1] != "dependencies") return
  i = 1; node = ""                                        # lockfile v1: nested tree
  while (i + 2 <= n && a[i] == "dependencies") { node = (node == "" ? "" : node "/") "node_modules/" a[i + 1]; i += 2 }
  if (node == "") return
  if (i == n && a[i] == "version") V1[node] = v
  else if (i + 1 == n && a[i] == "requires") R1[node, ++R1C[node]] = a[i + 1] }
function up(d) { if (!sub(/\/[^\/]*$/, "", d)) d = ""; return d }
function resolve(from, name, A,   d, c) {                 # node_modules resolution
  d = from; while (1) { c = (d == "" ? "" : d "/") "node_modules/" name; if (c in A) return c; if (d == "") return ""; d = up(d) } }
function finish(   k, i, r, deps, nm, f, l, s) {
  if (any2) {
    for (k in VER) if (index("/" k, "/node_modules/") && !(k in LNK)) NODE[k] = 1
    for (k in DC) if (!index("/" k, "/node_modules/")) for (i = 1; i <= DC[k]; i++) { r = resolve(k, DN[k, i], NODE); if (r != "") DIR[r] = 1 }
    for (k in NODE) { deps = ""
      for (i = 1; i <= DC[k]; i++) { r = resolve(k, DN[k, i], NODE); if (r != "" && r != k) deps = deps (deps == "" ? "" : "\034") r }
      if (k in NM) nm = NM[k]; else { nm = k; sub(/^.*node_modules\//, "", nm) }
      pkg("npm", nm, npmexact(VER[k]), (k in DIR), CUR, k, deps) }
    return }
  f = sibling(CUR, "package.json"); s = 0                 # v1: direct = declared in package.json
  while ((getline l < f) > 0) {
    if (l ~ /"(dependencies|devDependencies|optionalDependencies)"[ \t]*:[ \t]*[{]/) { s = 1; continue }
    if (s && l ~ /^[ \t]*[}]/) { s = 0; continue }
    if (s && match(l, /^[ \t]*"[^"]+"[ \t]*:/)) { nm = substr(l, RSTART, RLENGTH); sub(/^[ \t]*"/, "", nm); sub(/"[ \t]*:$/, "", nm); PJ["node_modules/" nm] = 1; pjn++ } }
  close(f)
  for (k in V1) NODE[k] = 1
  for (k in NODE) { deps = ""
    for (i = 1; i <= R1C[k]; i++) { r = resolve(k, R1[k, i], NODE); if (r != "" && r != k) deps = deps (deps == "" ? "" : "\034") r }
    nm = k; sub(/^.*node_modules\//, "", nm)
    pkg("npm", nm, npmexact(V1[k]), pjn ? (k in PJ) : (k !~ /node_modules\/.*node_modules\//), CUR, k, deps) } }'

  parse '^yarn\.lock$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") fin(); CUR = FILENAME; nb = 0; berry = 0; ins = 0
  split("", SP); split("", BN); split("", BV); split("", BDN); split("", BDR); split("", BDC); split("", SKIP); split("", WSB); split("", DIR) }
function yname(s,   p) { if (substr(s, 1, 1) == "@") { p = index(substr(s, 2), "@"); return p ? substr(s, 1, p) : s } p = index(s, "@"); return p ? substr(s, 1, p - 1) : s }
/^__metadata:/ { berry = 1; nb++; SKIP[nb] = 1; ins = 0; next }
/^[^ \t#].*:[ \t]*$/ { h = $0; sub(/:[ \t]*$/, "", h); gsub(/"/, "", h); nb++; ins = 0
  n = split(h, S, /,[ \t]*/)
  for (i = 1; i <= n; i++) { s = trim(S[i]); if (s == "") continue; SP[s] = nb; if (BN[nb] == "") BN[nb] = yname(s) }
  if (h ~ /@workspace:/) WSB[nb] = 1
  if (h ~ /@(workspace|link|portal|file|patch|exec):/) SKIP[nb] = 1
  next }
nb && /^  [^ ]/ { l = trim($0); ins = 0
  if (l ~ /^version:?[ \t]/) { v = l; sub(/^version:?[ \t]*/, "", v); BV[nb] = unq(v) }
  else if (l ~ /^(dependencies|optionalDependencies):?$/) ins = 1
  next }
nb && ins && /^    [^ ]/ { l = trim($0)
  if (berry) { p = index(l, ": "); if (!p) next; dn = substr(l, 1, p - 1); dr = substr(l, p + 2) }
  else { if (!match(l, /^"[^"]+"|^[^ ]+/)) next; dn = substr(l, 1, RLENGTH); dr = substr(l, RLENGTH + 1) }
  BDN[nb, ++BDC[nb]] = unq(dn); BDR[nb, BDC[nb]] = unq(dr); next }
function look(n, r) { if ((n "@" r) in SP) return SP[n "@" r]; if ((n "@npm:" r) in SP) return SP[n "@npm:" r]; return 0 }
function fin(   d, f, l, a, b, i, t, deps) {
  d = dirof(CUR); f = ENVIRON["NPMDECL"]                  # direct = declared by a package.json below the lockfile
  while ((getline l < f) > 0) { split(l, a, "\t"); if (d == "." || a[1] == d || index(a[1], d "/") == 1) { t = look(a[2], a[3]); if (t) DIR[t] = 1 } }
  close(f)
  for (b = 1; b <= nb; b++) if (b in WSB) for (i = 1; i <= BDC[b]; i++) { t = look(BDN[b, i], BDR[b, i]); if (t) DIR[t] = 1 }
  for (b = 1; b <= nb; b++) { if ((b in SKIP) || BV[b] == "") continue
    deps = ""; for (i = 1; i <= BDC[b]; i++) { t = look(BDN[b, i], BDR[b, i]); if (t && !(t in SKIP) && t != b) deps = deps (deps == "" ? "" : "\034") "b" t }
    pkg("npm", BN[b], npmexact(BV[b]), (b in DIR), CUR, "b" b, deps) }
  done_file(1, "") }
END { if (CUR != "") fin() }'

  parse '^pnpm-lock\.yaml$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") fin(); CUR = FILENAME; lv = 9; top = ""; pk = ""; psec = 0; idep = 0; en = ""
  split("", NODE); split("", DN); split("", DC); split("", DIRK) }
function pid(s,   n, v, p) {                               # package key -> name@version
  s = unq(s); sub(/:$/, "", s); s = unq(s); sub(/^\//, "", s)
  if (lv < 6) { if (!match(s, /\/[^\/]*$/)) return ""; v = substr(s, RSTART + 1); n = substr(s, 1, RSTART - 1); sub(/_.*$/, "", v) }
  else { sub(/\(.*$/, "", s); p = (substr(s, 1, 1) == "@") ? index(substr(s, 2), "@") + 1 : index(s, "@"); if (p <= 1) return ""; n = substr(s, 1, p - 1); v = substr(s, p + 1) }
  return n "@" v }
function dref(n, v) { v = unq(v); if (v == "" || v ~ /^(link|file|workspace):/) return ""
  if (substr(v, 1, 1) == "/") return pid(v); sub(/\(.*$/, "", v); if (lv < 6) sub(/_.*$/, "", v); return n "@" v }
function direntry(l,   p, v) { p = index(l, ":"); en = unq(substr(l, 1, p - 1)); v = trim(substr(l, p + 1))
  if (v != "") { v = dref(en, v); if (v != "") DIRK[v] = 1; en = "" } }
function dirver(l,   v) { if (en == "") return; v = l; sub(/^version:[ \t]*/, "", v); v = dref(en, v); if (v != "") DIRK[v] = 1; en = "" }
{ line = $0; sub(/[ \t\r]+$/, "", line) }
line ~ /^[ \t]*(#|$)/ { next }
{ match(line, /^ */); ind = RLENGTH; l = substr(line, ind + 1) }
ind == 0 { if (l ~ /^lockfileVersion:/) { v = l; sub(/^[^:]*:[ \t]*/, "", v); lv = unq(v) + 0 }
  top = l; sub(/:.*$/, "", top); en = ""; idep = (top ~ /^(dependencies|devDependencies|optionalDependencies)$/); next }
top == "importers" { if (ind == 2) { idep = 0; en = "" } else if (ind == 4) { idep = (l ~ /^(dependencies|devDependencies|optionalDependencies):$/); en = "" }
  else if (idep && ind == 6) direntry(l); else if (idep && ind == 8 && l ~ /^version:/) dirver(l)
  next }
idep && ind == 2 { direntry(l); next }
idep && ind == 4 && l ~ /^version:/ { dirver(l); next }
top == "packages" || top == "snapshots" {
  if (ind == 2) { pk = pid(l); if (pk != "") NODE[pk] = 1; psec = 0 }
  else if (ind == 4) psec = (l ~ /^(dependencies|optionalDependencies):$/)
  else if (ind == 6 && psec && pk != "") { p = index(l, ":"); r = dref(unq(substr(l, 1, p - 1)), substr(l, p + 1)); if (r != "") DN[pk, ++DC[pk]] = r }
  next }
function fin(   k, i, deps, p) {
  for (k in NODE) { deps = ""
    for (i = 1; i <= DC[k]; i++) if ((DN[k, i] in NODE) && DN[k, i] != k) deps = deps (deps == "" ? "" : "\034") DN[k, i]
    p = (substr(k, 1, 1) == "@") ? index(substr(k, 2), "@") + 1 : index(k, "@")
    pkg("npm", substr(k, 1, p - 1), npmexact(substr(k, p + 1)), (k in DIRK), CUR, k, deps) }
  done_file(1, "") }
END { if (CUR != "") fin() }'

  parse '^bun\.lock$' "$AWK_JREAD"'
function init() { split("", PK); split("", PD); split("", PDC); split("", WD) }
function jv(p, v,   n, a) { n = split(p, a, "\034")
  if (a[1] == "packages" && n == 3 && a[3] == "0") PK[a[2]] = v
  else if (a[1] == "packages" && n == 5 && a[3] == "2" && a[4] ~ /^(dependencies|optionalDependencies|peerDependencies)$/) PD[a[2], ++PDC[a[2]]] = a[5]
  else if (a[1] == "workspaces" && n == 4 && a[3] ~ /^(dependencies|devDependencies|optionalDependencies)$/) WD[a[4]] = 1 }
function bres(k, d,   c) { c = k; while (c != "") { if ((c "/" d) in PK) return c "/" d; if (!sub(/\/[^\/]*$/, "", c)) c = "" } return (d in PK) ? d : "" }
function finish(   k, s, p, v, i, r, deps) {
  for (k in PK) { s = PK[k]; p = (substr(s, 1, 1) == "@") ? index(substr(s, 2), "@") + 1 : index(s, "@"); if (p <= 1) continue
    v = npmexact(substr(s, p + 1)); if (v == "") continue
    deps = ""; for (i = 1; i <= PDC[k]; i++) { r = bres(k, PD[k, i]); if (r != "" && r != k) deps = deps (deps == "" ? "" : "\034") r }
    pkg("npm", substr(s, 1, p - 1), v, (k in WD), CUR, k, deps) } }'

  parse '^(deno\.jsonc?|\.?devcontainer\.json|global\.json|task-definition[^/]*\.json)$' "$AWK_JREAD"'
function init() { b = CUR; sub(/.*\//, "", b) }
function jv(p, v,   n, a, s, q) { n = split(p, a, "\034")
  if (b ~ /^deno/ && n == 2 && a[1] == "imports" && v ~ /^npm:/) { s = substr(v, 5); q = (substr(s, 1, 1) == "@") ? index(substr(s, 2), "@") + 1 : index(s, "@")
    if (q > 1) pkg("npm", substr(s, 1, q - 1), npmexact(substr(s, q + 1)), 1, CUR, "", ""); else pkg("npm", s, "", 1, CUR, "", "") }
  else if (b ~ /devcontainer/ && p == "image") image(v, CUR)
  else if (b == "global.json" && p == "sdk\034version") runtime("dotnet", v, CUR)
  else if (b ~ /^task-definition/ && n == 3 && a[1] == "containerDefinitions" && a[3] == "image") image(v, CUR) }
function finish() { }'

  # ---------------------------------------------------------------- PyPI
  parse '^pyproject\.toml$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") done_file(!arr, "unterminated array"); CUR = FILENAME; sec = ""; arr = 0 }
END { if (CUR != "") done_file(!arr, "unterminated array") }
function grab(l,   r, t, rest) { rest = ""; r = l
  while (match(r, /"[^"]*"|\047[^\047]*\047/)) { t = substr(r, RSTART + 1, RLENGTH - 2); rest = rest substr(r, 1, RSTART - 1); r = substr(r, RSTART + RLENGTH)
    if (reqname(t) != "") pkg("PyPI", reqname(t), reqver(t), 1, CUR, "", "") }
  if (index(rest r, "]")) arr = 0 }
arr { grab($0); next }
/^[ \t]*\[/ { sec = $0; gsub(/^[ \t]*\[+[ \t]*|[ \t]*\]+[ \t]*(#.*)?$/, "", sec); next }
sec == "project" && /^[ \t]*requires-python[ \t]*=/ { runtime("python", "", CUR); next }
(sec == "project" && /^[ \t]*dependencies[ \t]*=/) || (sec ~ /^(project\.optional-dependencies|dependency-groups|tool\.pdm\.dev-dependencies)$/ && /=[ \t]*\[/) || (sec == "tool.uv" && /^[ \t]*dev-dependencies[ \t]*=/) {
  arr = 1; grab(after_eq($0)); next }
sec ~ /^tool\.poetry\.(dev-)?dependencies$|^tool\.poetry\.group\.[^.]+\.dependencies$/ && /^[ \t]*[A-Za-z0-9_."-]+[ \t]*=/ {
  k = $0; sub(/[ \t]*=.*$/, "", k); k = unq(k); v = after_eq($0)
  if (v ~ /^[{]/) { if (v ~ /(path|git|url)[ \t]*=/) next; v = qval(v, "version") } else v = unq(v)
  if (tolower(k) == "python") runtime("python", "", CUR); else pkg("PyPI", pep503(k), pyexact(v), 1, CUR, "", "") }'

  {
    byname '^requirements[^/]*\.(txt|in)$|^[a-z]+-requirements\.(txt|in)$'
    bypath '/requirements/[^/]*\.(txt|in)$'
  } | sort -u | each awk "$AWK_LIB"'
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") fin(); CUR = FILENAME; hasvia = 0; vl = 0; last = ""; cont = ""
  split("", RV); split("", RD); split("", PAR); split("", PARC) }
/^[ \t]+#[ \t]*via([ \t]|$)/ { hasvia = 1; l = $0; sub(/^[ \t]+#[ \t]*via[ \t]*/, "", l); vl = (l == ""); if (l != "") via(l); next }
vl && /^[ \t]+#[ \t]+[^ \t]/ { l = $0; sub(/^[ \t]+#[ \t]+/, "", l); via(l); next }
{ vl = 0 }
/^[ \t]*#/ { next }
{ l = cont $0; if (l ~ /\\[ \t]*$/) { sub(/\\[ \t]*$/, " ", l); cont = l; next } cont = ""
  gsub(/[ \t]+--hash[= ][^ \t]+/, "", l); sub(/[ \t]+#.*$/, "", l); l = trim(l); if (l == "") next
  if (l ~ /^(-e|--editable)[ \t]/) { if (match(l, /egg=[A-Za-z0-9._-]+/)) add(pep503(substr(l, RSTART + 4, RLENGTH - 4)), ""); next }
  if (l ~ /^-/ || l ~ /^(git\+|https?:|file:|\.|\/)/) next
  n = reqname(l); if (n != "") add(n, reqver(l)) }
function add(n, v) { last = n; if (!(n in RV) || v != "") RV[n] = v }
function via(t,   a, k, i) { if (last == "") return             # pip-compile: "# via parent" / "# via -r file"
  k = split(t, a, /,[ \t]*/)
  for (i = 1; i <= k; i++) { t = trim(a[i]); if (t ~ /^-r[ \t]/) RD[last] = 1; else if (t != "" && t !~ /^-c[ \t]/) { t = pep503(t); PAR[t, ++PARC[t]] = last } } }
function fin(   n, i, deps) {
  for (n in RV) { deps = ""; for (i = 1; i <= PARC[n]; i++) if (PAR[n, i] in RV) deps = deps (deps == "" ? "" : "\034") PAR[n, i]
    pkg("PyPI", n, RV[n], hasvia ? (n in RD) : 1, CUR, n, deps) }
  done_file(1, "") }
END { if (CUR != "") fin() }' | route

  parse '^Pipfile$' '
FNR == 1 { sec = "" }
/^\[/ { sec = $0; gsub(/[ \t]|\[|\]/, "", sec); next }
(sec == "packages" || sec == "dev-packages") && /=/ { k = $0; sub(/[ \t]*=.*$/, "", k); v = after_eq($0)
  if (v ~ /^[{]/) { if (v ~ /(path|git|file)[ \t]*=/) next; v = qval(v, "version") } else v = unq(v)
  pkg("PyPI", pep503(unq(k)), pyexact(v), 1, FILENAME, "", "") }
sec == "requires" && /python_(full_)?version/ { runtime("python", after_eq($0), FILENAME) }'

  parse '^Pipfile\.lock$' "$AWK_JREAD"'
function init() { split("", PV); split("", PD); hp = 0 }
function jv(p, v,   n, a) { n = split(p, a, "\034"); if (n == 3 && (a[1] == "default" || a[1] == "develop") && a[3] == "version") PV[pep503(a[2])] = v }
function finish(   f, l, s, k) { f = sibling(CUR, "Pipfile")
  while ((getline l < f) > 0) { if (l ~ /^\[/) { s = l; continue }
    if (s ~ /^\[(dev-)?packages\]/ && l ~ /^[A-Za-z0-9_."-]+[ \t]*=/) { k = l; sub(/[ \t]*=.*$/, "", k); PD[pep503(unq(k))] = 1; hp = 1 } }
  close(f)
  for (k in PV) pkg("PyPI", k, pyexact(PV[k]), hp ? (k in PD) : 1, CUR, "", "") }'

  parse '^(poetry\.lock|pdm\.lock|uv\.lock)$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") fin(); CUR = FILENAME; np = 0; cur = 0; sect = ""; inarr = 0; nproj = 0
  split("", PN); split("", PV); split("", PROJ); split("", DN); split("", DC); split("", DIRN); split("", BY) }
function adddep(i, n) { n = pep503(n); if (n != "" && i) DN[i, ++DC[i]] = n }
function grab(l,   r, t, rest) { rest = ""; r = l
  while (match(r, /[{][^}]*[}]|"[^"]*"|\047[^\047]*\047/)) { t = substr(r, RSTART, RLENGTH); rest = rest substr(r, 1, RSTART - 1); r = substr(r, RSTART + RLENGTH)
    if (substr(t, 1, 1) == "{") adddep(cur, qval(t, "name")); else adddep(cur, reqname(substr(t, 2, length(t) - 2))) }
  if (index(rest r, "]")) inarr = 0 }
inarr { grab($0); next }
/^\[\[package\]\][ \t]*$/ { cur = ++np; sect = "pkg"; next }
/^\[/ { s = $0; gsub(/^\[+[ \t]*|[ \t]*\]+[ \t]*$/, "", s)
  if ($0 ~ /^\[\[package\.(dependencies|dev-dependencies|optional-dependencies)/) sect = "pdtab"
  else if (s == "package.dependencies") sect = "ptab"
  else if (s ~ /^package\.(optional-dependencies|dev-dependencies)$/) sect = "parr"
  else { sect = "none"; if (s !~ /^package\./) cur = 0 }
  next }
cur && sect == "pkg" && /^name[ \t]*=/ { PN[cur] = pep503(unq(after_eq($0))); next }
cur && sect == "pkg" && /^version[ \t]*=/ { PV[cur] = unq(after_eq($0)); next }
cur && sect == "pkg" && /^source[ \t]*=/ && /(editable|virtual|workspace)/ { PROJ[cur] = 1; nproj++; next }
cur && ((sect == "pkg" && /^(dependencies|dev-dependencies)[ \t]*=[ \t]*\[/) || (sect == "parr" && /=[ \t]*\[/)) { inarr = 1; grab(after_eq($0)); next }
cur && sect == "ptab" && /^[A-Za-z0-9_."-]+[ \t]*=/ { k = $0; sub(/[ \t]*=.*$/, "", k); adddep(cur, unq(k)); next }
cur && sect == "pdtab" && /^name[ \t]*=/ { adddep(cur, unq(after_eq($0))); next }
function pa(l,   r, t, rest) { rest = ""; r = l
  while (match(r, /"[^"]*"|\047[^\047]*\047/)) { t = substr(r, RSTART + 1, RLENGTH - 2); rest = rest substr(r, 1, RSTART - 1); r = substr(r, RSTART + RLENGTH); t = reqname(t); if (t != "") DIRN[t] = 1 }
  return !index(rest r, "]") }
function pyproj(f,   l, sec, a, k) { a = 0                     # direct = declared in the pyproject.toml next to the lock
  while ((getline l < f) > 0) {
    if (a) { a = pa(l); continue }
    if (l ~ /^[ \t]*\[/) { sec = l; gsub(/^[ \t]*\[+[ \t]*|[ \t]*\]+[ \t]*(#.*)?$/, "", sec); continue }
    if ((sec == "project" && l ~ /^[ \t]*dependencies[ \t]*=/) || (sec ~ /^(project\.optional-dependencies|dependency-groups|tool\.pdm\.dev-dependencies)$/ && l ~ /=[ \t]*\[/)) { a = pa(after_eq(l)); continue }
    if (sec ~ /^tool\.poetry\.(dev-)?dependencies$|^tool\.poetry\.group\.[^.]+\.dependencies$/ && l ~ /^[ \t]*[A-Za-z0-9_."-]+[ \t]*=/) { k = l; sub(/[ \t]*=.*$/, "", k); k = pep503(unq(k)); if (k != "python") DIRN[k] = 1 } }
  close(f) }
function fin(   i, j, k, n, q, deps) {
  if (inarr) { BUF = ""; done_file(0, "unterminated array"); return }
  for (i = 1; i <= np; i++) if (i in PROJ) for (j = 1; j <= DC[i]; j++) DIRN[DN[i, j]] = 1
  if (!nproj) pyproj(sibling(CUR, "pyproject.toml"))
  for (i = 1; i <= np; i++) if (!(i in PROJ) && PN[i] != "") BY[PN[i]] = BY[PN[i]] " " i
  for (i = 1; i <= np; i++) { if ((i in PROJ) || PN[i] == "") continue
    deps = ""; for (j = 1; j <= DC[i]; j++) { n = split(BY[DN[i, j]], q, " "); for (k = 1; k <= n; k++) if (q[k] != i) deps = deps (deps == "" ? "" : "\034") "p" q[k] }
    pkg("PyPI", PN[i], PV[i], (PN[i] in DIRN), CUR, "p" i, deps) }
  done_file(1, "") }
END { if (CUR != "") fin() }'

  parse '^setup\.(py|cfg)$' '
FNR == 1 { cap = 0; inreq = 0; sec = "" }
function preq(s) { if (reqname(s) != "") pkg("PyPI", reqname(s), reqver(s), 1, FILENAME, "", "") }
FILENAME ~ /\.py$/ && /(install_requires|setup_requires|extras_require)/ { cap = 1 }
FILENAME ~ /\.py$/ && cap { r = $0; while (match(r, /"[^"]*"|\047[^\047]*\047/)) { t = substr(r, RSTART + 1, RLENGTH - 2); r = substr(r, RSTART + RLENGTH); if (t ~ /^[A-Za-z0-9][A-Za-z0-9._-]*[ \t]*([<>=!~;[(].*)?$/) preq(t) } if ($0 ~ /[]]/) cap = 0 }
FILENAME ~ /\.cfg$/ {
  if ($0 ~ /^\[/) { sec = $0; inreq = 0; next }
  if (inreq && $0 ~ /^[^ \t]/) inreq = 0
  if ((sec ~ /^\[options\]/ && $0 ~ /^install_requires[ \t]*=/) || (sec ~ /^\[options\.extras_require\]/ && $0 ~ /^[^ \t#]/)) { inreq = 1; v = after_eq($0); if (trim(v) != "") preq(v); next }
  if (inreq && $0 ~ /^[ \t]+[^ \t#]/) preq($0) }'

  parse '^(environment|conda)[^/]*\.ya?ml$' '
FNR == 1 { ind = 0; pip = 0 }
/^dependencies:/ { ind = 1; pip = 0; next }
/^[^ \t#-]/ { ind = 0 }
ind && /^[ \t]*-[ \t]*pip:/ { match($0, /^[ \t]*/); pipind = RLENGTH; pip = 1; next }
ind && pip && /^[ \t]*-/ { match($0, /^[ \t]*/); if (RLENGTH > pipind) { l = $0; sub(/^[ \t]*-[ \t]*/, "", l); sub(/[ \t]+#.*$/, "", l)
    if (reqname(l) != "") pkg("PyPI", reqname(l), reqver(l), 1, FILENAME, "", ""); next } pip = 0 }
ind && /^[ \t]*-[ \t]*python([ =<>!]|$)/ { l = $0; sub(/^[ \t]*-[ \t]*python[ \t]*/, "", l); sub(/[ \t]+#.*$/, "", l)
  if (l ~ /^==?[0-9]/) { sub(/^=+/, "", l); sub(/=.*$/, "", l); runtime("python", l, FILENAME) } else runtime("python", "", FILENAME) }'

  # ---------------------------------------------------------------- Go
  parse '^go\.mod$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") fin(); CUR = FILENAME; inr = 0; inp = 0; gov = ""; tc = ""; nm = 0; split("", RP); split("", RPV) }
{ sub(/\r$/, ""); l = $0; ind = (l ~ /\/\/[ \t]*indirect/); sub(/[ \t]*\/\/.*$/, "", l) }
l ~ /^go[ \t]+[0-9]/ { split(l, w, /[ \t]+/); gov = w[2]; next }
l ~ /^toolchain[ \t]/ { split(l, w, /[ \t]+/); tc = w[2]; sub(/^go/, "", tc); next }
l ~ /^require[ \t]*[(]/ { inr = 1; next }
l ~ /^replace[ \t]*[(]/ { inp = 1; next }
(inr || inp) && l ~ /^[ \t]*[)]/ { inr = 0; inp = 0; next }
inr { n = split(trim(l), w, /[ \t]+/); if (n >= 2) req(w[1], w[2], ind); next }
inp { rep(trim(l)); next }
l ~ /^require[ \t]+[^( \t]/ { split(l, w, /[ \t]+/); req(w[2], w[3], ind); next }
l ~ /^replace[ \t]/ { r = l; sub(/^replace[ \t]+/, "", r); rep(r); next }
function req(m, v, i) { MN[++nm] = m; MV[nm] = v; MI[nm] = i }
function rep(s,   p, a, b, na, nb, k) { p = index(s, "=>"); if (!p) return
  na = split(trim(substr(s, 1, p - 1)), a, /[ \t]+/); nb = split(trim(substr(s, p + 2)), b, /[ \t]+/)
  k = a[1] (na > 1 ? " " a[2] : ""); RP[k] = b[1]; RPV[k] = (nb > 1 ? b[2] : "") }
function fin(   i, m, v, k) {
  if (inr || inp) { BUF = ""; done_file(0, "unterminated block"); return }
  for (i = 1; i <= nm; i++) { m = MN[i]; v = MV[i]; k = ""
    if ((m " " v) in RP) k = m " " v; else if (m in RP) k = m
    if (k != "") { if (RP[k] ~ /^(\.|\/)/) continue; m = RP[k]; v = RPV[k] }  # replaced: report what is used
    pkg("Go", m, v, !MI[i], CUR, "", "") }
  if (tc != "") runtime("go", tc, CUR); else if (gov != "") runtime("go", gov, CUR)
  done_file(1, "") }
END { if (CUR != "") fin() }'

  # ---------------------------------------------------------------- crates.io
  parse '^Cargo\.lock$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") fin(); CUR = FILENAME; np = 0; cur = 0; inarr = 0
  split("", PN); split("", PV); split("", PS); split("", DN); split("", DC); split("", NV); split("", BYN); split("", DIR) }
function grab(l,   r) { r = l; while (match(r, /"[^"]*"/)) { DN[cur, ++DC[cur]] = substr(r, RSTART + 1, RLENGTH - 2); r = substr(r, RSTART + RLENGTH) } if (index(r, "]")) inarr = 0 }
inarr { grab($0); next }
/^\[\[package\]\]/ { cur = ++np; next }
/^\[/ { cur = 0; next }
cur && /^name[ \t]*=/ { PN[cur] = unq(after_eq($0)); next }
cur && /^version[ \t]*=/ { PV[cur] = unq(after_eq($0)); next }
cur && /^source[ \t]*=/ { PS[cur] = unq(after_eq($0)); next }
cur && /^dependencies[ \t]*=/ { inarr = 1; grab(after_eq($0)); next }
function cref(s,   a, n) { n = split(s, a, " "); if (n >= 2) return ((a[1] " " a[2]) in NV) ? NV[a[1] " " a[2]] : 0; return (BYN[a[1]] > 0) ? BYN[a[1]] : 0 }
function fin(   i, j, t, deps) {
  if (inarr) { BUF = ""; done_file(0, "unterminated array"); return }
  for (i = 1; i <= np; i++) { NV[PN[i] " " PV[i]] = i; BYN[PN[i]] = (PN[i] in BYN) ? -1 : i }
  for (i = 1; i <= np; i++) if (PS[i] == "") for (j = 1; j <= DC[i]; j++) { t = cref(DN[i, j]); if (t) DIR[t] = 1 }   # workspace members
  for (i = 1; i <= np; i++) { if (PS[i] !~ /crates\.io-index|index\.crates\.io/) continue
    deps = ""; for (j = 1; j <= DC[i]; j++) { t = cref(DN[i, j]); if (t && t != i && PS[t] ~ /crates\.io-index|index\.crates\.io/) deps = deps (deps == "" ? "" : "\034") "c" t }
    pkg("crates.io", PN[i], PV[i], (i in DIR), CUR, "c" i, deps) }
  done_file(1, "") }
END { if (CUR != "") fin() }'

  parse '^Cargo\.toml$' '
FNR == 1 { endtab(); sec = ""; ins = 0 }
function endtab() { if (tn != "" && !tl) pkg("crates.io", tn, cargoexact(tv), 1, tf, "", ""); tn = "" }
/^[ \t]*\[/ { endtab(); sec = $0; gsub(/^[ \t]*\[+[ \t]*|[ \t]*\]+[ \t]*(#.*)?$/, "", sec)
  ins = (sec ~ /(^|\.)(dependencies|dev-dependencies|build-dependencies)$/)
  if (sec ~ /(^|\.)(dependencies|dev-dependencies|build-dependencies)\.[A-Za-z0-9_-]+$/) { tn = sec; sub(/.*\./, "", tn); tv = ""; tl = 0; tf = FILENAME }
  next }
tn != "" && /^[ \t]*version[ \t]*=/ { tv = unq(after_eq($0)) }
tn != "" && /^[ \t]*package[ \t]*=/ { tn = unq(after_eq($0)) }
tn != "" && /^[ \t]*(path|git)[ \t]*=/ { tl = 1 }
sec == "package" && /^[ \t]*rust-version[ \t]*=/ { runtime("rust", after_eq($0), FILENAME) }
ins && /^[ \t]*[A-Za-z0-9_"-][A-Za-z0-9_"-]*[ \t]*=/ {
  n = $0; sub(/[ \t]*=.*$/, "", n); n = unq(n); v = after_eq($0)
  if (v ~ /^"/) v = unq(v)
  else { if (v ~ /(path|git)[ \t]*=/) next; if (qval(v, "package") != "") n = qval(v, "package"); v = qval(v, "version") }
  pkg("crates.io", n, cargoexact(v), 1, FILENAME, "", "") }
END { endtab() }'

  # ---------------------------------------------------------------- Maven: pom.xml (all poms together:
  # properties, parents and dependencyManagement are resolved across the repository's modules)
  parse '^pom\.xml$' '
BEGIN { BUFFER = 1 }
FNR == 1 { if (CUR != "") endfile(); nf++; F[nf] = FILENAME; CUR = FILENAME; sd = 0; incom = 0; txt = ""; pend = ""; root = 0 }
{ x = pend $0; pend = ""
  if (incom) { p = index(x, "-->"); if (!p) next; x = substr(x, p + 3); incom = 0 }
  while ((p = index(x, "<!--")) > 0) { q = index(substr(x, p + 4), "-->"); if (q) x = substr(x, 1, p - 1) substr(x, p + q + 6); else { x = substr(x, 1, p - 1); incom = 1 } }
  while (match(x, /<[^>]*>/)) {
    txt = txt substr(x, 1, RSTART - 1); t = substr(x, RSTART + 1, RLENGTH - 2); x = substr(x, RSTART + RLENGTH)
    if (t ~ /^[?!]/ || t ~ /\/$/) continue
    if (substr(t, 1, 1) == "/") { closetag(); continue }
    sub(/[ \t].*$/, "", t); ST[++sd] = t; txt = ""; if (sd == 1 && t == "project") root = 1
    for (k in CD) if (index(k, sd SUBSEP) == 1) delete CD[k] }
  if ((p = index(x, "<")) > 0) { pend = substr(x, p) " "; x = substr(x, 1, p - 1) }
  txt = txt x }
function closetag(   path, v, i, nm, kind) {
  if (sd == 0) { bad = 1; return }
  path = ST[1]; for (i = 2; i <= sd; i++) path = path "/" ST[i]
  v = trim(txt); txt = ""; nm = ST[sd]
  if (path == "project/groupId") G[nf] = v; else if (path == "project/artifactId") A[nf] = v; else if (path == "project/version") V[nf] = v
  else if (path ~ /^project\/parent\/(groupId|artifactId|version)$/) PAR[nf, nm] = v
  else if (path ~ /^project\/properties\/[^\/]+$/) PROP[nf, nm] = v
  else if (nm ~ /^(groupId|artifactId|version|scope)$/) CD[sd - 1, nm] = v
  if (nm == "dependency" || nm == "plugin" || nm == "extension") {
    kind = (path ~ /dependencyManagement\/dependencies\/dependency$/) ? "dm" : (path ~ /pluginManagement\/plugins\/plugin$/) ? "pm" : \
      (path ~ /^project\/(profiles\/profile\/)?dependencies\/dependency$/) ? "dep" : (path ~ /^project\/(profiles\/profile\/)?build\/plugins\/plugin$/) ? "plugin" : \
      (path ~ /^project\/build\/extensions\/extension$/) ? "ext" : ""
    if (kind != "" && CD[sd, "artifactId"] != "") { nr++; RF[nr] = nf; RK[nr] = kind; RG[nr] = CD[sd, "groupId"]; RA[nr] = CD[sd, "artifactId"]; RV[nr] = CD[sd, "version"]; RSC[nr] = CD[sd, "scope"] } }
  sd-- }
function endfile() { if (sd != 0 || !root || bad || incom) BADF[nf] = 1; bad = 0 }
function prop(i, n,   d) { while (i && d++ < 20) { if ((i, n) in PROP) return PROP[i, n]; i = PF[i] } return "" }
function res(i, s,   k, n, v, p, g) {
  while ((p = index(s, "${")) > 0 && g++ < 20) { k = substr(s, p + 2); n = index(k, "}"); if (!n) break; k = substr(k, 1, n - 1)
    if (k ~ /^((project|pom)\.)?version$/) v = V[i]; else if (k ~ /^(project|pom)\.groupId$/) v = G[i]; else if (k ~ /^(project|pom)\.artifactId$/) v = A[i]
    else if (k == "project.parent.version") v = PAR[i, "version"]; else if (k == "project.parent.groupId") v = PAR[i, "groupId"]
    else v = prop(i, k)
    if (v == "" || index(v, "${" k "}")) return s
    s = substr(s, 1, p - 1) v substr(s, p + n + 2) }
  return s }
function managed(i, g, a, kind,   r, j, d) { j = i
  while (j && d++ < 20) { for (r = 1; r <= nr; r++) if (RF[r] == j && RK[r] == kind && RV[r] != "" && res(i, RG[r]) == g && res(i, RA[r]) == a) return RV[r]; j = PF[j] }
  return "" }
END { if (CUR != "") endfile(); BUFFER = 0
  for (i = 1; i <= nf; i++) { if (BADF[i]) { print "W\t" F[i] "\tincomplete XML document"; continue }
    if (G[i] == "") G[i] = PAR[i, "groupId"]; if (V[i] == "") V[i] = PAR[i, "version"]; COORD[G[i] ":" A[i]] = i }
  for (i = 1; i <= nf; i++) if (!BADF[i]) { pg = PAR[i, "groupId"] ":" PAR[i, "artifactId"]; PF[i] = ((pg in COORD) && COORD[pg] != i) ? COORD[pg] : 0 }
  for (r = 1; r <= nr; r++) { i = RF[r]; if (BADF[i] || RK[r] == "pm" || (RK[r] == "dm" && RSC[r] != "import")) continue
    g = res(i, RG[r]); a = res(i, RA[r]); if (g == "" && RK[r] ~ /plugin|ext/) g = "org.apache.maven.plugins"
    if (g == "" || ((g ":" a) in COORD)) continue                      # the repository s own modules
    v = RV[r]; if (v == "") v = managed(i, g, a, RK[r] == "plugin" ? "pm" : "dm")
    pkg("Maven", g ":" a, mvnexact(res(i, v)), 1, F[i], "", "") }
  for (i = 1; i <= nf; i++) { if (BADF[i]) continue
    pg = PAR[i, "groupId"] ":" PAR[i, "artifactId"]
    if (PAR[i, "artifactId"] != "" && !(pg in COORD)) pkg("Maven", res(i, PAR[i, "groupId"]) ":" res(i, PAR[i, "artifactId"]), mvnexact(res(i, PAR[i, "version"])), 1, F[i], "", "")
    split("maven.compiler.release java.version maven.compiler.source maven.compiler.target", J, " ")
    for (k = 1; k <= 4; k++) { jver = res(i, prop(i, J[k])); if (jver != "") { runtime("java", jver, F[i]); break } }
    kv = res(i, prop(i, "kotlin.version")); if (kv != "") runtime("kotlin", kv, F[i]) } }'

  # ---------------------------------------------------------------- Maven: Gradle, version catalogs, lockfiles
  {
    byname '\.gradle(\.kts)?$|^gradle\.properties$|\.versions\.toml$|^gradle\.lockfile$'
    bypath '/gradle/dependency-locks/[^/]*\.lockfile$'
  } | sort -u | each awk "$AWK_LIB"'
FNR == 1 { b = FILENAME; sub(/.*\//, "", b); sec = ""; split("", VS) }
b == "gradle.properties" { next }
b ~ /\.lockfile$/ { l = $0; sub(/[ \t\r]+$/, "", l); if (l ~ /^#/ || l !~ /=/) next; sub(/=.*$/, "", l)
  n = split(l, q, ":"); if (n >= 3 && q[1] != "empty") pkg("Maven", q[1] ":" q[2], mvnexact(q[3]), 0, FILENAME, "", ""); next }
b ~ /\.versions\.toml$/ { catalog(); next }
{ build() }
function rich(r) { if (r ~ /^[{]/) { if (qval(r, "strictly") != "") return qval(r, "strictly"); if (qval(r, "require") != "") return qval(r, "require"); return qval(r, "prefer") } return unq(r) }
function cver(r,   vr) { vr = qval(r, "version\\.ref"); if (vr == "") vr = qval(r, "ref"); if (vr != "") return (vr in VS) ? VS[vr] : ""
  if (match(r, /version[ \t]*=[ \t]*[{][^}]*[}]/)) { r = substr(r, RSTART, RLENGTH); sub(/^[^{]*/, "", r); return rich(r) }
  return qval(r, "version") }
function catalog(   l, k, r, m, n, q) { l = $0; sub(/[ \t]+#.*$/, "", l)
  if (l ~ /^[ \t]*\[/) { sec = l; gsub(/[ \t]|\[|\]/, "", sec); return }
  if (l !~ /=/) return
  k = l; sub(/[ \t]*=.*$/, "", k); k = unq(k); r = trim(after_eq(l))
  if (sec == "versions") { VS[k] = rich(r); if (tolower(k) == "kotlin") runtime("kotlin", VS[k], FILENAME); return }
  if (sec == "plugins") { if (qval(r, "id") ~ /^org\.jetbrains\.kotlin\./) runtime("kotlin", cver(r), FILENAME); return }
  if (sec != "libraries") return
  if (r ~ /^"/) { n = split(unq(r), q, ":"); if (n >= 2) pkg("Maven", q[1] ":" q[2], n >= 3 ? mvnexact(q[3]) : "", 1, FILENAME, "", ""); return }
  m = qval(r, "module"); if (m == "" && qval(r, "group") != "") m = qval(r, "group") ":" qval(r, "name")
  if (m != "") pkg("Maven", m, mvnexact(cver(r)), 1, FILENAME, "", "") }
function gprop(n,   k, f, l, kk) {
  for (k = 1; k <= 2; k++) { f = (k == 1) ? sibling(FILENAME, "gradle.properties") : "gradle.properties"
    if (!(f in GPL)) { GPL[f] = 1; while ((getline l < f) > 0) if (l ~ /^[ \t]*[A-Za-z0-9_.-]+[ \t]*[=:]/) { kk = l; sub(/[ \t]*[=:].*$/, "", kk); sub(/^[^=:]*[=:][ \t]*/, "", l); GP[f, trim(kk)] = trim(l) } close(f) }
    if ((f, n) in GP) return GP[f, n] }
  return "" }
function gres(v,   n) { if (v !~ /\$/) return v
  if (v ~ /^\$\{?[A-Za-z_][A-Za-z0-9_.]*\}?$/) { n = v; gsub(/[${}]/, "", n); sub(/^(project|rootProject)\.(ext\.)?/, "", n)
    if ((FILENAME, n) in VAR) return VAR[FILENAME, n]; return gprop(n) }
  return "" }
function setvar(n, v) { VAR[FILENAME, n] = v; if (n ~ /^kotlin_?[Vv]ersion$/) runtime("kotlin", v, FILENAME) }
function build(   l, r, t, q, n, v) { l = $0; sub(/^[ \t]*\/\/.*$/, "", l)
  if (match(l, /^[ \t]*((val|var|def)[ \t]+)?[A-Za-z_][A-Za-z0-9_]*[ \t]*(by[ \t]+extra[ \t]*)?=[ \t]*["\047][^"\047$]*["\047]/)) { t = substr(l, RSTART, RLENGTH)
    n = t; sub(/^[ \t]*((val|var|def)[ \t]+)?/, "", n); sub(/[ \t]*(by[ \t]+extra[ \t]*)?=.*$/, "", n); v = t; sub(/^[^=]*=[ \t]*/, "", v); setvar(n, unq(v)) }
  if (match(l, /(ext\.|extra\[["\047]|set\(["\047])[A-Za-z_][A-Za-z0-9_]*["\047]?[]]?[ \t]*[=,][ \t]*["\047][^"\047$]*["\047]/)) { t = substr(l, RSTART, RLENGTH)
    n = t; sub(/^(ext\.|extra\[["\047]|set\(["\047])/, "", n); sub(/[^A-Za-z0-9_].*$/, "", n); v = t; sub(/^.*[=,][ \t]*/, "", v); setvar(n, unq(v)) }
  if (l ~ /(mplementation|[Aa]pi|ompileOnly|untimeOnly|nnotationProcessor|kapt|ksp|classpath|compile|developmentOnly|testFixtures|latform)[ \t]*[(]?[ \t]*["\047]/) {
    r = l
    while (match(r, /["\047][A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+(:[^"\047@]*)?(@[A-Za-z]+)?["\047]/)) { t = substr(r, RSTART + 1, RLENGTH - 2); r = substr(r, RSTART + RLENGTH); sub(/@.*$/, "", t)
      n = split(t, q, ":"); pkg("Maven", q[1] ":" q[2], n >= 3 ? mvnexact(gres(q[3])) : "", 1, FILENAME, "", "") }
    if (match(l, /group[ \t]*[:=][ \t]*["\047][^"\047]+["\047][ \t]*,[ \t]*name[ \t]*[:=][ \t]*["\047][^"\047]+["\047]/)) {
      n = split(substr(l, RSTART, RLENGTH), q, /["\047]/); v = l; sub(/^.*version[ \t]*[:=][ \t]*/, "", v)
      pkg("Maven", q[2] ":" q[4], (l ~ /version[ \t]*[:=]/) ? mvnexact(gres(unq(v))) : "", 1, FILENAME, "", "") } }
  if (match(l, /JavaLanguageVersion\.of\([ \t]*["\047]?[0-9]+/) || match(l, /jvmToolchain\([ \t]*[0-9]+/) || match(l, /(source|target)Compatibility[ \t]*=[ \t]*[^ \t]+/)) {
    t = substr(l, RSTART, RLENGTH); gsub(/["\047)]/, "", t); sub(/.*[^0-9._]/, "", t); gsub(/_/, ".", t); sub(/^\.+/, "", t); if (t != "") runtime("java", t, FILENAME) }
  if (match(l, /(kotlin\([ \t]*"[a-z.-]+"[ \t]*\)|id[ \t]*\(?[ \t]*["\047]org\.jetbrains\.kotlin\.[a-z.-]+["\047][ \t]*\)?)[ \t]*version[ \t]*\(?[ \t]*["\047][^"\047]+["\047]/)) {
    t = substr(l, RSTART, RLENGTH); sub(/.*version[ \t]*\(?[ \t]*["\047]/, "", t); sub(/["\047]$/, "", t); runtime("kotlin", gres(t), FILENAME) } }' | route

  parse '^(build\.sbt|plugins\.sbt)$' '
FNR == 1 { sv = ""; sb = "" }
/scalaVersion[ \t]*:?=[ \t]*"/ { t = $0; sub(/^[^"]*"/, "", t); sub(/".*$/, "", t); sv = t; if (t ~ /^3\./) sb = "3"; else { split(t, q, "."); sb = q[1] "." q[2] } }
{ r = $0
  while (match(r, /"[^"]+"[ \t]*%%?%?[ \t]*"[^"]+"([ \t]*%[ \t]*"[^"]+")?/)) { t = substr(r, RSTART, RLENGTH); r = substr(r, RSTART + RLENGTH)
    n = split(t, q, "\""); a = q[4]; if (t ~ /%%/) { if (sb == "") continue; a = a "_" sb }
    pkg("Maven", q[2] ":" a, mvnexact(q[6]), 1, FILENAME, "", "") } }'

  # ---------------------------------------------------------------- container images
  {
    byname '^(Dockerfile|Containerfile)([.-][^/]*)?$'
    byname '\.[Dd]ockerfile$'
  } | sort -u | each awk "$AWK_LIB"'
FNR == 1 { split("", A); split("", AV) }
{ l = $0; sub(/^[ \t]+/, "", l); n = split(l, w, /[ \t]+/); kw = toupper(w[1]) }
kw == "ARG" && index(w[2], "=") { p = index(w[2], "="); AV[substr(w[2], 1, p - 1)] = unq(substr(w[2], p + 1)) }
kw == "FROM" { i = 2; while (i <= n && w[i] ~ /^--/) i++; if (i > n) next
  im = w[i]; if (i + 2 <= n && toupper(w[i + 1]) == "AS") A[tolower(w[i + 2])] = 1
  for (k in AV) { while ((p = index(im, "${" k "}")) > 0) im = substr(im, 1, p - 1) AV[k] substr(im, p + length(k) + 3)
                  if ((p = index(im, "$" k)) > 0) im = substr(im, 1, p - 1) AV[k] substr(im, p + length(k) + 1) }
  if (!(tolower(im) in A)) image(im, FILENAME) }' | route

  # YAML: image references (compose, Kubernetes, CI ...), Helm values, setup-* runtime versions in workflows
  bypath '\.ya?ml$' | each awk "$AWK_LIB"'
FNR == 1 { hflush(); gl = 0; mi = -1; mk = ""; split("", MX); split("", HB); hv = (FILENAME ~ /(^|\/)values[^\/]*\.ya?ml$/)
  wf = (FILENAME ~ /(^|\/)\.(github|gitea|forgejo)\/workflows\/[^\/]+$|(^|\/)action\.ya?ml$/) }
{ l = $0; sub(/\r$/, "", l) }
l ~ /^[ \t]*(#|$)/ { next }
{ match(l, /^[ \t-]*/); ind = RLENGTH }
function val(s) { sub(/^[^:]*:[ \t]*/, "", s); sub(/[ \t]+#.*$/, "", s); return s }
function hflush() { if (hr != "") emit("container-image", "docker", hreg hr, "", 1, hf, "", ""); hr = "" }
hv { if (hr != "" && ind < hi) hflush()
  if (l ~ /^[ \t]*registry:[ \t]*[^ \t]/) HB[ind] = unq(val(l)) "/"
  if (l ~ /^[ \t]*repository:[ \t]*[^ \t]/) { if (ht != "" && hti == ind) { image(((ind in HB) ? HB[ind] : "") unq(val(l)) ":" ht, FILENAME); ht = "" } else { hr = unq(val(l)); hi = ind; hf = FILENAME; hreg = (ind in HB) ? HB[ind] : "" } }
  if (l ~ /^[ \t]*tag:[ \t]*[^ \t]/) { if (hr != "" && hi == ind) { image(hreg hr ":" unq(val(l)), FILENAME); hr = "" } else { ht = unq(val(l)); hti = ind } } }
gl { if (ind <= gi) gl = 0; else if (l ~ /^[ \t]*name:/) { image(val(l), FILENAME); gl = 0; next } }
l ~ /[{,][ \t]*image:[ \t]*[^ \t,}]/ { v = l; sub(/^.*[{,][ \t]*image:[ \t]*/, "", v); sub(/[ \t]*[,}].*$/, "", v); image(v, FILENAME); next }
l ~ /^[ \t-]*image:/ { v = val(l); if (trim(v) == "") { gl = 1; gi = ind; next } if (v !~ /^[{\[|>&*]/) image(v, FILENAME); next }
l ~ /^[ \t-]*(uses|container):[ \t]*["\047]?docker:\/\// { v = val(l); v = unq(v); sub(/^docker:\/\//, "", v); image(v, FILENAME); next }
l ~ /^[ \t-]*container:[ \t]*["\047]?[a-z0-9]/ { image(val(l), FILENAME); next }
wf { if (mi >= 0 && ind <= mi) mi = -1
  if (l ~ /^[ \t]*matrix:[ \t]*$/) { mi = ind; mk = ""; next }
  if (mi >= 0) { if (l ~ /^[ \t]*[A-Za-z0-9_-]+:[ \t]*\[/) { k = l; sub(/^[ \t]*/, "", k); sub(/:.*$/, "", k); MX[k] = val(l); mk = ""; next }
    if (l ~ /^[ \t]*[A-Za-z0-9_-]+:[ \t]*$/) { mk = l; sub(/^[ \t]*/, "", mk); sub(/:.*$/, "", mk); MX[mk] = ""; next }
    if (mk != "" && l ~ /^[ \t]*-[ \t]*[^ \t]/) { v = l; sub(/^[ \t]*-[ \t]*/, "", v); MX[mk] = MX[mk] "," v; next } }
  if (match(l, /^[ \t-]*(node|python|go|java|dotnet|ruby|php|deno|bun|elixir|otp)-version:/)) { k = l; sub(/^[ \t-]*/, "", k); sub(/-version:.*$/, "", k); v = val(l)
    if (match(v, /matrix\.[A-Za-z0-9_-]+/)) { m = substr(v, RSTART + 7, RLENGTH - 7); v = (m in MX) ? MX[m] : "" }
    gsub(/[][]/, "", v); n = split(v, q, ","); if (n == 0) runtime(k, "", FILENAME); for (i = 1; i <= n; i++) runtime(k, q[i], FILENAME) } }
END { hflush() }' | route

  # ---------------------------------------------------------------- runtimes from version files
  parse '^(\.nvmrc|\.node-version|\.python-version|\.ruby-version|\.java-version|\.go-version|\.bun-version|\.dvmrc|runtime\.txt|\.tool-versions|\.sdkmanrc|rust-toolchain|rust-toolchain\.toml|\.?mise(\.[a-z]+)?\.toml|\.rtx\.toml|Gemfile)$' '
FNR == 1 { b = FILENAME; sub(/.*\//, "", b); sec = "" }
{ l = trim($0) }
l == "" || l ~ /^(#|\/\/)/ { next }
b == ".nvmrc" || b == ".node-version" { runtime("node", l, FILENAME); next }
b == ".python-version" { runtime("python", l, FILENAME); next }
b == ".ruby-version" { runtime("ruby", l, FILENAME); next }
b == ".java-version" { runtime("java", l, FILENAME); next }
b == ".go-version" { runtime("go", l, FILENAME); next }
b == ".bun-version" { runtime("bun", l, FILENAME); next }
b == ".dvmrc" { runtime("deno", l, FILENAME); next }
b == "runtime.txt" { n = l; sub(/-.*$/, "", n); v = l; sub(/^[^-]*-?/, "", v); runtime(n, v, FILENAME); next }
b == ".tool-versions" { n = split(l, w, /[ \t]+/); for (i = 2; i <= n; i++) runtime(w[1], w[i], FILENAME); next }
b == ".sdkmanrc" { p = index(l, "="); if (p) runtime(substr(l, 1, p - 1), substr(l, p + 1), FILENAME); next }
b == "rust-toolchain" { if (l !~ /[=\[]/) runtime("rust", l, FILENAME); else if (l ~ /^channel/) runtime("rust", after_eq(l), FILENAME); next }
b == "rust-toolchain.toml" { if (l ~ /^channel[ \t]*=/) runtime("rust", after_eq(l), FILENAME); next }
b == "Gemfile" { if (l ~ /^ruby[ \t]+["\047]/) { v = l; sub(/^ruby[ \t]+["\047]/, "", v); sub(/["\047].*$/, "", v); runtime("ruby", v, FILENAME) } next }
b ~ /toml$/ { if (l ~ /^\[/) { sec = l; next }
  if (sec == "[tools]" && l ~ /=/) { k = l; sub(/[ \t]*=.*$/, "", k); v = after_eq(l); gsub(/[][]/, "", v); n = split(v, w, ","); for (i = 1; i <= n; i++) runtime(unq(k), unq(w[i]), FILENAME) } next }'
}

# ================================================================ commit scan
# scan_commit SHA DIR: technology occurrences of commit SHA into DIR/tech (the working tree is never read)
scan_commit() {
  local sha=$1 s
  D=$2 FILES=$2/files TECH=$2/tech WARN=$2/warn
  mkdir -p "$D/tree" || {
    msg "cannot create a temporary directory"
    return 1
  }
  : >"$TECH"
  : >"$WARN"
  : >"$D/extracted"
  (cd "$D" && g ls-tree -r -l -z --full-tree "$sha") >"$D/ls" 2>"$D/err" ||
    {
      msg "git ls-tree failed for $sha: $(head -n 1 "$D/err")"
      return 1
    }
  # text files of the commit (git decides what is binary); no filters, no working tree
  (cd "$D" && g --work-tree="$D" grep -I -l -z -e '' "$sha" --) >"$D/grep" 2>"$D/err"
  s=$?
  [ "$s" -le 1 ] || {
    msg "git grep failed for $sha: $(head -n 1 "$D/err")"
    return 1
  }
  tr '\0' '\n' <"$D/grep" | SHA=$sha awk '{ n = length(ENVIRON["SHA"]) + 1
    if (substr($0, 1, n) == ENVIRON["SHA"] ":") print substr($0, n + 1) }' >"$D/text"
  # file list (blobs outside vendored dirs and fixtures) and the readable ones (text, not secret)
  tr '\n\0' '\001\n' <"$D/ls" | EXCL=$EXCL SECRETS=$SECRETS CTRL=$(printf '[\001-\037\177]') \
    awk -v T="$D/text" -v F="$FILES" -v C="$D/content" -v MAXC="$MAX_CONTENT" '
    BEGIN { re = ENVIRON["EXCL"]; sec = ENVIRON["SECRETS"]; ctrl = ENVIRON["CTRL"]; printf "" > F; printf "" > C
            while ((getline l < T) > 0) TX[l] = 1 }
    { p = index($0, "\t"); if (!p) next
      split(substr($0, 1, p - 1), m, " "); path = substr($0, p + 1)
      if (m[2] != "blob") next
      if (path ~ ctrl) { bad++; next }
      if (("/" path) ~ re) next
      print path > F
      b = path; sub(/.*\//, "", b); if (b ~ sec) next
      if ((m[1] == "100644" || m[1] == "100755") && m[4] + 0 <= MAXC + 0 && (m[4] + 0 == 0 || (path in TX)))
        print m[3] "\t" path > C }
    END { if (bad) print bad > (F ".bad") }'
  sort -u -o "$FILES" "$FILES"
  [ -s "$FILES.bad" ] && warn "skipped $(cat "$FILES.bad") file(s) whose names contain control characters"
  (cd "$D/tree" && unset GIT_WORK_TREE && run_scanners) >/dev/null
  sort -u "$WARN" | while IFS="$TAB" read -r f why; do warn "skipped $f: $why"; done
  return 0
}

# ================================================================ scan document
# build_body DIR: the technologies array of the commit -> DIR/body, counts -> DIR/counts
build_body() {
  local D=$1
  # merge occurrences: one node per kind/ecosystem/name/version; direct if any occurrence is direct;
  # source = first direct occurrence (else first); dependsOn = ids of linked occurrences
  touch "$D/local"
  awk -F'\t' -v LOC="$D/local" "$AWK_JSON"'
    BEGIN { while ((getline l < LOC) > 0) LOCAL[l] = 1 }
    $1 == "package" && $4 == "" && (($2 "\t" $3) in LOCAL) { next }          # the repository s own packages
    { id = tid($1, $2, $3, $4)
      if (!(id in K)) { K[id] = $1; E[id] = $2; N[id] = $3; V[id] = $4; ids[++ni] = id
        if ($4 != "") { g = $1 SUBSEP $2 SUBSEP $3; HV[g]++; VL[g] = id } }
      if ($5 == 1) DI[id] = 1
      if ($6 != "") { if ($5 == 1 && (!(id in SD) || ($6 "") < (SD[id] ""))) SD[id] = $6; if (!(id in SA) || ($6 "") < (SA[id] "")) SA[id] = $6 }
      if ($7 != "") L[$6 SUBSEP $7] = id
      if ($8 != "") { nr++; RI[nr] = id; RSRC[nr] = $6; RD[nr] = $8 } }
    END {
      for (i = 1; i <= ni; i++) { id = ids[i]; g = K[id] SUBSEP E[id] SUBSEP N[id]      # versioned node wins over an unversioned one
        if (V[id] == "" && (g in HV)) { DROP[id] = 1; if ((id in DI) && HV[g] == 1) DI[VL[g]] = 1 } }
      for (r = 1; r <= nr; r++) { if (RI[r] in DROP) continue; n = split(RD[r], q, "\034")
        for (j = 1; j <= n; j++) { t = L[RSRC[r] SUBSEP q[j]]
          if (t != "" && t != RI[r] && !(t in DROP) && !((RI[r], t) in EG)) { EG[RI[r], t] = 1; DL[RI[r]] = DL[RI[r]] (DL[RI[r]] == "" ? "" : "\034") t } } }
      for (i = 1; i <= ni; i++) { id = ids[i]; if (id in DROP) continue
        print id "\t" K[id] "\t" E[id] "\t" N[id] "\t" V[id] "\t" ((id in DI) ? 1 : 0) "\t" ((id in SD) ? SD[id] : SA[id]) "\t" DL[id] } }' \
    "$D/tech" >"$D/merged" || return 1
  sort -t"$TAB" -k1,1 "$D/merged" >"$D/nodes" || return 1
  awk -F'\t' -v C="$D/counts" "$AWK_JSON"'
    { printf "%s{\"id\":%s,\"kind\":%s,\"ecosystem\":%s,\"name\":%s", (NR > 1 ? "," : ""), js($1), js($2), js($3), js($4)
      if ($5 != "") printf ",\"version\":%s", js($5)
      if ($2 == "package") printf ",\"purl\":%s,\"direct\":%s", js(purl($3, $4, $5)), ($6 == 1 ? "true" : "false")
      if ($7 != "") printf ",\"source\":%s", js($7)
      if ($8 != "") { n = split($8, q, "\034"); isort(q, n); printf ",\"dependsOn\":%s", jarr(q, n) }
      printf "}"; c[$2]++ }
    END { printf "%d %d %d\n", c["package"], c["container-image"], c["runtime"] > C }' "$D/nodes" >"$D/body" || return 1
}

# build_doc DIR SHA BRANCH -> stdout: the scan document (uses REMOTE_URL and EMAIL)
build_doc() {
  local D=$1 sha=$2 branch=$3 os arch
  [ -f "$D/body" ] || build_body "$D" || {
    msg "cannot build the scan document"
    return 1
  }
  os=$(uname -s 2>/dev/null | tr 'A-Z' 'a-z')
  arch=$(uname -m 2>/dev/null)
  case $os in mingw* | msys* | cygwin*) os=windows ;; esac
  V_VER=$SCANNER_VERSION V_OS=$os V_ARCH=$arch V_URL=$REMOTE_URL V_BRANCH=$branch V_SHA=$sha V_EMAIL=$EMAIL awk "$AWK_JSON"'
    BEGIN {
      printf "{\"schemaVersion\":1,\"scanner\":{\"version\":%s", js(ENVIRON["V_VER"])
      if (ENVIRON["V_OS"] != "") printf ",\"os\":%s", js(ENVIRON["V_OS"])
      if (ENVIRON["V_ARCH"] != "") printf ",\"arch\":%s", js(ENVIRON["V_ARCH"])
      printf "},\"author\":{\"email\":%s},", js(ENVIRON["V_EMAIL"])
      printf "\"repository\":{\"remoteUrl\":%s,\"branch\":%s,\"commit\":%s},\"technologies\":[", \
        js(ENVIRON["V_URL"]), js(ENVIRON["V_BRANCH"]), js(ENVIRON["V_SHA"]) }' || return 1
  cat "$D/body" && printf ']}\n'
}

# ================================================================ upload
http_setup() {
  if command -v curl >/dev/null 2>&1; then
    HTTP=curl # the token goes through a private config file, never the command line
    (umask 077 && printf 'header = "Authorization: Bearer %s"\n' "$(printf '%s' "$TOKEN" | sed 's/[\\"]/\\&/g')" >"$TMP/curl.cfg") ||
      die "cannot write a temporary file"
  elif wget --version 2>/dev/null | grep -q 'GNU Wget'; then
    HTTP=wget
    (umask 077 && printf 'header = Authorization: Bearer %s\n' "$TOKEN" >"$TMP/wgetrc") || die "cannot write a temporary file"
  else
    die "curl or GNU wget is needed to upload scans"
  fi
}
# http_post FILE -> stdout: HTTP status; fails when the server could not be reached
http_post() {
  local code
  if [ "$HTTP" = curl ]; then
    code=$(curl -q -s -S -K "$TMP/curl.cfg" -H 'Content-Type: application/json' --data-binary "@$1" \
      --connect-timeout "$HTTP_TIMEOUT" --max-time "$HTTP_TIMEOUT" -o "$TMP/http.body" -w '%{http_code}' \
      --url "$ENDPOINT" 2>"$TMP/http.err") || return 1
  else
    WGETRC=$TMP/wgetrc wget -S -O "$TMP/http.body" --tries=1 --timeout="$HTTP_TIMEOUT" \
      --header='Content-Type: application/json' --post-file="$1" -- "$ENDPOINT" 2>"$TMP/http.err"
    code=$(awk '$1 ~ /^HTTP\// { c = $2 } END { print c }' "$TMP/http.err")
  fi
  case $code in [1-5][0-9][0-9]) printf '%s' "$code" ;; *) return 1 ;; esac
}
# upload FILE BRANCH SHA: exits 1 on network or server errors
upload() {
  local f=$1 b=$2 short size code reason
  short=$(printf '%.7s' "$3")
  size=$(wc -c <"$f" | tr -d ' ')
  if [ "$size" -gt "$MAX_UPLOAD" ]; then
    warn "scan of '$b' ($short) is $size bytes, over the 5 MB limit; not uploaded"
    return 0
  fi
  if ! code=$(http_post "$f"); then
    reason=$(grep -v '^[[:space:]]' "$TMP/http.err" 2>/dev/null | grep -v '^$' | tail -n 1 | sed 's/^curl: ([0-9]*) //')
    die "cannot reach $SERVER_SHOWN${reason:+: $reason}"
  fi
  case $code in
  2??) msg "uploaded scan of '$b' ($short)" ;;
  413) warn "server refused the scan of '$b' ($short) as too large (HTTP 413); not uploaded" ;;
  *) die "upload of the scan of '$b' ($short) failed: server answered HTTP $code" ;;
  esac
}

# ================================================================ operations
main_hook() {
  local lref lsha rref rsha rest sha branch prev="" n=0
  : >"$TMP/sel"
  while read -r lref lsha rref rsha rest; do            # pre-push lines on stdin
    case $rref in refs/heads/?*) ;; *) continue ;; esac # branches only
    case $lsha in *[!0]*) ;; *) continue ;; esac        # skip deletions (all zeros)
    printf '%s\t%s\n' "$lsha" "${rref#refs/heads/}" >>"$TMP/sel"
  done
  exec </dev/null
  [ -s "$TMP/sel" ] || exit 0 # nothing to scan: no network

  find_git_dir
  REMOTE_URL=$(strip_creds "$REMOTE_URL_ARG")
  TOKEN=$(cfg_get kasper.token) || die "cannot read git config kasper.token"
  [ -n "$TOKEN" ] || TOKEN=${KASPER_TOKEN-}
  [ -n "$TOKEN" ] || die "no token: set it with 'git config kasper.token <token>' or in KASPER_TOKEN"
  case $TOKEN in *[[:cntrl:]]*) die "the token contains control characters" ;; esac
  EMAIL=$(cfg_get user.email) || die "cannot read git config user.email"
  [ -n "$EMAIL" ] || die "no author email: set it with 'git config user.email <email>'"
  SERVER=${KASPER_URL:-$DEFAULT_URL}
  SERVER=${SERVER%/}
  ENDPOINT=$SERVER/api/v1/scans
  SERVER_SHOWN=$(strip_creds "$SERVER")
  http_setup

  sort -u "$TMP/sel" >"$TMP/sel.sorted" # each commit is scanned once
  while IFS="$TAB" read -r sha branch <&3; do
    if [ "$sha" != "$prev" ]; then
      n=$((n + 1))
      prev=$sha
      g cat-file -e "$sha^{commit}" 2>/dev/null || die "cannot scan '$branch': commit $sha is not available"
      scan_commit "$sha" "$TMP/c$n" || exit 1
    fi
    build_doc "$TMP/c$n" "$sha" "$branch" >"$TMP/doc.json" || exit 1
    upload "$TMP/doc.json" "$branch" "$sha"
  done 3<"$TMP/sel.sorted"
  exit 0
}

main_user() {
  local sha branch b url
  exec </dev/null # never reads stdin
  find_git_dir
  sha=$(g rev-parse --verify --quiet "$REV^{commit}" 2>/dev/null)
  [ -n "$sha" ] || die "cannot resolve '$REV' to a commit"
  branch=$REV
  if [ "$REV" = HEAD ]; then
    b=$(g symbolic-ref --quiet --short HEAD 2>/dev/null) && [ -n "$b" ] && branch=$b
  fi
  url=$(g remote get-url origin 2>/dev/null) || url=$(g config --get remote.origin.url 2>/dev/null) || url=
  REMOTE_URL=$(strip_creds "$url")
  EMAIL=$(cfg_get user.email) || die "cannot read git config user.email"
  scan_commit "$sha" "$TMP/c1" || exit 1
  build_doc "$TMP/c1" "$sha" "$branch" >"$TMP/doc.json" || exit 1
  cat "$TMP/doc.json"
  set -- $(cat "$TMP/c1/counts")
  msg "scanned $(printf '%.7s' "$sha") ($branch): $1 packages, $2 container images, $3 runtimes"
  exit 0
}

# ================================================================ entry point
if [ "${1-}" = --user-mode ]; then
  [ $# -le 2 ] || die "usage: script.sh --user-mode [<rev>]" 2
  MODE=user REV=${2-HEAD}
else
  [ $# -eq 2 ] || die "usage: script.sh <remote-name> <remote-url>   or   script.sh --user-mode [<rev>]" 2
  MODE=hook REMOTE_URL_ARG=$2
fi
TMP=$(mktemp -d 2>/dev/null || mktemp -d -t kasper) || die "cannot create a temporary directory"
trap 'rm -rf "$TMP"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
if [ "$MODE" = user ]; then main_user; else main_hook; fi
