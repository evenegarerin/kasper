#!/usr/bin/env bash
# Test suite for the Kasper pre-push hook script.
#
#   hook/test/run.sh [--update] [case ...]
#
# Each case in hook/test/cases/<name>/ has a repo/ directory that is committed
# into a fresh git repository (fixed author, committer and dates, so commit
# shas are stable), an optional case.sh with settings and, for scans that
# upload, an expected.json with the exact body. case.sh may set (defaults in
# run_case): push ("<local ref> <remote ref>" lines, "(delete)" as local ref
# for deletions), raw_stdin, token (config|env|none), email (or none),
# remote_url, kasper_url, http_status, curl_exit, expect_exit, expect_uploads,
# expect_branches (one per upload, substituted into expected.json),
# expect_stderr (substrings, one per line), expect_no_stderr (1 = stderr must be empty) and
# expect_ls_tree_calls (how often the hook may run git ls-tree) and
# expect_batch_reads (how often it may run git cat-file --batch; it never runs
# git cat-file blob). "@commit" as
# local ref stands for the bare commit sha. case.sh may also define a
# prepare_repo function, which runs in the work tree before the commit (to
# generate large or oddly named files), and an after_commit function, which
# runs in the work tree after it (commit_all_fixed commits with stable shas).
# remote_url="none" adds no origin remote. script_edit (a sed expression)
# tests a copy of the script edited with it, e.g. a detector that matches more
# files; the expression must change the script.
# The hook runs as the pre-push snippet runs it, `bash <(printf '%s' "$script") <remote> <url>`
# under bash (run_like_snippet), with fake curl and
# uname commands and a logging git wrapper first on PATH.
#
# User mode: mode="user" runs `bash <(...) --user-mode "${user_args[@]}"`
# the same way instead (stdin still attached, it must stay unread) in
# run_dir (relative to the case work dir, default repo). Its stdout is
# compared with expected-stdout.json (the "commit" value may be written as
# @commit) and may be checked with expect_stdout (substrings, one per line);
# expect_no_file names a path below the case work dir that must not exist.
# compare_with_rev=<rev> also scans <rev> in user mode and checks that every
# technology of the first scan appears in it unchanged (same id and fields,
# dependsOn aside) and that <rev> adds at least one technology.
# Every hook case whose first upload went to main is also rerun in user mode
# on the same repository, whose stdout must equal the uploaded body.
# In user mode the fake curl fails the case if it is called at all.
#
# --update rewrites expected.json from the first uploaded body (and
# expected-stdout.json from the user mode stdout).
# KASPER_TEST_AWK=<awk binary> runs the hook with that awk as `awk`.
# KASPER_HOOK_SCRIPT=<file> tests another script (default hook/v1/script.sh).
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
script=${KASPER_HOOK_SCRIPT:-$root/hook/v1/script.sh}
cases_dir="$root/hook/test/cases"
fake_token="kasper-test-token-not-real"
zero_sha="0000000000000000000000000000000000000000"

update=0
selected=()
for arg in "$@"; do
  case "$arg" in
    --update) update=1 ;;
    -*)
      echo "usage: hook/test/run.sh [--update] [case ...]" >&2
      exit 2
      ;;
    *) selected+=("$arg") ;;
  esac
done

[ -f "$script" ] || {
  echo "missing $script" >&2
  exit 1
}

work=$(mktemp -d "${TMPDIR:-/tmp}/kasper-hook-test.XXXXXX")
trap 'rm -rf "$work"' EXIT

fake_bin="$work/bin"
mkdir -p "$fake_bin"

# Records every call (arguments, headers file, body) into $FAKE_CURL_CAPTURE
# and answers with $FAKE_CURL_STATUS, or fails like an unreachable server
# when $FAKE_CURL_EXIT is non-zero.
cat >"$fake_bin/curl" <<'EOF'
#!/usr/bin/env bash
set -eu
capture=$FAKE_CURL_CAPTURE
count=$(($(cat "$capture/count" 2>/dev/null || echo 0) + 1))
echo "$count" >"$capture/count"
if [ "${FAKE_CURL_FORBIDDEN:-0}" = 1 ]; then
  echo "fake curl: called in user mode" >&2
  exit 99
