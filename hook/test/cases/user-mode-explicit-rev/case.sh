# An explicit rev is scanned instead of HEAD (here a tag behind a later
# commit that adds a go.mod) and reported as the branch exactly as given.
mode="user"
user_args=("v1.0")
after_commit() {
  git_isolated tag v1.0
  printf 'module example.com/later\n\ngo 1.22\n' >go.mod
  commit_all_fixed . "later commit"
}
expect_stdout='{"name":"kasper:git:branch","value":"v1.0"}'
