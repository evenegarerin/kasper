# Manifests below dependency, virtualenv, cache and fixture directories are
# not scanned: only the root requirements.txt and the near misses
# (fixtures/ without test, tests/ without fixtures) are. The directories are
# generated because the Kasper repository's .gitignore ignores some of them.
prepare_repo() {
  local count=0 directory
  for directory in bower_components jspm_packages third_party .venv venv site-packages __pycache__ \
    Pods Carthage .yarn __fixtures__ tests/fixtures spec/fixtures test/fixtures node_modules vendor testdata; do
    count=$((count + 1))
    mkdir -p "$directory" "lib/$directory/deep"
    printf 'excluded-top-%d==1.0.0\n' "$count" >"$directory/requirements.txt"
    printf 'excluded-nested-%d==1.0.0\n' "$count" >"lib/$directory/deep/requirements.txt"
  done
  mkdir -p fixtures src/tests spec
  printf 'kept-fixtures==1.0.0\n' >fixtures/requirements.txt
  printf 'kept-tests==1.0.0\n' >src/tests/requirements.txt
  printf 'kept-spec==1.0.0\n' >spec/requirements.txt
}
expect_no_stderr=1
expect_batch_reads=1