fi
: >"$capture/args.$count"
output=""
write_out=""
while [ "$#" -gt 0 ]; do
  printf '%s\n' "$1" >>"$capture/args.$count"
  case "$1" in
    --data-binary) cp "${2#@}" "$capture/body.$count" ;;
    --header) cp "${2#@}" "$capture/headers.$count" ;;
    --output) output=$2 ;;
    --write-out) write_out=$2 ;;
    --url) echo "$2" >"$capture/url.$count" ;;
  esac
  case "$1" in
    --data-binary | --header | --output | --write-out | --url | --max-time | --user-agent)
      printf '%s\n' "$2" >>"$capture/args.$count"
      shift
      ;;
  esac
  shift
done
if [ "${FAKE_CURL_EXIT:-0}" -ne 0 ]; then
  echo "curl: (7) Failed to connect to kasper.example.test port 443: Connection refused" >&2
  exit "$FAKE_CURL_EXIT"
fi
[ -z "$output" ] || : >"$output"
[ "$write_out" = '%{http_code}' ] || {
  echo "fake curl: unexpected --write-out '$write_out'" >&2
  exit 99
}
printf '%s' "${FAKE_CURL_STATUS:-202}"
EOF

# Logs every git call to $FAKE_GIT_LOG, then runs the real git.
real_git=$(command -v git)
cat >"$fake_bin/git" <<EOF
#!/bin/sh
[ -z "\${FAKE_GIT_LOG:-}" ] || printf '%s\\n' "\$*" >>"\$FAKE_GIT_LOG"
exec "$real_git" "\$@"
EOF

cat >"$fake_bin/uname" <<'EOF'
#!/bin/sh
case "${1:-}" in
  -s) echo Linux ;;
  -m) echo x86_64 ;;
  *) echo Linux ;;
esac
EOF
chmod +x "$fake_bin/curl" "$fake_bin/uname" "$fake_bin/git"

if [ -n "${KASPER_TEST_AWK:-}" ]; then
  awk_path=$(command -v "$KASPER_TEST_AWK") || {
    echo "KASPER_TEST_AWK=$KASPER_TEST_AWK not found" >&2
    exit 1
  }
  ln -s "$awk_path" "$fake_bin/awk"
fi

awk_name=$(PATH="$fake_bin:$PATH" awk --version 2>&1 | sed -n '1p' || true)
case "$awk_name" in
  *[Uu]sage* | *unrecognized* | *illegal* | *invalid* | "") awk_name=$(PATH="$fake_bin:$PATH" awk 2>&1 | sed -n '1p' || true) ;;
esac
echo "hook tests: bash $(bash -c 'echo "$BASH_VERSION"'), awk: ${awk_name:-unknown}"

git_isolated() {
  HOME="$work/home" GIT_CONFIG_GLOBAL="$work/home/gitconfig" GIT_CONFIG_NOSYSTEM=1 git "$@"
}
mkdir -p "$work/home"
: >"$work/home/gitconfig"

commit_all_fixed() {
  local repo=$1 message=$2
  git_isolated -C "$repo" add -A
  GIT_AUTHOR_NAME="Kasper Test" GIT_AUTHOR_EMAIL="author@example.com" \
    GIT_AUTHOR_DATE="2026-01-01T12:00:00Z" \
    GIT_COMMITTER_NAME="Kasper Test" GIT_COMMITTER_EMAIL="committer@example.com" \
    GIT_COMMITTER_DATE="2026-01-01T12:00:00Z" \
    git_isolated -C "$repo" commit -q -m "$message"
}

commit_case_repo() {
  local case_dir=$1 repo=$2
  mkdir -p "$repo"
  git_isolated init -q "$repo"
  git_isolated -C "$repo" symbolic-ref HEAD refs/heads/main
  git_isolated -C "$repo" config core.autocrlf false
  git_isolated -C "$repo" config commit.gpgsign false
  cp -R "$case_dir/repo/." "$repo/"
  if declare -F prepare_repo >/dev/null; then
    (cd "$repo" && prepare_repo)
  fi
  commit_all_fixed "$repo" "test case $(basename "$case_dir")"
}

push_input() {
  local commit=$1 local_ref remote_ref
  while read -r local_ref remote_ref; do
    [ -n "$local_ref" ] || continue
    [ "$local_ref" != "@commit" ] || local_ref=$commit
    if [ "$local_ref" = "(delete)" ]; then
      printf '%s %s %s %s\n' "$local_ref" "$zero_sha" "$remote_ref" "$commit"
    else
      printf '%s %s %s %s\n' "$local_ref" "$commit" "$remote_ref" "$zero_sha"
    fi
  done <<<"$push"
}

failures=0
passed=0

case_failed() {
  echo "  FAIL: $*"
  case_ok=0
}

run_like_snippet() {
  local script
  script=$(cat "$case_script")
  bash <(printf '%s' "$script") "$@"
}

run_user_mode() {
  local case_work=$1 dir=$2 capture=$3 out=$4
  shift 4
  (
    cd "$dir"
    unset KASPER_TOKEN KASPER_URL
    status=0
    HOME="$work/home" GIT_CONFIG_GLOBAL="$work/home/gitconfig" GIT_CONFIG_NOSYSTEM=1 \
      GIT_CEILING_DIRECTORIES="$work" PATH="$fake_bin:$PATH" \
      FAKE_CURL_CAPTURE="$capture" FAKE_CURL_FORBIDDEN=1 FAKE_GIT_LOG="$case_work/git.log" \
      run_like_snippet --user-mode "$@" >"$out.stdout" 2>"$out.stderr" || status=$?
    cat >"$out.stdin-rest"
    exit "$status"
  ) <"$case_work/stdin"
}

check_user_mode_run() {
  local case_work=$1 capture=$2 out=$3
  local calls
  calls=$(cat "$capture/count" 2>/dev/null || echo 0)
  [ "$calls" -eq 0 ] || case_failed "user mode called curl $calls times"
  cmp -s "$case_work/stdin" "$out.stdin-rest" || case_failed "user mode read from stdin"
  if grep -qF -- "$fake_token" "$out.stdout" "$out.stderr"; then
    case_failed "user mode printed the token"
  fi
  if LC_ALL=C grep -q "$(printf '\033')" "$out.stderr"; then
    case_failed "user mode stderr contains an escape character"
  fi
}

check_stderr_contains() {
  local stderr_file=$1 line
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    grep -qF -- "$line" "$stderr_file" || case_failed "stderr does not contain: $line"
  done <<<"$expect_stderr"
}

check_blob_reads() {
  local log=$1 batch_reads
  if grep -q '^cat-file blob' "$log" 2>/dev/null; then
    case_failed "git cat-file blob was called (manifests must be read with one git cat-file --batch)"
  fi
  if [ -n "$expect_batch_reads" ]; then
    batch_reads=$(grep -cx 'cat-file --batch' "$log" 2>/dev/null || true)
    [ "${batch_reads:-0}" -eq "$expect_batch_reads" ] ||
      case_failed "${batch_reads:-0} git cat-file --batch calls, expected $expect_batch_reads"
  fi
}

component_lines() {
  sed -n -e '/^{"bom-ref":/{' -e 's/,$//' -e p -e '}' "$1"
}

check_ids_kept_in_rev() {
  local case_work=$1 status=0 line
  local capture="$case_work/compare-capture"
  mkdir -p "$capture"
  run_user_mode "$case_work" "$case_work/$run_dir" "$capture" "$case_work/compare" "$compare_with_rev" || status=$?
  [ "$status" -eq 0 ] || case_failed "user mode scan of $compare_with_rev exited $status"
  component_lines "$case_work/user.stdout" >"$case_work/technologies.first"
  component_lines "$case_work/compare.stdout" >"$case_work/technologies.compared"
  while IFS= read -r line; do
    grep -qxF -- "$line" "$case_work/technologies.compared" ||
      case_failed "technology changed or missing in $compare_with_rev: $line"
  done <"$case_work/technologies.first"
  if ! grep -vxF -f "$case_work/technologies.first" "$case_work/technologies.compared" >/dev/null; then
    case_failed "$compare_with_rev adds no technology"
  fi
}

run_case() {
  local case_dir=$1 name
  name=$(basename "$case_dir")
  local case_work="$work/cases/$name"
  local repo="$case_work/repo" capture="$case_work/capture"
  mkdir -p "$capture"

  push="refs/heads/main refs/heads/main"
  raw_stdin=""
  token="config"
  email="dev@example.com"
  remote_url="git@github.com:acme/shop.git"
  kasper_url="https://kasper.example.test/"
  http_status=202
  curl_exit=0
  expect_exit=0
  expect_uploads=""
  expect_branches="main"
  expect_stderr=""
  expect_no_stderr=0
  expect_ls_tree_calls=""
  expect_batch_reads=""
  script_edit=""
  compare_with_rev=""
  mode="hook"
  user_args=()
  run_dir="repo"
  expect_stdout=""
  expect_no_file=""
  unset -f prepare_repo after_commit
  # shellcheck source=/dev/null
  [ ! -f "$case_dir/case.sh" ] || . "$case_dir/case.sh"
  if [ -z "$expect_uploads" ]; then
    if [ -f "$case_dir/expected.json" ]; then expect_uploads=1; else expect_uploads=0; fi
  fi
  case_script=$script
  if [ -n "$script_edit" ]; then
    case_script="$case_work/script.sh"
    sed -e "$script_edit" "$script" >"$case_script"
    if cmp -s "$script" "$case_script"; then
      echo "FAIL $name: script_edit does not change the script"
      failures=$((failures + 1))
      return
    fi
  fi

  commit_case_repo "$case_dir" "$repo"
  local commit
  commit=$(git_isolated -C "$repo" rev-parse HEAD)
  if declare -F after_commit >/dev/null; then
    (cd "$repo" && after_commit)
  fi
  [ "$email" = "none" ] || git_isolated -C "$repo" config user.email "$email"
  [ "$token" != "config" ] || git_isolated -C "$repo" config kasper.token "$fake_token"
  [ "$remote_url" = "none" ] || git_isolated -C "$repo" remote add origin "$remote_url"
  if [ -n "$raw_stdin" ]; then
    printf '%s\n' "$raw_stdin" >"$case_work/stdin"
  else
    push_input "$commit" >"$case_work/stdin"
  fi

  if [ "$mode" = "user" ]; then
    run_user_mode_case "$case_dir" "$case_work" "$capture" "$commit"
    return
  fi

  local status=0
  (
    cd "$repo"
    unset KASPER_TOKEN KASPER_URL
    [ "$token" != "env" ] || export KASPER_TOKEN="  $fake_token  "
    export KASPER_URL="$kasper_url"
    export HOME="$work/home" GIT_CONFIG_GLOBAL="$work/home/gitconfig" GIT_CONFIG_NOSYSTEM=1
    export PATH="$fake_bin:$PATH"
    export FAKE_CURL_CAPTURE="$capture" FAKE_CURL_STATUS="$http_status" FAKE_CURL_EXIT="$curl_exit"
    export FAKE_GIT_LOG="$case_work/git.log"
    run_like_snippet origin "$remote_url" <"$case_work/stdin" >"$case_work/stdout" 2>"$case_work/stderr"
  ) || status=$?

  case_ok=1
  [ "$status" -eq "$expect_exit" ] || case_failed "exit code $status, expected $expect_exit"
  local uploads
  uploads=$(cat "$capture/count" 2>/dev/null || echo 0)
  [ "$uploads" -eq "$expect_uploads" ] || case_failed "$uploads uploads, expected $expect_uploads"
  check_stderr_contains "$case_work/stderr"
  if [ "$expect_no_stderr" -eq 1 ] && [ -s "$case_work/stderr" ]; then
    case_failed "unexpected stderr output"
  fi
  if grep -qF -- "$fake_token" "$case_work/stdout" "$case_work/stderr"; then
    case_failed "the token was printed"
  fi
  [ ! -s "$case_work/stdout" ] || case_failed "unexpected stdout output"
  if LC_ALL=C grep -q "$(printf '\033')" "$case_work/stderr"; then
    case_failed "stderr contains an escape character"
  fi
  if [ -n "$expect_ls_tree_calls" ]; then
    local ls_tree_calls
    ls_tree_calls=$(grep -c '^ls-tree' "$case_work/git.log" 2>/dev/null || true)
    [ "${ls_tree_calls:-0}" -eq "$expect_ls_tree_calls" ] ||
      case_failed "${ls_tree_calls:-0} git ls-tree calls, expected $expect_ls_tree_calls"
  fi
  if grep -q '^ls-tree.* -l' "$case_work/git.log" 2>/dev/null; then
    case_failed "git ls-tree was called with -l (reads every blob in partial clones)"
  fi
  check_blob_reads "$case_work/git.log"

  local index=0 branch
  for branch in $expect_branches; do
    index=$((index + 1))
    [ "$index" -le "$uploads" ] || break
    [ "$(cat "$capture/url.$index")" = "https://kasper.example.test/api/v1/scans" ] ||
      case_failed "upload $index went to $(cat "$capture/url.$index")"
    grep -qxF "Authorization: Bearer $fake_token" "$capture/headers.$index" ||
      case_failed "upload $index has no Authorization: Bearer header"
    [ "$(sed -n '1p' "$capture/args.$index")" = "--disable" ] ||
      case_failed "upload $index: curl's first argument is not --disable"
    grep -qxF "Content-Type: application/vnd.cyclonedx+json" "$capture/headers.$index" ||
      case_failed "upload $index has no Content-Type: application/vnd.cyclonedx+json header"
    if grep -qF -- "$fake_token" "$capture/args.$index"; then
      case_failed "upload $index passed the token as a command line argument"
    fi
    if [ "$update" -eq 1 ] && [ "$index" -eq 1 ] && [ "$status" -eq 0 ]; then
      sed "s|{\"name\":\"kasper:git:branch\",\"value\":\"$branch\"}|{\"name\":\"kasper:git:branch\",\"value\":\"main\"}|" "$capture/body.$index" >"$case_dir/expected.json"
    fi
    if [ -f "$case_dir/expected.json" ]; then
      sed "s|{\"name\":\"kasper:git:branch\",\"value\":\"main\"}|{\"name\":\"kasper:git:branch\",\"value\":\"$branch\"}|" "$case_dir/expected.json" >"$case_work/expected.$index"
      if ! cmp -s "$case_work/expected.$index" "$capture/body.$index"; then
        case_failed "upload $index body differs from expected.json (branch $branch):"
        diff "$case_work/expected.$index" "$capture/body.$index" | sed 's/^/    /' || true
      fi
    fi
  done

  if [ "$uploads" -ge 1 ] && [ "${expect_branches%% *}" = "main" ] && [ "$email" != "none" ] && [ "$remote_url" != "none" ]; then
    local user_capture="$case_work/user-capture" user_status=0
    mkdir -p "$user_capture"
    run_user_mode "$case_work" "$repo" "$user_capture" "$case_work/user" || user_status=$?
    [ "$user_status" -eq 0 ] || case_failed "user mode rerun exited $user_status"
    check_user_mode_run "$case_work" "$user_capture" "$case_work/user"
    if ! cmp -s "$capture/body.1" "$case_work/user.stdout"; then
      case_failed "user mode stdout differs from the uploaded body:"
      diff "$capture/body.1" "$case_work/user.stdout" | sed 's/^/    /' || true
    fi
  fi

  report_case "$name" "$case_work/stderr"
}

report_case() {
  if [ "$case_ok" -eq 1 ]; then
    passed=$((passed + 1))
    echo "ok   $1"
  else
    failures=$((failures + 1))
    echo "FAIL $1"
    sed 's/^/    stderr: /' "$2"
  fi
}

run_user_mode_case() {
  local case_dir=$1 case_work=$2 capture=$3 commit=$4 status=0 expected line
  run_user_mode "$case_work" "$case_work/$run_dir" "$capture" "$case_work/user" \
    ${user_args[@]+"${user_args[@]}"} || status=$?
  case_ok=1
  [ "$status" -eq "$expect_exit" ] || case_failed "exit code $status, expected $expect_exit"
  check_user_mode_run "$case_work" "$capture" "$case_work/user"
  check_blob_reads "$case_work/git.log"
  [ -z "$compare_with_rev" ] || check_ids_kept_in_rev "$case_work"
  check_stderr_contains "$case_work/user.stderr"
  if [ -n "$expect_stdout" ]; then
    while IFS= read -r line; do
      [ -n "$line" ] || continue
      grep -qF -- "$line" "$case_work/user.stdout" || case_failed "stdout does not contain: $line"
    done <<<"$expect_stdout"
  fi
  if [ "$status" -ne 0 ] && [ -s "$case_work/user.stdout" ]; then
    case_failed "unexpected stdout output on failure"
  fi
  if [ -n "$expect_no_file" ] && [ -e "$case_work/$expect_no_file" ]; then
    case_failed "$expect_no_file was created"
  fi
  expected="$case_dir/expected-stdout.json"
  if [ "$update" -eq 1 ] && [ "$status" -eq 0 ] && [ -f "$expected" ]; then
    sed "s|{\"name\":\"kasper:git:commit\",\"value\":\"$commit\"}|{\"name\":\"kasper:git:commit\",\"value\":\"@commit\"}|" "$case_work/user.stdout" >"$expected"
  fi
  if [ -f "$expected" ]; then
    sed "s|{\"name\":\"kasper:git:commit\",\"value\":\"@commit\"}|{\"name\":\"kasper:git:commit\",\"value\":\"$commit\"}|" "$expected" >"$case_work/expected-stdout"
    if ! cmp -s "$case_work/expected-stdout" "$case_work/user.stdout"; then
      case_failed "stdout differs from expected-stdout.json:"
      diff "$case_work/expected-stdout" "$case_work/user.stdout" | sed 's/^/    /' || true
    fi
  fi
  report_case "$(basename "$case_dir")" "$case_work/user.stderr"
}

check_script_larger_than_an_argument_runs_like_snippet() {
  local case_work="$work/large-script" status=0 line_number expected
  mkdir -p "$case_work"
  case_script="$case_work/script.sh"
  {
    echo '#!/usr/bin/env bash'
    for ((line_number = 0; line_number < 2400; line_number++)); do
      printf ": 'padding %05d with \$dollar \`backtick\` \\\\backslash and \"quotes\" xxxxxxxx'\n" "$line_number"
    done
    cat <<'TAIL'
: <<'END'
EOF
END
IFS= read -r pushed_ref
printf "%s|%s|%s|%s\n" "$1" "$2" "$pushed_ref" "$(printf "%s" "a\\b \$c")"
exit 3
TAIL
  } >"$case_script"
  printf 'refs/heads/main 1 refs/heads/main 0\n' >"$case_work/stdin"
  run_like_snippet origin "https://example.test/r.git" <"$case_work/stdin" >"$case_work/stdout" 2>"$case_work/stderr" ||
    status=$?
  case_ok=1
  [ "$(wc -c <"$case_script")" -gt 131072 ] || case_failed "generated script is not larger than 131072 bytes"
  [ "$status" -eq 3 ] || case_failed "exit code $status, expected 3"
  expected="origin|https://example.test/r.git|refs/heads/main 1 refs/heads/main 0|a\\b \$c"
  [ "$(cat "$case_work/stdout")" = "$expected" ] || case_failed "stdout was: $(cat "$case_work/stdout")"
  report_case "script larger than a command line argument runs like the snippet" "$case_work/stderr"
}

if [ "${#selected[@]}" -eq 0 ]; then
  check_script_larger_than_an_argument_runs_like_snippet
fi

case_dirs=()
if [ "${#selected[@]}" -gt 0 ]; then
  for name in "${selected[@]}"; do
    case_dirs+=("$cases_dir/$name")
  done
else
  for dir in "$cases_dir"/*/; do
    case_dirs+=("${dir%/}")
  done
fi

for case_dir in "${case_dirs[@]}"; do
  [ -d "$case_dir/repo" ] || {
    echo "FAIL $(basename "$case_dir"): no repo/ directory"
    failures=$((failures + 1))
    continue
  }
  run_case "$case_dir"
done

echo "hook tests: $passed passed, $failures failed"
[ "$failures" -eq 0 ]
